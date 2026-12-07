package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.sql.completion.SqlIdentifiers;
import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The ORDER BY clause as sort keys, which the column headers show and change. The clause stays the one source of
 * truth: headers read it with {@link #parse} and write it with {@link #format}.
 */
public final class SortOrder {
    public record Key(String column, boolean ascending) {}

    // One key: a quoted or bare identifier, then an optional direction.
    private static final Pattern KEY = Pattern.compile(
            "\\s*(?:`((?:[^`]|``)+)`|\"((?:[^\"]|\"\")+)\"|\\[([^\\]]+)]|([A-Za-z_][A-Za-z0-9_$]*))(?:\\s+(ASC|DESC))?\\s*",
            Pattern.CASE_INSENSITIVE);

    private SortOrder() {}

    /**
     * The keys of a clause that only lists columns of this page, matched without regard to case; an empty list for a
     * blank clause; null for anything else (an expression, NULLS FIRST, an unknown column), which headers do not show.
     */
    public static List<Key> parse(String clause, List<String> columns) {
        if (clause == null || clause.isBlank()) return List.of();
        List<Key> keys = new ArrayList<>();
        for (String part : clause.split(",", -1)) {
            Matcher match = KEY.matcher(part);
            if (!match.matches()) return null;
            String name = match.group(1) != null ? match.group(1).replace("``", "`")
                    : match.group(2) != null ? match.group(2).replace("\"\"", "\"")
                    : match.group(3) != null ? match.group(3) : match.group(4);
            String column = columns.stream().filter(candidate -> candidate.equalsIgnoreCase(name)).findFirst().orElse(null);
            if (column == null || keys.stream().anyMatch(key -> key.column().equals(column))) return null;
            keys.add(new Key(column, match.group(5) == null || match.group(5).toUpperCase(Locale.ROOT).equals("ASC")));
        }
        return List.copyOf(keys);
    }

    public static String format(List<Key> keys, SqlDialectProfile dialect) {
        List<String> parts = new ArrayList<>();
        for (Key key : keys) parts.add(SqlIdentifiers.forInsertion(key.column(), dialect) + (key.ascending() ? " ASC" : " DESC"));
        return String.join(", ", parts);
    }

    /**
     * A click on a column's sort marker. Each column cycles ascending, descending, unsorted. A plain click sorts by
     * that column alone; with {@code add} (Alt) the column joins the existing keys, or changes in place if it is one.
     */
    public static List<Key> click(List<Key> keys, String column, boolean add) {
        int index = indexOf(keys, column);
        Key next = index < 0 ? new Key(column, true) : keys.get(index).ascending() ? new Key(column, false) : null;
        if (!add) return next == null ? List.of() : List.of(next);
        List<Key> changed = new ArrayList<>(keys);
        if (index < 0) changed.add(next);
        else if (next == null) changed.remove(index);
        else changed.set(index, next);
        return List.copyOf(changed);
    }

    /** Sets a column's direction, sorting by it alone or, with {@code add}, as the next key. */
    public static List<Key> set(List<Key> keys, String column, boolean ascending, boolean add) {
        if (!add) return List.of(new Key(column, ascending));
        List<Key> changed = new ArrayList<>(keys);
        int index = indexOf(keys, column);
        if (index < 0) changed.add(new Key(column, ascending)); else changed.set(index, new Key(column, ascending));
        return List.copyOf(changed);
    }

    public static int indexOf(List<Key> keys, String column) {
        for (int i = 0; i < keys.size(); i++) if (keys.get(i).column().equals(column)) return i;
        return -1;
    }
}
