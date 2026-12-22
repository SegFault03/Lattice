package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.CellValueConverter;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.RowIdentity;
import com.segfault03.ideadb.service.DataService;
import com.segfault03.ideadb.state.TableDraftState;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * One page of a table: its columns, the rows as loaded, and the {@link ChangeSet} staged over them. Rows are indexed
 * saved rows first, then new rows in the order they were added. Confined to the EDT, like the table it backs.
 */
public final class GridModel {
    /** A staged cell that does not convert to its column's type, by row and column index. */
    public record CellError(int row, int column, String message) {}

    /**
     * What a commit sends, in one transaction: new rows (DEFAULT cells left out), saved-row updates and deletes keyed
     * by their loaded primary key. A row marked for deletion sends no update.
     */
    public record CommitPlan(List<Map<String, Object>> inserts, List<DataService.RowUpdate> updates, List<Map<String, Object>> deletes) {}

    private record Row(RowId id, List<CellValue> values) {}

    private static final String AUTO_TEXT = "(Auto)";

    private final DatabaseType dialect;
    private final BiFunction<Integer, String, ColumnMetadata> tableColumn;
    private List<String> columns = List.of();
    private List<String> types = List.of();
    private List<ColumnMetadata> columnMetadata = List.of();
    private List<Row> saved = new ArrayList<>();
    private List<RowId> newRows = List.of();
    /** Undo and redo: each step keeps the staged state to return to; the newest step is first. */
    private final Deque<Step> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    static final int HISTORY = 100;

    /** A user action: its name and the staged state on the other side of it. */
    record Step(String label, ChangeSet changes) {}
    private ChangeSet changes = ChangeSet.EMPTY;
    private long nextId = 1;

    /** {@code tableColumn} looks up the table's metadata for a result column name, or returns null. */
    public GridModel(DatabaseType dialect, Function<String, ColumnMetadata> tableColumn) {
        this(dialect, (index, name) -> tableColumn.apply(name));
    }

    /** For the result of any query, where columns of several tables can share a name: {@code tableColumn} gets the place too. */
    public GridModel(DatabaseType dialect, BiFunction<Integer, String, ColumnMetadata> tableColumn) {
        this.dialect = dialect;
        this.tableColumn = tableColumn;
    }

    /** Replaces the page and drops staged changes. Returns true when the column layout changed. */
    public boolean load(List<String> columnNames, List<String> columnTypes, List<List<Object>> rows) {
        boolean sameLayout = columnNames.equals(columns) && columnTypes.equals(types);
        columns = List.copyOf(columnNames);
        types = List.copyOf(columnTypes);
        resolveColumns();
        saved = new ArrayList<>();
        for (List<Object> row : rows) saved.add(new Row(newId(), row.stream().map(CellValue::of).toList()));
        setChanges(ChangeSet.EMPTY);
        clearHistory();
        return !sameLayout;
    }

    public List<String> columns() { return columns; }
    public List<String> types() { return types; }
    public int columnCount() { return columns.size(); }
    public int rowCount() { return saved.size() + newRows.size(); }
    public String column(int column) { return column >= 0 && column < columns.size() ? columns.get(column) : ""; }

    public ColumnMetadata columnMetadata(int column) {
        return column >= 0 && column < columnMetadata.size() ? columnMetadata.get(column) : null;
    }

    /**
     * A cell value typed as the column will store it, for reading only (selection aggregates): an edit is staged as the
     * text the user typed, so "1000.00" in a DECIMAL column reads as a number. Text that does not convert stays text.
     */
    public Object typed(int column, Object value) {
        ColumnMetadata metadata = columnMetadata(column);
        if (!(value instanceof String) || metadata == null) return value;
        try {
            Object typed = CellValueConverter.convert(dialect, metadata, value);
            return typed == null ? value : typed;
        } catch (RuntimeException invalidValue) {
            return value;
        }
    }

