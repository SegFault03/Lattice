package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.colors.impl.EditorColorsSchemeImpl;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.QueryResult;
import com.segfault03.ideadb.model.ReadOnlyResultModel;
import com.segfault03.ideadb.service.DataService;
import com.segfault03.ideadb.service.DatabaseConnectionManager;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.sql.card.SqlRunMarks;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.run.SqlConsoleText;
import com.segfault03.ideadb.sql.run.SqlStatementRange;
import com.segfault03.ideadb.sql.view.SqlInput;
import org.jetbrains.annotations.NotNull;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Concepts for roadmap T2.1 (one result per statement, pinned results, compare), painted on the production console with
 * its real SQL editor. Every result is what H2 returned for the statement shown.
 * render.py copies this file into the platform test sources, runs it and removes it again.
 */
public class ResultTabsConceptsJavaFixtureTest extends H2SqlFixtureTestCase {
    private static final int SCALE = 2;
    private static final String OWED = "-- Who owes us money\nSELECT id, name, status, balance\nFROM customers\nWHERE balance > 0\nORDER BY balance DESC;";
    private static final String CLOSE = "UPDATE customers SET status = 'closed' WHERE balance = 0;";
    private static final String BY_STATUS = "SELECT status, count(*) AS customers, sum(balance) AS owed\nFROM customers GROUP BY status ORDER BY status;";
    private static final String ORDERS = "SELECT * FROM orders WHERE total > 100;";
    private static final String SCRIPT = String.join("\n\n", OWED, CLOSE, BY_STATUS, ORDERS) + "\n";
    private boolean dark;
    private int fontScale = 1;
    private Path output;

