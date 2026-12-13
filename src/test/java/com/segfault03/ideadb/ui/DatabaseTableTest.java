package com.segfault03.ideadb.ui;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.MouseEvent;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseTableTest {
    @Test void pinnedColumnsTakeThePointerAtTheViewportEdgeAndScrollingCellsClearThem() throws Exception {
        Component[] editor = new Component[1];
        SwingUtilities.invokeAndWait(() -> {
            var table = new DatabaseTable(new DefaultTableModel(new Object[][]{{1, "one", "a", "b", "c"}}, new Object[]{"id", "name", "x", "y", "z"}));
            for (int column = 0; column < 5; column++) table.getColumnModel().getColumn(column).setPreferredWidth(100);
            JScrollPane scroll = table.createScrollPane();
            scroll.setSize(260, 120);
            scroll.doLayout();
            table.setSize(500, 28);
            table.doLayout();
            table.setPinnedColumns(1);
            scroll.getViewport().setViewPosition(new Point(200, 0));
            assertEquals(0, table.columnAtPoint(new Point(250, 5)), "the pinned id column is drawn at the left edge");
            assertEquals(3, table.columnAtPoint(new Point(350, 5)));
            assertEquals(250, table.getTableHeader().getHeaderRect(0).x + 50);
            table.scrollRectToVisible(table.getCellRect(0, 2, true));
            assertEquals(100, scroll.getViewport().getViewPosition().x, "column x clears the 100 px pinned area");
            table.scrollRectToVisible(table.getCellRect(0, 0, true));
            assertEquals(100, scroll.getViewport().getViewPosition().x, "a pinned cell never scrolls the grid sideways");
            assertTrue(table.editCellAt(0, 0));
            editor[0] = table.getEditorComponent();
            editor[0].setBounds(table.getCellRect(0, 0, false));
        });
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(100, editor[0].getX(), "an editor placed at the unscrolled cell moves back over the pinned cell");
            var table = (DatabaseTable) editor[0].getParent();
            table.paint(new java.awt.image.BufferedImage(500, 28, java.awt.image.BufferedImage.TYPE_INT_RGB).createGraphics());
            assertEquals(100, editor[0].getX(), "painting the editing cell leaves a pinned editor in place");
        });
    }
    @Test void headerSelectionClearsBodySelectionAndItsFormerFocusCell() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var table = new DatabaseTable(new DefaultTableModel(new Object[][]{{1, "one"}, {2, "two"}},
                    new Object[]{"id", "name"}));
            table.setCellSelectionEnabled(true);
            table.changeSelection(1, 1, false, false);
            assertEquals(1, table.getSelectionModel().getLeadSelectionIndex());
            table.setSelectedHeaderColumn(1);
            assertEquals(0, table.getSelectedRowCount()); assertEquals(0, table.getSelectedColumnCount());
            assertEquals(-1, table.getSelectionModel().getLeadSelectionIndex());
            assertEquals(-1, table.getColumnModel().getSelectionModel().getLeadSelectionIndex());
            table.changeSelection(0, 0, false, false);
            assertEquals(-1, table.getSelectedHeaderColumn());
            assertEquals(1, table.getSelectedRowCount()); assertEquals(1, table.getSelectedColumnCount());
        });
    }
    @Test void selectedHeaderUsesBlueCellTreatmentWithoutChangingColumnSizing() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var table = new DatabaseTable(new DefaultTableModel(new Object[]{"id", "name"}, 0));
            var renderer = table.getTableHeader().getDefaultRenderer();
            JLabel normal = (JLabel)renderer.getTableCellRendererComponent(table, "name", false, false, -1, 1);
            Color background = normal.getBackground(); Insets padding = normal.getInsets();
            int columnWidth = table.getColumnModel().getColumn(1).getWidth();
            table.setSelectedHeaderColumn(1);
            JLabel selected = (JLabel)renderer.getTableCellRendererComponent(table, "name", false, false, -1, 1);
            assertNotEquals(background, selected.getBackground()); assertEquals(padding, selected.getInsets());
            assertEquals(columnWidth, table.getColumnModel().getColumn(1).getWidth());
            table.setSelectedHeaderColumn(-1);
            JLabel cleared = (JLabel)renderer.getTableCellRendererComponent(table, "name", false, false, -1, 1);
            assertEquals(background, cleared.getBackground());
        });
    }
    @Test void headerResizeCursorDoesNotBecomeTheDefaultAfterUiRefresh() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var table = new DatabaseTable(new DefaultTableModel(new Object[]{"id", "name"}, 0));
            var header = table.getTableHeader();
            table.getColumnModel().getColumn(0).setWidth(100);
            table.getColumnModel().getColumn(1).setWidth(100);
            header.setSize(300, 32);
            for (int refresh = 0; refresh < 2; refresh++) {
                header.dispatchEvent(new MouseEvent(header, MouseEvent.MOUSE_MOVED, 0, 0, 99, 16, 0, false));
                assertEquals(Cursor.E_RESIZE_CURSOR, header.getCursor().getType());
                header.updateUI();
                for (int x : new int[]{50, 150, 250}) {
                    header.dispatchEvent(new MouseEvent(header, MouseEvent.MOUSE_MOVED, 0, 0, x, 16, 0, false));
                    assertEquals(Cursor.DEFAULT_CURSOR, header.getCursor().getType(), "Only column boundaries should show resize");
                }
            }
        });
    }

    @Test void bodyAndHeaderHaveNoHoverPopupsEvenAfterSortingAndThemeRefresh() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DatabaseTable table = new DatabaseTable(new DefaultTableModel(new Object[][]{
                    {2, null}, {1, ""}, {3, "<html>literal"}
            }, new Object[]{"id", "value"}));
            table.setSize(300, 400);
            TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>((DefaultTableModel)table.getModel());
            table.setRowSorter(sorter);
            sorter.toggleSortOrder(0);
            table.moveColumn(1, 0);
            table.updateUI();
            assertTrue(com.intellij.ui.render.RenderingUtil.isHoverPaintingDisabled(table));
            assertTrue(com.intellij.ui.render.RenderingUtil.isHoverPaintingDisabled(table.getTableHeader()));
            for (int row = 0; row < 3; row++) {
                for (int column = 0; column < 2; column++) {
                    Rectangle cell = table.getCellRect(row, column, true);
                    MouseEvent hover = new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0,
                            cell.x + 4, cell.y + 4, 0, false);
                    assertNull(table.getToolTipText(hover));
                    assertNull(table.getToolTipLocation(hover));
                    assertNull(table.getTableHeader().getToolTipText(hover));
                }
            }
        });
    }

}
