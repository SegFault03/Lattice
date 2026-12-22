package com.segfault03.ideadb.sql.run;

import com.intellij.ide.ui.laf.darcula.ui.DarculaTabbedPaneUI;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.InlineBanner;
import com.intellij.ui.components.labels.LinkLabel;
import com.intellij.util.ReflectionUtil;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.service.DatabaseConnectionManager;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.ui.DatabaseTable;
import com.segfault03.ideadb.ui.SqlQueryConsolePanel;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.plaf.TabbedPaneUI;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** What the console does before it runs: the warning for a missing WHERE, then the parameter values. */
public class SqlConsoleRunFixtureTest extends H2SqlFixtureTestCase {
    private SqlQueryConsolePanel console;
    /** The values each parameter card started from. */
    private final List<Map<String, SqlParameterValue>> asked = new ArrayList<>();

    @Override protected String[] schemaStatements() {
        return new String[] {"CREATE TABLE CUSTOMERS (ID INTEGER NOT NULL PRIMARY KEY, STATUS VARCHAR(20))",
                "INSERT INTO CUSTOMERS VALUES (1, 'active'), (2, 'active'), (3, 'new')"};
    }

    @Override protected void setUp() throws Exception {
        super.setUp();
        console = new SqlQueryConsolePanel(getProject(), h2, "PUBLIC", List.of("PUBLIC"));
        Disposer.register(getTestRootDisposable(), console::close);
    }

    private InlineBanner banner() { return UIUtil.findComponentOfType(console, InlineBanner.class); }

    private void runAnyway() {
        UIUtil.findComponentsOfType(banner(), LinkLabel.class).stream().filter(link -> "Run Anyway".equals(link.getText())).findFirst()
                .orElseThrow(() -> new AssertionError(UIUtil.uiTraverser(banner()).toList().toString())).doClick();
    }

