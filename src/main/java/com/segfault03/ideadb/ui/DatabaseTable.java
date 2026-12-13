package com.segfault03.ideadb.ui;

import com.intellij.ui.JBColor;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableModel;
import javax.swing.table.JTableHeader;
import java.awt.*;
import java.awt.event.MouseEvent;

/** Shared database grids with column-aligned headers and no hover surfaces. */
public final class DatabaseTable extends JBTable {
    /** A column's place in the sort: its direction and, when two or more columns sort, its 1-based level (else 0). */
    public record SortMarker(boolean ascending, int level) {}

    private int selectedHeaderColumn = -1;
    private java.util.function.IntFunction<SortMarker> sortMarkers;
    private boolean sortEnabled = true;
    private int sortHoverColumn = -1;

    /** Turns on header sort markers; {@code markers} maps a model column to its marker, or null when it is not sorted. */
    public void setSortMarkers(java.util.function.IntFunction<SortMarker> markers) {
        sortMarkers = markers;
        getTableHeader().repaint();
    }

    /** Dims the markers while sorting is unavailable (pending edits, a running operation). */
    public void setSortEnabled(boolean enabled) {
        if (sortEnabled == enabled) return;
        sortEnabled = enabled;
        getTableHeader().repaint();
    }

    /** The model column under the pointer, which shows a faint marker when it is not sorted. */
    public void setSortHoverColumn(int modelColumn) {
        if (sortHoverColumn == modelColumn) return;
        sortHoverColumn = modelColumn;
        getTableHeader().repaint();
    }

    /** The model column whose sort marker is at {@code point} in header coordinates, or -1. */
    public int sortMarkerColumnAt(Point point) {
        if (sortMarkers == null) return -1;
        int view = getTableHeader().columnAtPoint(point);
        if (view < 0) return -1;
        Rectangle cell = getTableHeader().getHeaderRect(view);
        // The marker area at the trailing edge, short of the column resize zone.
        int trailing = cell.x + cell.width - point.x;
        return trailing > JBUI.scale(4) && trailing <= HeaderRenderer.markerWidth() + JBUI.scale(8) ? convertColumnIndexToModel(view) : -1;
    }

    public int getSelectedHeaderColumn() { return selectedHeaderColumn; }

    public void setSelectedHeaderColumn(int modelColumn) {
        selectedHeaderColumn = modelColumn;
        if (modelColumn >= 0) {
            clearSelection();
            // clearSelection leaves JTable's former focus/lead cell behind.
            getSelectionModel().setAnchorSelectionIndex(-1);
            getSelectionModel().setLeadSelectionIndex(-1);
            getColumnModel().getSelectionModel().setAnchorSelectionIndex(-1);
            getColumnModel().getSelectionModel().setLeadSelectionIndex(-1);
        }
        getTableHeader().repaint();
        repaint();
    }

    @Override public void changeSelection(int row, int column, boolean toggle, boolean extend) {
        setSelectedHeaderColumn(-1);
        super.changeSelection(row, column, toggle, extend);
    }

    /** The pinned edge: the border colour one step stronger than the grid lines, so the pinned area reads as one block. */
    public static final Color PIN_EDGE = new JBColor(0xC9CCD6, 0x4E5157);

    private int pinnedColumns;
    // BasicTableUI and BasicTableHeaderUI lay columns out from the first painted one onwards, so while they paint, pinned
    // columns report their real place; the pinned overlay is painted afterwards.
    private boolean unshifted;
    private final CellRendererPane pinnedPane = new CellRendererPane();
    private java.util.function.Predicate<MouseEvent> headerMouseFilter;
    private java.util.function.Consumer<Graphics2D> headerOverlay, gridOverlay;

    /**
     * Keeps the first {@code count} view columns in view while the grid scrolls sideways: they are painted over the
     * scrolled columns at the viewport's left edge and take the pointer there. Selection, editing and rendering are the
     * table's own, so every grid feature works on pinned cells unchanged.
     */
    public void setPinnedColumns(int count) {
        int next = Math.max(0, Math.min(count, getColumnCount()));
        if (next == pinnedColumns) return;
        pinnedColumns = next;
        repaint();
        getTableHeader().repaint();
    }

