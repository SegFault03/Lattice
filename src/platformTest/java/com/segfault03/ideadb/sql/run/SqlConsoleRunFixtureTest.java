package com.segfault03.ideadb.sql.run;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.InlineBanner;
import com.intellij.ui.components.labels.LinkLabel;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.service.DatabaseConnectionManager;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.ui.SqlQueryConsolePanel;

import javax.swing.JTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
}
