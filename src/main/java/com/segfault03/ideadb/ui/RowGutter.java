package com.segfault03.ideadb.ui;

import com.intellij.ui.components.JBLabel;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridTableModel;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * Row numbers beside a grid. A click selects the whole row, with Shift and Ctrl extending as in the grid; numbers
 * follow the page ({@code offset}), and rows marked for deletion are struck through like their cells.
 */
final class RowGutter extends JBTable {
    private final JTable grid;
    private final GridTableModel rows;
    private final IntSupplier offset;

    RowGutter(JTable grid, GridTableModel rows, IntSupplier offset) {
        super(new AbstractTableModel() {
            @Override public int getRowCount() { return grid.getRowCount(); }
            @Override public int getColumnCount() { return 1; }
            @Override public Object getValueAt(int row, int column) { return row; }
        });
        this.grid = grid;
        this.rows = rows;
        this.offset = offset;
        rows.addTableModelListener(event -> ((AbstractTableModel) getModel()).fireTableDataChanged());
        // The find bar's Matching rows only hides rows: the gutter follows the grid's visible rows.
        if (grid.getRowSorter() != null) grid.getRowSorter().addRowSorterListener(event -> ((AbstractTableModel) getModel()).fireTableDataChanged());
        grid.getSelectionModel().addListSelectionListener(event -> repaint());
        grid.getColumnModel().getSelectionModel().addListSelectionListener(event -> repaint());
        setRowHeight(grid.getRowHeight());
        setShowGrid(false);
        setFocusable(false);
        setRowSelectionAllowed(false);
        setTableHeader(null);
        setExpandableItemsEnabled(false);
        // The grid says when a page is empty; the gutter beside it stays blank.
        getEmptyText().setText("");
        getAccessibleContext().setAccessibleName("Row numbers");
        setDefaultRenderer(Object.class, (table, value, selected, focus, row, column) -> cell(row));
        MouseAdapter select = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) { selectRows(event, false); }
            @Override public void mouseDragged(MouseEvent event) { selectRows(event, true); }
        };
        addMouseListener(select);
        addMouseMotionListener(select);
    }

    private void selectRows(MouseEvent event, boolean drag) {
        int row = rowAtPoint(event.getPoint());
        if (!SwingUtilities.isLeftMouseButton(event) || row < 0 || !grid.isEnabled() || grid.getColumnCount() == 0) return;
        if (grid.isEditing() && !grid.getCellEditor().stopCellEditing()) return;
        grid.changeSelection(row, 0, !drag && event.isControlDown(), drag || event.isShiftDown());
        grid.setColumnSelectionInterval(0, grid.getColumnCount() - 1);
        grid.requestFocusInWindow();
    }

    private Component cell(int row) {
        boolean whole = grid.getColumnCount() > 0 && grid.getSelectedColumnCount() == grid.getColumnCount() && grid.isRowSelected(row);
        int modelRow = row < grid.getRowCount() ? grid.convertRowIndexToModel(row) : row;
        JBLabel label = new JBLabel(String.valueOf(offset.getAsInt() + modelRow + 1), SwingConstants.RIGHT);
        label.setOpaque(true);
        label.setBorder(JBUI.Borders.empty(0, 6, 0, 10));
        label.setFont(grid.getFont());
        label.setBackground(whole ? grid.getSelectionBackground() : grid.getTableHeader().getBackground());
        // Secondary text, not the disabled colour, which nearly vanishes on the dark header background.
        label.setForeground(whole ? grid.getSelectionForeground() : DatabaseUi.SECONDARY_TEXT);
        if (rows.grid().isDeleted(modelRow)) label.setFont(label.getFont().deriveFont(Map.of(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON)));
        return label;
    }

    /** Wide enough for the largest number on the page. */
    @Override public Dimension getPreferredScrollableViewportSize() {
        String widest = String.valueOf(Math.max(9, offset.getAsInt() + rows.getRowCount()));
        return new Dimension(getFontMetrics(grid.getFont()).stringWidth(widest) + JBUI.scale(18), super.getPreferredScrollableViewportSize().height);
    }
}
