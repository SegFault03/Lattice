package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.TruncatedValue;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * Text matching for the grid's find bar and the WHERE conditions that find and quick filter write. Find compares the
 * text a cell shows; NULL and DEFAULT show markers, not values, so they never match.
 */
public final class GridFind {
    private static final HexFormat HEX = HexFormat.of();

    private GridFind() {}

    /** The text find searches in a cell, or null for NULL and DEFAULT. */
    public static String text(Object value) {
        if (value == null || value == RowDefaults.Value.USE_DEFAULT) return null;
        if (value instanceof TruncatedValue cut) return text(cut.preview());
        if (value instanceof byte[] bytes) return "0x" + HEX.formatHex(bytes);
        return String.valueOf(value);
    }

    /** Start offsets of each non-overlapping occurrence of {@code query} in {@code text}. */
    public static List<Integer> occurrences(String text, String query, boolean matchCase) {
        List<Integer> found = new ArrayList<>();
        if (text == null || query == null || query.isEmpty()) return found;
        String haystack = matchCase ? text : text.toLowerCase(Locale.ROOT), needle = matchCase ? query : query.toLowerCase(Locale.ROOT);
        // Lower-casing can change a string's length (for example the Turkish dotted I); then offsets would not map back.
        if (haystack.length() != text.length() || needle.length() != query.length()) { haystack = text; needle = query; }
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length())) found.add(at);
        return found;
    }

    public static boolean matches(Object value, String query, boolean matchCase) {
        return !occurrences(text(value), query, matchCase).isEmpty();
    }

    /**
     * A WHERE condition that finds {@code query} in any of {@code columns} (text columns), escaping LIKE wildcards with
     * {@code !}. Without match case both sides are lower-cased, since LIKE's case rules differ between databases.
     */
    public static String searchAll(List<String> columns, String query, boolean matchCase,
                                   UnaryOperator<String> identifier, UnaryOperator<String> literal) {
        String pattern = "%" + query.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        String value = literal.apply(matchCase ? pattern : pattern.toLowerCase(Locale.ROOT));
        List<String> parts = new ArrayList<>();
        for (String column : columns) {
            String name = identifier.apply(column);
            parts.add((matchCase ? name : "LOWER(" + name + ")") + " LIKE " + value + " ESCAPE '!'");
        }
        return parts.size() == 1 ? parts.getFirst() : "(" + String.join(" OR ", parts) + ")";
    }

    /**
     * The quick filter for one cell: {@code literal} null means the cell is NULL. Exclude keeps NULL rows of a nullable
     * column, which {@code <>} alone would drop.
     */
    public static String quickFilter(String identifier, String literal, boolean exclude, boolean nullable) {
        if (literal == null) return identifier + (exclude ? " IS NOT NULL" : " IS NULL");
        if (!exclude) return identifier + " = " + literal;
        return nullable ? "(" + identifier + " <> " + literal + " OR " + identifier + " IS NULL)" : identifier + " <> " + literal;
    }

    /** Adds {@code condition} to the WHERE text with AND; existing text is parenthesised so its ORs stay grouped. */
    public static String and(String existing, String condition) {
        String current = existing == null ? "" : existing.strip();
        return current.isEmpty() ? condition : "(" + current + ") AND " + condition;
    }
}
