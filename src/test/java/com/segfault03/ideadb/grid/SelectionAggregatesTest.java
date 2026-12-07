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
    void integerAveragesKeepTwoPlacesAndDistinctComparesNumbersByValue() {
        assertEquals("1.50", SelectionAggregates.of(Arrays.asList(1, 2)).text(AVERAGE));
        assertEquals("1", SelectionAggregates.of(Arrays.asList(42L, new BigDecimal("42.00"), 42.0)).copyText(DISTINCT));
    }

    @Test
    void nonFiniteAndExtremeDoublesStayReadable() {
        SelectionAggregates a = SelectionAggregates.of(Arrays.asList(Double.NaN, Double.POSITIVE_INFINITY, 1e300, 1e-7));
        assertEquals("4", a.copyText(COUNT));
        assertEquals("1E300", a.text(MAX), "scientific, not 301 digits");
        assertEquals("0.00000010", a.text(MIN), "scale 8 from the double, under the cap");
        assertEquals("1E-12", SelectionAggregates.of(Arrays.asList(1e-12, 2e-12)).text(MIN), "past the cap: scientific");
        assertEquals("1E+300", a.copyText(MAX));
        assertTrue(a.text(AVERAGE).length() < 20, a.text(AVERAGE));
        assertFalse(SelectionAggregates.of(Arrays.asList(Double.NaN, Double.NEGATIVE_INFINITY)).applies(SUM), "NaN and infinities are not numbers");
    }

    @Test
    void largeIntegersStayExact() {
        SelectionAggregates ids = SelectionAggregates.of(Arrays.asList(1234567890123456L, 1234567890123457L));
        assertEquals("1,234,567,890,123,456", ids.text(MIN), "neighbouring ids must stay distinguishable");
        assertEquals("1,234,567,890,123,457", ids.text(MAX));
        assertEquals("18446744073709551614", SelectionAggregates.of(Arrays.asList(Long.MAX_VALUE, Long.MAX_VALUE)).copyText(SUM));
        assertEquals("18,446,744,073,709,551,614", SelectionAggregates.of(Arrays.asList(Long.MAX_VALUE, Long.MAX_VALUE)).text(SUM));
    }

    @Test
    void datesAndDateTimesShareATimelineButOtherKindsHaveNoMinOrMax() {
        SelectionAggregates local = SelectionAggregates.of(Arrays.asList(java.time.LocalDate.of(2026, 11, 20),
                java.time.LocalDateTime.of(2026, 11, 12, 9, 0), java.sql.Date.valueOf("2026-12-01")));
        assertEquals("2026-11-12T09:00", local.text(MIN));
        assertEquals("2026-12-01", local.text(MAX));
        SelectionAggregates mixed = SelectionAggregates.of(Arrays.asList(java.time.LocalDate.of(2026, 11, 20), java.time.LocalTime.of(9, 0)));
        assertFalse(mixed.applies(MIN));
        assertEquals("Distinct", mixed.readout(SUM).label());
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