    private int count(String where) throws Exception {
        var connection = DatabaseConnectionManager.getInstance().getConnection(h2);
        synchronized (connection) {
            try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT COUNT(*) FROM CUSTOMERS WHERE " + where)) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private void waitForCount(int expected, String where) {
        PlatformTestUtil.waitWithEventsDispatching("The statement never ran", () -> {
            try { return count(where) == expected; } catch (Exception failure) { throw new RuntimeException(failure); }
        }, 30);
    }

    public void testAnUpdateWithoutWhereRunsOnlyAfterRunAnyway() throws Exception {
        console.runSqlText("update CUSTOMERS set STATUS = 'x'");
        assertNotNull(banner());
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(0, count("STATUS = 'x'"));
        runAnyway();
        assertNull(banner());
        waitForCount(3, "STATUS = 'x'");
    }

    public void testTheWarningGoesWhenTheQueryChanges() {
        console.runSqlText("delete from CUSTOMERS");
        assertNotNull(banner());
        console.setSqlText("delete from CUSTOMERS where ID = 1");
        assertNull(banner());
    }

    public void testParametersAreAskedForWrittenInAndRemembered() {
        SqlConsoleParameters.setValuesProviderForTests((shown, initial) -> {
            asked.add(initial);
            return Map.of(":id", new SqlParameterValue(SqlParameterValue.Type.RAW, "2"));
        }, getTestRootDisposable());
        console.runSqlText("update CUSTOMERS set STATUS = 'done' where ID = :id");
        waitForCount(1, "STATUS = 'done'");
        assertEquals(List.of(Map.of()), asked);

        console.runSqlText("select STATUS from CUSTOMERS where ID = :id");
        PlatformTestUtil.waitWithEventsDispatching("The query never returned", () -> UIUtil.findComponentOfType(console, DatabaseTable.class) != null, 30);
        assertEquals("done", UIUtil.findComponentOfType(console, DatabaseTable.class).getValueAt(0, 0));
        assertEquals("2", asked.get(1).get(":id").text());
    }

    public void testCancellingTheCardRunsNothing() throws Exception {
        SqlConsoleParameters.setValuesProviderForTests((shown, initial) -> null, getTestRootDisposable());
        console.runSqlText("delete from CUSTOMERS where ID = ?");
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(3, count("TRUE"));
    }

    // ---- which statements a run takes ----

    private static final String THREE = "update CUSTOMERS set STATUS = 'one' where ID = 1;\n\nupdate CUSTOMERS set STATUS = 'two' where ID = 2;\n\nupdate CUSTOMERS set STATUS = 'three' where ID = 3;\n";

    @SuppressWarnings("unchecked")
    private <T> T part(String field) throws Exception {
        var declared = SqlQueryConsolePanel.class.getDeclaredField(field);
        declared.setAccessible(true);
        return (T) declared.get(console);
    }

    /** The console's editor with {@code sql} in it and the caret at {@code caretAt}. */
    private Editor editor(String sql, String caretAt) throws Exception {
        console.setSqlText(sql);
        Editor editor = UIUtil.findComponentsOfType(console, EditorTextField.class).get(0).getEditor(true);
        editor.getCaretModel().moveToOffset(sql.indexOf(caretAt));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        return editor;
    }

    private void press(String button) throws Exception { this.<JButton>part(button).doClick(); }

    private String waitForRun() throws Exception {
        JButton stop = part("cancelBtn");
        PlatformTestUtil.waitWithEventsDispatching("The run never ended", () -> !stop.isEnabled() && !statusText().contains("…"), 30);
        return statusText();
    }

    private String statusText() {
        try { return this.<JLabel>part("statusLabel").getText(); } catch (Exception failure) { throw new RuntimeException(failure); }
    }

    private static List<GutterIconRenderer> icons(Editor editor) {
        return Stream.of(editor.getMarkupModel().getAllHighlighters()).map(highlighter -> highlighter.getGutterIconRenderer())
                .filter(java.util.Objects::nonNull).toList();
    }

    public void testRunTakesOnlyTheStatementAtTheCaret() throws Exception {
        editor(THREE, "'two'");
        press("runBtn");
        assertTrue(waitForRun(), statusText().startsWith("Line 3 · 1 row affected"));
        assertEquals(1, count("STATUS IN ('one', 'two', 'three')"));
        assertEquals(1, count("STATUS = 'two'"));
    }

    public void testAWarningIsOnlyAboutWhatIsAboutToRun() throws Exception {
        editor("delete from CUSTOMERS;\nselect count(*) from CUSTOMERS;", "count");
        press("runBtn");
        assertNull(banner());
        waitForRun();
        press("runAllBtn");
        assertNotNull(banner());
        assertEquals(3, count("TRUE"));
    }

    public void testRunAllStopsAtTheFirstFailureAndPutsTheCaretThere() throws Exception {
        String sql = THREE.replace("STATUS = 'two'", "NO_SUCH = 'two'");
        Editor editor = editor(sql, "'three'");
        press("runAllBtn");
        assertTrue(waitForRun(), statusText().startsWith("Line 3 failed"));
        assertEquals(1, count("STATUS = 'one'"));
        assertEquals(0, count("STATUS = 'three'"));
        assertEquals(sql.indexOf("update CUSTOMERS set NO_SUCH"), editor.getCaretModel().getOffset());
        assertTrue(statusText(), statusText().contains("1 statement not run"));
        assertEquals(List.of("Summary"), tabs());
        assertEquals("Update CUSTOMERS 2", summary().getSelectedValue().toString());
        assertTrue(messages(), messages().contains("NO_SUCH"));
    }

    // ---- results ----

    private static final String RESULTS = "-- Everyone\nselect * from CUSTOMERS;\n\nupdate CUSTOMERS set STATUS = 'x' where ID = 1;\n\nselect count(*) from CUSTOMERS;\n";

    private JTabbedPane tabbed() { return UIUtil.findComponentOfType(console, JTabbedPane.class); }
    private List<String> tabs() { return IntStream.range(0, tabbed().getTabCount()).mapToObj(tabbed()::getTitleAt).toList(); }
    private String open() { return tabbed().getTitleAt(tabbed().getSelectedIndex()); }
    private JList<?> summary() { return UIUtil.uiTraverser(tabbed()).filter(JList.class).first(); }
    private String messages() { return UIUtil.findComponentOfType(tabbed(), JTextArea.class).getText(); }
    private void move(Editor editor, String to) {
        editor.getCaretModel().moveToOffset(editor.getDocument().getText().indexOf(to));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
    }

    public void testEveryStatementKeepsItsResultAndTheCaretOpensIt() throws Exception {
        Editor editor = editor(RESULTS, "count");
        press("runAllBtn");
        waitForRun();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(List.of("Summary", "Everyone (3)", "CUSTOMERS (1)"), tabs());
        assertEquals("Everyone (3)", open());
        assertEquals("The end of a run leaves the caret", RESULTS.indexOf("count"), editor.getCaretModel().getOffset());

        move(editor, "update");
        assertEquals("Summary", open());
        assertEquals(1, summary().getSelectedIndex());
        move(editor, "count");
        assertEquals("CUSTOMERS (1)", open());
        // Choosing a tab moves the caret, which leaves that tab open.
        tabbed().setSelectedIndex(1);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals("Everyone (3)", open());
        assertEquals(RESULTS.indexOf("select *"), editor.getCaretModel().getOffset());

        // Statements are found again after an edit elsewhere; typing itself opens nothing.
        WriteCommandAction.runWriteCommandAction(getProject(), () -> editor.getDocument().insertString(0, "select 1;\n"));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals("Everyone (3)", open());
        move(editor, "count");
        assertEquals("CUSTOMERS (1)", open());
    }

    public void testAPinnedResultStaysAndAFailureKeepsTheLastResults() throws Exception {
        editor(RESULTS, "Everyone");
        press("runAllBtn");
        waitForRun();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        UIUtil.findComponentsOfType((JComponent) tabbed().getSelectedComponent(), JButton.class).stream()
                .filter(button -> "Pin".equals(button.getAccessibleContext().getAccessibleName())).findFirst().orElseThrow().doClick();
        assertEquals(List.of("Everyone (3)", "Summary", "CUSTOMERS (1)"), tabs());

        editor("select ID from CUSTOMERS where ID = 1", "ID");
        press("runBtn");
        waitForRun();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(List.of("Everyone (3)", "CUSTOMERS (1)"), tabs());
        assertEquals("CUSTOMERS (1)", open());

        editor("select NO_SUCH from CUSTOMERS", "NO");
        press("runBtn");
        waitForRun();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(List.of("Everyone (3)", "Messages", "CUSTOMERS (1)"), tabs());
        assertEquals("Messages", open());
    }

    /** The platform's layout gives the open tab the size it had before, which was another tab's. */
    public void testATabThatTakesThePlaceOfAnotherHasRoomForItsTitle() throws Exception {
        tabbed().setUI((TabbedPaneUI) DarculaTabbedPaneUI.createUI(tabbed()));
        tabbed().setSize(900, 300);
        for (String sql : List.of("update CUSTOMERS set STATUS = 'x' where ID = 1", "-- Customers by the day they joined\nselect ID from CUSTOMERS")) {
            editor(sql, "CUSTOMERS");
            press("runBtn");
            waitForRun();
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            tabbed().doLayout();
            // Not getBoundsAt, which measures again.
            Rectangle tab = ReflectionUtil.getField(BasicTabbedPaneUI.class, tabbed().getUI(), Rectangle[].class, "rects")[0];
            int title = tabbed().getFontMetrics(tabbed().getFont()).stringWidth(open());
            assertTrue(open() + ": " + tab.width + " for " + title, tab.width > title);
        }
    }

    public void testRunAllKeepsWhatAStatementLeavesInTheSession() throws Exception {
        editor("create schema OTHER; set schema OTHER; create table HERE (A int); select A from OTHER.HERE;", "create");
        press("runAllBtn");
        assertTrue(waitForRun(), statusText().startsWith("4 statements"));
    }

    public void testStopEndsTheWholeRun() throws Exception {
        editor("select sum(sin(X)) from SYSTEM_RANGE(1, 1000000000);\nupdate CUSTOMERS set STATUS = 'late' where ID = 1;", "select");
        press("runAllBtn");
        press("cancelBtn");
        assertTrue(waitForRun(), statusText().startsWith("Query cancelled"));
        assertEquals(0, count("STATUS = 'late'"));
    }

    public void testAGutterIconRunsItsStatement() throws Exception {
        Editor editor = editor(THREE, "'one'");
        assertEquals(3, icons(editor).size());
        var action = icons(editor).get(2).getClickAction();
        action.actionPerformed(TestActionEvent.createTestEvent(action));
        assertTrue(waitForRun(), statusText().startsWith("Line 5 · 1 row affected"));
        assertEquals(1, count("STATUS = 'three'"));
        assertEquals(1, count("STATUS IN ('one', 'two', 'three')"));
    }
}