    public int getPinnedColumns() { return pinnedColumns == 0 ? 0 : Math.min(pinnedColumns, getColumnCount()); }

    public int pinnedWidth() {
        int width = 0;
        for (int column = 0; column < getPinnedColumns(); column++) width += getColumnModel().getColumn(column).getWidth();
        return width;
    }

    /** How far the grid is scrolled sideways: the left edge of the pinned area in table coordinates. */
    public int scrollOffset() { return getParent() instanceof JViewport viewport ? viewport.getViewPosition().x : 0; }

    private boolean shifting() { return getPinnedColumns() > 0 && !unshifted; }

    /** Where a cell is on screen in table coordinates: pinned cells sit at the viewport's left edge. */
    public Rectangle visibleCellRect(int row, int column, boolean spacing) {
        Rectangle rect = getCellRect(row, column, spacing);
        if (shifting() && column >= 0 && column < getPinnedColumns()) rect.x += scrollOffset();
        return rect;
    }

    private Runnable columnsCreated;

    /** Runs after the table rebuilds its columns from the model (a new result shape), so a column layout can be reapplied. */
    public void setColumnsCreatedListener(Runnable listener) { columnsCreated = listener; }

    @Override public void createDefaultColumnsFromModel() {
        super.createDefaultColumnsFromModel();
        if (columnsCreated != null) columnsCreated.run();
    }

    /** Mouse events on the header go to {@code filter} first; it returns true when it took the event (the freeze grip). */
    public void setHeaderMouseFilter(java.util.function.Predicate<MouseEvent> filter) { headerMouseFilter = filter; }

    /** Painted last on the header and on the grid, in their own coordinates (the freeze grip and its drag). */
    public void setPinOverlays(java.util.function.Consumer<Graphics2D> header, java.util.function.Consumer<Graphics2D> grid) {
        headerOverlay = header;
        gridOverlay = grid;
    }

    @Override public int columnAtPoint(Point point) {
        if (shifting()) {
            int x = point.x - scrollOffset();
            if (x >= 0 && x < pinnedWidth()) return super.columnAtPoint(new Point(x, point.y));
        }
        return super.columnAtPoint(point);
    }

    @Override public void scrollRectToVisible(Rectangle rect) {
        int pinned = getPinnedColumns();
        if (pinned > 0 && !unshifted && rect != null) {
            int width = pinnedWidth();
            // A pinned cell is always in view sideways; a scrolling cell must clear the pinned area.
            if (rect.x < width) rect = new Rectangle(scrollOffset() + width, rect.y, 0, rect.height);
            else rect = new Rectangle(rect.x - width, rect.y, rect.width + width, rect.height);
        }
        super.scrollRectToVisible(rect);
    }

    // A cell repaint may land under the pinned area, or be a pinned cell painted elsewhere: repaint its whole row band.
    @Override public void repaint(long time, int x, int y, int width, int height) {
        if (getPinnedColumns() > 0 && !unshifted) super.repaint(time, 0, y, getWidth(), height);
        else super.repaint(time, x, y, width, height);
    }

    @Override public boolean editCellAt(int row, int column, java.util.EventObject event) {
        boolean editing = super.editCellAt(row, column, event);
        if (editing && getEditorComponent() != null) {
            Component editor = getEditorComponent();
            // Swing and the IDE may place the editor again at the cell's unscrolled bounds after this call.
            editor.removeComponentListener(pinnedEditorTracker);
            editor.addComponentListener(pinnedEditorTracker);
            placePinnedEditor();
        }
        return editing;
    }

    private final java.awt.event.ComponentListener pinnedEditorTracker = new java.awt.event.ComponentAdapter() {
        @Override public void componentMoved(java.awt.event.ComponentEvent event) { placePinnedEditor(); }
        @Override public void componentResized(java.awt.event.ComponentEvent event) { placePinnedEditor(); }
    };

