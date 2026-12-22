package com.segfault03.ideadb.sql.run;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.InlineBanner;
import com.intellij.ui.components.labels.LinkLabel;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.service.DatabaseConnectionManager;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.ui.SqlQueryConsolePanel;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.JTextArea;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

        JTable results = UIUtil.findComponentOfType(console, JTable.class);
        console.runSqlText("select STATUS from CUSTOMERS where ID = :id");
        PlatformTestUtil.waitWithEventsDispatching("The query never returned", () -> results.getRowCount() == 1, 30);
        assertEquals("done", results.getValueAt(0, 0));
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
        String messages = this.<JTextArea>part("messagesArea").getText();
        assertTrue(messages, messages.contains("Line 1 · 1 row affected") && messages.contains("Not run: 1 statement after it"));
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
