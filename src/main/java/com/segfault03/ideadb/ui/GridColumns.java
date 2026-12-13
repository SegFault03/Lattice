package com.segfault03.ideadb.ui;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.ColumnLayout;

import javax.swing.*;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * Applies a {@link ColumnLayout} to the grid: hidden columns leave the column model, shown ones follow the layout's
 * order and widths, and the leading pinned ones stay in view through {@link DatabaseTable#setPinnedColumns}. Header
 * drags and resizes, and the freeze grip on the pinned edge, change the layout; every change goes to {@code changed}.
 */
final class GridColumns {
    /** The scrolling part never gets narrower than this when the freeze grip is dragged. */
    private static final int MIN_SCROLLING = 160;

    private final DatabaseTable table;
    private final JScrollPane scroll;
    private final Consumer<ColumnLayout> changed;
    private final Map<String, TableColumn> columns = new LinkedHashMap<>();
    private ColumnLayout layout = ColumnLayout.natural(List.of());
    private boolean applying;
    private int gripTarget = -1;
    private boolean gripHover;

    GridColumns(DatabaseTable table, JScrollPane scroll, ColumnLayout saved, Consumer<ColumnLayout> changed) {
        this.table = table;
        this.scroll = scroll;
        this.changed = changed;
        if (saved != null) layout = saved;
        table.getTableHeader().setReorderingAllowed(true);
        table.setColumnsCreatedListener(this::columnsCreated);
        // The pinned area is repainted, not blitted, as the grid scrolls sideways.
        scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        scroll.getViewport().addChangeListener(event -> {
            table.placePinnedEditor();
            if (table.getPinnedColumns() > 0) table.repaint();
        });
        installHeaderTracking();
        table.setHeaderMouseFilter(this::grip);
        table.setPinOverlays(this::paintHeaderGrip, this::paintGridDrag);
        columnsCreated();
    }

    ColumnLayout layout() { return layout; }

    List<String> allColumns() { return List.copyOf(columns.keySet()); }

    int hiddenCount() { return (int) columns.keySet().stream().filter(layout.hidden()::contains).count(); }

    String typeOf(String column) {
        TableColumn tableColumn = columns.get(column);
        return tableColumn == null || !(table.getModel() instanceof com.segfault03.ideadb.grid.GridTableModel model) ? "" : model.grid().types().get(tableColumn.getModelIndex());
    }

    void hide(Collection<String> names) { update(layout.hide(names)); }

    void show(Collection<String> names) {
        Set<String> showing = new LinkedHashSet<>(names);
        showing.retainAll(layout.hidden());
        update(layout.show(showing));
        arrive(showing);
    }

    void showAll() {
        Set<String> showing = new LinkedHashSet<>(layout.hidden());
        update(layout.showAll());
        arrive(showing);
    }

    void pin(String column) { update(layout.pin(column)); }
    void unpin(String column) { update(layout.unpin(column)); }
    void move(String column, int shownIndex) { update(layout.move(column, shownIndex)); }

    void reset() {
        ColumnLayout natural = ColumnLayout.natural(allColumns());
        boolean wasCustom = !layout.equals(natural);
        layout = natural;
        apply();
        table.sizeColumnsToContent();
        if (wasCustom) changed.accept(layout);
    }

    /** After the grid fits columns to content (a new page shape), the widths the user set win again. */
    void restoreWidths() {
        applying = true;
        try {
            for (Map.Entry<String, Integer> width : layout.widths().entrySet()) {
                TableColumn column = columns.get(width.getKey());
                if (column != null) column.setPreferredWidth(width.getValue());
            }
        } finally { applying = false; }
    }

    private void update(ColumnLayout next) {
        if (next.equals(layout)) return;
        layout = next;
        apply();
        changed.accept(layout);
    }

    private void columnsCreated() {
        if (applying) return;
        TableColumnModel model = table.getColumnModel();
        // An empty result (before the first load) says nothing about the table's columns: keep the remembered layout.
        if (model.getColumnCount() == 0) { columns.clear(); table.setPinnedColumns(0); return; }
        columns.clear();
        for (int view = 0; view < model.getColumnCount(); view++) {
            TableColumn column = model.getColumn(view);
            columns.put(table.getModel().getColumnName(column.getModelIndex()), column);
        }
        layout = layout.reconcile(List.copyOf(columns.keySet()));
        apply();
    }

    private void apply() {
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) table.getCellEditor().cancelCellEditing();
        applying = true;
        try {
            TableColumnModel model = table.getColumnModel();
            while (model.getColumnCount() > 0) model.removeColumn(model.getColumn(0));
            for (String name : layout.shown()) {
                TableColumn column = columns.get(name);
                if (column == null) continue;
                Integer width = layout.widths().get(name);
                if (width != null) column.setPreferredWidth(width);
                model.addColumn(column);
            }
            table.setPinnedColumns(layout.pinnedShown());
        } finally { applying = false; }
        table.getTableHeader().repaint();
        table.repaint();
    }

    /** Shown columns take the table editor's one authored moment: the paste tint over every row. */
    private void arrive(Set<String> shown) {
        if (shown.isEmpty()) return;
        for (String name : shown) if (!layout.widths().containsKey(name)) table.sizeColumnToContent(table.convertColumnIndexToView(columns.get(name).getModelIndex()));
        List<int[]> cells = new ArrayList<>();
        for (String name : shown)
            for (int row = 0; row < table.getModel().getRowCount(); row++) cells.add(new int[]{row, columns.get(name).getModelIndex()});
        if (table.getClientProperty(PasteArrival.PROPERTY) instanceof PasteArrival arrival) arrival.start(cells);
        int view = table.convertColumnIndexToView(columns.get(shown.iterator().next()).getModelIndex());
        if (view >= 0) table.scrollRectToVisible(table.getCellRect(Math.max(0, table.getSelectedRow()), view, true));
    }

    // ---- header drag and resize -----------------------------------------------------------------------------------

    private void installHeaderTracking() {
        JTableHeader header = table.getTableHeader();
        header.addMouseListener(new MouseAdapter() {
            private TableColumn resizing;
            @Override public void mousePressed(MouseEvent event) {
                resizing = header.getResizingColumn();
            }
            @Override public void mouseReleased(MouseEvent event) {
                header.setReorderingAllowed(true);
                ColumnLayout next = layout;
                if (resizing != null) {
                    String name = table.getModel().getColumnName(resizing.getModelIndex());
                    next = next.withWidth(name, resizing.getWidth());
                    resizing = null;
                } else {
                    List<String> order = new ArrayList<>();
                    TableColumnModel model = table.getColumnModel();
                    for (int view = 0; view < model.getColumnCount(); view++) order.add(table.getModel().getColumnName(model.getColumn(view).getModelIndex()));
                    next = next.withShownOrder(order);
                }
                if (!next.equals(layout)) {
                    layout = next;
                    // A drop across the pinned edge snaps back to its own side.
                    if (!layout.shown().equals(currentOrder())) apply();
                    changed.accept(layout);
                }
            }
        });
    }

    private List<String> currentOrder() {
        List<String> order = new ArrayList<>();
        TableColumnModel model = table.getColumnModel();
        for (int view = 0; view < model.getColumnCount(); view++) order.add(table.getModel().getColumnName(model.getColumn(view).getModelIndex()));
        return order;
    }

    // ---- freeze grip ------------------------------------------------------------------------------------------------

    /** The pinned edge in header coordinates. */
    private int edge() { return table.scrollOffset() + table.pinnedWidth(); }

    private boolean onGrip(Point point) {
        JTableHeader header = table.getTableHeader();
        return table.getColumnCount() > 1 && Math.abs(point.x - edge()) <= JBUI.scale(3)
                && point.y >= JBUI.scale(6) && point.y <= header.getHeight() - JBUI.scale(6);
    }

    /** Header mouse events for the freeze grip; true when the grip took the event. */
    private boolean grip(MouseEvent event) {
        JTableHeader header = table.getTableHeader();
        switch (event.getID()) {
            case MouseEvent.MOUSE_MOVED -> {
                boolean over = onGrip(event.getPoint());
                if (over != gripHover) { gripHover = over; header.setCursor(over ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor()); header.repaint(); }
                return over;
            }
            case MouseEvent.MOUSE_EXITED -> {
                if (gripHover && gripTarget < 0) { gripHover = false; header.setCursor(Cursor.getDefaultCursor()); header.repaint(); }
                return false;
            }
            case MouseEvent.MOUSE_PRESSED -> {
                // Set before the header UI's own press handler, which decides whether a drag moves the column.
                // Pinned columns are moved in the Columns popup; a drag would carry them under the scrolling columns.
                int view = header.columnAtPoint(event.getPoint());
                header.setReorderingAllowed(view < 0 || view >= table.getPinnedColumns());
                if (!SwingUtilities.isLeftMouseButton(event) || !onGrip(event.getPoint())) return false;
                if (table.isEditing() && !table.getCellEditor().stopCellEditing()) return true;
                gripTarget = table.getPinnedColumns();
                return true;
            }
            case MouseEvent.MOUSE_DRAGGED -> {
                if (gripTarget < 0) return false;
                gripTarget = nearestBoundary(event.getX());
                header.repaint();
                table.repaint();
                return true;
            }
            case MouseEvent.MOUSE_RELEASED -> {
                if (gripTarget < 0) return false;
                int target = gripTarget;
                gripTarget = -1;
                gripHover = onGrip(event.getPoint());
                if (!gripHover) header.setCursor(Cursor.getDefaultCursor());
                update(layout.pinFirst(target));
                header.repaint();
                table.repaint();
                return true;
            }
            case MouseEvent.MOUSE_CLICKED -> { return gripHover; }
            default -> { return false; }
        }
    }

    /** The number of columns to pin for a grip at {@code x}: the boundary between columns nearest the pointer. */
    private int nearestBoundary(int x) {
        int count = table.getColumnCount(), best = 0, bestDistance = Integer.MAX_VALUE;
        int limit = table.scrollOffset() + scroll.getViewport().getWidth() - JBUI.scale(MIN_SCROLLING);
        for (int pins = 0; pins < count; pins++) {
            int at = boundary(pins);
            if (pins > 0 && at > limit) break;
            int distance = Math.abs(at - x);
            if (distance < bestDistance) { best = pins; bestDistance = distance; }
        }
        return best;
    }

    /** Where the pinned edge would be on screen with the first {@code pins} columns pinned. */
    private int boundary(int pins) {
        int left = table.scrollOffset(), pinned = table.getPinnedColumns();
        if (pins <= pinned) {
            int x = left;
            for (int column = 0; column < pins; column++) x += table.getColumnModel().getColumn(column).getWidth();
            return x;
        }
        Rectangle after = table.getCellRect(0, pins - 1, true);
        return Math.max(left + table.pinnedWidth(), after.x + after.width);
    }

    private static final Color GRIP = new JBColor(0x9AA0AB, 0x6F737A);

    private void paintHeaderGrip(Graphics2D graphics) {
        JTableHeader header = table.getTableHeader();
        if (table.getColumnCount() < 2) return;
        if (gripTarget >= 0) {
            Color accent = JBUI.CurrentTheme.Focus.focusColor();
            int x = boundary(gripTarget);
            graphics.setColor(accent);
            graphics.fillRect(x - JBUI.scale(1), 0, JBUI.scale(2), header.getHeight());
            graphics.fillRoundRect(x - JBUI.scale(3), JBUI.scale(6), JBUI.scale(6), header.getHeight() - JBUI.scale(12), JBUI.scale(4), JBUI.scale(4));
            return;
        }
        Graphics2D copy = (Graphics2D) graphics.create();
        try {
            copy.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            copy.setColor(gripHover ? JBUI.CurrentTheme.Focus.focusColor() : GRIP);
            int width = JBUI.scale(gripHover ? 4 : 3);
            copy.fillRoundRect(edge() - width / 2 - (table.getPinnedColumns() == 0 ? -JBUI.scale(1) : 0), JBUI.scale(8), width,
                    header.getHeight() - JBUI.scale(16), width, width);
        } finally { copy.dispose(); }
    }

    private void paintGridDrag(Graphics2D graphics) {
        if (gripTarget < 0) return;
        Color accent = JBUI.CurrentTheme.Focus.focusColor();
        int left = table.scrollOffset(), x = boundary(gripTarget);
        int bottom = table.getRowCount() == 0 ? table.getHeight() : Math.max(table.getHeight(), table.getRowCount() * table.getRowHeight());
        graphics.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 28));
        graphics.fillRect(left, 0, Math.max(0, x - left), bottom);
        graphics.setColor(accent);
        graphics.fillRect(x - JBUI.scale(1), 0, JBUI.scale(2), bottom);
        String text = gripTarget == 0 ? "Unpin all columns" : "Pin " + gripTarget + (gripTarget == 1 ? " column" : " columns");
        Graphics2D copy = (Graphics2D) graphics.create();
        try {
            copy.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            copy.setFont(table.getFont());
            FontMetrics metrics = copy.getFontMetrics();
            int padX = JBUI.scale(8), padY = JBUI.scale(3);
            int width = metrics.stringWidth(text) + padX * 2, height = metrics.getHeight() + padY * 2;
            int boxX = x + JBUI.scale(8), boxY = table.getVisibleRect().y + JBUI.scale(8);
            copy.setColor(JBUI.CurrentTheme.Tooltip.borderColor());
            copy.fillRect(boxX, boxY, width, height);
            copy.setColor(UIManager.getColor("ToolTip.background"));
            copy.fillRect(boxX + 1, boxY + 1, width - 2, height - 2);
            copy.setColor(UIManager.getColor("ToolTip.foreground"));
            copy.drawString(text, boxX + padX, boxY + padY + metrics.getAscent());
        } finally { copy.dispose(); }
    }
}
