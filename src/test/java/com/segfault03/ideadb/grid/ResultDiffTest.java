package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.QueryResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static com.segfault03.ideadb.grid.ResultDiff.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class ResultDiffTest {
    private static QueryResult result(List<String> columns, Object[]... rows) {
        return QueryResult.forResultSet(columns, columns.stream().map(column -> "VARCHAR").toList(), Arrays.stream(rows).map(Arrays::asList).toList(), 1);
    }
    private static Object[] row(Object... values) { return values; }
    private static List<ResultDiff.Kind> kinds(ResultDiff diff) { return diff.rows().stream().map(ResultDiff.Row::kind).toList(); }

    @Test void rowsAreMatchedByKeyAndComparedByValue() {
        var before = result(List.of("ID", "OWED", "NOTE"), row(1, new BigDecimal("5.00"), null), row(2, 7, "x"), row(3, 1, new byte[]{1}), row(4, 0, "gone"));
        var now = result(List.of("ID", "OWED", "NOTE"), row(3L, 1L, new byte[]{1}), row(2, 7, null), row(5, 9, "new"), row(1, new BigDecimal("5.0"), null));
        var diff = new ResultDiff(before, now, new ResultDiff.Key(List.of("ID")));
        assertEquals(List.of(SAME, CHANGED, ADDED, SAME, REMOVED), kinds(diff));
        assertFalse(diff.changed(diff.rows().get(1), 1));
        assertTrue(diff.changed(diff.rows().get(1), 2));
    }

    @Test void repeatedKeysPairUpInOrder() {
        var before = result(List.of("STATUS", "N"), row("a", 1), row("a", 2), row("b", 3));
        var now = result(List.of("STATUS", "N"), row("a", 1), row("a", 5));
        assertEquals(List.of(SAME, CHANGED, REMOVED), kinds(new ResultDiff(before, now, new ResultDiff.Key(List.of("STATUS")))));
        assertEquals(List.of(new ResultDiff.Key(List.of("N")), new ResultDiff.Key(List.of("STATUS")), ResultDiff.Key.POSITION), ResultDiff.keys(before, now));
    }

    @Test void aColumnOnlyOneResultHasIsShownButNotAChange() {
        var before = result(List.of("id", "old"), row(1, "x")).withPrimaryKeyColumns(Set.of(0));
        var now = result(List.of("NEW", "ID"), row("y", 1)).withPrimaryKeyColumns(Set.of(1));
        var key = ResultDiff.keys(before, now).getFirst();
        assertEquals(List.of("ID"), key.columns());
        var diff = new ResultDiff(before, now, key);
        assertEquals(List.of("NEW", "ID", "old"), diff.columns());
        assertEquals(List.of(SAME), kinds(diff));
    }
}