    @Override public void removeEditor() {
        Component editor = getEditorComponent();
        if (editor != null) editor.removeComponentListener(pinnedEditorTracker);
        super.removeEditor();
    }

    /** Keeps the editor of a pinned cell over that cell as the grid scrolls sideways. */
    public void placePinnedEditor() {
        Component editor = getEditorComponent();
        if (!isEditing() || editor == null || getEditingColumn() >= getPinnedColumns()) return;
        Rectangle bounds = visibleCellRect(getEditingRow(), getEditingColumn(), false);
        if (!bounds.equals(editor.getBounds())) editor.setBounds(bounds);
    }

    @Override protected void paintComponent(Graphics graphics) {
        // BasicTableUI moves the editor to the cell's unshifted bounds while painting it; a pinned editor stays where
        // placePinnedEditor put it, so paint that cell as an ordinary one under the editor.
        int pinnedEditing = isEditing() && getEditingColumn() < getPinnedColumns() ? getEditingColumn() : -1;
        unshifted = true;
        if (pinnedEditing >= 0) setEditingColumn(-1);
        try { super.paintComponent(graphics); } finally { unshifted = false; if (pinnedEditing >= 0) setEditingColumn(pinnedEditing); }
        int pinned = getPinnedColumns();
        if (pinned == 0) { if (gridOverlay != null) gridOverlay.accept((Graphics2D) graphics); return; }
        int left = scrollOffset(), width = pinnedWidth();
        Rectangle clip = graphics.getClipBounds() == null ? new Rectangle(0, 0, getWidth(), getHeight()) : graphics.getClipBounds();
        Graphics2D copy = (Graphics2D) graphics.create();
        try {
            if (left > 0 && getRowCount() > 0) {
                copy.clipRect(left, clip.y, width, clip.height);
                copy.setColor(getBackground());
                copy.fillRect(left, clip.y, width, clip.height);
                int first = Math.max(0, rowAtPoint(new Point(0, clip.y)));
                int last = rowAtPoint(new Point(0, clip.y + clip.height - 1));
                if (last < 0) last = getRowCount() - 1;
                for (int row = first; row <= last; row++) {
                    for (int column = 0; column < pinned; column++) {
                        if (isEditing() && row == getEditingRow() && column == getEditingColumn()) continue;
                        Rectangle cell = getCellRect(row, column, false);
                        Component renderer = prepareRenderer(getCellRenderer(row, column), row, column);
                        pinnedPane.paintComponent(copy, renderer, this, cell.x + left, cell.y, cell.width, cell.height, true);
                    }
                }
                pinnedPane.removeAll();
                copy.setColor(getGridColor());
                if (getShowHorizontalLines())
                    for (int row = first; row <= last; row++) {
                        Rectangle cell = getCellRect(row, 0, true);
                        copy.fillRect(left, cell.y + cell.height - 1, width, 1);
                    }
                if (getShowVerticalLines()) {
                    int x = left;
                    for (int column = 0; column < pinned; column++) {
                        x += getColumnModel().getColumn(column).getWidth();
                        copy.fillRect(x - 1, clip.y, 1, clip.height);
                    }
                }
            }
        } finally { copy.dispose(); }
        graphics.setColor(PIN_EDGE);
        int bottom = getRowCount() == 0 ? 0 : getCellRect(getRowCount() - 1, 0, true).y + getRowHeight();
        graphics.fillRect(left + width - 1, clip.y, 1, Math.max(0, Math.min(clip.y + clip.height, bottom) - clip.y));
        if (gridOverlay != null) gridOverlay.accept((Graphics2D) graphics);
    }

    public DatabaseTable(TableModel model) {
        super(model);
        setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        setRowHeight(JBUI.scale(28));
        setShowGrid(true);
        DatabaseInputs.styleTableEditors(this);
        setGridColor(JBColor.namedColor("Table.gridColor", new JBColor(0xE8E9ED, 0x393B40)));
        setExpandableItemsEnabled(false);
        putClientProperty(com.intellij.ui.render.RenderingUtil.PAINT_HOVERED_BACKGROUND, Boolean.FALSE);
        ((JBTableHeader)getTableHeader()).setExpandableItemsEnabled(false);
        getTableHeader().putClientProperty(com.intellij.ui.render.RenderingUtil.PAINT_HOVERED_BACKGROUND, Boolean.FALSE);
        getTableHeader().setReorderingAllowed(false);
        getTableHeader().setDefaultRenderer(new HeaderRenderer());
        add(pinnedPane);
        ToolTipManager.sharedInstance().unregisterComponent(this);
        ToolTipManager.sharedInstance().unregisterComponent(getTableHeader());
    }

