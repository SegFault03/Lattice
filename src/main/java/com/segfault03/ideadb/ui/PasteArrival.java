package com.segfault03.ideadb.ui;

import javax.swing.*;
import java.awt.*;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The table editor's one authored moment: pasted cells take the explorer arrival's accent tint (22%), hold it 200 ms
 * and fade it over 400 ms with ease-out-quart, so a large paste is easy to find. Nothing moves, so reduced motion
 * keeps the same tint and fade (see {@link ConnectionArrival}). A new paste replaces the previous one.
 */
public final class PasteArrival {
    static final String PROPERTY = "lattice.grid.pasteArrival";
    private static final long HOLD_MS = 200, FADE_MS = 400;
    private static final float TINT = 0.22f;

    private final Set<Long> cells = new HashSet<>();
    private final java.util.function.LongSupplier clock;
    private final Timer timer;
    private long started;

    PasteArrival(JTable table) { this(table, System::nanoTime); }

    /** {@code clock} returns nanoseconds; previews pass a fixed one to paint a single moment. */
    PasteArrival(JTable table, java.util.function.LongSupplier clock) {
        this.clock = clock;
        timer = new Timer(16, event -> {
            if (elapsed() > HOLD_MS + FADE_MS) { cells.clear(); ((Timer) event.getSource()).stop(); }
            table.repaint();
        });
        table.putClientProperty(PROPERTY, this);
    }

    /** Starts the tint on {@code pasted}, as model {row, column} pairs. */
    void start(List<int[]> pasted) {
        cells.clear();
        for (int[] cell : pasted) cells.add(key(cell[0], cell[1]));
        started = clock.getAsLong();
        if (!cells.isEmpty() && !timer.isRunning()) timer.start();
    }

    void stop() { timer.stop(); cells.clear(); }

    /** {@code base} with the tint of the model cell now; {@code base} itself when the cell is not arriving. */
    Color paint(Color base, int row, int column) {
        if (cells.isEmpty() || !cells.contains(key(row, column))) return base;
        float tint = tint(elapsed());
        return tint <= 0 ? base : blend(base, ConnectionArrival.ACCENT, tint);
    }

    /** The tint's opacity {@code ms} after it started. */
    public static float tint(long ms) {
        if (ms <= HOLD_MS) return TINT;
        float progress = Math.min(1f, (ms - HOLD_MS) / (float) FADE_MS);
        return TINT * (float) Math.pow(1f - progress, 4);
    }

    private static Color blend(Color base, Color accent, float alpha) {
        return new Color(Math.round(base.getRed() + (accent.getRed() - base.getRed()) * alpha),
                Math.round(base.getGreen() + (accent.getGreen() - base.getGreen()) * alpha),
                Math.round(base.getBlue() + (accent.getBlue() - base.getBlue()) * alpha));
    }

    private long elapsed() { return (clock.getAsLong() - started) / 1_000_000; }

    private static long key(int row, int column) { return ((long) row << 32) | (column & 0xffffffffL); }
}
