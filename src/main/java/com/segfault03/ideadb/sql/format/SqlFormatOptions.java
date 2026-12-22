package com.segfault03.ideadb.sql.format;

import org.jetbrains.annotations.NotNull;

/**
 * How SQL is laid out.
 *
 * @param base     what every line starts with: the indentation of the string the SQL sits in, empty for a file
 * @param fragment whether the text is part of a string, whose edges belong to the code around it
 */
public record SqlFormatOptions(@NotNull Layout layout, @NotNull KeywordCase keywords, int indent, boolean tabs, int width,
                               boolean keepOneLine, @NotNull String base, boolean fragment) {
    public enum Layout {
        /** Every clause starts a line, and what does not fit the width opens up. */
        CLAUSES,
        /** Line breaks stay as written; indentation and spacing are put right. */
        KEEP_LINES,
        /** Line breaks and indentation stay as written; only the spacing inside a line is put right. */
        SPACING
    }

    public enum KeywordCase {
        UPPER("UPPER CASE"), LOWER("lower case"), AS_WRITTEN("As written");

        private final String label;
        KeywordCase(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    /** The same style for the SQL of a string. */
    public @NotNull SqlFormatOptions inString(@NotNull Layout layout, @NotNull String base) {
        return new SqlFormatOptions(layout, keywords, indent, tabs, Math.max(40, width - base.length()), keepOneLine, base, true);
    }

    public @NotNull SqlFormatOptions withKeywords(@NotNull KeywordCase keywords) {
        return new SqlFormatOptions(layout, keywords, indent, tabs, width, keepOneLine, base, fragment);
    }
}
