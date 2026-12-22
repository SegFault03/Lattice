package com.segfault03.ideadb.sql.card;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorCustomElementRenderer;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.colors.impl.EditorColorsSchemeImpl;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.markup.CustomHighlighterOrder;
import com.intellij.openapi.editor.markup.CustomHighlighterRenderer;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.util.TextRange;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.model.QueryResult;
import com.segfault03.ideadb.model.ReadOnlyResultModel;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.run.SqlStatementRange;
import com.segfault03.ideadb.sql.view.SqlInput;
import com.segfault03.ideadb.ui.DatabaseActionToolbar;
import com.segfault03.ideadb.ui.DatabaseUi;
import com.segfault03.ideadb.ui.ErrorBanner;
import com.segfault03.ideadb.ui.SqlQueryConsolePanel;
import org.jetbrains.annotations.NotNull;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Concepts for roadmap T2.2 (run the current statement), painted on the production console with its real SQL editor.
 * render.py copies this file into the platform test sources, runs it and removes it again.
 */
public class RunStatementConceptsJavaFixtureTest extends H2SqlFixtureTestCase {
    private static final int SCALE = 2;
    private static final String FIRST = "-- Customers who owe us money\nSELECT id, name, balance\nFROM customers\nWHERE status = 'active' AND balance > 0\nORDER BY balance DESC;";
    private static final String SECOND = "UPDATE customers\nSET status = 'closed'\nWHERE balance = 0;";
    private static final String THIRD = "SELECT status, count(*)\nFROM customers\nGROUP BY status;";
    private static final String SCRIPT = FIRST + "\n\n" + SECOND + "\n\n" + THIRD + "\n";
    private boolean dark;
    private int fontScale = 1;
    private Path output;