    static { com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager()); }

    @Override protected String[] schemaStatements() {
        return new String[] {
                "CREATE TABLE CUSTOMERS (ID INTEGER NOT NULL PRIMARY KEY, NAME VARCHAR(80) NOT NULL, STATUS VARCHAR(20), BALANCE DECIMAL(10,2))",
                "CREATE TABLE ORDERS (ID INTEGER NOT NULL PRIMARY KEY, CUSTOMER_ID INTEGER REFERENCES CUSTOMERS(ID), TOTAL DECIMAL(10,2), PLACED_ON DATE, NOTE VARCHAR(80))"};
    }

    private static final String[] ROWS = {
            "DELETE FROM ORDERS", "DELETE FROM CUSTOMERS",
            "INSERT INTO CUSTOMERS VALUES (1001,'Amelia Brooks','active',240.50),(1002,'Liam Carter','active',0),(1003,'Olivia Chen','new',0),"
                    + "(1004,'Noah Williams','active',375.50),(1005,'Emma Novak','active',61.20),(1006,'Lucas Meyer','new',18.00),(1007,'Isabella Rossi','active',98.00),"
                    + "(1008,'Mason Clark','active',0),(1009,'Sofia Alvarez',NULL,45.00),(1010,'Aiden Davis','active',12.75)",
            "INSERT INTO ORDERS VALUES (5001,1004,375.50,'2026-11-28','Second reminder sent'),(5002,1001,240.50,'2026-12-02',NULL),(5003,1007,98.00,'2026-12-05',NULL),"
                    + "(5004,1002,129.90,'2026-12-09','Paid by card'),(5005,1008,310.00,'2026-12-11',NULL),(5006,1010,12.75,'2026-12-15',NULL)"};

    private static <T extends Throwable> void tolerant(com.intellij.util.ThrowableRunnable<T> work) throws T {
        com.intellij.testFramework.LoggedErrorProcessor.executeWith(new com.intellij.testFramework.LoggedErrorProcessor() {
            @Override public @NotNull Set<Action> processError(@NotNull String category, @NotNull String message, String @NotNull [] details, Throwable throwable) {
                return EnumSet.of(Action.STDERR);
            }
        }, work);
    }

    @Override protected void setUp() throws Exception { tolerant(super::setUp); }

    public void testRender() throws Exception { tolerant(this::renderAll); }

    private void renderAll() throws Exception {
        output = Files.createDirectories(Path.of(System.getenv("LATTICE_CONCEPTS_OUTPUT")));
        com.segfault03.ideadb.sql.coexist.UltimateDatabasePlugin.setActiveForTests(false, getTestRootDisposable());
        com.segfault03.ideadb.sql.settings.SqlFileTypeClaim.apply(true);
        h2.setName("shop");
        theme(false);
        loadSchema();
        String only = System.getenv().getOrDefault("LATTICE_CONCEPTS_ONLY", "");
        List<String> states = List.of("one", "all", "second", "update", "running", "failed", "many", "pinned", "menu", "compare", "limit", "empty", "narrow");
        List<String[]> frames = new ArrayList<>();
        frames.add(new String[] {"0", "all", ""});
        for (String concept : List.of("a", "b", "c")) for (String state : states) frames.add(new String[] {concept, state, ""});
        for (String concept : List.of("a", "b", "c")) for (String state : List.of("m0", "m1", "m2")) frames.add(new String[] {concept, state, ""});
        for (String concept : List.of("a", "b", "c")) for (String state : List.of("all", "failed", "compare")) frames.add(new String[] {concept, state, "dark"});
        for (String concept : List.of("a", "b", "c")) frames.add(new String[] {concept, "all", "font2"});
        String look = "";
        for (String[] frame : frames) {
            if (!only.isEmpty() && !List.of(only.split(",")).contains(frame[0] + "-" + frame[1] + (frame[2].isEmpty() ? "" : "-" + frame[2]))) continue;
            if (!look.equals(frame[2])) { look = frame[2]; fontScale = look.equals("font2") ? 2 : 1; theme(look.equals("dark")); }
            frame(frame[0], frame[1]);
        }
    }

    private void theme(boolean dark) throws Exception {
        this.dark = dark;
        var theme = com.intellij.ide.ui.laf.UiThemeProviderListManager.Companion.getInstance().findThemeById(dark ? "Islands Dark" : "Islands Light");
        assertNotNull("The Islands themes are not in this IDE", theme);
        com.intellij.openapi.util.IconLoader.activate();
        com.intellij.openapi.util.IconLoader.setUseDarkIcons(dark);
        JBColor.setDark(dark);
        UIManager.setLookAndFeel(dark ? new com.intellij.ide.ui.laf.darcula.DarculaLaf() : new com.intellij.ide.ui.laf.IntelliJLaf());
        UIDefaults defaults = UIManager.getLookAndFeelDefaults();
        theme.installTheme(defaults);
        Font inter = new Font("Inter", Font.PLAIN, 13 * fontScale);
        for (Object key : new ArrayList<>(defaults.keySet()))
            if (key instanceof String name && name.endsWith(".font") && defaults.get(key) instanceof Font font)
                defaults.put(key, new javax.swing.plaf.FontUIResource(inter.deriveFont(font.getStyle())));
        var scheme = new EditorColorsSchemeImpl(EditorColorsManager.getInstance().getGlobalScheme());
        String file = "themes/expUI/expUI_" + (dark ? "dark" : "light") + "Scheme.xml";
        try (var input = com.intellij.ide.ui.laf.UiThemeProviderListManager.class.getClassLoader().getResourceAsStream(file)) {
            assertNotNull(file, input);
            scheme.readExternal(com.intellij.openapi.util.JDOMUtil.load(input));
        }
        scheme.setEditorFontSize(13 * fontScale);
        EditorColorsManager.getInstance().setGlobalScheme(scheme);
    }

    // ---- what ran ----

    /** One statement of a run: what it is called, where it is and what came back; no result when it has not run. */
    private record Outcome(String title, String sql, int line, QueryResult result, boolean pinned, boolean running) {
        boolean rows() { return result != null && result.isResultSet(); }
        String said() {
            if (running) return "Running…";
            if (result == null) return "Not run";
            if (result.hasError()) return "Failed";
            return (rows() ? QueryResult.formatRowCount(result.getRows().size()) + (result.isTruncated() ? ", limit reached" : "")
                    : QueryResult.formatRowCount(result.getAffectedRows()) + " affected") + " · " + result.getExecutionTimeMs() + " ms";
        }
        Icon icon() {
            if (pinned) return AllIcons.General.PinSelected;
            if (running) return AllIcons.Process.Step_1;
            if (result == null) return EmptyIcon.ICON_16;
            if (result.hasError()) return AllIcons.General.Error;
            return rows() ? AllIcons.Nodes.DataTables : AllIcons.General.InspectionsOK;
        }
    }

    private void execute(String... statements) throws Exception {
        var connection = DatabaseConnectionManager.getInstance().getConnection(h2);
        synchronized (connection) { try (var statement = connection.createStatement()) { for (String sql : statements) statement.execute(sql); } }
    }

    private QueryResult query(String sql, int limit) throws Exception {
        return DataService.getInstance().executeQuery(DatabaseConnectionManager.getInstance().getConnection(h2), "PUBLIC", sql,
                new DataService.QueryOptions(limit, 60, Math.min(limit, 100)), new com.segfault03.ideadb.service.QueryExecution());
    }

    /** The comment above the statement, else its main table, else its verb and table. */
    private static String title(String sql, Set<String> taken) {
        var comment = java.util.regex.Pattern.compile("^--\\s*(.+)").matcher(sql);
        var table = java.util.regex.Pattern.compile("(?i)\\b(?:from|into|update)\\s+(\\w+)").matcher(sql);
        var verb = java.util.regex.Pattern.compile("(?i)^(update|delete|insert)").matcher(sql);
        String title = comment.find() ? comment.group(1) : table.find() ? table.group(1) : "Result";
        if (verb.find()) title = verb.group(1).substring(0, 1).toUpperCase(java.util.Locale.ROOT) + verb.group(1).substring(1).toLowerCase(java.util.Locale.ROOT) + " " + title;
        String unique = title;
        for (int i = 2; !taken.add(unique); i++) unique = title + " " + i;
        return unique;
    }

    private String script(String state) {
        return switch (state) {
            case "one" -> OWED + "\n";
            case "failed" -> SCRIPT.replace("count(*) AS customers", "count(*) AS customers, sum(credit)");
            case "limit" -> SCRIPT.replace("total > 100", "total > 10");
            case "empty" -> SCRIPT.replace("total > 100", "total > 1000");
            case "many" -> SCRIPT + "\nSELECT * FROM orders WHERE note IS NOT NULL;\n\nDELETE FROM orders WHERE total < 20;\n\nSELECT avg(total) AS average FROM orders;\n\n"
                    + "SELECT c.name, o.total FROM customers c JOIN orders o ON o.customer_id = c.id;\n\nSELECT max(placed_on) AS latest FROM orders;\n\nSELECT * FROM customers WHERE status IS NULL;\n";
            default -> SCRIPT;
        };
    }

    private List<Outcome> run(String sql, SqlConsoleText text, String state) throws Exception {
        execute(ROWS);
        List<Outcome> outcomes = new ArrayList<>();
        Set<String> taken = new java.util.HashSet<>();
        if (Set.of("pinned", "compare", "menu").contains(state)) {
            outcomes.add(new Outcome(title(OWED, new java.util.HashSet<>()), OWED, 2, query(OWED, 1000), true, false));
            // Between the pinned run and this one: two payments, a customer gone and a new one.
            execute("UPDATE CUSTOMERS SET BALANCE = 125.50 WHERE ID = 1004", "UPDATE CUSTOMERS SET BALANCE = 40.50 WHERE ID = 1001",
                    "UPDATE CUSTOMERS SET BALANCE = 0 WHERE ID = 1006", "INSERT INTO CUSTOMERS VALUES (1011,'Grace Kim','new',87.00)");
        }
        boolean stopped = false;
        for (int i = 0; i < text.statements().size(); i++) {
            String statement = text.text(text.statements().get(i));
            // The range of a statement leaves out the comment above it; the title reads it.
            String with = i == 0 ? sql.substring(0, text.statements().get(0).end()) : statement;
            boolean running = state.equals("running") && i == 2;
            QueryResult result = stopped || running ? null : query(statement, state.equals("limit") ? 4 : 1000);
            stopped |= running || result != null && result.hasError();
            outcomes.add(new Outcome(title(with, taken), statement, text.line(text.statements().get(i).start()), result, false, running));
        }
        return outcomes;
    }

    // ---- one frame ----

    private void frame(String concept, String state) throws Exception {
        int width = state.equals("narrow") ? 560 : fontScale == 2 ? 1500 : 980, height = fontScale == 2 ? 1300 : 760;
        String sql = script(state);
        SqlQueryConsolePanel console = new SqlQueryConsolePanel(getProject(), h2, "PUBLIC", List.of("PUBLIC"));
        try {
            SqlInput input = (SqlInput) field(console, "input");
            EditorEx editor = (EditorEx) ((EditorTextField) input.component()).getEditor(true);
            assertNotNull(editor);
            console.setSqlText(sql);
            SqlConsoleText text = SqlConsoleText.of(sql, SqlDialects.H2);
            List<Outcome> outcomes = run(sql, text, state);
            int pins = (int) outcomes.stream().filter(Outcome::pinned).count();
            int shown = pins + switch (state) { case "second", "failed", "m0", "m1", "m2" -> 2; case "update" -> 1; case "limit", "empty" -> 3; default -> 0; };
            Outcome current = outcomes.get(shown);
            JPanel results = (JPanel) ((JComponent) field(console, "banner")).getParent();
            JComponent body = switch (concept) {
                case "a" -> tabs(outcomes, shown, state);
                case "b" -> stack(outcomes, shown, state);
                case "c" -> list(outcomes, shown, state);
                default -> null;
            };
            if (body == null) {
                QueryResult last = outcomes.get(outcomes.size() - 1).result();
                ((ReadOnlyResultModel) field(console, "resultsModel")).setResult(last);
                DatabaseTable table = (DatabaseTable) field(console, "resultsTable");
                table.sizeColumnsToContent();
                ((JScrollPane) table.getParent().getParent()).setColumnHeaderView(table.getTableHeader());
                ((JTabbedPane) field(console, "resultsTabs")).setTitleAt(0, "Results (" + last.getRows().size() + ")");
            } else {
                results.remove((Component) field(console, "resultsTabs"));
                results.add(body, BorderLayout.CENTER);
            }
            status((JLabel) field(console, "statusLabel"), outcomes, state);
            SqlStatementRange statement = text.statements().get(shown - pins);
            editor.getCaretModel().moveToOffset(statement.start());
            for (int i = 0; i < 12; i++) { PlatformTestUtil.dispatchAllEventsInIdeEventQueue(); Thread.sleep(40); }
            console.setSize(width, height);
            for (com.intellij.ui.JBSplitter splitter : UIUtil.findComponentsOfType(console, com.intellij.ui.JBSplitter.class))
                if (splitter.getOrientation()) splitter.setProportion(0.5f);
            updateToolbars(console);
            for (int pass = 0; pass < 8; pass++) layout(console);
            if (!state.equals("many")) editor.getScrollPane().getViewport().setViewPosition(new Point());
            if (state.equals("running")) input.showStatements(new SqlInput.StatementMarks(text.statements(), statement, text.statements().get(2), offset -> {}));
            Runnable moment = !state.matches("m\\d") ? () -> {} : () -> { try {
                input.flash(statement);
                SqlRunMarks marks = (SqlRunMarks) read(input.getClass(), input, "runMarks");
                Field started = SqlRunMarks.class.getDeclaredField("tintStarted");
                started.setAccessible(true);
                started.setLong(marks, System.nanoTime() - (state.equals("m0") ? -100 : state.equals("m1") ? 260 : 700) * 1_000_000L);
            } catch (Exception failure) { throw new AssertionError(failure); } };
            paint(console, moment, width, height, state.equals("menu") ? menu(concept) : null, body, concept + "-" + state + (fontScale == 2 ? "-font2" : "") + (dark ? "-dark" : ""));
        } finally {
            console.close();
        }
    }

    private static void status(JLabel label, List<Outcome> outcomes, String state) {
        List<Outcome> run = outcomes.stream().filter(one -> !one.pinned()).toList();
        long ms = run.stream().filter(one -> one.result() != null).mapToLong(one -> one.result().getExecutionTimeMs()).sum();
        if (state.equals("running")) DatabaseUi.status(label, "Running statement 3 of 4 on line " + run.get(2).line() + "…", DatabaseUi.Tone.BUSY);
        else if (state.equals("failed")) DatabaseUi.status(label, "Line " + run.get(2).line() + " failed · 1 statement not run", DatabaseUi.Tone.ERROR);
        else if (state.equals("one")) DatabaseUi.status(label, run.get(0).said(), DatabaseUi.Tone.SUCCESS);
        else if (state.equals("limit")) DatabaseUi.status(label, run.size() + " statements · Limit reached", DatabaseUi.Tone.WARNING);
        else DatabaseUi.status(label, run.size() + " statements · " + ms + " ms", DatabaseUi.Tone.SUCCESS);
    }

    // ---- shared parts ----

    private JComponent grid(QueryResult result, boolean gutter) throws Exception {
        ReadOnlyResultModel model = new ReadOnlyResultModel();
        model.setResult(result);
        DatabaseTable table = new DatabaseTable(model);
        table.setDefaultRenderer(Object.class, cellRenderer());
        table.getEmptyText().setText("No rows");
        table.sizeColumnsToContent();
        JScrollPane scroll = table.createScrollPane();
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setColumnHeaderView(table.getTableHeader());
        if (gutter) {
            GridTableModel rows = new GridTableModel(new GridModel(com.segfault03.ideadb.model.DatabaseType.H2, column -> null), () -> false, () -> {});
            rows.load(result.getColumnNames(), result.getColumnTypes(), result.getRows());
            scroll.setRowHeaderView(new RowGutter(table, rows, () -> 0));
        }
        return scroll;
    }

    private static TableCellRenderer cellRenderer() throws Exception {
        for (Class<?> type : SqlQueryConsolePanel.class.getDeclaredClasses())
            if (type.getSimpleName().equals("ConsoleResultCellRenderer")) {
                var constructor = type.getDeclaredConstructor();
                constructor.setAccessible(true);
                return (TableCellRenderer) constructor.newInstance();
            }
        throw new AssertionError("The console's cell renderer is gone");
    }

    /** What a statement without rows shows where the grid would be. */
    private static JComponent message(Outcome one) {
        if (one.rows()) throw new IllegalArgumentException(one.title());
        JTextArea area = new JTextArea(one.running() ? "Running…" : one.result() == null ? "Not run, because an earlier statement failed." : one.result().hasError() ? one.result().getError().strip()
                : QueryResult.formatRowCount(one.result().getAffectedRows()) + " affected in " + one.result().getExecutionTimeMs() + " ms.");
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        area.setBackground(UIUtil.getTableBackground());
        area.setForeground(UIUtil.getLabelForeground());
        area.setBorder(JBUI.Borders.empty(10, 12));
        // Unlaid-out wrapping text asks for one character a line, which would push the splitter up.
        area.setMinimumSize(new Dimension());
        area.setPreferredSize(new Dimension(100, area.getFontMetrics(area.getFont()).getHeight() * (area.getLineCount() + 1) + 20));
        return area;
    }

    private JComponent content(Outcome one) throws Exception { return one.rows() ? grid(one.result(), true) : message(one); }

    private static JButton tool(Icon icon, String name) {
        JButton button = new JButton(icon);
        button.setToolTipText(name);
        button.setBorder(JBUI.Borders.empty(3));
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setPreferredSize(new Dimension(JBUI.scale(24), JBUI.scale(24)));
        return button;
    }

    /** The statement behind a result, what came of it, and what can be done with it. */
    private static JPanel strip(Outcome one, boolean titled) {
        JPanel strip = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        strip.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLineBottom(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR), JBUI.Borders.empty(3, 10, 3, 6)));
        JLabel text = new JLabel(titled ? one.title() : one.sql().replaceAll("\\s+", " "));
        if (titled) { text.setFont(text.getFont().deriveFont(Font.BOLD)); text.setIcon(one.icon()); }
        else text.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        strip.add(text, BorderLayout.CENTER);
        Box side = Box.createHorizontalBox();
        JLabel said = new JLabel((one.pinned() ? "Pinned at 14:02" : "Line " + one.line()) + " · " + one.said());
        said.setForeground(one.result() != null && one.result().hasError() ? new JBColor(0xAD241D, 0xF2B8B5) : DatabaseUi.SECONDARY_TEXT);
        side.add(said);
        side.add(Box.createHorizontalStrut(JBUI.scale(4)));
        if (one.rows()) {
            side.add(tool(one.pinned() ? AllIcons.General.PinSelected : AllIcons.General.Pin, "Pin"));
            side.add(tool(AllIcons.Actions.Diff, "Compare With…"));
            side.add(tool(AllIcons.Actions.Find, "Find"));
        }
        strip.add(side, BorderLayout.EAST);
        return strip;
    }

    private static JPanel over(JComponent north, JComponent center) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(north, BorderLayout.NORTH);
        panel.add(center, BorderLayout.CENTER);
        return panel;
    }

    /** Every statement of the run with what came of it. */
    private static JList<Outcome> rows(List<Outcome> outcomes, int selected, boolean wide) {
        JList<Outcome> list = new JList<>(outcomes.toArray(Outcome[]::new)) {
            @Override public boolean getScrollableTracksViewportWidth() { return true; }
        };
        list.setBackground(UIUtil.getListBackground());
        list.setCellRenderer((owner, one, index, ignored, focus) -> {
            boolean mine = index == selected;
            Color ink = mine ? UIUtil.getListSelectionForeground(true) : UIUtil.getLabelForeground();
            Color quiet = mine ? ink : one.result() != null && one.result().hasError() ? new JBColor(0xAD241D, 0xF2B8B5) : DatabaseUi.SECONDARY_TEXT;
            JPanel row = new JPanel(new BorderLayout(JBUI.scale(8), 0));
            row.setBackground(mine ? UIUtil.getListSelectionBackground(true) : UIUtil.getListBackground());
            row.setBorder(JBUI.Borders.empty(wide ? 5 : 4, 10));
            JLabel icon = new JLabel(one.icon()), title = new JLabel(one.title()), said = new JLabel(one.pinned() ? "Pinned at 14:02 · " + QueryResult.formatRowCount(one.result().getRows().size()) : "Line " + one.line() + " · " + one.said());
            title.setForeground(one.result() == null && !one.running() && !mine ? DatabaseUi.SECONDARY_TEXT : ink);
            said.setForeground(quiet);
            row.add(icon, BorderLayout.WEST);
            if (wide) {
                title.setPreferredSize(new Dimension(JBUI.scale(170) * Math.max(1, title.getFont().getSize() / 13), title.getPreferredSize().height));
                JPanel middle = new JPanel(new BorderLayout(JBUI.scale(12), 0));
                middle.setOpaque(false);
                middle.add(title, BorderLayout.WEST);
                JLabel sql = new JLabel(one.result() != null && one.result().hasError() ? one.result().getError().lines().findFirst().orElse("").replace("; SQL statement:", "") : one.sql().replaceAll("\\s+", " "));
                sql.setForeground(quiet);
                middle.add(sql, BorderLayout.CENTER);
                row.add(middle, BorderLayout.CENTER);
                row.add(said, BorderLayout.EAST);
            } else {
                JPanel lines = new JPanel(new GridLayout(2, 1));
                lines.setOpaque(false);
                lines.add(title);
                lines.add(said);
                row.add(lines, BorderLayout.CENTER);
            }
            row.setSize(Math.max(owner.getWidth(), 10), row.getPreferredSize().height);
            layout(row);
            layout(row);
            return row;
        });
        return list;
    }

    // ---- compare ----

    private record Diff(List<String> columns, List<Object[]> rows, List<Object[]> before, List<String> kinds, int same) {
        long count(String kind) { return kinds.stream().filter(kind::equals).count(); }
        String said() { return count("Changed") + " changed, " + count("Added") + " added, " + count("Removed") + " removed, " + same + " the same"; }
    }

    /** Rows of two results matched by the first column, which is the primary key here. */
    private static Diff diff(QueryResult before, QueryResult now) {
        Map<Object, List<Object>> old = new LinkedHashMap<>();
        for (List<Object> row : before.getRows()) old.put(row.get(0), row);
        List<Object[]> rows = new ArrayList<>(), olds = new ArrayList<>();
        List<String> kinds = new ArrayList<>();
        int same = 0;
        for (List<Object> row : now.getRows()) {
            List<Object> was = old.remove(row.get(0));
            if (was != null && was.equals(row)) { same++; continue; }
            rows.add(row.toArray());
            olds.add(was == null ? null : was.toArray());
            kinds.add(was == null ? "Added" : "Changed");
        }
        for (List<Object> row : old.values()) { rows.add(null); olds.add(row.toArray()); kinds.add("Removed"); }
        return new Diff(now.getColumnNames(), rows, olds, kinds, same);
    }

    private static final JBColor REMOVED_BG = new JBColor(0xFCE8E8, 0x4A2B2D), REMOVED_INK = new JBColor(0x9B2C2C, 0xF2B8B5);

    /** @param side "both" for one merged grid, else the "before" or the "now" half of two */
    private JComponent compared(Diff diff, String side) {
        boolean both = side.equals("both");
        List<String> header = new ArrayList<>();
        if (both) header.add("");
        header.addAll(diff.columns());
        Object[][] cells = new Object[diff.rows().size()][];
        for (int i = 0; i < cells.length; i++) {
            Object[] now = diff.rows().get(i), was = diff.before().get(i), row = new Object[header.size()];
            if (both) row[0] = diff.kinds().get(i);
            for (int c = 0; c < diff.columns().size(); c++) {
                Object value = both ? now == null ? was[c] : was != null && !Objects.equals(was[c], now[c]) ? was[c] + "  to  " + now[c] : now[c]
                        : (side.equals("before") ? was : now) == null ? "" : (side.equals("before") ? was : now)[c];
                row[c + (both ? 1 : 0)] = value;
            }
            cells[i] = row;
        }
        DatabaseTable table = new DatabaseTable(new javax.swing.table.DefaultTableModel(cells, header.toArray()));
        table.setDefaultRenderer(Object.class, (owner, value, selected, focus, row, column) -> {
            String kind = diff.kinds().get(row);
            int c = both ? column - 1 : column;
            Object[] now = diff.rows().get(row), was = diff.before().get(row);
            boolean changed = kind.equals("Changed") && c >= 0 && !Objects.equals(was[c], now[c]);
            JLabel label = new JLabel(value == null ? "NULL" : value.toString());
            label.setOpaque(true);
            label.setFont(owner.getFont());
            label.setBorder(JBUI.Borders.empty(0, 8));
            Object raw = c < 0 ? null : now == null ? was[c] : now[c];
            if (raw instanceof Number) label.setHorizontalAlignment(SwingConstants.RIGHT);
            boolean gap = (side.equals("before") ? was : now) == null && !both;
            label.setBackground(gap ? UIUtil.getPanelBackground() : kind.equals("Removed") ? REMOVED_BG : kind.equals("Added") ? GridCellRenderer.NEW_ROW_BG : changed ? GridCellRenderer.MODIFIED_BG : owner.getBackground());
            label.setForeground(kind.equals("Removed") ? REMOVED_INK : owner.getForeground());
            if (kind.equals("Removed") && c >= 0) label.setFont(label.getFont().deriveFont(Map.of(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON)));
            if (value == null) label.setFont(label.getFont().deriveFont(Font.ITALIC));
            return label;
        });
        table.sizeColumnsToContent();
        JScrollPane scroll = table.createScrollPane();
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setColumnHeaderView(table.getTableHeader());
        return scroll;
    }

    private static JPanel compareStrip(Diff diff, String of) {
        JPanel strip = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        strip.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLineBottom(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR), JBUI.Borders.empty(3, 10, 3, 6)));
        JLabel text = new JLabel(of + diff.said());
        strip.add(text, BorderLayout.CENTER);
        JPanel side = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
        side.setOpaque(false);
        JLabel key = new JLabel("Rows matched by");
        key.setForeground(DatabaseUi.SECONDARY_TEXT);
        side.add(key);
        JComboBox<String> by = DatabaseInputs.comboBox(new String[] {diff.columns().get(0)});
        side.add(by);
        side.add(new JCheckBox("Only differences", true));
        strip.add(side, BorderLayout.EAST);
        return strip;
    }

    private static Diff diffOf(List<Outcome> outcomes) { return diff(outcomes.get(0).result(), outcomes.get(1).result()); }

    // ---- A: a tab for each result, and one for the run ----

    private JComponent tabs(List<Outcome> outcomes, int shown, String state) throws Exception {
        JTabbedPane tabs = new JTabbedPane();
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        List<Outcome> run = outcomes.stream().filter(one -> !one.pinned()).toList();
        boolean single = run.size() == 1;
        int select = 0;
        for (Outcome one : outcomes) if (one.pinned()) tabs.addTab(one.title() + " (" + one.result().getRows().size() + ")", one.icon(), over(strip(one, false), content(one)));
        if (!single) {
            boolean failed = state.equals("failed");
            JList<Outcome> summary = rows(run, state.equals("update") ? 1 : failed ? 2 : -1, true);
            JScrollPane scroll = new JScrollPane(summary);
            scroll.setBorder(JBUI.Borders.empty());
            // The chosen statement's whole message, when a line cannot hold it.
            JComponent page = scroll;
            if (failed) {
                JComponent error = message(run.get(2));
                error.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLineTop(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR), JBUI.Borders.empty(10, 12)));
                page = over(summary, error);
            }
            tabs.addTab("Summary", failed ? AllIcons.General.Error : null, page);
            if (failed || state.equals("update") || state.equals("running") || state.equals("many")) select = tabs.getTabCount() - 1;
        }
        for (Outcome one : run) {
            if (!one.rows()) continue;
            tabs.addTab(one.title() + " (" + one.result().getRows().size() + (one.result().isTruncated() ? "+" : "") + ")", null, over(strip(one, false), content(one)));
            if (one == outcomes.get(shown)) select = tabs.getTabCount() - 1;
        }
        if (single && run.get(0).result().hasError()) tabs.addTab("Messages", message(run.get(0)));
        if (state.equals("compare")) {
            Diff diff = diffOf(outcomes);
            tabs.addTab("Compare: " + outcomes.get(1).title(), AllIcons.Actions.Diff, over(compareStrip(diff, "Pinned at 14:02 and now: "), compared(diff, "both")));
            select = tabs.getTabCount() - 1;
        }
        tabs.setSelectedIndex(select);
        return tabs;
    }

    // ---- B: every result on one page, in the order they ran ----

    private JComponent stack(List<Outcome> outcomes, int shown, String state) throws Exception {
        JPanel page = new JPanel() {
            @Override public Dimension getPreferredSize() { Dimension size = super.getPreferredSize(); return new Dimension(getParent() == null ? size.width : getParent().getWidth(), size.height); }
        };
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setBackground(UIUtil.getTableBackground());
        if (state.equals("compare")) {
            Diff diff = diffOf(outcomes);
            JPanel halves = new JPanel(new GridLayout(1, 2, JBUI.scale(1), 0));
            halves.setBackground(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR);
            halves.add(half("Pinned at 14:02", compared(diff, "before")));
            halves.add(half("Now", compared(diff, "now")));
            section(page, over(compareStrip(diff, ""), halves), (diff.rows().size() + 3) * rowHeight() + JBUI.scale(16));
        }
        for (int i = state.equals("compare") ? 2 : 0; i < outcomes.size(); i++) {
            Outcome one = outcomes.get(i);
            JPanel head = strip(one, true);
            if (!one.rows()) {
                if (one.result() != null && one.result().hasError()) section(page, over(head, message(one)), 4 * rowHeight());
                else section(page, head, JBUI.scale(31) * fontScale);
            } else section(page, over(head, grid(one.result(), true)), JBUI.scale(31) * fontScale + (Math.max(1, Math.min(8, one.result().getRows().size())) + 1) * rowHeight() + JBUI.scale(10));
        }
        JScrollPane scroll = new JScrollPane(page);
        scroll.setBorder(JBUI.Borders.empty());
        // The page follows the statement chosen in the editor.
        if (shown > 0 && !Set.of("compare", "pinned").contains(state) && page.getComponentCount() > shown) {
            int y = 0;
            for (int i = 0; i < shown; i++) y += page.getComponent(i).getPreferredSize().height;
            scroll.putClientProperty("top", y);
        }
        return scroll;
    }

    private int rowHeight() { return new DatabaseTable(new javax.swing.table.DefaultTableModel(1, 1)).getRowHeight(); }

    private static JComponent half(String title, JComponent grid) {
        JLabel label = new JLabel(title);
        label.setBorder(JBUI.Borders.empty(4, 10));
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        return over(label, grid);
    }

    private static void section(JPanel page, JComponent section, int height) {
        section.setAlignmentX(0);
        section.setPreferredSize(new Dimension(100, height));
        section.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        page.add(section);
    }

    // ---- C: no tabs; the run is a list, and the caret chooses in it ----

    private JComponent list(List<Outcome> outcomes, int shown, String state) throws Exception {
        boolean compare = state.equals("compare");
        JList<Outcome> list = rows(outcomes, shown, false);
        if (compare) {
            @SuppressWarnings("unchecked") var one = (ListCellRenderer<Outcome>) list.getCellRenderer();
            @SuppressWarnings("unchecked") var both = (ListCellRenderer<Outcome>) rows(outcomes, 1, false).getCellRenderer();
            list.setCellRenderer((owner, value, index, selected, focus) -> (index == 1 ? both : one).getListCellRendererComponent(owner, value, index, selected, focus));
        }
        JScrollPane side = new JScrollPane(list);
        side.setBorder(JBUI.Borders.customLineRight(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR));
        side.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        side.setPreferredSize(new Dimension(JBUI.scale(state.equals("narrow") ? 190 : 230) * fontScale, 10));
        JPanel panel = new JPanel(new BorderLayout());
        if (outcomes.size() > 1) panel.add(side, BorderLayout.WEST);
        Outcome one = outcomes.get(shown);
        panel.add(compare ? over(compareStrip(diffOf(outcomes), ""), compared(diffOf(outcomes), "both")) : over(strip(one, false), content(one)), BorderLayout.CENTER);
        return panel;
    }

    // ---- the result's menu ----

    private static JComponent[] menu(String concept) {
        JPopupMenu menu = new JPopupMenu(), with = new JPopupMenu();
        menu.add(new JMenuItem("Pin", AllIcons.General.Pin));
        menu.add(new JMenu("Compare With"));
        menu.add(new JMenuItem("Go to Statement"));
        menu.addSeparator();
        menu.add(new JMenuItem("Rename…"));
        if (!concept.equals("c")) { menu.add(new JMenuItem("Close")); menu.add(new JMenuItem("Close Others")); } else menu.add(new JMenuItem("Remove"));
        with.add(new JMenuItem("Who owes us money, pinned at 14:02", AllIcons.General.PinSelected));
        with.add(new JMenuItem("customers"));
        with.add(new JMenuItem("orders"));
        return new JComponent[] {menu, with};
    }

    // ---- painting ----

    private void paint(JComponent console, Runnable moment, int width, int height, JComponent[] menus, JComponent body, String name) throws Exception {
        for (JScrollPane scroll : UIUtil.findComponentsOfType(console, JScrollPane.class))
            if (scroll.getClientProperty("top") instanceof Integer top) {
                int most = Math.max(0, scroll.getViewport().getView().getHeight() - scroll.getViewport().getHeight());
                scroll.getViewport().setViewPosition(new Point(0, Math.min(top, most)));
            }
        BufferedImage image = new BufferedImage(width * SCALE, height * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.scale(SCALE, SCALE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        widen(console, g.getFontRenderContext());
        // The tint fades by the clock: the first pass warms the painting up, so that the second is quick.
        console.printAll(g);
        moment.run();
        console.printAll(g);
        if (menus != null) {
            Point at = SwingUtilities.convertPoint(body, new Point(name.startsWith("a") ? 330 : name.startsWith("b") ? 180 : 120, name.startsWith("a") ? 26 : name.startsWith("b") ? 262 : 74), console);
            for (JComponent menu : menus) {
                Dimension size = menu.getPreferredSize();
                size.width += 24;
                menu.setSize(size);
                for (int pass = 0; pass < 4; pass++) layout(menu);
                at.y = Math.min(at.y, height - size.height - 8);
                for (int i = 8; i > 0; i--) {
                    g.setColor(new Color(0, 0, 0, dark ? 14 : 6));
                    g.fillRoundRect(at.x - i, at.y - i + 3, size.width + 2 * i, size.height + 2 * i, 12 + i, 12 + i);
                }
                Graphics2D area = (Graphics2D) g.create(at.x, at.y, size.width, size.height);
                menu.printAll(area);
                area.dispose();
                at = new Point(at.x + size.width - 2, at.y + 24);
            }
        }
        g.dispose();
        ImageIO.write(image, "png", output.resolve(name + ".png").toFile());
        System.out.println("frame " + name);
    }

    private static void widen(Component component, java.awt.font.FontRenderContext context) {
        if (component instanceof JLabel label && label.getText() != null && !label.getText().isEmpty() && !label.getText().startsWith("<html")) {
            int needed = (int) Math.ceil(label.getFont().getStringBounds(label.getText(), context).getWidth()) + label.getInsets().left + label.getInsets().right
                    + (label.getIcon() == null ? 0 : label.getIcon().getIconWidth() + label.getIconTextGap());
            if (needed > label.getWidth() && needed - label.getWidth() <= 12) label.setSize(needed, label.getHeight());
        }
        if (component instanceof Container container) for (Component child : container.getComponents()) widen(child, context);
    }

    private static void updateToolbars(Container container) throws Exception {
        if (container instanceof com.intellij.openapi.actionSystem.impl.ActionToolbarImpl toolbar) {
            var update = toolbar.updateActionsAsync();
            PlatformTestUtil.waitWithEventsDispatching("The toolbar was never filled", update::isDone, 15);
        }
        for (Component child : container.getComponents()) if (child instanceof Container nested) updateToolbars(nested);
    }

    private static void layout(Component component) {
        component.doLayout();
        if (component instanceof Container container) for (Component child : container.getComponents()) layout(child);
    }

    private static Object field(Object owner, String name) throws Exception { return read(SqlQueryConsolePanel.class, owner, name); }

    private static Object read(Class<?> type, Object owner, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