    public int columnIndex(String name) {
        for (int i = 0; i < columns.size(); i++) if (columns.get(i).equalsIgnoreCase(name)) return i;
        return -1;
    }

    public RowId id(int row) { return isNew(row) ? newRows.get(row - saved.size()) : saved.get(row).id(); }
    public boolean isNew(int row) { return row >= saved.size(); }

    /** The cell as it would be committed. */
    public CellValue value(int row, int column) {
        if (isNew(row)) return changes.inserts().get(id(row)).get(column);
        CellValue edit = changes.edit(saved.get(row).id(), column);
        return edit != null ? edit : saved.get(row).values().get(column);
    }

    /** The cell as loaded, or null for a new row. */
    public CellValue original(int row, int column) { return isNew(row) ? null : saved.get(row).values().get(column); }

    public boolean isModified(int row, int column) { return !isNew(row) && changes.edit(saved.get(row).id(), column) != null; }
    public boolean isDeleted(int row) { return !isNew(row) && changes.isDeleted(saved.get(row).id()); }
    /** A row marked for deletion reports no error: its values are not sent. */
    public String error(int row, int column) { return isDeleted(row) ? null : changes.error(id(row), column); }
    public boolean hasChanges() { return !changes.isEmpty(); }
    /** Staged cells on saved rows that are not marked for deletion. */
    public int editCount() {
        int count = 0;
        for (var entry : changes.edits().entrySet()) if (!changes.isDeleted(entry.getKey())) count += entry.getValue().size();
        return count;
    }
    public int insertCount() { return changes.inserts().size(); }
    public int deleteCount() { return changes.deletes().size(); }
    public int changeCount() { return editCount() + insertCount() + deleteCount(); }
    public ChangeSet changes() { return changes; }

    /** Errors in reading order: by row, then column. */
    public List<CellError> errors() {
        if (changes.errors().isEmpty()) return List.of();
        Map<RowId, Integer> index = new HashMap<>();
        for (int row = 0; row < rowCount(); row++) index.put(id(row), row);
        List<CellError> errors = new ArrayList<>();
        changes.errors().forEach((cell, message) -> {
            Integer row = index.get(cell.row());
            if (row != null && !changes.isDeleted(cell.row())) errors.add(new CellError(row, cell.column(), message));
        });
        errors.sort(Comparator.comparingInt(CellError::row).thenComparingInt(CellError::column));
        return List.copyOf(errors);
    }

    /** Stages a value; on a saved row, the loaded value (in any equivalent form) unstages the cell. */
    public void edit(int row, int column, CellValue value) {
        RowId id = id(row);
        ColumnMetadata metadata = columnMetadata(column);
        if (isNew(row)) {
            setChanges(changes.withInsertValue(id, column, value).withError(id, column, validate(metadata, value)));
        } else if (sameValue(metadata, saved.get(row).values().get(column), value)) {
            // An unchanged database value is valid as stored, even if its JDBC form differs from the typed text.
            setChanges(changes.withoutEdit(id, column).withError(id, column, null));
        } else {
            setChanges(changes.withEdit(id, column, value).withError(id, column, validate(metadata, value)));
        }
    }

    /** Adds a new row with each column's initial value (DEFAULT where the database has one) and returns its index. */
    public int addRow() {
        RowId id = newId();
        List<CellValue> values = new ArrayList<>();
        for (int column = 0; column < columns.size(); column++) values.add(CellValue.of(RowDefaults.initialValue(columnMetadata(column))));
        ChangeSet next = changes.withInsert(id, values);
        for (int column = 0; column < values.size(); column++) next = next.withError(id, column, validate(columnMetadata(column), values.get(column)));
        setChanges(next);
        return rowCount() - 1;
    }

    /** Removes rows from the page: new rows are unstaged, saved rows (already deleted in the database) leave the baseline. */
    public void removeRows(Collection<Integer> rows) {
        List<RowId> ids = rows.stream().distinct().map(this::id).toList();
        ChangeSet next = changes;
        for (RowId id : ids) next = next.withoutRow(id);
        saved.removeIf(row -> ids.contains(row.id()));
        setChanges(next);
        // Steps refer to the old baseline.
        clearHistory();
    }

