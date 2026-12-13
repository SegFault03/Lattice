package com.segfault03.ideadb.grid;

import java.util.*;

/**
 * How a table's columns are shown: their order, which are hidden, which are pinned at the left edge, and remembered
 * widths. A view setting only: the query, the model and commits always use every column. Pinned columns come first in
 * {@link #order()}; a hidden column keeps its place in the order and its pin, so showing it puts it back where it was.
 */
public record ColumnLayout(List<String> order, Set<String> hidden, Set<String> pinned, Map<String, Integer> widths) {
    public ColumnLayout {
        order = List.copyOf(order);
        hidden = Collections.unmodifiableSet(new LinkedHashSet<>(hidden));
        pinned = Collections.unmodifiableSet(new LinkedHashSet<>(pinned));
        widths = Collections.unmodifiableMap(new LinkedHashMap<>(widths));
    }

    public static ColumnLayout natural(List<String> columns) { return new ColumnLayout(columns, Set.of(), Set.of(), Map.of()); }

    /**
     * This layout over the table's current {@code columns}: known columns keep their place, hidden state, pin and width;
     * new columns join the end of the scrolling part; dropped columns are forgotten.
     */
    public ColumnLayout reconcile(List<String> columns) {
        Set<String> present = new LinkedHashSet<>(columns);
        List<String> kept = new ArrayList<>(order.stream().filter(present::contains).toList());
        for (String column : columns) if (!kept.contains(column)) kept.add(column);
        Map<String, Integer> keptWidths = new LinkedHashMap<>(widths);
        keptWidths.keySet().retainAll(present);
        return normalized(kept, retain(hidden, present), retain(pinned, present), keptWidths);
    }

    /** Shown columns in order; pinned ones first. */
    public List<String> shown() { return order.stream().filter(column -> !hidden.contains(column)).toList(); }

    /** The number of shown columns at the left edge that stay in view while the grid scrolls. */
    public int pinnedShown() { return (int) shown().stream().filter(pinned::contains).count(); }

    public boolean isNatural(List<String> columns) { return order.equals(columns) && hidden.isEmpty() && pinned.isEmpty() && widths.isEmpty(); }

    /** Hides {@code columns}; refused (unchanged) when nothing would be left to show. */
    public ColumnLayout hide(Collection<String> columns) {
        Set<String> next = new LinkedHashSet<>(hidden);
        next.addAll(columns);
        next.retainAll(order);
        if (next.size() >= order.size()) return this;
        return new ColumnLayout(order, next, pinned, widths);
    }

    public ColumnLayout show(Collection<String> columns) {
        Set<String> next = new LinkedHashSet<>(hidden);
        next.removeAll(columns);
        return new ColumnLayout(order, next, pinned, widths);
    }

    public ColumnLayout showAll() { return new ColumnLayout(order, Set.of(), pinned, widths); }

    /** Pins {@code column} after the columns already pinned. */
    public ColumnLayout pin(String column) {
        if (!order.contains(column) || pinned.contains(column)) return this;
        Set<String> next = new LinkedHashSet<>(pinned);
        next.add(column);
        List<String> moved = new ArrayList<>(order);
        moved.remove(column);
        moved.add((int) moved.stream().filter(pinned::contains).count(), column);
        return normalized(moved, hidden, next, widths);
    }

    /** Unpins {@code column}; it becomes the first scrolling column. */
    public ColumnLayout unpin(String column) {
        if (!pinned.contains(column)) return this;
        Set<String> next = new LinkedHashSet<>(pinned);
        next.remove(column);
        List<String> moved = new ArrayList<>(order);
        moved.remove(column);
        moved.add((int) moved.stream().filter(next::contains).count(), column);
        return normalized(moved, hidden, next, widths);
    }

    /** Pins exactly the first {@code count} shown columns (the freeze grip); hidden pinned columns stay pinned. */
    public ColumnLayout pinFirst(int count) {
        List<String> shown = shown();
        int target = Math.max(0, Math.min(count, shown.size() - 1));
        Set<String> next = new LinkedHashSet<>();
        for (String column : pinned) if (hidden.contains(column)) next.add(column);
        next.addAll(shown.subList(0, target));
        return normalized(order, hidden, next, widths);
    }

    /**
     * Moves {@code column} to {@code shownIndex} among the shown columns. A move never crosses the pinned edge: a pinned
     * column stays among the pinned ones and a scrolling column among the scrolling ones.
     */
    public ColumnLayout move(String column, int shownIndex) {
        List<String> shown = shown();
        int from = shown.indexOf(column);
        if (from < 0) return this;
        int pins = pinnedShown();
        boolean isPinned = pinned.contains(column);
        int to = isPinned ? Math.max(0, Math.min(shownIndex, pins - 1)) : Math.max(pins, Math.min(shownIndex, shown.size() - 1));
        if (to == from) return this;
        List<String> reordered = new ArrayList<>(shown);
        reordered.remove(from);
        reordered.add(to, column);
        // Shown columns take the shown slots in their new order; hidden columns keep their slots.
        Iterator<String> next = reordered.iterator();
        List<String> merged = order.stream().map(name -> hidden.contains(name) ? name : next.next()).toList();
        return normalized(merged, hidden, pinned, widths);
    }

    /** The order the shown columns now have on screen (a header drag), with the pinned edge kept. */
    public ColumnLayout withShownOrder(List<String> shownOrder) {
        ColumnLayout next = this;
        for (int i = 0; i < shownOrder.size(); i++) next = next.move(shownOrder.get(i), i);
        return next;
    }

    public ColumnLayout withWidth(String column, int width) {
        Map<String, Integer> next = new LinkedHashMap<>(widths);
        next.put(column, width);
        return new ColumnLayout(order, hidden, pinned, next);
    }

    private static ColumnLayout normalized(List<String> order, Set<String> hidden, Set<String> pinned, Map<String, Integer> widths) {
        List<String> sorted = new ArrayList<>(order.stream().filter(pinned::contains).toList());
        sorted.addAll(order.stream().filter(column -> !pinned.contains(column)).toList());
        return new ColumnLayout(sorted, hidden, pinned, widths);
    }

    private static Set<String> retain(Set<String> values, Set<String> present) {
        Set<String> kept = new LinkedHashSet<>(values);
        kept.retainAll(present);
        return kept;
    }
}
