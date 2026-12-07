package com.segfault03.ideadb.ui;

import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.ColumnReference;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.model.TableMetadata;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Ctrl+Click and Ctrl+B on a foreign key cell, as the grid receives them, without a database or an IDE. */
class ForeignKeyActionsTest {
    private static final int NAVIGATE = com.intellij.openapi.util.SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;

    private record Opened(String namespace, String table, TableNavigation navigation) {}

    private static final class Fixture {
        final List<Opened> opened = new ArrayList<>();
        final DatabaseTable table;

        Fixture() {
            TableMetadata orders = new TableMetadata(null, "SHOP", "orders", "TABLE");
            orders.addColumn(new ColumnMetadata("id", "BIGINT", Types.BIGINT, 19, 0, false, true, true, null));
            orders.addColumn(new ColumnMetadata("customer_id", "BIGINT", Types.BIGINT, 19, 0, true, false, false, null)
                    .withReference(new ColumnReference("SHOP", "customers", "id")));
            orders.addColumn(new ColumnMetadata("status", "VARCHAR", Types.VARCHAR, 20, 0, false, false, false, null));
            GridModel grid = new GridModel(DatabaseType.H2, orders::getColumn);
            GridTableModel model = new GridTableModel(grid, () -> true, () -> { });
            model.load(List.of("id", "customer_id", "status"), List.of("BIGINT", "BIGINT", "VARCHAR"), List.of(
                    Arrays.asList(5012L, 1005L, "shipped"),
                    Arrays.asList(5013L, 1008L, "delivered"),
                    Arrays.asList(5015L, null, "placed")));
            table = new DatabaseTable(model);
            table.setCellSelectionEnabled(true);
            table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
            table.setSize(600, 200);
            ConnectionConfig config = new ConnectionConfig(DatabaseType.H2, "fixture");
            new ForeignKeyActions(table, model, new ForeignKeyActions.Host() {
                @Override public ConnectionConfig config() { return config; }
                @Override public String database() { return "SHOP"; }
                @Override public TableMetadata table() { return orders; }
                @Override public com.segfault03.ideadb.service.DatabaseTaskScope tasks() { throw new AssertionError("No query expected"); }
                @Override public boolean finishEditing() { return true; }
                @Override public String literal(Object value, String type) { return String.valueOf(value); }
                @Override public void status(String text, DatabaseUi.Tone tone) { }
                @Override public void open(String namespace, String table, TableNavigation navigation) { opened.add(new Opened(namespace, table, navigation)); }
                @Override public Runnable back() { return () -> { }; }
            });
        }

        void click(int row, int column, int modifiers) {
            Rectangle cell = table.getCellRect(row, column, false);
            Point at = new Point(cell.x + 4, cell.y + cell.height / 2);
            for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED})
                table.dispatchEvent(new MouseEvent(table, id, System.currentTimeMillis(), modifiers | InputEvent.BUTTON1_DOWN_MASK,
                        at.x, at.y, 1, false, MouseEvent.BUTTON1));
        }
    }

    @Test void ctrlClickOnAForeignKeyOpensTheReferencedRowWithoutTogglingTheSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var fixture = new Fixture();
            fixture.table.changeSelection(0, 1, false, false);
            fixture.click(0, 1, NAVIGATE);

            assertEquals(1, fixture.opened.size());
            Opened opened = fixture.opened.getFirst();
            assertEquals("SHOP", opened.namespace());
            assertEquals("customers", opened.table());
            assertEquals("\"id\" = 1005", opened.navigation().where());
            assertEquals("id", opened.navigation().column());
            assertEquals(Set.of("1005"), opened.navigation().values());
            assertEquals("orders 5012 · customer_id = 1005", opened.navigation().origin());
            assertTrue(opened.navigation().missing().startsWith("orders 5012 points at customers · id = 1005"), opened.navigation().missing());
            // A plain Ctrl+Click would have toggled the cell out of the selection.
            assertTrue(fixture.table.isCellSelected(0, 1));
        });
    }

    @Test void ctrlClickOnANullKeyOrAPlainColumnIsAnOrdinaryClick() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var fixture = new Fixture();
            passesThrough(() -> fixture.click(2, 1, NAVIGATE));
            passesThrough(() -> fixture.click(0, 2, NAVIGATE));
            passesThrough(() -> fixture.click(1, 1, 0));
            assertTrue(fixture.opened.isEmpty());
        });
    }

    /** The table's own click handling ran: headless, Swing's selection asks the toolkit for its menu key mask and fails. */
    private static void passesThrough(Runnable click) {
        if (GraphicsEnvironment.isHeadless()) assertThrows(HeadlessException.class, click::run);
        else click.run();
    }

    @Test void goToFromSeveralSelectedKeysFiltersByAllOfThem() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var fixture = new Fixture();
            fixture.table.changeSelection(1, 1, false, false);
            fixture.table.changeSelection(0, 1, true, false);
            fixture.table.changeSelection(2, 1, true, false);
            fixture.table.getActionMap().get("lattice.goToReferenced").actionPerformed(new ActionEvent(fixture.table, 0, ""));

            assertEquals(1, fixture.opened.size());
            TableNavigation navigation = fixture.opened.getFirst().navigation();
            assertEquals("\"id\" IN (1005, 1008)", navigation.where(), "NULL keys are left out");
            assertEquals(Set.of("1005", "1008"), navigation.values());
        });
    }
}