    /** Marks rows for deletion at the next commit; new rows are simply removed. */
    public void markDeleted(Collection<Integer> rows) {
        ChangeSet next = changes;
        for (int row : rows.stream().distinct().toList()) next = isNew(row) ? next.withoutRow(id(row)) : next.withDelete(id(row));
        setChanges(next);
    }

    /**
     * Unstages the selection, as Revert Selected: rows lose their deletion mark, selected cells of saved rows go back to
     * their loaded values, and a new row goes away when all its columns are selected (otherwise its cells reset).
     */
    public void revert(Collection<Integer> rows, Collection<Integer> columns) {
        ChangeSet next = changes;
        boolean wholeRows = columns.size() >= columns().size();
        for (int row : rows.stream().distinct().toList()) {
            RowId id = id(row);
            if (isNew(row)) {
                if (wholeRows) { next = next.withoutRow(id); continue; }
                for (int column : columns) {
                    CellValue initial = CellValue.of(RowDefaults.initialValue(columnMetadata(column)));
                    next = next.withInsertValue(id, column, initial).withError(id, column, validate(columnMetadata(column), initial));
                }
                continue;
            }
            next = next.withoutDelete(id);
            for (int column : columns) next = next.withoutEdit(id, column).withError(id, column, null);
        }
        setChanges(next);
    }

    /** After a successful commit the committed values are the new baseline, even if the reload that follows fails. */
    public void markCommitted() {
        List<Row> committed = new ArrayList<>();
        for (int row = 0; row < rowCount(); row++) if (!isDeleted(row)) committed.add(new Row(id(row), currentValues(row)));
        saved = committed;
        setChanges(ChangeSet.EMPTY);
        clearHistory();
    }

    public void revert() { setChanges(ChangeSet.EMPTY); clearHistory(); }

    /** Records a finished user action that started from {@code before}; an action that changed nothing is not a step. */
    public void record(String label, ChangeSet before) {
        if (before.equals(changes)) return;
        undo.push(new Step(label, before));
        while (undo.size() > HISTORY) undo.removeLast();
        redo.clear();
    }

    /** Names of the steps Undo would take back, newest first. */
    public List<String> undoLabels() { return undo.stream().map(Step::label).toList(); }

    public String redoLabel() { return redo.isEmpty() ? null : redo.peek().label(); }

    /** Takes back the newest {@code steps} steps and returns the cells whose staged state changed (model coordinates). */
    public List<int[]> undo(int steps) {
        ChangeSet before = changes;
        for (int i = 0; i < steps && !undo.isEmpty(); i++) {
            Step step = undo.pop();
            redo.push(new Step(step.label(), changes));
            setChanges(step.changes());
        }
        return changedCells(before, changes);
    }

    /** Reapplies the newest undone step and returns the cells whose staged state changed. */
    public List<int[]> redo() {
        if (redo.isEmpty()) return List.of();
        ChangeSet before = changes;
        Step step = redo.pop();
        undo.push(new Step(step.label(), changes));
        setChanges(step.changes());
        return changedCells(before, changes);
    }

    public void clearHistory() { undo.clear(); redo.clear(); }

    /** Cells that differ between two staged states, where their rows are on the page now. */
    private List<int[]> changedCells(ChangeSet from, ChangeSet to) {
        Map<RowId, Integer> rows = new HashMap<>();
        for (int row = 0; row < rowCount(); row++) rows.put(id(row), row);
        java.util.Set<RowId> touched = new java.util.LinkedHashSet<>();
        touched.addAll(from.edits().keySet()); touched.addAll(to.edits().keySet());
        touched.addAll(from.inserts().keySet()); touched.addAll(to.inserts().keySet());
        touched.addAll(from.deletes()); touched.addAll(to.deletes());
        List<int[]> cells = new ArrayList<>();
        for (RowId id : touched) {
            Integer row = rows.get(id);
            if (row == null) continue;
            boolean wholeRow = from.isDeleted(id) != to.isDeleted(id) || !Objects.equals(from.inserts().get(id), to.inserts().get(id));
            for (int column = 0; column < columns.size(); column++)
                if (wholeRow || !Objects.equals(from.edit(id, column), to.edit(id, column))) cells.add(new int[]{row, column});
        }
        cells.sort(Comparator.<int[]>comparingInt(cell -> cell[0]).thenComparingInt(cell -> cell[1]));
        return cells;
    }

