package com.segfault03.ideadb.ui;

import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.JBColor;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.QueryResult;
import com.segfault03.ideadb.model.QueryHistoryEntry;
import com.segfault03.ideadb.model.ReadOnlyResultModel;
import com.segfault03.ideadb.service.DataService;
import com.segfault03.ideadb.service.DatabaseConnectionManager;
import com.segfault03.ideadb.service.DatabaseSession;
import com.segfault03.ideadb.sql.run.SqlConsoleParameters;
import com.segfault03.ideadb.sql.run.SqlConsoleText;
import com.segfault03.ideadb.sql.run.SqlMissingWhere;
import com.segfault03.ideadb.sql.run.SqlStatementRange;
import com.segfault03.ideadb.sql.view.EmbeddedSqlInput;
import com.segfault03.ideadb.sql.view.SqlInput;
import com.segfault03.ideadb.sql.view.SwingSqlInput;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class SqlQueryConsolePanel extends JPanel implements AutoCloseable {
    private static final JBColor NORMAL_MSG_COLOR = new JBColor(new Color(40, 40, 40), new Color(200, 200, 200));
    private static final String NOT_RUN = "Not run";
    private final com.segfault03.ideadb.service.DatabaseTaskScope tasks=com.segfault03.ideadb.service.DatabaseTaskService.getInstance().newScope();
    private final Project project;
    private final ConnectionConfig config;
    private String activeDatabase;
    private final DatabaseSession session;
    private boolean running;
    private boolean loadingDatabases;
    /** A run asked for while the console was loading or busy. */
    private boolean runWhenReady;
    /** The run going on now; null when there is none. */
    private volatile ConsoleRun execution;
    /** The console's text cut into statements, read again after a change. */
    private SqlConsoleText script;
    /** Counts changes of the text, so a run knows whether its statements are still where they were. */
    private int textVersion;
    private boolean marksPending;
    private final java.util.function.IntConsumer runAt = this::runStatementAt;
    private JButton cancelBtn;
    private JComboBox<Integer> resultLimit;
    private volatile boolean disposed;

    private JComboBox<String> databaseCombo;
    /** The query editor: an IDE editor with Lattice SQL support in the IDE, a plain text area where there is no project. */
    private SqlInput input;
    /** The text area behind {@link #input} when there is no project to build an editor in; null otherwise. */
    private JBTextArea editorArea;
    private JButton runBtn;
    private JButton runAllBtn;
    private JButton clearBtn;
    private JComboBox<QueryHistoryEntry> historyCombo;
    private JTabbedPane resultsTabs;
    private DatabaseTable resultsTable;
    private ReadOnlyResultModel resultsModel;
    private JBTextArea messagesArea;
    private JBLabel statusLabel;
    /** Between the query and its results: why it was not run, with the way to run it. */
    private ErrorBanner banner;

    private final List<String> queryHistory = new ArrayList<>();

    public SqlQueryConsolePanel(Project project, ConnectionConfig config, String initialDatabase, List<String> allDatabases) {
        super(new WidthAwareBorderLayout());
        this.project = project;
        this.config = config;
        this.session = DatabaseConnectionManager.getInstance().createSession(config);
        this.activeDatabase = initialDatabase != null ? initialDatabase : "";

        initUI(allDatabases);
        if (allDatabases == null) loadDatabases();
    }

    private void initUI(List<String> allDatabases) {
        JPanel heading = new JPanel(new WidthAwareBorderLayout());
        heading.setBorder(JBUI.Borders.customLineBottom(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR));
        databaseCombo = DatabaseInputs.comboBox();
        databaseCombo.setPrototypeDisplayValue("database_name_123");
        databaseCombo.setToolTipText("Database for the next query");
        if (allDatabases != null) {
            for (String db : allDatabases) {
                databaseCombo.addItem(db);
            }
        }
        if (activeDatabase != null && !activeDatabase.isEmpty()) {
            if (allDatabases == null) databaseCombo.addItem(activeDatabase);
            databaseCombo.setSelectedItem(activeDatabase);
        }
        if (databaseCombo.getSelectedItem() != null) activeDatabase = databaseCombo.getSelectedItem().toString();
        databaseCombo.addActionListener(e -> {
            Object selected = databaseCombo.getSelectedItem();
            if (selected != null) {
                activeDatabase = selected.toString();
                if (input != null) input.setNamespace(activeDatabase);
                clearRefusal();
            }
        });
        int menuShortcut = GraphicsEnvironment.isHeadless() ? java.awt.event.InputEvent.CTRL_DOWN_MASK
                : Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        String runShortcut = (menuShortcut & java.awt.event.InputEvent.META_DOWN_MASK) != 0 ? "⌘Enter" : "Ctrl+Enter";
        String runAllShortcut = runShortcut.startsWith("⌘") ? "⇧⌘Enter" : "Ctrl+Shift+Enter";
        runBtn = DatabaseUi.action("Run", AllIcons.Actions.Execute, "Run the selection, or the statement at the caret (" + runShortcut + ")");
        runBtn.addActionListener(e -> executeCurrentSql());
        runAllBtn = DatabaseUi.action("Run All", AllIcons.Actions.RunAll, "Run every statement in order, up to the first that fails (" + runAllShortcut + ")");
        runAllBtn.addActionListener(e -> executeAll());
        cancelBtn = DatabaseUi.action("Stop", Icons.STOP, "Stop the running query");
        cancelBtn.setEnabled(false);
        cancelBtn.addActionListener(e -> cancelExecution());
        resultLimit = DatabaseInputs.comboBox(new Integer[]{100, 1000, 10000});
        resultLimit.setSelectedItem(1000);
        resultLimit.setToolTipText("Maximum rows returned by the next query");
        clearBtn = DatabaseUi.action("Clear", Icons.CLEAR, "Clear query text");
        clearBtn.addActionListener(e -> input.setText(""));
        JButton scriptBtn = DatabaseUi.action("Script…", Icons.SQL_FILE, "Run a SQL script file against this database");
        scriptBtn.addActionListener(e -> com.segfault03.ideadb.dialog.SqlScriptDialog.show(project, config, activeDatabase));
        JComponent toolbar = DatabaseActionToolbar.create(this, "SQL actions", runBtn, runAllBtn, cancelBtn, null,
                clearBtn, scriptBtn, null, DatabaseActionToolbar.picker("Database", databaseCombo));
        heading.add(toolbar, BorderLayout.NORTH);

        JPanel recall = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(4), JBUI.scale(4)));
        recall.setBorder(JBUI.Borders.empty(0, 8, 4, 8));
        historyCombo = DatabaseInputs.comboBox(new QueryHistoryEntry[]{new QueryHistoryEntry(null)});
        historyCombo.setPrototypeDisplayValue(new QueryHistoryEntry("SELECT … FROM customers"));
        historyCombo.addActionListener(e -> {
            if (historyCombo.getSelectedIndex() > 0) {
                QueryHistoryEntry query = (QueryHistoryEntry) historyCombo.getSelectedItem();
                if (query != null && query.sql()!=null) insertSqlText(query.sql());
            }
        });
        historyCombo.setToolTipText("Restore a recent query into the editor");
        recall.add(labeledPicker("History", historyCombo));
        JComboBox<String> snippetCombo = DatabaseInputs.comboBox(new String[]{
                "Choose a template…",
                "SELECT * FROM ... LIMIT 50;",
                "SELECT COUNT(*) FROM ...;",
                "INSERT INTO ... VALUES (...);",
                "UPDATE ... SET ... WHERE ...;",
                "DELETE FROM ... WHERE ...;",
                "SHOW TABLES;"
        });
        snippetCombo.addActionListener(e -> {
            if (snippetCombo.getSelectedIndex() > 0) {
                String snip = (String) snippetCombo.getSelectedItem();
                input.insertAtCaret(snip + "\n");
                snippetCombo.setSelectedIndex(0);
            }
        });
        snippetCombo.setPrototypeDisplayValue("UPDATE … SET … WHERE …");
        snippetCombo.setToolTipText("Insert a SQL template at the caret");
        recall.add(labeledPicker("Template", snippetCombo));
        heading.add(recall, BorderLayout.CENTER);
        add(heading, BorderLayout.NORTH);

        // Center Splitter: Editor on top, Results on bottom
        JBSplitter splitter = new JBSplitter(true, 0.33f);
        splitter.setDividerWidth(JBUI.scale(4));

        // Editor
        String introduction = "-- " + config.getName() + "\n-- Write your query and press " + runShortcut + " to execute\n\n";
        JComponent editorView;
        if (EmbeddedSqlInput.isAvailable(project)) {
            input = EmbeddedSqlInput.create(project, config, activeDatabase, "", true, introduction, "SQL query");
            editorView = input.component();
        } else {
            editorArea = new JBTextArea();
            editorArea.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
            editorArea.setMargin(JBUI.insets(10, 12));
            editorArea.setTabSize(4);
            editorArea.setText(introduction);
            editorArea.setCaretPosition(editorArea.getText().length());
            JBScrollPane editorScroll = new JBScrollPane(editorArea);
            editorScroll.setBorder(JBUI.Borders.empty());
            editorScroll.setRowHeaderView(new SqlLineNumbers(editorArea));
            input = new SwingSqlInput(editorArea, editorScroll);
            editorView = editorScroll;
        }
        input.onChange(() -> { script = null; textVersion++; });
        input.onChange(this::updateRunEnabled);
        input.onChange(this::clearRefusal);
        input.onCaretMoved(this::updateRunEnabled);
        updateRunEnabled();

        input.registerShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, menuShortcut), this::executeCurrentSql);
        input.registerShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, menuShortcut | java.awt.event.InputEvent.SHIFT_DOWN_MASK), this::executeAll);

        JPanel queryPanel = new JPanel(new WidthAwareBorderLayout());
        JPanel queryCaption = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(4)));
        queryCaption.setBorder(JBUI.Borders.empty(2, 8));
        JBLabel queryTitle = new JBLabel("SQL query");
        queryTitle.setFont(queryTitle.getFont().deriveFont(Font.BOLD));
        queryCaption.add(queryTitle);
        JBLabel shortcutHint = new WrappingLabel(runShortcut + " · Run statement, " + runAllShortcut + " · Run all");
        shortcutHint.setForeground(DatabaseUi.SECONDARY_TEXT);
        queryCaption.add(shortcutHint);
        queryPanel.add(queryCaption, BorderLayout.NORTH);
        queryPanel.add(editorView, BorderLayout.CENTER);
        splitter.setFirstComponent(queryPanel);

        // Results Pane
        // Let the native delegate paint tab labels instead of custom JBTabbedPane label components.
        resultsTabs = new JTabbedPane();
        resultsTabs.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);

        resultsModel = new ReadOnlyResultModel();
        resultsTable = new DatabaseTable(resultsModel);
        resultsTable.setDefaultRenderer(Object.class, new ConsoleResultCellRenderer());
        resultsTable.getEmptyText().setText("Run a query to see results");
        JBScrollPane resultsScroll = resultsTable.createScrollPane();
        resultsTabs.addTab("Results", resultsScroll);

        messagesArea = new JBTextArea();
        messagesArea.getAccessibleContext().setAccessibleName("SQL query messages");
        messagesArea.setEditable(false);
        messagesArea.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        messagesArea.setForeground(NORMAL_MSG_COLOR);
        messagesArea.setMargin(JBUI.insets(10, 12));
        JBScrollPane messagesScroll = new JBScrollPane(messagesArea);
        messagesScroll.setBorder(JBUI.Borders.empty());
        resultsTabs.addTab("Messages", messagesScroll);

        // Over the results, not under the query: the query's pane is short and must stay readable while the banner is up.
        banner = new ErrorBanner(project, JBUI.insets(8));
        JPanel resultsPanel = new JPanel(new WidthAwareBorderLayout());
        resultsPanel.add(banner, BorderLayout.NORTH);
        resultsPanel.add(resultsTabs, BorderLayout.CENTER);
        splitter.setSecondComponent(resultsPanel);
        add(splitter, BorderLayout.CENTER);

        // South: Status Bar
        JPanel statusBar = new JPanel(new WidthAwareBorderLayout(JBUI.scale(8), JBUI.scale(4)));
        statusBar.setBorder(BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineTop(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR), JBUI.Borders.empty(4, 12)));
        statusLabel = new WrappingLabel("Ready");
        statusLabel.getAccessibleContext().setAccessibleName("SQL query status");
        // One row, like the table editor's footer: the status reads left and the row limit sits at the right.
        JPanel limitRow = new JPanel(new WrapLayout(FlowLayout.LEFT, 0, 0));
        limitRow.setOpaque(false);
        limitRow.add(DatabaseUi.labeledInput(new JBLabel("Max rows"), resultLimit));
        statusBar.add(statusLabel, BorderLayout.CENTER);
        statusBar.add(limitRow, BorderLayout.EAST);
        add(statusBar, BorderLayout.SOUTH);
    }

    private @org.jetbrains.annotations.Nullable String defaultNamespace(java.sql.Connection connection) {
        try {
            return com.segfault03.ideadb.provider.DatabaseProviders.get(config.getType()).metadata().defaultNamespace(connection, config);
        } catch (Exception ignored) {
            return null; // the list still loads; the console then starts on its first database
        }
    }

    private void loadDatabases() {
        loadingDatabases = true;
        setRunning(false);
        DatabaseUi.status(statusLabel, "Connecting · Loading databases…", DatabaseUi.Tone.BUSY);
        tasks.submit(() -> {
            try (var read = tasks.openRead(config)) {
                List<String> databases = com.segfault03.ideadb.service.MetadataService.getInstance()
                        .getDatabases(read.connection(), config);
                // Without a requested database, start where the connection itself starts rather than on the first name.
                String connectionDefault = activeDatabase.isEmpty() ? defaultNamespace(read.connection()) : null;
                SwingUtilities.invokeLater(() -> {
                    if (disposed) return;
                    String selected = activeDatabase.isEmpty() && connectionDefault != null && databases.contains(connectionDefault)
                            ? connectionDefault : activeDatabase;
                    databaseCombo.removeAllItems();
                    for (String database : databases) databaseCombo.addItem(database);
                    if (!selected.isEmpty()) {
                        if (!databases.contains(selected)) databaseCombo.addItem(selected);
                        databaseCombo.setSelectedItem(selected);
                    }
                    loadingDatabases = false;
                    setRunning(false);
                    DatabaseUi.status(statusLabel, "Ready", DatabaseUi.Tone.NORMAL);
                });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> {
                    if (disposed) return;
                    loadingDatabases = false;
                    setRunning(false);
                    DatabaseUi.status(statusLabel, "Could not load databases · You can still run a query", DatabaseUi.Tone.WARNING);
                    statusLabel.setToolTipText(error.getMessage());
                });
            }
        });
    }

    private JPanel labeledPicker(String text, JComponent picker) {
        JBLabel label = new JBLabel(text);
        label.setLabelFor(picker);
        return DatabaseUi.labeledInput(label, picker);
    }

    public void setSqlText(String sql) {
        input.setText(sql);
    }

    /** Insert SQL without discarding what the user typed; an empty or identical console is simply set. */
    public void insertSqlText(String sql) {
        String existing = input.text();
        if (existing.isBlank() || existing.equals(sql)) { setSqlText(sql); return; }
        String separator = existing.endsWith("\n\n") ? "" : existing.endsWith("\n") ? "\n" : "\n\n";
        int start = existing.length() + separator.length();
        input.append(separator + sql);
        input.select(start, start + sql.length());
    }

    /** Replaces the console's text with {@code sql} and runs it, once databases have loaded and no query is running. */
    public void runSqlText(String sql) {
        setSqlText(sql);
        runWhenReady = true;
        runPendingIfReady();
    }

    private void runPendingIfReady() {
        if (!runWhenReady || running || loadingDatabases || disposed) return;
        runWhenReady = false;
        executeAll();
    }

    /** Runs the selection, or the statement at the caret. */
    private void executeCurrentSql() { execute(currentTarget()); }

    private void executeAll() {
        String text = input.text();
        execute(target(text, 0, text.length()));
    }

    /** The gutter icon's click: the caret goes to the statement, so the frame and the next Run follow. */
    private void runStatementAt(int offset) {
        SqlStatementRange statement = script().at(offset);
        if (running || loadingDatabases || disposed || statement == null) return;
        input.select(statement.start(), statement.start());
        execute(target(statement));
    }

    private void execute(@org.jetbrains.annotations.Nullable Target target) {
        if (running || loadingDatabases || disposed || target == null) return;
        clearRefusal();
        List<SqlMissingWhere.Finding> open = SqlMissingWhere.find(target.sql(), profile());
        if (open.isEmpty()) { fillAndRun(target); return; }
        refuse(SqlMissingWhere.message(open, target.sql(), script().line(target.start()), script().statements().size() > 1),
                Map.of("Run Anyway", () -> { clearRefusal(); fillAndRun(target); }));
    }

    /** Asks for the values of the parameters, when there are any, then runs. */
    private void fillAndRun(Target target) {
        if (running || loadingDatabases || disposed) return;
        SqlConsoleParameters parameters = SqlConsoleParameters.of(target.sql(), config);
        if (parameters.error() != null) refuse(parameters.error(), Map.of());
        else if (parameters.isEmpty()) run(target, target.sql());
        else parameters.ask(project, input, target.start(), filled -> run(target, filled));
    }

    /** Says why the query was not run; the message goes once the query or its database changes. */
    private void refuse(String reason, Map<String, Runnable> actions) {
        banner.warning("run", reason, null, actions);
        DatabaseUi.status(statusLabel, NOT_RUN, DatabaseUi.Tone.NORMAL);
    }

    private void clearRefusal() {
        if (banner == null) return;
        banner.clear();
        if (statusLabel != null && NOT_RUN.equals(statusLabel.getText())) DatabaseUi.status(statusLabel, "Ready", DatabaseUi.Tone.NORMAL);
    }

    /** @param finalSql the target's SQL with the parameter values in it; the history keeps it as written */
    private void run(Target target, String finalSql) {
        if (running || loadingDatabases || disposed) return;
        final String database = activeDatabase;
        final DataService.QueryOptions options = new DataService.QueryOptions((Integer) resultLimit.getSelectedItem(),60,100);
        final ConsoleRun current = new ConsoleRun(target, statementsOf(target, finalSql), script().statements().size() > 1, textVersion);
        execution = current;
        setRunning(true);
        showRunning(current, 0);

        // Record history
        if (!queryHistory.contains(target.sql())) {
            queryHistory.add(0, target.sql());
            if (queryHistory.size() > 25) queryHistory.remove(queryHistory.size() - 1);
            updateHistoryCombo();
        }

        tasks.submit(() -> {
            int count = current.statements.size();
            QueryResult result = null;
            for (int i = 0; i < count; i++) {
                final int index = i;
                var statement = current.next();
                if (statement == null) { result = QueryResult.forCancellation(-1); current.failed = i; break; }
                if (i > 0) SwingUtilities.invokeLater(() -> showRunning(current, index));
                try {
                    // The namespace is chosen once, so a statement that changes it does so for the ones after it.
                    result = session.executeQuery(i == 0 ? database : null, current.statements.get(i), options, statement);
                    current.connectionLost = result.isCancelled() && session.discardInvalidConnection();
                } catch (Exception failure) {
                    result = statement.isCancellationRequested() ? QueryResult.forCancellation(-1)
                            : QueryResult.forError(java.util.Objects.requireNonNullElse(failure.getMessage(), failure.toString()), -1);
                }
                current.changedData |= statement.mayHaveChangedData();
                current.connectionDiscarded |= statement.wasConnectionDiscarded();
                if (result.isCancelled() || result.hasError()) { current.failed = i; break; }
                current.succeeded(i, result);
                SwingUtilities.invokeLater(() -> { if (!disposed && current.version == textVersion) input.flash(target.statement(index)); });
            }
            // Arbitrary SQL can change other namespaces, return rows from DML, or call procedures.
            // Read fresh metadata/data after completion rather than guessing targets from SQL text.
            // A failed/cancelled script may also have committed earlier statements.
            if (current.changedData)
                com.segfault03.ideadb.service.DatabaseChangeListener.publish(
                        com.segfault03.ideadb.service.DatabaseChange.connection(config.getId()));
            final QueryResult last = result;
            SwingUtilities.invokeLater(() -> {
                if (disposed) return;
                execution = null;
                setRunning(false);
                showOutcome(current, last);
            });
        });
    }

    /** What is sent, one by one. Values are written in as typed, so a text cut into one statement stays one. */
    private List<String> statementsOf(Target target, String finalSql) {
        SqlConsoleText text = split(finalSql);
        List<String> statements = text.statements().stream().map(text::text).toList();
        return statements.isEmpty() || target.statements().size() == 1 && statements.size() > 1 ? List.of(finalSql) : statements;
    }

    private void showRunning(ConsoleRun current, int index) {
        if (disposed || execution != current) return;
        current.index = index;
        scheduleMarks();
        if (current.cancelled) return; // the footer says it is cancelling
        String line = "line " + current.line(index);
        DatabaseUi.status(statusLabel, current.statements.size() > 1 ? "Running statement " + (index + 1) + " of " + current.statements.size() + " on " + line + "…"
                : current.numbered ? "Running statement on " + line + "…" : "Running query…", DatabaseUi.Tone.BUSY);
    }

    private void showOutcome(ConsoleRun current, QueryResult result) {
        boolean several = current.statements.size() > 1;
        String prefix = current.numbered && !several ? "Line " + current.line(0) + " · " : "";
        if (result.isCancelled()) {
            showQueryCancellation(result.getExecutionTimeMs(), current.connectionLost);
        } else if (result.hasError()) {
            showQueryError(result.getError(), result.getExecutionTimeMs());
            if (current.numbered || several)
                DatabaseUi.status(statusLabel, "Line " + current.line(current.failed) + " failed · See Messages for details", DatabaseUi.Tone.ERROR);
        } else {
            messagesArea.setText(several ? String.join("\n", current.done) : result.getMessage());
            messagesArea.setForeground(NORMAL_MSG_COLOR);
            resultsTabs.setSelectedIndex(current.rows != null ? 0 : 1);
            boolean truncated = current.rows != null && current.rows.isTruncated();
            String text = several ? current.statements.size() + " statements" + (truncated ? " · Limit reached" : " · " + current.elapsedMs + " ms")
                    : prefix + (truncated ? QueryResult.formatRowCount(result.getRows().size()) + " · Limit reached" : summary(result));
            DatabaseUi.status(statusLabel, text, truncated ? DatabaseUi.Tone.WARNING : DatabaseUi.Tone.SUCCESS);
            statusLabel.setToolTipText(current.rows == null ? null : current.rows.getMessage());
        }
        if (current.rows != null) showRows(current.rows);
        if (several && current.failed >= 0) {
            int left = current.statements.size() - current.failed - 1;
            messagesArea.insert("Line " + current.line(current.failed) + " · ", 0);
            if (!current.done.isEmpty()) messagesArea.append("\n\nRan before it:\n" + String.join("\n", current.done));
            if (left > 0) messagesArea.append("\n\nNot run: " + left + (left == 1 ? " statement" : " statements") + " after it");
            // The statement to mend is the one the frame and the next Run should be on.
            if (result.hasError() && current.version == textVersion) {
                int start = current.target.statement(current.failed).start();
                input.select(start, start);
            }
        }
        messagesArea.setCaretPosition(0);
        if (current.connectionDiscarded && !config.isAutoCommit()) {
            messagesArea.append("\n\nThe previous connection closed. Any uncommitted work in that session was lost.");
            if (!result.hasError() && !result.isCancelled())
                DatabaseUi.status(statusLabel, statusLabel.getText() + " · Previous uncommitted work lost", DatabaseUi.Tone.WARNING);
        }
    }

    private void showRows(QueryResult result) {
        resultsModel.setResult(result);
        resultsTable.sizeColumnsToContent();
        resultsTabs.setToolTipTextAt(0, null);
        resultsTabs.setTitleAt(0, "Results (" + result.getRows().size() + ")");
    }

    private static String summary(QueryResult result) {
        return (result.isResultSet() ? QueryResult.formatRowCount(result.getRows().size()) : QueryResult.formatRowCount(result.getAffectedRows()) + " affected")
                + " · " + result.getExecutionTimeMs() + " ms";
    }

    private void showQueryError(String error, long elapsedMs) {
        String detail = java.util.Objects.requireNonNullElse(error, "No error details were returned.");
        messagesArea.setText("Query failed\n\n" + detail + (elapsedMs >= 0 ? "\n\nElapsed: " + elapsedMs + " ms" : ""));
        messagesArea.setForeground(NORMAL_MSG_COLOR);
        resultsTabs.setSelectedIndex(1);
        if (resultsModel.getRowCount() > 0) {
            resultsTabs.setTitleAt(0, "Previous results");
            resultsTabs.setToolTipTextAt(0, "These results are from the last successful query");
        }
        DatabaseUi.status(statusLabel, "Query failed · See Messages for details", DatabaseUi.Tone.ERROR);
        statusLabel.setToolTipText(detail);
    }

    private void showQueryCancellation(long elapsedMs) {
        showQueryCancellation(elapsedMs, false);
    }

    private void showQueryCancellation(long elapsedMs, boolean connectionLost) {
        messagesArea.setText("Query cancelled" + (resultsModel.getRowCount() > 0 ? "\n\nPrevious results have been kept." : "")
                + (connectionLost ? "\n\nThe driver closed this session. The next query will reconnect."
                    + (config.isAutoCommit() ? "" : " Any uncommitted work in that session was lost.") : "")
                + (elapsedMs >= 0 ? "\n\nElapsed: " + elapsedMs + " ms" : ""));
        messagesArea.setForeground(NORMAL_MSG_COLOR);
        resultsTabs.setSelectedIndex(1);
        DatabaseUi.status(statusLabel, "Query cancelled" + (elapsedMs >= 0 ? " · " + elapsedMs + " ms" : ""), DatabaseUi.Tone.NORMAL);
    }

    private void setRunning(boolean running) {
        this.running = running;
        // After whatever the caller does next (showing the last results), start a run that was waiting for the console.
        if (!running && runWhenReady) SwingUtilities.invokeLater(this::runPendingIfReady);
        if (running && resultsModel.getRowCount() > 0) {
            resultsTabs.setTitleAt(0, "Previous results");
            resultsTabs.setToolTipTextAt(0, "These results are from the last successful query");
        }
        updateRunEnabled();
        cancelBtn.setEnabled(running);
        databaseCombo.setEnabled(!running && !loadingDatabases);
        resultLimit.setEnabled(!running);
    }

    private com.segfault03.ideadb.sql.dialect.SqlDialectProfile profile() {
        return com.segfault03.ideadb.sql.dialect.SqlDialects.of(config.getType());
    }

    private SqlConsoleText script() {
        if (script == null) script = split(input.text());
        return script;
    }

    private SqlConsoleText split(String sql) {
        SqlConsoleText text = SqlConsoleText.of(sql, profile());
        // MySQL runs /*! ... */, which the lexer reads as a comment.
        return text.statements().isEmpty() && hasExecutableSql(sql) ? new SqlConsoleText(sql, List.of(new SqlStatementRange(0, sql.length()))) : text;
    }

    /** What Run takes now, or null when there is nothing to run. */
    private Target currentTarget() {
        String text = input.text();
        // Document listeners may run before the caret is clamped after a replacement.
        int start = Math.min(input.selectionStart(), text.length());
        int end = Math.min(input.selectionEnd(), text.length());
        if (!text.substring(start, end).isBlank()) return target(text, start, end);
        SqlStatementRange statement = script().at(input.caretOffset());
        return statement == null ? null : target(statement);
    }

    private Target target(SqlStatementRange statement) { return new Target(script().text(statement), statement.start(), List.of(statement)); }

    /** Every statement in a part of the text. */
    private Target target(String text, int from, int to) {
        String sql = text.substring(from, to);
        int start = from;
        while (start < to && text.charAt(start) <= ' ') start++; // what trim() drops
        SqlConsoleText part = split(sql.trim());
        if (part.statements().isEmpty()) return null;
        int moved = start;
        return new Target(part.sql(), start, part.statements().stream()
                .map(range -> new SqlStatementRange(range.start() + moved, range.end() + moved)).toList());
    }

    private boolean hasSelection() {
        String text = input.text();
        return !text.substring(Math.min(input.selectionStart(), text.length()), Math.min(input.selectionEnd(), text.length())).isBlank();
    }

    private void updateRunEnabled() {
        boolean ready = !running && !loadingDatabases && !disposed;
        runBtn.setText(hasSelection() ? "Run Selection" : "Run");
        runBtn.setEnabled(ready && currentTarget() != null);
        runAllBtn.setEnabled(ready && script().statements().size() > 1);
        clearBtn.setEnabled(!running && !disposed && !input.text().isEmpty());
        scheduleMarks();
    }

    /** After the event that asked for it: a change of the text is not yet through the editor while its listeners run. */
    private void scheduleMarks() {
        if (marksPending) return;
        marksPending = true;
        SwingUtilities.invokeLater(() -> {
            marksPending = false;
            if (!disposed) showMarks();
        });
    }

    private void showMarks() {
        List<SqlStatementRange> statements = script().statements();
        ConsoleRun current = execution;
        input.showStatements(new SqlInput.StatementMarks(statements,
                statements.size() > 1 && !hasSelection() ? script().at(input.caretOffset()) : null,
                current != null && current.version == textVersion ? current.target.statement(current.index) : null, runAt));
    }

    /** Introductory comments and empty statement separators are not a query. */
    static boolean hasExecutableSql(String sql) {
        for (int i = 0; i < sql.length();) {
            char c = sql.charAt(i);
            if (Character.isWhitespace(c) || c == ';') { i++; continue; }
            if (sql.startsWith("--", i) || c == '#') {
                while (i < sql.length() && sql.charAt(i) != '\n' && sql.charAt(i) != '\r') i++;
            } else if (sql.startsWith("/*", i) && !sql.startsWith("/*!", i)) {
                int end = sql.indexOf("*/", i + 2);
                if (end < 0) return false;
                i = end + 2;
            } else return true;
        }
        return false;
    }

    private void cancelExecution() {
        var current = execution;
        if (current != null && current.requestCancellation()) {
            cancelBtn.setEnabled(false);
            if (!disposed) DatabaseUi.status(statusLabel, "Cancelling query… · Waiting for the driver", DatabaseUi.Tone.BUSY);
            com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread(current::cancel);
        }
    }

    /**
     * What one press of Run takes.
     *
     * @param start      where {@code sql} starts in the console
     * @param statements the statements in it, by their place in the console
     */
    private record Target(String sql, int start, List<SqlStatementRange> statements) {
        /** The values written in for parameters can add statements; they count as the last one written. */
        SqlStatementRange statement(int index) { return statements.get(Math.min(index, statements.size() - 1)); }
    }

    /** One press of Run at work: its statements go one at a time on the console's session, up to the first that fails. */
    private final class ConsoleRun {
        final Target target;
        final List<String> statements;
        /** Whether the console holds other statements, so messages say which one they are about. */
        final boolean numbered;
        final int version;
        private final List<Integer> lines;
        /** EDT only: the statement shown as running. */
        int index;
        // Written by the background task, read on the EDT once it is over.
        final List<String> done = new ArrayList<>();
        QueryResult rows;
        long elapsedMs;
        int failed = -1;
        boolean changedData, connectionDiscarded, connectionLost;
        private com.segfault03.ideadb.service.QueryExecution statement;
        private volatile boolean cancelled;

        ConsoleRun(Target target, List<String> statements, boolean numbered, int version) {
            this.target = target;
            this.statements = statements;
            this.numbered = numbered;
            this.version = version;
            this.lines = target.statements().stream().map(range -> script().line(range.start())).toList();
        }

        int line(int index) { return lines.get(Math.min(index, lines.size() - 1)); }

        void succeeded(int index, QueryResult result) {
            done.add("Line " + line(index) + " · " + summary(result) + (result.isTruncated() ? " · Limit reached" : ""));
            elapsedMs += result.getExecutionTimeMs();
            if (result.isResultSet()) rows = result;
        }

        /** The next statement's cancel handle, or null once the run is cancelled. */
        synchronized com.segfault03.ideadb.service.QueryExecution next() {
            if (cancelled) return null;
            return statement = statement == null ? new com.segfault03.ideadb.service.QueryExecution() : com.segfault03.ideadb.service.QueryExecution.following();
        }

        synchronized boolean requestCancellation() {
            if (cancelled) return false;
            cancelled = true;
            if (statement != null) statement.requestCancellation();
            return true;
        }

        void cancel() {
            com.segfault03.ideadb.service.QueryExecution active;
            synchronized (this) { active = statement; }
            if (active != null) active.cancel();
        }
    }
    @Override public void close() {
        disposed = true; cancelExecution();
        if (input != null) input.dispose();
        tasks.cancelPending();
        com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread(tasks::close);
        com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread(session::close);
    }

    private void updateHistoryCombo() {
        historyCombo.removeAllItems();
        historyCombo.addItem(new QueryHistoryEntry(null));
        for (String q : queryHistory) {
            historyCombo.addItem(new QueryHistoryEntry(q));
        }
    }

    private static class ConsoleResultCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setFont(table.getFont().deriveFont(value == null ? Font.ITALIC : Font.PLAIN));
            setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
            setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
            setHorizontalAlignment(value instanceof Number ? SwingConstants.RIGHT : SwingConstants.LEFT);
            setBorder(hasFocus ? BorderFactory.createCompoundBorder(
                    JBUI.Borders.customLine(JBColor.namedColor("Component.focusColor", new JBColor(0x3574F0, 0x548AF7))),
                    JBUI.Borders.empty(0, 7)) : JBUI.Borders.empty(0, 8));
            if (value == null) setText("NULL");
            else if (value instanceof byte[] bytes) setText(CellValuePresentation.abbreviated(bytes));
            else if (value instanceof com.segfault03.ideadb.model.TruncatedValue cut) setText(CellValuePresentation.abbreviated(cut));
            return this;
        }
    }
}
