package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.RowDefaults;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Arrays;

import static com.segfault03.ideadb.grid.SelectionAggregates.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class SelectionAggregatesTest {
    @Test
    void numbersSkipNullsTextAndDefaultsLikeSqlAggregates() {
        SelectionAggregates a = SelectionAggregates.of(Arrays.asList(new BigDecimal("1284.00"), new BigDecimal("19.99"), null,
                "shipped", RowDefaults.Value.USE_DEFAULT, 42L, new BigDecimal("19.99")));
        assertEquals("7", a.copyText(COUNT));
        assertEquals("1", a.copyText(NULL_COUNT));
        assertEquals("4", a.copyText(DISTINCT), "1284.00, 19.99, shipped, 42");
        assertEquals("1,365.98", a.text(SUM), "grouped at the widest scale");
        assertEquals("1365.98", a.copyText(SUM), "copied without grouping");
        assertEquals("341.50", a.text(AVERAGE), "four numbers, rounded to the column's scale");
        assertEquals("19.99", a.text(MIN));
        assertEquals("1,284.00", a.text(MAX));
    }

    @Test
    void integerAveragesKeepTwoPlaces() {
        assertEquals("1.50", SelectionAggregates.of(Arrays.asList(1, 2)).text(AVERAGE));
    }

    @Test
    void footerFallsBackWhenThePreferredAggregateDoesNotApply() {
        SelectionAggregates dates = SelectionAggregates.of(Arrays.asList(Timestamp.valueOf("2026-11-22 09:00:00"), null, Timestamp.valueOf("2026-11-12 09:00:00")));
        assertEquals("2026-11-12 09:00:00", dates.text(MIN));
        assertFalse(dates.applies(SUM));
        assertEquals("–", dates.text(SUM));
        assertEquals(new SelectionAggregates.Readout("Range", "2026-11-12 09:00:00 – 2026-11-22 09:00:00", "2026-11-12 09:00:00 – 2026-11-22 09:00:00"), dates.readout(SUM));
        assertEquals("Max", dates.readout(MAX).label());

        SelectionAggregates text = SelectionAggregates.of(Arrays.asList("placed", "shipped", "placed"));
        assertEquals(new SelectionAggregates.Readout("Distinct", "2", "2"), text.readout(AVERAGE));
        assertNull(text.copyText(MIN));
    }
}