    /** Re-reads column metadata after the table's columns were loaded, and revalidates every staged cell. */
    public void refreshColumns() {
        resolveColumns();
        ChangeSet next = changes.withoutErrors();
        for (int row = 0; row < rowCount(); row++) {
            RowId id = id(row);
            for (int column = 0; column < columns.size(); column++) {
                if (!isNew(row) && next.edit(id, column) == null) continue;
                ColumnMetadata metadata = columnMetadata(column);
                if (isNew(row) && metadata != null && metadata.isAutoIncrement() && next.inserts().get(id).get(column).equals(new CellValue.Present(AUTO_TEXT)))
                    next = next.withInsertValue(id, column, CellValue.DEFAULT);
                CellValue value = isNew(row) ? next.inserts().get(id).get(column) : next.edit(id, column);
                next = next.withError(id, column, validate(metadata, value));
            }
        }
        setChanges(next);
    }

    /** The loaded primary key of a saved row, which identifies it in UPDATE and DELETE. */
    public Map<String, Object> originalKeys(int row, List<String> primaryKeys) {
        return RowIdentity.originalKeys(columns, objects(saved.get(row).values()), primaryKeys);
    }

    /** @throws IllegalStateException when a saved row was edited but the table has no primary key */
    public CommitPlan commitPlan(List<String> primaryKeys) {
        List<Map<String, Object>> inserts = new ArrayList<>();
        for (List<CellValue> values : changes.inserts().values()) {
            Map<String, Object> insert = new LinkedHashMap<>();
            for (int column = 0; column < columns.size(); column++) {
                CellValue value = values.get(column);
                if (value == CellValue.DEFAULT) continue;
                ColumnMetadata metadata = tableColumn.apply(column, columns.get(column));
                // Let the database generate the value.
                if (metadata != null && metadata.isAutoIncrement() && (value == CellValue.NULL || value.equals(new CellValue.Present(AUTO_TEXT)))) continue;
                insert.put(columns.get(column), convert(metadata, value));
            }
            inserts.add(java.util.Collections.unmodifiableMap(insert));
        }
        if (!changes.deletes().isEmpty() && primaryKeys.isEmpty())
            throw new IllegalStateException("Cannot delete records: Table has no primary key defined.");
        if (editCount() > 0 && primaryKeys.isEmpty())
            throw new IllegalStateException("Cannot update records: Table has no primary key defined.");
        List<DataService.RowUpdate> updates = new ArrayList<>();
        List<Map<String, Object>> deletes = new ArrayList<>();
        for (Row row : saved) {
            if (changes.isDeleted(row.id())) {
                deletes.add(RowIdentity.originalKeys(columns, objects(row.values()), primaryKeys));
                continue;
            }
            Map<Integer, CellValue> cells = changes.edits().get(row.id());
            if (cells == null) continue;
            Map<String, Object> values = new LinkedHashMap<>();
            cells.forEach((column, value) -> values.put(columns.get(column), convert(tableColumn.apply(column, columns.get(column)), value)));
            updates.add(new DataService.RowUpdate(values, RowIdentity.originalKeys(columns, objects(row.values()), primaryKeys)));
        }
        return new CommitPlan(List.copyOf(inserts), List.copyOf(updates), List.copyOf(deletes));
    }