    static { com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager()); }

    @Override protected String[] schemaStatements() {
        return new String[] {"CREATE TABLE CUSTOMERS (ID INTEGER NOT NULL PRIMARY KEY, NAME VARCHAR(80) NOT NULL, EMAIL VARCHAR(120), STATUS VARCHAR(20), BALANCE DECIMAL(10,2))"};
    }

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
        for (String concept : List.of("a", "b", "c"))
            for (String state : List.of("several", "between", "selection", "single", "running", "done", "failed", "all", "where", "narrow")) frame(concept, state);
        frame("0", "several");
        for (String state : List.of("m0", "m1", "m2")) { frame("a", state); frame("c", state); }
        theme(true);
        for (String concept : List.of("a", "b", "c")) for (String state : List.of("several", "done", "failed")) frame(concept, state);
        fontScale = 2;
        theme(false);
        for (String concept : List.of("a", "b", "c")) frame(concept, "several");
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

    // ---- one frame ----

    private void frame(String concept, String state) throws Exception {
        boolean narrow = state.equals("narrow"), one = state.equals("single"), where = state.equals("where");
        int width = narrow ? 520 : fontScale == 2 ? 1500 : 940, height = fontScale == 2 ? 1180 : 680;
        String sql = one ? FIRST + "\n" : where ? SCRIPT.replace("\nWHERE balance = 0", "") : state.equals("failed") ? SCRIPT.replace("SET status", "SET statuz") : SCRIPT;
        SqlQueryConsolePanel console = new SqlQueryConsolePanel(getProject(), h2, "PUBLIC", List.of("PUBLIC"));
        try {
            SqlInput input = (SqlInput) field(console, "input");
            EditorEx editor = (EditorEx) ((EditorTextField) input.component()).getEditor(true);
            assertNotNull(editor);
            console.setSqlText(sql);
            List<SqlStatementRange> statements = SqlStatementRange.inSelection(sql, 0, sql.length(), SqlDialects.H2);
            int current = one ? 0 : 1;
            if (state.equals("between")) editor.getCaretModel().moveToOffset(statements.get(1).end() + 2);
            else if (state.equals("selection")) {
                int from = sql.indexOf("SELECT status"), to = sql.indexOf("\nGROUP");
                input.select(from, to);
                current = -1;
            } else editor.getCaretModel().moveToOffset(statements.get(current).start() + (one ? 30 : 22));
            boolean ran = Set.of("done", "all", "failed", "running", "m0", "m1", "m2").contains(state);
            toolbar(console, concept, state);
            if (!concept.equals("0")) hint(console, concept);
            results(console, state, ran);
            if (!concept.equals("0")) decorate(editor, concept, state, statements, current, sql);
            if (where) ((ErrorBanner) field(console, "banner")).warning("run", "This UPDATE on line 7 has no WHERE and can change every row in customers", null, Map.of("Run Anyway", () -> {}));
            // The names are coloured in the background, from the cached schema.
            for (int i = 0; i < 12; i++) { PlatformTestUtil.dispatchAllEventsInIdeEventQueue(); Thread.sleep(50); }
            console.setSize(width, height);
            JBSplit(console);
            updateToolbars(console);
            for (int pass = 0; pass < 6; pass++) layout(console);
            boolean popup = concept.equals("b") && Set.of("several", "between", "narrow", "where").contains(state) && !where;
            paint(console, editor, width, height, popup ? chooser(statements, sql, state.equals("between")) : null, statements, concept + "-" + state + (fontScale == 2 ? "-font2" : "") + (dark ? "-dark" : ""));
        } finally {
            console.close();
        }
    }

    /** The query pane is a third of the console by default; the study shows three statements, so it gets more. */
    private static void JBSplit(Container root) {
        for (com.intellij.ui.JBSplitter splitter : UIUtil.findComponentsOfType((JComponent) root, com.intellij.ui.JBSplitter.class)) splitter.setProportion(0.62f);
    }

    private void toolbar(SqlQueryConsolePanel console, String concept, String state) throws Exception {
        JPanel heading = (JPanel) console.getComponent(0);
        Component old = ((BorderLayout) heading.getLayout()).getLayoutComponent(BorderLayout.NORTH);
        boolean running = state.equals("running");
        String now = state.equals("selection") ? "Run Selection" : "Run";
        JButton run = DatabaseUi.action(now, AllIcons.Actions.Execute, "Run");
        JButton all = DatabaseUi.action("Run All", AllIcons.Actions.RunAll, "Run all statements");
        JButton stop = DatabaseUi.action("Stop", (Icon) Class.forName("com.segfault03.ideadb.ui.Icons").getField("STOP").get(null), "Stop");
        JButton clear = DatabaseUi.action("Clear", (Icon) Class.forName("com.segfault03.ideadb.ui.Icons").getField("CLEAR").get(null), "Clear");
        JButton script = DatabaseUi.action("Script…", (Icon) Class.forName("com.segfault03.ideadb.ui.Icons").getField("SQL_FILE").get(null), "Script");
        run.setEnabled(!running); all.setEnabled(!running && !state.equals("single")); stop.setEnabled(running); clear.setEnabled(!running);
        var database = DatabaseActionToolbar.picker("Database", (JComboBox<?>) field(console, "databaseCombo"));
        JComponent fresh = concept.equals("0")
                ? DatabaseActionToolbar.create(console, "SQL actions", run, stop, null, clear, script, null, database)
                : DatabaseActionToolbar.create(console, "SQL actions", run, all, stop, null, clear, script, null, database);
        heading.remove(old);
        heading.add(fresh, BorderLayout.NORTH);
    }

    private void hint(Container root, String concept) {
        for (JLabel label : UIUtil.findComponentsOfType((JComponent) root, JLabel.class))
            if (label.getText() != null && label.getText().contains("Run selection or query"))
                label.setText(concept.equals("b") ? "Ctrl+Enter · Run…" : "Ctrl+Enter · Run statement, Ctrl+Shift+Enter · Run all");
    }

    private void results(SqlQueryConsolePanel console, String state, boolean ran) throws Exception {
        ReadOnlyResultModel model = (ReadOnlyResultModel) field(console, "resultsModel");
        JTable table = (JTable) field(console, "resultsTable");
        JTabbedPane tabs = (JTabbedPane) field(console, "resultsTabs");
        JLabel status = (JLabel) field(console, "statusLabel");
        boolean all = state.equals("all");
        QueryResult result = all
                ? QueryResult.forResultSet(List.of("STATUS", "COUNT(*)"), List.of("VARCHAR", "BIGINT"), List.of(List.of("active", 4L), List.of("closed", 11L), List.of("new", 2L)), 3)
                : QueryResult.forResultSet(List.of("ID", "NAME", "BALANCE"), List.of("INTEGER", "VARCHAR", "DECIMAL"), List.of(
                        List.of(1004, "Noah Williams", new java.math.BigDecimal("375.50")), List.of(1001, "Amelia Brooks", new java.math.BigDecimal("240.50")),
                        List.of(1007, "Isabella Rossi", new java.math.BigDecimal("98.00")), List.of(1010, "Aiden Davis", new java.math.BigDecimal("12.75"))), 18);
        model.setResult(result);
        ((JScrollPane) table.getParent().getParent()).setColumnHeaderView(table.getTableHeader());
        int[] widths = all ? new int[] {200, 140} : new int[] {110, 240, 150};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i] * fontScale);
        tabs.setTitleAt(0, all ? "Results (3)" : "Results (4)");
        String text = switch (state) {
            case "running" -> "Running statement on line 7…";
            case "done", "m0", "m1", "m2" -> "Line 7 · 11 rows affected · 6 ms";
            case "failed" -> "Line 7 failed · See Messages for details";
            case "all" -> "3 statements · 31 ms";
            case "where" -> "Not run";
            default -> "4 rows · 18 ms";
        };
        DatabaseUi.status(status, text, switch (state) {
            case "running" -> DatabaseUi.Tone.BUSY;
            case "failed" -> DatabaseUi.Tone.ERROR;
            case "where" -> DatabaseUi.Tone.NORMAL;
            default -> DatabaseUi.Tone.SUCCESS;
        });
        if (ran && !all) {
            tabs.setTitleAt(0, "Previous results");
            JTextArea messages = (JTextArea) field(console, "messagesArea");
            messages.setText(state.equals("failed") ? "Query failed\n\nColumn \"STATUZ\" not found; SQL statement:\nUPDATE customers\nSET statuz = 'closed'\nWHERE balance = 0 [42122-252]\n\nElapsed: 4 ms"
                    : state.equals("running") ? "" : "11 rows affected in 6 ms.");
            tabs.setSelectedIndex(state.equals("running") ? 0 : 1);
        }
    }

    // ---- what each concept draws in the editor ----

    private void decorate(EditorEx editor, String concept, String state, List<SqlStatementRange> statements, int current, String sql) {
        editor.getSettings().setLineMarkerAreaShown(true);
        boolean running = state.equals("running"), all = state.equals("all"), failed = state.equals("failed");
        for (int i = 0; i < statements.size(); i++) {
            SqlStatementRange range = statements.get(i);
            boolean mine = i == current;
            boolean chosen = mine || current < 0 && i == statements.size() - 1;
            Icon icon = AllIcons.RunConfigurations.TestState.Run;
            if (mine && running) icon = AllIcons.Process.Step_1;
            if (concept.equals("c")) {
                if (state.startsWith("m") && mine) icon = AllIcons.RunConfigurations.TestState.Green2;
                if ((state.equals("done") || failed) && i == 0 || all) icon = AllIcons.RunConfigurations.TestState.Green2;
                if (state.equals("done") && mine) icon = AllIcons.RunConfigurations.TestState.Green2;
                if (failed && mine) icon = AllIcons.RunConfigurations.TestState.Red2;
            }
            gutter(editor, range.start(), icon);
            if (concept.equals("a") && mine && statements.size() > 1) card(editor, sql, range, true);
            if (concept.equals("c")) {
                // The production card paints a selection again over itself; here the selected statement goes without its card.
                if (current >= 0 || !chosen) card(editor, sql, range, chosen);
                String said = outcome(state, i, all, failed);
                if (said != null) say(editor, range, said, failed && mine, state.equals("m0") ? 0.1f : state.equals("m1") ? 0.55f : 1f);
            }
            if (concept.equals("b") && mine && Set.of("several", "between", "narrow").contains(state)) card(editor, sql, range, true);
            if (concept.equals("a") && mine && state.startsWith("m")) tint(editor, range, state.equals("m0") ? 56 : state.equals("m1") ? 28 : 0);
        }
    }

    private static String outcome(String state, int statement, boolean all, boolean failed) {
        if (state.equals("running")) return statement == 0 ? "4 rows · 18 ms" : statement == 1 ? "Running…" : null;
        if (state.equals("single") || state.equals("several") || state.equals("between") || state.equals("selection") || state.equals("where") || state.equals("narrow")) return statement == 0 ? "4 rows · 18 ms" : null;
        if (statement == 0) return "4 rows · 18 ms";
        if (statement == 1) return failed ? "Column \"STATUZ\" not found" : "11 rows affected · 6 ms";
        return all ? "3 rows · 3 ms" : null;
    }

    private static void gutter(EditorEx editor, int offset, Icon icon) {
        RangeHighlighter highlighter = editor.getMarkupModel().addRangeHighlighter(offset, offset, HighlighterLayer.LAST, new TextAttributes(), HighlighterTargetArea.EXACT_RANGE);
        highlighter.setGutterIconRenderer(new GutterIconRenderer() {
            @Override public @NotNull Icon getIcon() { return icon; }
            @Override public boolean equals(Object other) { return this == other; }
            @Override public int hashCode() { return System.identityHashCode(this); }
        });
    }

    private static RangeHighlighter card(EditorEx editor, String sql, SqlStatementRange range, boolean strong) {
        RangeHighlighter highlighter = editor.getMarkupModel().addRangeHighlighter(range.start(), range.end(), HighlighterLayer.FIRST - 1, null, HighlighterTargetArea.EXACT_RANGE);
        List<RangeMarker> segments = new ArrayList<>();
        for (TextRange line : SqlCardLocator.lines(sql, new TextRange(range.start(), range.end()))) segments.add(editor.getDocument().createRangeMarker(line));
        highlighter.putUserData(SqlCardPass.SEGMENTS, segments);
        highlighter.putUserData(SqlCardPass.HOVERED, strong);
        highlighter.setCustomRenderer(new Frame(strong));
        return highlighter;
    }

    /** The card of a .sql file, kept inside the text area: a console's SQL starts right at the gutter. */
    private record Frame(boolean strong) implements CustomHighlighterRenderer {
        @Override public @NotNull CustomHighlighterOrder getOrder() { return CustomHighlighterOrder.AFTER_BACKGROUND; }
        @Override public void paint(@NotNull Editor editor, @NotNull RangeHighlighter highlighter, @NotNull Graphics g) {
            Rectangle bounds = frameBounds(editor, highlighter);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            var shape = new RoundRectangle2D.Float(bounds.x, bounds.y, bounds.width - 1, bounds.height - 1, SqlCardGeometry.ARC, SqlCardGeometry.ARC);
            g2.setColor(SqlCardColors.fill(editor.getColorsScheme()));
            g2.fill(shape);
            g2.setColor(SqlCardColors.border(editor.getColorsScheme(), strong));
            g2.draw(shape);
            g2.dispose();
        }
    }

    private static Rectangle frameBounds(Editor editor, RangeHighlighter highlighter) {
        Rectangle bounds = SqlCardRenderer.boundsFor(editor, highlighter);
        int cut = Math.max(0, -bounds.x);
        return new Rectangle(bounds.x + cut, bounds.y, bounds.width - cut + 6, bounds.height);
    }

    /** The statement that ran, in the arrival tint the explorer and the table editor use. */
    private static void tint(EditorEx editor, SqlStatementRange range, int alpha) {
        if (alpha == 0) return;
        RangeHighlighter over = card(editor, editor.getDocument().getText(), range, true);
        over.setCustomRenderer(new CustomHighlighterRenderer() {
            @Override public @NotNull CustomHighlighterOrder getOrder() { return CustomHighlighterOrder.AFTER_BACKGROUND; }
            @Override public void paint(@NotNull Editor painted, @NotNull RangeHighlighter highlighter, @NotNull Graphics g) {
                new Frame(true).paint(painted, highlighter, g);
                Rectangle bounds = frameBounds(painted, highlighter);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color accent = new JBColor(0x3574F0, 0x548AF7);
                g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), alpha));
                g2.fill(new RoundRectangle2D.Float(bounds.x, bounds.y, bounds.width - 1, bounds.height - 1, SqlCardGeometry.ARC, SqlCardGeometry.ARC));
                g2.dispose();
            }
        });
    }

    private void say(EditorEx editor, SqlStatementRange range, String text, boolean error, float opacity) {
        int offset = range.end();
        // Past the card's right edge, wherever its longest line ends.
        int longest = 0;
        for (int at = range.start(); at <= range.end(); at++) longest = Math.max(longest, editor.offsetToXY(at).x);
        int clear = longest + 24;
        editor.getInlayModel().addAfterLineEndElement(offset, false, new EditorCustomElementRenderer() {
            private Font font() { return UIUtil.getLabelFont().deriveFont((float) (12 * fontScale)); }
            @Override public int calcWidthInPixels(@NotNull Inlay inlay) { return editor.getContentComponent().getFontMetrics(font()).stringWidth(text) + 32; }
            @Override public void paint(@NotNull Inlay inlay, @NotNull Graphics g, @NotNull Rectangle region, @NotNull TextAttributes attributes) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, opacity));
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(font());
                g2.setColor(error ? new JBColor(0xAD241D, 0xF2B8B5) : UIUtil.getContextHelpForeground());
                FontMetrics metrics = g2.getFontMetrics();
                g2.drawString(text, Math.max(region.x + 20, clear), region.y + (region.height - metrics.getHeight()) / 2 + metrics.getAscent());
                g2.dispose();
            }
        });
    }

    /** B: what to run, asked at the caret when there is more than one answer. */
    private JComponent chooser(List<SqlStatementRange> statements, String sql, boolean between) {
        DefaultListModel<String[]> rows = new DefaultListModel<>();
        String mine = sql.substring(statements.get(1).start(), statements.get(1).end()).replaceAll("\\s+", " ");
        rows.addElement(new String[] {mine, "Line 7"});
        rows.addElement(new String[] {"From here down", "2 statements"});
        rows.addElement(new String[] {"Everything", "3 statements"});
        JList<String[]> list = new JList<>(rows);
        Font code = EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN);
        list.setCellRenderer((owner, value, index, selected, focus) -> {
            JPanel row = new JPanel(new BorderLayout(JBUI.scale(24), 0));
            row.setBorder(JBUI.Borders.empty(4, 12));
            row.setBackground(index == 0 ? UIUtil.getListSelectionBackground(true) : JBColor.background());
            JLabel text = new JLabel(value[0]), side = new JLabel(value[1]);
            text.setFont(index == 0 ? code : UIUtil.getLabelFont());
            text.setForeground(index == 0 ? UIUtil.getListSelectionForeground(true) : UIUtil.getLabelForeground());
            side.setFont(UIUtil.getLabelFont());
            side.setForeground(index == 0 ? UIUtil.getListSelectionForeground(true) : UIUtil.getContextHelpForeground());
            row.add(text, BorderLayout.CENTER);
            row.add(side, BorderLayout.EAST);
            // Offscreen, nothing lays a renderer out before it paints.
            row.setSize(owner.getWidth(), row.getPreferredSize().height);
            row.doLayout();
            return row;
        });
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(JBColor.background());
        shell.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(JBColor.border()), JBUI.Borders.empty(4, 0)));
        JLabel title = new JLabel("Run");
        title.setBorder(JBUI.Borders.empty(4, 12));
        title.setFont(UIUtil.getLabelFont().deriveFont(Font.BOLD));
        shell.add(title, BorderLayout.NORTH);
        shell.add(list, BorderLayout.CENTER);
        return shell;
    }

    // ---- painting ----

    private void paint(JComponent console, EditorEx editor, int width, int height, JComponent over, List<SqlStatementRange> statements, String name) throws Exception {
        BufferedImage image = new BufferedImage(width * SCALE, height * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.scale(SCALE, SCALE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        widen(console, g.getFontRenderContext());
        console.printAll(g);
        if (over != null) {
            Point at = editor.offsetToXY(statements.get(1).end());
            Point place = SwingUtilities.convertPoint(editor.getContentComponent(), new Point(editor.offsetToXY(statements.get(1).start()).x, at.y + editor.getLineHeight() + 6), console);
            Dimension size = over.getPreferredSize();
            int w = Math.min(size.width + 24, width - place.x - 8);
            over.setSize(w, size.height);
            for (int pass = 0; pass < 4; pass++) layout(over);
            for (int i = 8; i > 0; i--) {
                g.setColor(new Color(0, 0, 0, dark ? 14 : 6));
                g.fillRoundRect(place.x - i, place.y - i + 3, w + 2 * i, size.height + 2 * i, 12 + i, 12 + i);
            }
            Graphics2D area = (Graphics2D) g.create(place.x, place.y, w, size.height);
            over.printAll(area);
            area.dispose();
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

    private static Object field(Object owner, String name) throws Exception {
        Field field = SqlQueryConsolePanel.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
