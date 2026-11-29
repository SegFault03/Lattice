package com.segfault03.ideadb.grid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Staged changes over a page of rows: edited cells of saved rows, new rows in the order they were added, saved rows
 * marked for deletion, and the validation error of each staged cell. Immutable; every change returns a new set, so a
 * list of them is an undo history.
 */
public final class ChangeSet {
    public static final ChangeSet EMPTY = new ChangeSet(Map.of(), Map.of(), Map.of(), Set.of());

    public record Cell(RowId row, int column) {}

    private final Map<RowId, Map<Integer, CellValue>> edits;
    private final Map<RowId, List<CellValue>> inserts;
    private final Map<Cell, String> errors;
    private final Set<RowId> deletes;

    private ChangeSet(Map<RowId, Map<Integer, CellValue>> edits, Map<RowId, List<CellValue>> inserts, Map<Cell, String> errors, Set<RowId> deletes) {
        this.edits = edits;
        this.inserts = inserts;
        this.errors = errors;
        this.deletes = deletes;
    }

    /** Stages {@code value} for a saved row's cell. */
    public ChangeSet withEdit(RowId row, int column, CellValue value) {
        Map<RowId, Map<Integer, CellValue>> next = copy(edits);
        Map<Integer, CellValue> cells = new LinkedHashMap<>(next.getOrDefault(row, Map.of()));
        cells.put(column, Objects.requireNonNull(value));
        next.put(row, Collections.unmodifiableMap(cells));
        return new ChangeSet(Collections.unmodifiableMap(next), inserts, errors, deletes);
    }

    /** Drops a saved row's staged cell, as when it is edited back to its loaded value. */
    public ChangeSet withoutEdit(RowId row, int column) {
        Map<Integer, CellValue> cells = edits.get(row);
        if (cells == null || !cells.containsKey(column)) return this;
        Map<RowId, Map<Integer, CellValue>> next = copy(edits);
        Map<Integer, CellValue> remaining = new LinkedHashMap<>(cells);
        remaining.remove(column);
        if (remaining.isEmpty()) next.remove(row); else next.put(row, Collections.unmodifiableMap(remaining));
        return new ChangeSet(Collections.unmodifiableMap(next), inserts, errors, deletes);
    }

    /** Adds a new row after the existing new rows. */
    public ChangeSet withInsert(RowId row, List<CellValue> values) {
        if (inserts.containsKey(row)) throw new IllegalArgumentException("Row already inserted: " + row);
        Map<RowId, List<CellValue>> next = copy(inserts);
        next.put(row, List.copyOf(values));
        return new ChangeSet(edits, Collections.unmodifiableMap(next), errors, deletes);
    }

    /** Changes one cell of a new row. */
    public ChangeSet withInsertValue(RowId row, int column, CellValue value) {
        List<CellValue> values = inserts.get(row);
        if (values == null) throw new IllegalArgumentException("Not a new row: " + row);
        List<CellValue> changed = new ArrayList<>(values);
        changed.set(column, Objects.requireNonNull(value));
        Map<RowId, List<CellValue>> next = copy(inserts);
        next.put(row, List.copyOf(changed));
        return new ChangeSet(edits, Collections.unmodifiableMap(next), errors, deletes);
    }

    /** Marks a saved row for deletion; its staged edits stay, so unmarking it restores them. */
    public ChangeSet withDelete(RowId row) {
        if (inserts.containsKey(row)) throw new IllegalArgumentException("A new row is removed, not deleted: " + row);
        if (deletes.contains(row)) return this;
        Set<RowId> next = new LinkedHashSet<>(deletes);
        next.add(row);
        return new ChangeSet(edits, inserts, errors, Collections.unmodifiableSet(next));
    }

    public ChangeSet withoutDelete(RowId row) {
        if (!deletes.contains(row)) return this;
        Set<RowId> next = new LinkedHashSet<>(deletes);
        next.remove(row);
        return new ChangeSet(edits, inserts, errors, Collections.unmodifiableSet(next));
    }

    /** Forgets everything staged for {@code row}: its edits, its insert, its deletion and its errors. */
    public ChangeSet withoutRow(RowId row) {
        if (!edits.containsKey(row) && !inserts.containsKey(row) && !deletes.contains(row)
                && errors.keySet().stream().noneMatch(cell -> cell.row().equals(row))) return this;
        Map<RowId, Map<Integer, CellValue>> nextEdits = copy(edits);
        nextEdits.remove(row);
        Map<RowId, List<CellValue>> nextInserts = copy(inserts);
        nextInserts.remove(row);
        Map<Cell, String> nextErrors = copy(errors);
        nextErrors.keySet().removeIf(cell -> cell.row().equals(row));
        Set<RowId> nextDeletes = new LinkedHashSet<>(deletes);
        nextDeletes.remove(row);
        return new ChangeSet(Collections.unmodifiableMap(nextEdits), Collections.unmodifiableMap(nextInserts), Collections.unmodifiableMap(nextErrors),
                Collections.unmodifiableSet(nextDeletes));
    }

    /** Records a cell's validation error, or clears it when {@code message} is null. */
    public ChangeSet withError(RowId row, int column, String message) {
        Cell cell = new Cell(row, column);
        if (Objects.equals(errors.get(cell), message)) return this;
        Map<Cell, String> next = copy(errors);
        if (message == null) next.remove(cell); else next.put(cell, message);
        return new ChangeSet(edits, inserts, Collections.unmodifiableMap(next), deletes);
    }

    public ChangeSet withoutErrors() { return errors.isEmpty() ? this : new ChangeSet(edits, inserts, Map.of(), deletes); }

    /** The staged value of a saved row's cell, or null when the cell is unchanged. */
    public CellValue edit(RowId row, int column) {
        Map<Integer, CellValue> cells = edits.get(row);
        return cells == null ? null : cells.get(column);
    }

    /** Saved rows with staged cells, by column index. */
    public Map<RowId, Map<Integer, CellValue>> edits() { return edits; }

    /** New rows in the order they were added. */
    public Map<RowId, List<CellValue>> inserts() { return inserts; }

    public Map<Cell, String> errors() { return errors; }

    /** Saved rows marked for deletion, in the order they were marked. */
    public Set<RowId> deletes() { return deletes; }

    public boolean isDeleted(RowId row) { return deletes.contains(row); }

    public String error(RowId row, int column) { return errors.get(new Cell(row, column)); }

    public boolean isEmpty() { return edits.isEmpty() && inserts.isEmpty() && deletes.isEmpty(); }

    private static <K, V> Map<K, V> copy(Map<K, V> map) { return new LinkedHashMap<>(map); }

    /** Same staged edits, inserts and deletes; errors follow from those, so they are not compared. */
    @Override public boolean equals(Object other) {
        return other instanceof ChangeSet set && edits.equals(set.edits) && inserts.equals(set.inserts) && deletes.equals(set.deletes);
    }

    @Override public int hashCode() { return java.util.Objects.hash(edits, inserts, deletes); }
}
