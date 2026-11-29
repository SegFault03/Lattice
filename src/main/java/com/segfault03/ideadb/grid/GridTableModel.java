package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.KeyTableModel;
import com.segfault03.ideadb.model.TruncatedValue;
import com.segfault03.ideadb.state.TableDraftState;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Shows a {@link GridModel} in a JTable. Values cross as Swing expects them: NULL as null, DEFAULT as the sentinel. */
public final class GridTableModel extends AbstractTableModel implements KeyTableModel {
    private final GridModel grid;
    private final BooleanSupplier editingAllowed;
    private final Runnable changed;

    /** {@code editingAllowed} says whether the surface accepts edits now; {@code changed} runs after each cell edit. */
    public GridTableModel(GridModel grid, BooleanSupplier editingAllowed, Runnable changed) {
        this.grid = grid;
        this.editingAllowed = editingAllowed;
        this.changed = changed;
    }

    public GridModel grid() { return grid; }

    /** Returns true when the column layout changed; an unchanged layout keeps widths and selection. */
    public boolean load(List<String> columns, List<String> types, List<List<Object>> rows) {
        boolean layoutChanged = grid.load(columns, types, rows);
        if (layoutChanged) fireTableStructureChanged(); else fireTableDataChanged();
        return layoutChanged;
    }

    public void restoreDraft(TableDraftState.Draft draft) { grid.restoreDraft(draft); fireTableStructureChanged(); }
    public void refreshColumns() { grid.refreshColumns(); fireTableStructureChanged(); }
    public void addRow() { int row = grid.addRow(); fireTableRowsInserted(row, row); }
    public void removeRows(Collection<Integer> rows) { grid.removeRows(rows); fireTableDataChanged(); }
    public void markDeleted(Collection<Integer> rows) { int before = grid.rowCount(); grid.markDeleted(rows); fireRowsChanged(before); }
    public void revert(Collection<Integer> rows, Collection<Integer> columns) { int before = grid.rowCount(); grid.revert(rows, columns); fireRowsChanged(before); }

    /** Keeps the selection (Revert Selected acts on it) unless rows went away. */
    private void fireRowsChanged(int before) {
        if (grid.rowCount() == before && before > 0) fireTableRowsUpdated(0, before - 1); else fireTableDataChanged();
    }
    public void markCommitted() { grid.markCommitted(); fireTableDataChanged(); }
    public void revert() { grid.revert(); fireTableDataChanged(); }

    @Override public int getRowCount() { return grid.rowCount(); }
    @Override public int getColumnCount() { return grid.columnCount(); }
    @Override public String getColumnName(int column) { return grid.column(column); }

    @Override public Object getValueAt(int row, int column) {
        return inBounds(row, column) ? grid.value(row, column).toObject() : null;
    }

    @Override public boolean isCellEditable(int row, int column) {
        ColumnMetadata metadata = grid.columnMetadata(column);
        return inBounds(row, column) && editingAllowed.getAsBoolean() && !grid.isDeleted(row) && (metadata == null || !metadata.isGenerated())
                && !(getValueAt(row, column) instanceof TruncatedValue);
    }

    @Override public void setValueAt(Object value, int row, int column) {
        if (!isCellEditable(row, column)) return;
        grid.edit(row, column, CellValue.of(value));
        fireTableCellUpdated(row, column);
        changed.run();
    }

    /**
     * What a paste changed: the cells it staged (model coordinates), cells refused as read-only, and clipboard rows and
     * cells that had no row or column left to land in.
     */
    public record PasteResult(List<int[]> cells, int readOnly, int rowsPastEnd, int cellsPastEnd) {}

    /**
     * Pastes clipboard rows from an anchor: row {@code i} goes to {@code rows[i]} and field {@code j} to
     * {@code columns[j]} (model indexes in view order); rows or fields beyond those are counted, not added. A single
     * value fills every cell in {@code fill} instead. One change notification follows the whole paste.
     */
    public PasteResult paste(List<List<String>> clipboard, int[] rows, int[] columns, List<int[]> fill) {
        List<int[]> cells = new ArrayList<>();
        int readOnly = 0, rowsPastEnd = 0, cellsPastEnd = 0;
        boolean single = clipboard.size() == 1 && clipboard.getFirst().size() == 1 && fill.size() > 1;
        if (single) {
            for (int[] cell : fill) if (stage(cell[0], cell[1], clipboard.getFirst().getFirst())) cells.add(cell); else readOnly++;
        } else {
            for (int i = 0; i < clipboard.size(); i++) {
                List<String> fields = clipboard.get(i);
                if (i >= rows.length) { rowsPastEnd++; continue; }
                cellsPastEnd += Math.max(0, fields.size() - columns.length);
                for (int j = 0; j < Math.min(fields.size(), columns.length); j++)
                    if (stage(rows[i], columns[j], fields.get(j))) cells.add(new int[]{rows[i], columns[j]}); else readOnly++;
            }
        }
        finish(cells);
        return new PasteResult(cells, readOnly, rowsPastEnd, cellsPastEnd);
    }

    /** Stages each clipboard row as a new row, field {@code j} in {@code columns[j]}; other columns keep their defaults. */
    public PasteResult pasteAsNewRows(List<List<String>> clipboard, int[] columns) {
        List<int[]> cells = new ArrayList<>();
        int readOnly = 0, cellsPastEnd = 0, first = grid.rowCount();
        for (List<String> fields : clipboard) {
            int row = grid.addRow();
            cellsPastEnd += Math.max(0, fields.size() - columns.length);
            for (int j = 0; j < Math.min(fields.size(), columns.length); j++)
                if (stage(row, columns[j], fields.get(j))) cells.add(new int[]{row, columns[j]}); else readOnly++;
        }
        if (grid.rowCount() > first) {
            fireTableRowsInserted(first, grid.rowCount() - 1);
            changed.run();
        }
        return new PasteResult(cells, readOnly, 0, cellsPastEnd);
    }

    /** A missing field ({@code null}) is SQL NULL where the column allows it, otherwise the empty string. */
    private boolean stage(int row, int column, String text) {
        if (!isCellEditable(row, column)) return false;
        ColumnMetadata metadata = grid.columnMetadata(column);
        grid.edit(row, column, CellValue.of(text == null ? (metadata == null || metadata.isNullable() ? null : "") : text));
        return true;
    }

    private void finish(List<int[]> cells) {
        if (cells.isEmpty()) return;
        if (cells.size() == 1) fireTableCellUpdated(cells.getFirst()[0], cells.getFirst()[1]); else fireTableRowsUpdated(0, grid.rowCount() - 1);
        changed.run();
    }

    @Override public boolean isPrimaryKeyColumn(int column) {
        ColumnMetadata metadata = grid.columnMetadata(column);
        return metadata != null && metadata.isPrimaryKey();
    }

    @Override public boolean isForeignKeyColumn(int column) {
        ColumnMetadata metadata = grid.columnMetadata(column);
        return metadata != null && metadata.isForeignKey();
    }

    private boolean inBounds(int row, int column) {
        return row >= 0 && column >= 0 && row < grid.rowCount() && column < grid.columnCount();
    }
}
