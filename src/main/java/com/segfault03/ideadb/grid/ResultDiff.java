package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.QueryResult;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Two results of a query, row against row. Rows are matched by the values of {@code key}; where values repeat, the first
 * is matched with the first and so on. Columns are matched by name, and one that only one result has is not a change.
 */
public final class ResultDiff {
    public enum Kind { SAME, CHANGED, ADDED, REMOVED }

    /** What a compared row holds, by {@link #columns()}: {@code before} is null for an added row, {@code now} for a removed one. */
    public record Row(Kind kind, List<Object> before, List<Object> now) {}

    /** Columns to match rows by; none means by position. */
    public record Key(List<String> columns) {
        public static final Key POSITION = new Key(List.of());
        @Override public String toString() { return columns.isEmpty() ? "Row number" : String.join(", ", columns); }
    }

    /** Stands for the cell of a column that the row's result does not have. */
    private static final Object ABSENT = new Object() { @Override public String toString() { return ""; } };

    private final List<String> columns = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final int[] beforeIndex, nowIndex;

    public ResultDiff(QueryResult before, QueryResult now, Key key) {
        List<String> old = names(before), current = names(now);
        for (int i = 0; i < current.size(); i++) columns.add(now.getColumnNames().get(i));
        List<String> all = new ArrayList<>(current);
        for (int i = 0; i < old.size(); i++) if (!current.contains(old.get(i))) { all.add(old.get(i)); columns.add(before.getColumnNames().get(i)); }
        beforeIndex = all.stream().mapToInt(old::indexOf).toArray();
        nowIndex = all.stream().mapToInt(current::indexOf).toArray();
        int[] by = key.columns().stream().mapToInt(name -> all.indexOf(name.toLowerCase(java.util.Locale.ROOT))).toArray();

        Map<Object, Deque<List<Object>>> waiting = new LinkedHashMap<>();
        for (int i = 0; i < before.getRows().size(); i++) {
            List<Object> row = aligned(before.getRows().get(i), beforeIndex);
            waiting.computeIfAbsent(key(row, by, i), ignored -> new ArrayDeque<>()).add(row);
        }
        for (int i = 0; i < now.getRows().size(); i++) {
            List<Object> row = aligned(now.getRows().get(i), nowIndex);
            Deque<List<Object>> matches = waiting.get(key(row, by, i));
            List<Object> was = matches == null ? null : matches.poll();
            rows.add(new Row(was == null ? Kind.ADDED : same(was, row) ? Kind.SAME : Kind.CHANGED, was, row));
        }
        for (Deque<List<Object>> left : waiting.values()) for (List<Object> row : left) rows.add(new Row(Kind.REMOVED, row, null));
    }

    /**
     * The ways rows of the two can be matched, the best first: the primary key when both have the same, then columns whose
     * values do not repeat, then the others, then the position.
     */
    public static List<Key> keys(QueryResult before, QueryResult now) {
        List<Key> keys = new ArrayList<>(), repeating = new ArrayList<>();
        List<String> old = names(before), current = names(now);
        Key primary = primaryKey(now);
        if (!primary.columns().isEmpty() && lower(primary).equals(lower(primaryKey(before)))) keys.add(primary);
        for (int i = 0; i < current.size(); i++) {
            int was = old.indexOf(current.get(i));
            Key key = new Key(List.of(now.getColumnNames().get(i)));
            if (was < 0 || keys.contains(key) || current.indexOf(current.get(i)) != i) continue;
            (repeats(before, was) || repeats(now, i) ? repeating : keys).add(key);
        }
        // Repeating values still match rows better than the position only when someone picks the column.
        keys.addAll(keys.isEmpty() ? List.of(Key.POSITION) : List.of());
        keys.addAll(repeating);
        if (!keys.contains(Key.POSITION)) keys.add(Key.POSITION);
        return keys;
    }

    public List<String> columns() { return columns; }
    public List<Row> rows() { return rows; }
    public long count(Kind kind) { return rows.stream().filter(row -> row.kind() == kind).count(); }

    /** Whether a cell of a changed row is one that changed. */
    public boolean changed(Row row, int column) {
        return row.kind() == Kind.CHANGED && beforeIndex[column] >= 0 && nowIndex[column] >= 0 && !same(row.before().get(column), row.now().get(column));
    }

    /** The newer value of a cell, or the older one where the newer result has no such row or column. */
    public Object value(Row row, int column) {
        return row.now() == null || nowIndex[column] < 0 && row.before() != null ? row.before().get(column) : row.now().get(column);
    }

    private static Key primaryKey(QueryResult result) {
        return new Key(new TreeSet<>(result.getPrimaryKeyColumns()).stream().map(result.getColumnNames()::get).toList());
    }

    private static List<String> lower(Key key) { return key.columns().stream().map(name -> name.toLowerCase(java.util.Locale.ROOT)).toList(); }

    /** Column names in lower case; one that repeats gets its place among its equals, so each is found once. */
    private static List<String> names(QueryResult result) {
        List<String> names = new ArrayList<>();
        for (String column : result.getColumnNames()) {
            String name = column.toLowerCase(java.util.Locale.ROOT), unique = name;
            for (int i = 2; names.contains(unique); i++) unique = name + '\0' + i;
            names.add(unique);
        }
        return names;
    }

    private static boolean repeats(QueryResult result, int column) {
        Set<Object> seen = new java.util.HashSet<>();
        for (List<Object> row : result.getRows()) if (!seen.add(comparable(row.get(column)))) return true;
        return false;
    }

    private static List<Object> aligned(List<Object> row, int[] index) {
        List<Object> aligned = new ArrayList<>(index.length);
        for (int i : index) aligned.add(i < 0 ? ABSENT : row.get(i));
        return aligned;
    }

    private static Object key(List<Object> row, int[] by, int position) {
        if (by.length == 0) return position;
        List<Object> key = new ArrayList<>(by.length);
        for (int column : by) key.add(comparable(row.get(column)));
        return key;
    }

    private static boolean same(List<Object> before, List<Object> now) {
        for (int i = 0; i < before.size(); i++)
            if (before.get(i) != ABSENT && now.get(i) != ABSENT && !same(before.get(i), now.get(i))) return false;
        return true;
    }

    private static boolean same(Object before, Object now) { return Objects.equals(comparable(before), comparable(now)); }

    /** Numbers by value (1.50 is 1.5, and 1 as INT is 1 as BIGINT) and bytes by content. */
    private static Object comparable(Object value) {
        if (value instanceof byte[] bytes) return java.nio.ByteBuffer.wrap(bytes);
        if (value instanceof Number number) {
            try { return new BigDecimal(number.toString()).stripTrailingZeros(); }
            catch (NumberFormatException notFinite) { return value; }
        }
        return value;
    }
}
