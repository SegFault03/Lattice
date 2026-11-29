package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SortOrderTest {
    private static final List<String> COLUMNS = List.of("id", "name", "Order Date", "status");
    private static final SortOrder.Key NAME_UP = new SortOrder.Key("name", true), NAME_DOWN = new SortOrder.Key("name", false),
            STATUS_UP = new SortOrder.Key("status", true);

    @Test
    void parsesPlainColumnListsInEveryQuoteStyle() {
        assertEquals(List.of(), SortOrder.parse("  ", COLUMNS));
        assertEquals(List.of(NAME_UP, new SortOrder.Key("Order Date", false), STATUS_UP),
                SortOrder.parse("NAME, `Order Date` desc, \"status\" ASC", COLUMNS));
        assertEquals(List.of(new SortOrder.Key("Order Date", true)), SortOrder.parse("[Order Date]", COLUMNS));
    }

    @Test
    void anythingElseIsNotShownInTheHeaders() {
        for (String clause : List.of("LOWER(name)", "name NULLS FIRST", "missing", "name, name DESC", "name,", "2"))
            assertNull(SortOrder.parse(clause, COLUMNS), clause);
    }

    @Test
    void plainClickSortsByTheColumnAloneAndCycles() {
        List<SortOrder.Key> keys = SortOrder.click(List.of(STATUS_UP), "name", false);
        assertEquals(List.of(NAME_UP), keys);
        assertEquals(List.of(NAME_DOWN), SortOrder.click(keys, "name", false));
        assertEquals(List.of(), SortOrder.click(List.of(NAME_DOWN), "name", false));
    }

    @Test
    void altClickAddsFlipsAndRemovesInPlace() {
        List<SortOrder.Key> keys = SortOrder.click(List.of(NAME_UP), "status", true);
        assertEquals(List.of(NAME_UP, STATUS_UP), keys);
        assertEquals(List.of(NAME_DOWN, STATUS_UP), SortOrder.click(keys, "name", true));
        assertEquals(List.of(STATUS_UP), SortOrder.click(List.of(NAME_DOWN, STATUS_UP), "name", true));
    }

    @Test
    void formatRoundTripsThroughParse() {
        List<SortOrder.Key> keys = List.of(new SortOrder.Key("Order Date", false), NAME_UP);
        for (DatabaseType type : DatabaseType.values()) {
            String clause = SortOrder.format(keys, SqlDialects.of(type));
            assertEquals(keys, SortOrder.parse(clause, COLUMNS), type + ": " + clause);
        }
    }
}
