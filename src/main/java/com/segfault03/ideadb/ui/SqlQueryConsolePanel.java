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
    private volatile com.segfault03.ideadb.service.QueryExecution execution;
    private JButton cancelBtn;
    private JComboBox<Integer> resultLimit;
    private volatile boolean disposed;

    private JComboBox<String> databaseCombo;
    /** The query editor: an IDE editor with Lattice SQL support in the IDE, a plain text area where there is no project. */
    private SqlInput input;
    /** The text area behind {@link #input} when there is no project to build an editor in; null otherwise. */
    private JBTextArea editorArea;
    private JButton runBtn;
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
        runBtn = DatabaseUi.action("Run", AllIcons.Actions.Execute, "Run selection or query (" + runShortcut + ")");
        runBtn.addActionListener(e -> executeCurrentSql());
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
        JComponent toolbar = DatabaseActionToolbar.create(this, "SQL actions", runBtn, cancelBtn, null,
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
        input.onChange(this::updateRunEnabled);
        input.onChange(this::clearRefusal);
        input.onCaretMoved(this::updateRunEnabled);
        updateRunEnabled();

        // Keyboard Shortcut: Ctrl+Enter / Cmd+Enter to Run
        input.registerShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, menuShortcut), this::executeCurrentSql);

        JPanel queryPanel = new JPanel(new WidthAwareBorderLayout());
        JPanel queryCaption = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(4)));
        queryCaption.setBorder(JBUI.Borders.empty(2, 8));
        JBLabel queryTitle = new JBLabel("SQL query");
        queryTitle.setFont(queryTitle.getFont().deriveFont(Font.BOLD));
        queryCaption.add(queryTitle);
        JBLabel shortcutHint = new WrappingLabel(runShortcut + " · Run selection or query");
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
        executeCurrentSql();
    }

    private void executeCurrentSql() {
        if (running || loadingDatabases || disposed) return;
        String sql = currentSql();

        if (!hasExecutableSql(sql)) {
            return;
        }

        clearRefusal();
        int start = runStart();
        var profile = com.segfault03.ideadb.sql.dialect.SqlDialects.of(config.getType());
        List<SqlMissingWhere.Finding> open = SqlMissingWhere.find(sql, profile);
        if (open.isEmpty()) { fillAndRun(sql, start); return; }
        int line = 1 + (int) input.text().substring(0, start).chars().filter(c -> c == '\n').count();
        boolean script = SqlStatementRange.inSelection(sql, 0, sql.length(), profile).size() > 1;
        refuse(SqlMissingWhere.message(open, sql, line, script), Map.of("Run Anyway", () -> { clearRefusal(); fillAndRun(sql, start); }));
    }

    /** Asks for the values of the parameters, when there are any, then runs. */
    private void fillAndRun(String sql, int start) {
        if (running || loadingDatabases || disposed) return;
        SqlConsoleParameters parameters = SqlConsoleParameters.of(sql, config);
        if (parameters.error() != null) refuse(parameters.error(), Map.of());
        else if (parameters.isEmpty()) run(sql, sql);
        else parameters.ask(project, input, start, filled -> run(sql, filled));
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

    /** @param written the query as the user wrote it, for the history; {@code finalSql} has the parameter values in it */
    private void run(String written, String finalSql) {
        if (running || loadingDatabases || disposed) return;
        final String database = activeDatabase;
        final DataService.QueryOptions options = new DataService.QueryOptions((Integer) resultLimit.getSelectedItem(),60,100);
        final com.segfault03.ideadb.service.QueryExecution current = new com.segfault03.ideadb.service.QueryExecution();
        execution = current;
        setRunning(true);
        DatabaseUi.status(statusLabel, "Running query…", DatabaseUi.Tone.BUSY);

        // Record history
        if (!queryHistory.contains(written)) {
            queryHistory.add(0, written);
            if (queryHistory.size() > 25) queryHistory.remove(queryHistory.size() - 1);
            updateHistoryCombo();
        }

        tasks.submit(() -> {
            try {
                QueryResult result = session.executeQuery(database, finalSql, options, current);
                final boolean connectionLost = result.isCancelled() && session.discardInvalidConnection();
                // Arbitrary SQL can change other namespaces, return rows from DML, or call procedures.
                // Read fresh metadata/data after completion rather than guessing targets from SQL text.
                // A failed/cancelled script may also have committed earlier statements.
                if (current.mayHaveChangedData())
                    com.segfault03.ideadb.service.DatabaseChangeListener.publish(
                            com.segfault03.ideadb.service.DatabaseChange.connection(config.getId()));

                SwingUtilities.invokeLater(() -> {
                    if (disposed) return;
                    execution = null;
                    setRunning(false);
                    if (result.isCancelled()) {
                        showQueryCancellation(result.getExecutionTimeMs(), connectionLost);
                    } else if (result.hasError()) {
                        showQueryError(result.getError(), result.getExecutionTimeMs());
                    } else if (result.isResultSet()) {
                        messagesArea.setText(result.getMessage());
                        messagesArea.setForeground(NORMAL_MSG_COLOR);

                        // Populate results table
                        resultsModel.setResult(result);

                        resultsTable.sizeColumnsToContent();

                        resultsTabs.setToolTipTextAt(0, null);
                        resultsTabs.setTitleAt(0, "Results (" + result.getRows().size() + ")");
                        resultsTabs.setSelectedIndex(0); // Switch to Results tab
                        DatabaseUi.status(statusLabel,
                                QueryResult.formatRowCount(result.getRows().size()) + (result.isTruncated() ? " · Limit reached" : " · " + result.getExecutionTimeMs() + " ms"),
                                result.isTruncated() ? DatabaseUi.Tone.WARNING : DatabaseUi.Tone.SUCCESS);
                        statusLabel.setToolTipText(result.getMessage());
                    } else {
                        messagesArea.setText(result.getMessage());
                        messagesArea.setForeground(NORMAL_MSG_COLOR);
                        resultsTabs.setSelectedIndex(1);
                        DatabaseUi.status(statusLabel, QueryResult.formatRowCount(result.getAffectedRows()) + " affected · " + result.getExecutionTimeMs() + " ms", DatabaseUi.Tone.SUCCESS);
                    }
                    if (current.wasConnectionDiscarded() && !config.isAutoCommit()) {
                        messagesArea.append("\n\nThe previous connection closed. Any uncommitted work in that session was lost.");
                        if (!result.hasError() && !result.isCancelled())
                            DatabaseUi.status(statusLabel, statusLabel.getText() + " · Previous uncommitted work lost", DatabaseUi.Tone.WARNING);
                    }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    if (disposed) return;
                    execution = null;
                    setRunning(false);
                    if (current.isCancellationRequested()) showQueryCancellation(-1);
                    else showQueryError(ex.getMessage(), -1);
                    if (current.wasConnectionDiscarded() && !config.isAutoCommit())
                        messagesArea.append("\n\nThe previous connection closed. Any uncommitted work in that session was lost.");
                });
            }
        });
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

    private String currentSql() {
        String text = input.text();
        // Document listeners may run before the caret is clamped after a replacement.
        int start = Math.min(input.selectionStart(), text.length());
        int end = Math.min(input.selectionEnd(), text.length());
        String selected = text.substring(start, end);
        return selected.isBlank() ? text.trim() : selected.trim();
    }

    /** Where {@link #currentSql} starts in the editor. */
    private int runStart() {
        String text = input.text();
        int start = Math.min(input.selectionStart(), text.length());
        if (text.substring(start, Math.min(input.selectionEnd(), text.length())).isBlank()) start = 0;
        while (start < text.length() && text.charAt(start) <= ' ') start++; // what trim() drops
        return start;
    }

    private void updateRunEnabled() {
        runBtn.setEnabled(!running && !loadingDatabases && !disposed && hasExecutableSql(currentSql()));
        clearBtn.setEnabled(!running && !disposed && !input.text().isEmpty());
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
