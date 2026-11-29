package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.RowDefaults;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GridFindTest {
    @Test
    void findMatchesShownTextButNeverNullOrDefault() {
        assertEquals(List.of(3, 8), GridFind.occurrences("AmeLia Olivia", "li", false));
        assertEquals(List.of(8), GridFind.occurrences("AmeLia Olivia", "li", true));
        assertTrue(GridFind.matches(new java.math.BigDecimal("240.50"), "0.5", false), "values match as the grid shows them");
        assertTrue(GridFind.matches(new byte[]{(byte) 0xCA, (byte) 0xFE}, "cafe", false));
        assertFalse(GridFind.matches(null, "null", false));
        assertFalse(GridFind.matches(RowDefaults.Value.USE_DEFAULT, "default", false));
    }

    @Test
    void quickFiltersAreNullSafeAndKeepExistingWhereGrouped() {
        assertEquals("status = 'x'", GridFind.quickFilter("status", "'x'", false, true));
        assertEquals("(status <> 'x' OR status IS NULL)", GridFind.quickFilter("status", "'x'", true, true));
        assertEquals("status <> 'x'", GridFind.quickFilter("status", "'x'", true, false));
        assertEquals("email IS NULL", GridFind.quickFilter("email", null, false, true));
        assertEquals("email IS NOT NULL", GridFind.quickFilter("email", null, true, true));
        assertEquals("(a = 1 OR b = 2) AND status = 'x'", GridFind.and(" a = 1 OR b = 2 ", "status = 'x'"));
        assertEquals("status = 'x'", GridFind.and("", "status = 'x'"));
    }

    @Test
    void searchAllEscapesWildcardsAndGroupsItsAlternatives() {
        String where = GridFind.searchAll(List.of("name", "email"), "50%_Off!", false, name -> "`" + name + "`", value -> "'" + value + "'");
        assertEquals("(LOWER(`name`) LIKE '%50!%!_off!!%' ESCAPE '!' OR LOWER(`email`) LIKE '%50!%!_off!!%' ESCAPE '!')", where);
        assertEquals("`name` LIKE '%Li%' ESCAPE '!'", GridFind.searchAll(List.of("name"), "Li", true, name -> "`" + name + "`", value -> "'" + value + "'"));
    }
}
