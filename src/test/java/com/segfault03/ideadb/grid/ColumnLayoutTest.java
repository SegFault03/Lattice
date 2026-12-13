package com.segfault03.ideadb.grid;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ColumnLayoutTest {
    private static final List<String> COLUMNS = List.of("id", "name", "email", "phone", "status");

    @Test
    void aRememberedLayoutSurvivesASchemaChange() {
        ColumnLayout saved = ColumnLayout.natural(COLUMNS).pin("name").hide(List.of("phone")).withWidth("email", 240);
        ColumnLayout next = saved.reconcile(List.of("id", "name", "email", "status", "created_at"));
        assertEquals(List.of("name", "id", "email", "status", "created_at"), next.order(), "dropped phone, new column last");
        assertEquals(Set.of(), next.hidden());
        assertEquals(Set.of("name"), next.pinned());
        assertEquals(Map.of("email", 240), next.widths());
    }

    @Test
    void pinnedColumnsLeadAndMovesStayOnTheirSideOfTheEdge() {
        ColumnLayout layout = ColumnLayout.natural(COLUMNS).pin("email").pin("id");
        assertEquals(List.of("email", "id", "name", "phone", "status"), layout.shown());
        assertEquals(2, layout.pinnedShown());
        assertEquals(List.of("email", "id", "status", "name", "phone"), layout.move("status", 0).shown(), "a scrolling column stops at the edge");
        assertEquals(List.of("id", "email", "name", "phone", "status"), layout.move("email", 4).shown(), "a pinned column stays pinned");
        assertEquals(List.of("id", "email", "name", "phone", "status"), layout.unpin("email").shown(), "unpinned becomes the first scrolling column");
        assertEquals(Set.of("id"), layout.unpin("email").pinned());
    }

    @Test
    void hiddenColumnsKeepTheirPlaceAndTheLastShownColumnStays() {
        ColumnLayout layout = ColumnLayout.natural(COLUMNS).hide(List.of("email"));
        ColumnLayout moved = layout.move("status", 1);
        assertEquals(List.of("id", "status", "email", "name", "phone"), moved.order());
        assertEquals(List.of("id", "status", "email", "name", "phone"), moved.show(List.of("email")).shown());
        ColumnLayout most = ColumnLayout.natural(COLUMNS).hide(List.of("id", "name", "email", "phone"));
        assertSame(most, most.hide(List.of("status")), "hiding every column is refused");
    }

    @Test
    void theFreezeGripPinsTheLeadingShownColumnsAndLeavesOneToScroll() {
        ColumnLayout layout = ColumnLayout.natural(COLUMNS).hide(List.of("name"));
        ColumnLayout pinned = layout.pinFirst(2);
        assertEquals(Set.of("id", "email"), pinned.pinned());
        assertEquals(List.of("id", "email", "phone", "status"), pinned.shown());
        assertEquals(3, layout.pinFirst(9).pinnedShown());
        assertEquals(Set.of(), pinned.pinFirst(0).pinned());
        assertTrue(pinned.pinFirst(0).showAll().isNatural(List.of("id", "email", "name", "phone", "status")));
    }
}
