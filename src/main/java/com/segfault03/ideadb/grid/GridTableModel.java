package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.KeyTableModel;
import com.segfault03.ideadb.model.TruncatedValue;
import com.segfault03.ideadb.state.TableDraftState;

import javax.swing.table.AbstractTableModel;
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
