package com.segfault03.ideadb.grid;

import java.util.List;

/** The WHERE text and labels of a jump along a foreign key, written as the user would type them. */
public final class ForeignKeyJump {
    private ForeignKeyJump() {}

    /** {@code column = literal} for one value, {@code column IN (…)} for several; {@code literals} are distinct and non-empty. */
    public static String condition(String quotedColumn, List<String> literals) {
        if (literals.isEmpty()) throw new IllegalArgumentException("No values to go to");
        return literals.size() == 1 ? quotedColumn + " = " + literals.getFirst() : quotedColumn + " IN (" + String.join(", ", literals) + ")";
    }

    /** A row as the footer and menus name it: its table and key values ("orders 5012"), or its row number without a key. */
    public static String row(String table, List<String> keyValues, int rowNumber) {
        return keyValues.isEmpty() ? table + " row " + rowNumber : table + " " + String.join(", ", keyValues);
    }

    /** The target as the menu names it: {@code customers · id = 1005}, or {@code customers · id in 2 values}. */
    public static String target(String table, String column, List<String> shownValues) {
        return table + " · " + column + (shownValues.size() == 1 ? " = " + shownValues.getFirst() : " in " + shownValues.size() + " values");
    }
}