    /** True when two forms of a cell would store the same database value. */
    public boolean sameValue(ColumnMetadata column, CellValue original, CellValue candidate) {
        Object before = original == null ? null : original.toObject(), after = candidate == null ? null : candidate.toObject();
        if (Objects.deepEquals(before, after)) return true;
        if (before == null || after == null) return false;
        if (column == null) return Objects.equals(String.valueOf(before), String.valueOf(after));
        try {
            Object beforeTyped = CellValueConverter.convert(dialect, column, before);
            Object afterTyped = CellValueConverter.convert(dialect, column, after);
            if (beforeTyped instanceof BigDecimal left && afterTyped instanceof BigDecimal right) return left.compareTo(right) == 0;
            return Objects.deepEquals(beforeTyped, afterTyped);
        } catch (IllegalArgumentException invalidValue) {
            // Preserve an uneditable legacy database value until the user actually changes it.
            return Objects.equals(String.valueOf(before), String.valueOf(after));
        }
    }

    /** Every row as Swing and export see it: NULL as null, DEFAULT as {@link RowDefaults.Value#USE_DEFAULT}. */
    public List<List<Object>> currentRows() {
        List<List<Object>> rows = new ArrayList<>();
        for (int row = 0; row < rowCount(); row++) rows.add(currentRow(row));
        return rows;
    }

    public List<Object> currentRow(int row) { return objects(currentValues(row)); }

    public TableDraftState.Draft captureDraft() {
        TableDraftState.Draft draft = TableDraftState.Draft.capture(columns, types, saved.stream().map(row -> objects(row.values())).toList(), currentRows());
        for (int row = 0; row < saved.size(); row++) if (isDeleted(row)) draft.deletedRows.add(row);
        return draft;
    }

    public void restoreDraft(TableDraftState.Draft draft) {
        load(draft.columns, draft.types, draft.originalValues());
        List<List<Object>> values = draft.values();
        ChangeSet next = changes;
        for (int row = 0; row < values.size(); row++) {
            List<CellValue> restored = values.get(row).stream().map(CellValue::of).toList();
            if (row >= saved.size()) {
                next = next.withInsert(newId(), restored);
                continue;
            }
            Row original = saved.get(row);
            if (draft.deletedRows.contains(row)) next = next.withDelete(original.id());
            for (int column = 0; column < columns.size(); column++)
                if (!sameValue(columnMetadata(column), original.values().get(column), restored.get(column)))
                    next = next.withEdit(original.id(), column, restored.get(column));
        }
        setChanges(next);
        // Validates the restored cells and migrates older drafts, which stored the automatic value as display text.
        refreshColumns();
    }

    private List<CellValue> currentValues(int row) {
        List<CellValue> values = new ArrayList<>();
        for (int column = 0; column < columns.size(); column++) values.add(value(row, column));
        return values;
    }

    private void resolveColumns() {
        List<ColumnMetadata> resolved = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            ColumnMetadata metadata = tableColumn.apply(i, columns.get(i));
            // A result column the table does not describe (an expression, say) edits as nullable text.
            if (metadata == null) metadata = new ColumnMetadata(columns.get(i), i < types.size() ? types.get(i) : "VARCHAR", java.sql.Types.VARCHAR, 0, 0, true, false, false, null);
            resolved.add(metadata);
        }
        columnMetadata = List.copyOf(resolved);
    }

    private void setChanges(ChangeSet next) {
        changes = next;
        newRows = List.copyOf(next.inserts().keySet());
    }

    private RowId newId() { return new RowId(nextId++); }
    private String validate(ColumnMetadata column, CellValue value) { return CellValueConverter.validate(dialect, column, value.toObject()); }
    private Object convert(ColumnMetadata column, CellValue value) { return CellValueConverter.convert(dialect, column, value.toObject()); }

    private static List<Object> objects(List<CellValue> values) {
        List<Object> objects = new ArrayList<>(values.size());
        for (CellValue value : values) objects.add(value.toObject());
        return objects;
    }
}