    private java.util.function.Predicate<MouseEvent> linkClickHandler;
    private boolean linkClickPressed;

    /**
     * Ctrl+Click (Cmd+Click on macOS) navigation: {@code handler} sees a press first and returns whether it navigates; the
     * table then neither selects nor edits for that press, its release or its click.
     */
    public void setLinkClickHandler(java.util.function.Predicate<MouseEvent> handler) { linkClickHandler = handler; }

    @Override protected void processMouseEvent(MouseEvent event) {
        if (linkClickHandler != null) {
            if (event.getID() == MouseEvent.MOUSE_PRESSED) linkClickPressed = linkClickHandler.test(event);
            if (linkClickPressed && (event.getID() == MouseEvent.MOUSE_PRESSED || event.getID() == MouseEvent.MOUSE_RELEASED || event.getID() == MouseEvent.MOUSE_CLICKED)) {
                if (event.getID() == MouseEvent.MOUSE_CLICKED) linkClickPressed = false;
                event.consume();
                return;
            }
        }
        super.processMouseEvent(event);
    }

    @Override protected JTableHeader createDefaultTableHeader() {
        return new JBTableHeader() {
            // Native UI refreshes may replace a header background set only at construction.
            @Override public Color getBackground() { return headerBackground(); }
            @Override public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                size.height = Math.max(JBUI.scale(32), getFontMetrics(getFont()).getHeight() + JBUI.scale(10));
                return size;
            }
            @Override public String getToolTipText(MouseEvent event) { return null; }
            @Override public Point getToolTipLocation(MouseEvent event) { return null; }
            @Override public int columnAtPoint(Point point) {
                if (shifting()) {
                    int x = point.x - scrollOffset();
                    if (x >= 0 && x < pinnedWidth()) return super.columnAtPoint(new Point(x, point.y));
                }
                return super.columnAtPoint(point);
            }
            @Override public Rectangle getHeaderRect(int column) {
                Rectangle rect = super.getHeaderRect(column);
                if (shifting() && column >= 0 && column < getPinnedColumns()) rect.x += scrollOffset();
                return rect;
            }
            @Override protected void processMouseEvent(MouseEvent event) {
                if (headerMouseFilter != null && headerMouseFilter.test(event)) { event.consume(); return; }
                super.processMouseEvent(event);
            }
            @Override protected void processMouseMotionEvent(MouseEvent event) {
                if (headerMouseFilter != null && headerMouseFilter.test(event)) { event.consume(); return; }
                super.processMouseMotionEvent(event);
            }
            @Override protected void paintComponent(Graphics graphics) {
                // Header viewports can stretch beyond an AUTO_RESIZE_OFF table.
                // Keep native header painting within the actual column bounds.
                Graphics2D copy = (Graphics2D)graphics.create();
                try {
                    copy.setColor(DatabaseTable.this.getBackground());
                    copy.fillRect(0, 0, getWidth(), getHeight());
                    int width = getColumnModel().getTotalColumnWidth();
                    int x = getComponentOrientation().isLeftToRight() ? 0 : getWidth() - width;
                    copy.clipRect(x, 0, width, getHeight());
                    unshifted = true;
                    try { super.paintComponent(copy); } finally { unshifted = false; }
                    paintPinnedHeader(this, copy);
                } finally { copy.dispose(); }
                if (headerOverlay != null) headerOverlay.accept((Graphics2D) graphics);
            }
            @Override public void updateUI() {
                // A replacement BasicTableHeaderUI starts with a resize cursor in
                // its swap slot. Retaining the old resize cursor poisons both slots,
                // so moving back into a column can never restore the normal pointer.
                setCursor(Cursor.getDefaultCursor());
                super.updateUI();
                if (getParent() instanceof JViewport viewport) viewport.setBackground(DatabaseTable.this.getBackground());
            }
        };
    }

    private void paintPinnedHeader(JTableHeader header, Graphics2D graphics) {
        int pinned = getPinnedColumns();
        if (pinned == 0) return;
        int left = scrollOffset();
        if (left > 0) {
            int x = left;
            for (int column = 0; column < pinned; column++) {
                javax.swing.table.TableColumn tableColumn = getColumnModel().getColumn(column);
                javax.swing.table.TableCellRenderer renderer = tableColumn.getHeaderRenderer() != null ? tableColumn.getHeaderRenderer() : header.getDefaultRenderer();
                Component cell = renderer.getTableCellRendererComponent(this, tableColumn.getHeaderValue(), false, false, -1, column);
                pinnedPane.paintComponent(graphics, cell, header, x, 0, tableColumn.getWidth(), header.getHeight(), true);
                x += tableColumn.getWidth();
            }
            pinnedPane.removeAll();
        }
        graphics.setColor(PIN_EDGE);
        graphics.fillRect(left + pinnedWidth() - 1, 0, 1, header.getHeight());
    }

    private Color headerBackground() {
        Color rows = getBackground();
        if (rows == null) rows = Color.WHITE;
        boolean light = rows.getRed() + rows.getGreen() + rows.getBlue() > 384;
        Color accent = light ? new Color(86, 111, 148) : new Color(150, 169, 198);
        double blend = light ? 0.20 : 0.24;
        return new Color((int)(rows.getRed() * (1 - blend) + accent.getRed() * blend),
                (int)(rows.getGreen() * (1 - blend) + accent.getGreen() * blend),
                (int)(rows.getBlue() * (1 - blend) + accent.getBlue() * blend));
    }

    public JBScrollPane createScrollPane() {
        JBScrollPane scroll = new JBScrollPane(this);
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setColumnHeaderView(getTableHeader());
        scroll.getColumnHeader().setBackground(getBackground());
        scroll.getViewport().setBackground(getBackground());
        return scroll;
    }

    /** Fit real header/value metrics, with a cap for long text and wide result sets. */
    public void sizeColumnsToContent() {
        for (int column = 0; column < getColumnCount(); column++) sizeColumnToContent(column);
    }

    public void sizeColumnToContent(int column) {
        if (column < 0 || column >= getColumnCount()) return;
        Component header = getTableHeader().getDefaultRenderer().getTableCellRendererComponent(
                this, getColumnModel().getColumn(column).getHeaderValue(), false, false, -1, column);
        int width = header.getPreferredSize().width;
        for (int row = 0; row < Math.min(getRowCount(), 50); row++)
            width = Math.max(width, prepareRenderer(getCellRenderer(row, column), row, column).getPreferredSize().width);
        getColumnModel().getColumn(column).setPreferredWidth(Math.max(JBUI.scale(72), Math.min(width + JBUI.scale(8), JBUI.scale(320))));
    }

    @Override public String getToolTipText(MouseEvent event) { return null; }
    @Override public Point getToolTipLocation(MouseEvent event) { return null; }

    private static final class HeaderRenderer extends DefaultTableCellRenderer {
        private Icon marker;
        private String level = "";
        private boolean markerEnabled;

        /** Room kept at the trailing edge of every sortable header, so a sort never changes column widths. */
        static int markerWidth() { return JBUI.scale(26); }

        @Override public boolean isOpaque() { return true; }
        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                                 boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focus, row, column);
            boolean primaryKey = table.getModel() instanceof com.segfault03.ideadb.model.KeyTableModel keys
                    && keys.isPrimaryKeyColumn(table.convertColumnIndexToModel(column));
            boolean foreignKey = table.getModel() instanceof com.segfault03.ideadb.model.KeyTableModel keys
                    && keys.isForeignKeyColumn(table.convertColumnIndexToModel(column));
            Color normal = table.getTableHeader().getBackground();
            boolean light = normal.getRed() + normal.getGreen() + normal.getBlue() > 384;
            setBackground(primaryKey ? new Color(light ? 0xF5EFDE : 0x423D30)
                    : foreignKey ? new Color(light ? 0xEEEAF4 : 0x3E3648) : normal);
            setIcon(primaryKey ? foreignKey ? Icons.PRIMARY_FOREIGN_KEY : Icons.KEY
                    : foreignKey ? Icons.FOREIGN_KEY
                    : Boolean.TRUE.equals(table.getClientProperty("lattice.showColumnIcons")) ? Icons.COLUMN : null);
            setIconTextGap(JBUI.scale(6));
            getAccessibleContext().setAccessibleDescription(primaryKey
                    ? foreignKey ? "Primary and foreign key column" : "Primary key column"
                    : foreignKey ? "Foreign key column" : null);
            setForeground(table.getForeground());
            setFont(table.getFont().deriveFont(Font.BOLD));
            setHorizontalAlignment(SwingConstants.LEFT);
            DatabaseTable grid = table instanceof DatabaseTable database ? database : null;
            int modelColumn = table.convertColumnIndexToModel(column);
            boolean sortable = grid != null && grid.sortMarkers != null;
            int trailing = sortable ? markerWidth() : 0;
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, JBUI.scale(2), JBUI.scale(1), table.getGridColor()),
                    JBUI.Borders.empty(4, 8, 4, 8 + trailing)));
            if (grid != null && grid.getSelectedHeaderColumn() == modelColumn) {
                setBackground(new JBColor(0xE8F1FF, 0x283447));
                setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(new JBColor(0x3868CC, 0x6EA3FF), JBUI.scale(2)),
                        JBUI.Borders.empty(2, 6, 4, 7 + trailing)));
            }
            SortMarker sort = sortable ? grid.sortMarkers.apply(modelColumn) : null;
            marker = sort != null ? (sort.ascending() ? com.intellij.icons.AllIcons.General.ArrowUp : com.intellij.icons.AllIcons.General.ArrowDown)
                    : sortable && grid.sortEnabled && grid.sortHoverColumn == modelColumn
                    ? com.intellij.openapi.util.IconLoader.getDisabledIcon(com.intellij.icons.AllIcons.General.ArrowUp) : null;
            markerEnabled = sort == null || grid.sortEnabled;
            if (marker != null && !markerEnabled) marker = com.intellij.openapi.util.IconLoader.getDisabledIcon(marker);
            level = sort != null && sort.level() > 0 ? String.valueOf(sort.level()) : "";
            if (sort != null) {
                String state = (sort.ascending() ? "Sorted ascending" : "Sorted descending") + (sort.level() > 0 ? ", level " + sort.level() : "");
                String keys = getAccessibleContext().getAccessibleDescription();
                getAccessibleContext().setAccessibleDescription(keys == null ? state : keys + "; " + state);
            }
            return this;
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (marker == null) return;
            Insets insets = getInsets();
            Graphics2D copy = (Graphics2D) graphics.create();
            try {
                copy.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                Font font = getFont().deriveFont(Font.BOLD, Math.max(9f, getFont().getSize2D() - 2));
                FontMetrics metrics = copy.getFontMetrics(font);
                int levelWidth = level.isEmpty() ? 0 : metrics.stringWidth(level) + JBUI.scale(1);
                int right = getWidth() - insets.right + markerWidth();
                int x = right - levelWidth - marker.getIconWidth();
                int middle = insets.top + (getHeight() - insets.top - insets.bottom) / 2;
                marker.paintIcon(this, copy, x, middle - marker.getIconHeight() / 2);
                if (!level.isEmpty()) {
                    copy.setFont(font);
                    copy.setColor(markerEnabled ? getForeground() : UIManager.getColor("Label.disabledForeground"));
                    copy.drawString(level, right - levelWidth + JBUI.scale(1), middle + metrics.getAscent() / 2 - JBUI.scale(1));
                }
            } finally { copy.dispose(); }
        }
    }
}
