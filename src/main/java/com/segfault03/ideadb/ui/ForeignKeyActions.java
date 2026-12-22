package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.keymap.KeymapUtil;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.PopupStep;
import com.intellij.openapi.ui.popup.util.BaseListPopupStep;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.editor.DatabaseEditorManager;
import com.segfault03.ideadb.grid.ForeignKeyJump;
import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.ColumnReference;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.QueryResult;
import com.segfault03.ideadb.model.ReferencingColumn;
import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.TableMetadata;
import com.segfault03.ideadb.model.TruncatedValue;
import com.segfault03.ideadb.provider.DatabaseNamespace;
import com.segfault03.ideadb.provider.DatabaseProviders;
import com.segfault03.ideadb.service.DataService;
import com.segfault03.ideadb.service.DatabaseTaskScope;
import com.segfault03.ideadb.service.DdlService;
import com.segfault03.ideadb.service.MetadataService;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Foreign-key navigation in the grid, as the IDE navigates code: Go to (Ctrl+B, Ctrl+Click) opens the referenced row in
 * its table's tab, filtered by the key; Find Rows Referencing (Alt+F7) lists the columns that point at the row with
 * their row counts, in the platform's chooser. Holding the modifier over a key underlines it and previews the target row.
 * Nothing is queried until the user asks: a menu, a key, or a hover that holds the modifier.
 */
final class ForeignKeyActions {
    /** The grid's client property naming the hovered key cell, as model {row, column}; the renderer underlines it. */
    static final String HOVER = "lattice.grid.foreignKeyHover";
    private static final int MOUSE_MODIFIER = SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
    private static final int MODIFIERS = InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;
    private static final int MAX_REFERENCING = 20;

    /** What the editor lends the grid's foreign-key actions. */
    interface Host {
        ConnectionConfig config();
        String database();
        TableMetadata table();
        DatabaseTaskScope tasks();
        boolean finishEditing();
        /** The value as WHERE text, as the quick filter writes it. */
        String literal(Object value, String type);
        void status(String text, DatabaseUi.Tone tone);
        /** Opens {@code table} in {@code namespace}, or its open tab, and lands {@code navigation} there. */
        void open(String namespace, String table, TableNavigation navigation);
        /** Returns to this table's tab, for a banner's Back. */
        Runnable back();
    }

    /** A jump from the key cells of one column: the referenced table and the distinct values to show there. */
    record Jump(ColumnMetadata column, ColumnReference reference, List<String> literals, List<String> shown, int row) {
        boolean possible() { return !literals.isEmpty(); }
    }

    private record Referencing(ReferencingColumn column, String condition, String shown, long rows) {}

    private final DatabaseTable grid;
    private final GridTableModel model;
    private final Host host;
    private final JMenuItem goToItem = new JMenuItem("Go to", Icons.FOREIGN_KEY);
    private final JMenuItem findItem = new JMenuItem("Find Rows Referencing…", AllIcons.Actions.Find);
    private final Timer hintTimer;
    private final Map<String, String> previews = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) { return size() > 32; }
    };
    private JBPopup hint;
    private int[] hovered;

    ForeignKeyActions(DatabaseTable grid, GridTableModel model, Host host) {
        this.grid = grid;
        this.model = model;
        this.host = host;
        goToItem.setAccelerator(shortcut(IdeActions.ACTION_GOTO_DECLARATION, KeyStroke.getKeyStroke(KeyEvent.VK_B, InputEvent.CTRL_DOWN_MASK)));
        goToItem.addActionListener(event -> goToSelection());
        findItem.setAccelerator(shortcut(IdeActions.ACTION_FIND_USAGES, KeyStroke.getKeyStroke(KeyEvent.VK_F7, InputEvent.ALT_DOWN_MASK)));
        findItem.addActionListener(event -> findReferencing());
        hintTimer = new Timer(300, event -> showHint());
        hintTimer.setRepeats(false);
        grid.setLinkClickHandler(this::linkClick);
        MouseAdapter hover = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent event) { hover(event); }
            @Override public void mouseDragged(MouseEvent event) { clearHover(); }
            @Override public void mouseExited(MouseEvent event) { clearHover(); }
        };
        grid.addMouseMotionListener(hover);
        grid.addMouseListener(hover);
        grid.addKeyListener(new KeyAdapter() {
            @Override public void keyReleased(KeyEvent event) { if ((event.getModifiersEx() & MOUSE_MODIFIER) == 0) clearHover(); }
        });
        grid.getInputMap(JComponent.WHEN_FOCUSED).put(goToItem.getAccelerator(), "lattice.goToReferenced");
        grid.getInputMap(JComponent.WHEN_FOCUSED).put(findItem.getAccelerator(), "lattice.findReferencing");
        grid.getActionMap().put("lattice.goToReferenced", new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { goToSelection(); } });
        grid.getActionMap().put("lattice.findReferencing", new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { findReferencing(); } });
    }

    /** Puts Go to and Find Rows Referencing at the top of the cell menu. */
    void install(JPopupMenu menu) {
        menu.insert(new JPopupMenu.Separator(), 0);
        menu.insert(findItem, 0);
        menu.insert(goToItem, 0);
    }

    /** The keymap's Go to Declaration and Find Usages keys act on the grid while it has focus (keys only: Ctrl+Click is handled here). */
    void registerShortcuts(com.intellij.openapi.Disposable parent) {
        register(IdeActions.ACTION_GOTO_DECLARATION, this::goToSelection, parent);
        register(IdeActions.ACTION_FIND_USAGES, this::findReferencing, parent);
    }

    private void register(String actionId, Runnable run, com.intellij.openapi.Disposable parent) {
        List<Shortcut> keys = new ArrayList<>();
        for (Shortcut shortcut : KeymapUtil.getActiveKeymapShortcuts(actionId).getShortcuts()) if (shortcut instanceof KeyboardShortcut) keys.add(shortcut);
        new DumbAwareAction() {
            @Override public void actionPerformed(@NotNull AnActionEvent event) { run.run(); }
            @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
        }.registerCustomShortcutSet(new CustomShortcutSet(keys.toArray(Shortcut[]::new)), grid, parent);
    }

    /** Names the menu items after the lead cell: what Go to opens, and whose referencing rows Find lists. */
    void updateMenu(JPopupMenu menu) {
        int[] cell = leadCell();
        Jump jump = cell == null ? null : jump(cell[1], selectedRows(cell[0]));
        DatabaseUi.showItem(menu, goToItem, 0, jump != null);
        if (jump != null) {
            String target = jump.reference().table();
            goToItem.setText(jump.possible() ? "Go to " + ForeignKeyJump.target(target, jump.reference().column(), jump.shown())
                    : "Go to " + target + "  (" + jump.column().getName() + " is " + (isNull(cell[0], cell[1]) ? "NULL" : "not saved") + ")");
            goToItem.setEnabled(jump.possible());
        }
        boolean saved = cell != null && !model.grid().isNew(cell[0]);
        findItem.setText(cell == null ? "Find Rows Referencing…" : "Find Rows Referencing " + rowName(cell[0]) + "…");
        findItem.setEnabled(saved);
        findItem.setToolTipText(saved || cell == null ? null : "Commit the row first: nothing can reference it yet");
    }

    void stop() { hintTimer.stop(); closeHint(); }

    // ------------------------------------------------------------------ go to

    private void goToSelection() {
        int[] cell = leadCell();
        if (cell == null || !host.finishEditing()) return;
        Jump jump = jump(cell[1], selectedRows(cell[0]));
        if (jump == null) host.status("Not a foreign key: " + model.grid().column(cell[1]) + " refers to no table", DatabaseUi.Tone.WARNING);
        else if (!jump.possible()) host.status(jump.column().getName() + " is NULL: nothing to go to", DatabaseUi.Tone.WARNING);
        else goTo(jump);
    }

    /** The jump from the key cells of {@code column} in {@code rows}; null when the column is not a foreign key. */
    Jump jump(int column, List<Integer> rows) {
        GridModel data = model.grid();
        ColumnMetadata metadata = data.columnMetadata(column);
        ColumnReference reference = metadata == null ? null : metadata.getReference();
        if (reference == null) return null;
        LinkedHashSet<String> literals = new LinkedHashSet<>();
        List<String> shown = new ArrayList<>();
        int first = rows.isEmpty() ? -1 : rows.getFirst();
        for (int row : rows) {
            Object value = model.getValueAt(row, column);
            if (value == null || value == RowDefaults.Value.USE_DEFAULT || value instanceof TruncatedValue || value instanceof byte[]) continue;
            if (literals.add(host.literal(value, data.types().get(column)))) shown.add(String.valueOf(value));
        }
        return new Jump(metadata, reference, List.copyOf(literals), shown, first);
    }

    void goTo(Jump jump) {
        ColumnReference reference = jump.reference();
        String namespace = reference.namespace() == null ? host.database() : reference.namespace();
        String where = ForeignKeyJump.condition(DdlService.quoteIdentifier(host.config(), reference.column()), jump.literals());
        String origin = rowName(jump.row()) + " · " + jump.column().getName() + (jump.shown().size() == 1 ? " = " + jump.shown().getFirst() : " in " + jump.shown().size() + " values");
        String missing = jump.shown().size() == 1
                ? rowName(jump.row()) + " points at " + ForeignKeyJump.target(reference.table(), reference.column(), jump.shown()) + ", which does not exist."
                : "None of the " + jump.shown().size() + " " + reference.table() + " rows exist.";
        open(namespace, reference.table(), new TableNavigation(where, reference.column(), new LinkedHashSet<>(jump.shown()), origin, missing, back()));
    }

    private void open(String namespace, String table, TableNavigation navigation) {
        clearHover();
        host.open(namespace, table, navigation);
    }

    private Runnable back() { return host.back(); }

    /** Opens a foreign-key jump in its table's tab, through the editor manager; the IDE's Back returns from it. */
    static void openInEditor(Project project, ConnectionConfig config, String namespace, String table, TableNavigation navigation) {
        if (project == null || project.isDisposed()) return;
        DatabaseNamespace parts = DatabaseProviders.get(config.getType()).namespace(namespace);
        DatabaseEditorManager.getInstance(project).openTableData(config, namespace, new TableMetadata(parts.catalog(), parts.schema(), table, "TABLE"), navigation);
    }

    // ------------------------------------------------------------------ find rows referencing

    private void findReferencing() {
        int[] cell = leadCell();
        if (cell == null || !host.finishEditing()) return;
        int row = cell[0];
        if (model.grid().isNew(row)) { host.status("Commit the row first: nothing can reference it yet", DatabaseUi.Tone.WARNING); return; }
        // The row's values are read here, on the EDT; the worker only asks the database.
        Map<String, Object> values = new LinkedHashMap<>();
        Map<String, String> types = new LinkedHashMap<>();
        for (int column = 0; column < model.getColumnCount(); column++) {
            String name = model.grid().column(column).toLowerCase(java.util.Locale.ROOT);
            values.put(name, model.getValueAt(row, column));
            types.put(name, model.grid().types().get(column));
        }
        String origin = rowName(row);
        Rectangle at = grid.visibleCellRect(grid.convertRowIndexToView(row), grid.convertColumnIndexToView(cell[1]), true);
        ConnectionConfig config = host.config();
        String database = host.database(), table = host.table().getName();
        host.status("Finding rows referencing " + origin + "…", DatabaseUi.Tone.BUSY);
        host.tasks().submit(() -> {
            try (var read = host.tasks().openRead(config)) {
                List<Referencing> found = new ArrayList<>();
                for (ReferencingColumn column : MetadataService.getInstance().getReferencingColumns(read.connection(), config, database, table)) {
                    if (found.size() == MAX_REFERENCING) break;
                    String key = column.referencedColumn().toLowerCase(java.util.Locale.ROOT);
                    Object value = values.get(key);
                    if (value == null || !values.containsKey(key)) continue;
                    String literal = host.literal(value, types.get(key));
                    String condition = DdlService.quoteIdentifier(config, column.column()) + " = " + literal;
                    String namespace = column.namespace() == null ? database : column.namespace();
                    long rows = DataService.getInstance().countRows(read.connection(), config, namespace, column.table(), condition);
                    found.add(new Referencing(column, condition, String.valueOf(value), rows));
                }
                SwingUtilities.invokeLater(() -> showReferencing(origin, found, at));
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> host.status("Could not find rows referencing " + origin + ": " + error.getMessage(), DatabaseUi.Tone.ERROR));
            }
        });
    }

    private void showReferencing(String origin, List<Referencing> found, Rectangle at) {
        if (!grid.isShowing()) return;
        if (found.isEmpty()) { host.status("No foreign key points at " + host.table().getName(), DatabaseUi.Tone.NORMAL); return; }
        host.status(found.stream().mapToLong(Referencing::rows).sum() + " rows reference " + origin, DatabaseUi.Tone.NORMAL);
        BaseListPopupStep<Referencing> step = new BaseListPopupStep<>("Rows Referencing " + origin, found) {
            @Override public @NotNull String getTextFor(Referencing value) {
                return value.column().table() + "." + value.column().column() + "  ·  " + QueryResult.formatRowCount(value.rows());
            }
            @Override public Icon getIconFor(Referencing value) { return AllIcons.Nodes.DataTables; }
            @Override public boolean isSelectable(Referencing value) { return value.rows() > 0; }
            @Override public PopupStep<?> onChosen(Referencing value, boolean finalChoice) {
                return doFinalStep(() -> {
                    ReferencingColumn column = value.column();
                    String namespace = column.namespace() == null ? host.database() : column.namespace();
                    open(namespace, column.table(), new TableNavigation(value.condition(), column.column(), java.util.Set.of(value.shown()),
                            origin, null, back()));
                });
            }
        };
        var popup = JBPopupFactory.getInstance().createListPopup(step);
        popup.setAdText("Enter opens a tab filtered by the key", SwingConstants.LEFT);
        popup.show(new RelativePoint(grid, new Point(at.x + at.width / 2, at.y + at.height)));
    }

    // ------------------------------------------------------------------ Ctrl+Click and Ctrl-hover

    /** A plain click with the platform's navigation modifier on a key cell goes to its row; the table neither selects nor edits. */
    private boolean linkClick(MouseEvent event) {
        if (event.getButton() != MouseEvent.BUTTON1 || (event.getModifiersEx() & MODIFIERS) != MOUSE_MODIFIER) return false;
        int[] cell = cellAt(event.getPoint());
        if (cell == null) return false;
        Jump jump = jump(cell[1], List.of(cell[0]));
        if (jump == null || !jump.possible()) return false;
        if (event.getID() == MouseEvent.MOUSE_PRESSED && host.finishEditing()) {
            grid.changeSelection(grid.convertRowIndexToView(cell[0]), grid.convertColumnIndexToView(cell[1]), false, false);
            goTo(jump);
        }
        return true;
    }

    private void hover(MouseEvent event) {
        int[] cell = (event.getModifiersEx() & MODIFIERS) == MOUSE_MODIFIER ? cellAt(event.getPoint()) : null;
        Jump jump = cell == null ? null : jump(cell[1], List.of(cell[0]));
        if (jump == null || !jump.possible()) { clearHover(); return; }
        if (hovered != null && hovered[0] == cell[0] && hovered[1] == cell[1]) return;
        clearHover();
        hovered = cell;
        grid.putClientProperty(HOVER, cell);
        grid.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        repaint(cell);
        hintTimer.restart();
    }

    private void clearHover() {
        hintTimer.stop();
        closeHint();
        if (hovered == null) return;
        int[] cell = hovered;
        hovered = null;
        grid.putClientProperty(HOVER, null);
        grid.setCursor(Cursor.getDefaultCursor());
        repaint(cell);
    }

    /** The target row's first values under the hovered cell, read once per key and cached for the editor's lifetime. */
    private void showHint() {
        int[] cell = hovered;
        Jump jump = cell == null ? null : jump(cell[1], List.of(cell[0]));
        if (jump == null || !jump.possible()) return;
        ColumnReference reference = jump.reference();
        String namespace = reference.namespace() == null ? host.database() : reference.namespace();
        String where = ForeignKeyJump.condition(DdlService.quoteIdentifier(host.config(), reference.column()), jump.literals());
        String key = namespace + "\n" + reference.table() + "\n" + where;
        String title = ForeignKeyJump.target(reference.table(), reference.column(), jump.shown());
        String cached = previews.get(key);
        if (cached != null) { openHint(cell, title, cached); return; }
        ConnectionConfig config = host.config();
        host.tasks().submit(() -> {
            String preview;
            try (var read = host.tasks().openRead(config)) {
                QueryResult result = DataService.getInstance().fetchData(read.connection(), config, namespace, reference.table(), where, "", 1, 0);
                preview = result.hasError() ? "Preview unavailable" : preview(result, reference.column());
            } catch (Exception error) {
                preview = "Preview unavailable";
            }
            String text = preview;
            SwingUtilities.invokeLater(() -> {
                if (!text.equals("Preview unavailable")) previews.put(key, text);
                if (hovered == cell) openHint(cell, title, text);
            });
        });
    }

    /** Up to three values of the row besides the key itself, or a note that there is no such row. */
    static String preview(QueryResult result, String keyColumn) {
        if (result.getRows().isEmpty()) return "No such row";
        List<String> parts = new ArrayList<>();
        List<Object> row = result.getRows().getFirst();
        for (int i = 0; i < row.size() && parts.size() < 3; i++) {
            Object value = row.get(i);
            if (value == null || result.getColumnNames().get(i).equalsIgnoreCase(keyColumn) || value instanceof byte[]) continue;
            String text = String.valueOf(value);
            parts.add(text.length() > 40 ? text.substring(0, 39) + "…" : text);
        }
        return parts.isEmpty() ? "1 row" : String.join(" · ", parts);
    }

    private void openHint(int[] cell, String title, String body) {
        closeHint();
        if (!grid.isShowing()) return;
        JPanel content = new JPanel(new GridLayout(0, 1, 0, JBUI.scale(2)));
        content.setBorder(JBUI.Borders.empty(6, 10));
        JBLabel head = new JBLabel(title, Icons.FOREIGN_KEY, SwingConstants.LEFT);
        head.setFont(head.getFont().deriveFont(Font.BOLD));
        content.add(head);
        content.add(new JBLabel(body));
        JBLabel keys = new JBLabel((SystemInfo.isMac ? "⌘-Click" : "Ctrl+Click") + " or " + keyText(IdeActions.ACTION_GOTO_DECLARATION, "Ctrl+B") + " to open");
        keys.setForeground(UIManager.getColor("Label.disabledForeground"));
        content.add(keys);
        Rectangle rect = grid.visibleCellRect(grid.convertRowIndexToView(cell[0]), grid.convertColumnIndexToView(cell[1]), true);
        hint = JBPopupFactory.getInstance().createComponentPopupBuilder(content, null)
                .setRequestFocus(false).setFocusable(false).setResizable(false).setMovable(false).setCancelOnClickOutside(true).createPopup();
        hint.show(new RelativePoint(grid, new Point(rect.x + JBUI.scale(8), rect.y + rect.height + JBUI.scale(4))));
    }

    private void closeHint() {
        if (hint != null) { hint.cancel(); hint = null; }
    }

    // ------------------------------------------------------------------ cells

    private int[] leadCell() {
        int viewRow = grid.getSelectionModel().getLeadSelectionIndex(), viewColumn = grid.getColumnModel().getSelectionModel().getLeadSelectionIndex();
        if (viewRow < 0 || viewColumn < 0 || viewRow >= grid.getRowCount() || viewColumn >= grid.getColumnCount()) return null;
        return new int[]{grid.convertRowIndexToModel(viewRow), grid.convertColumnIndexToModel(viewColumn)};
    }

    /** The selected rows as model rows, lead first; just the lead when it is outside the selection. */
    private List<Integer> selectedRows(int lead) {
        List<Integer> rows = new ArrayList<>(List.of(lead));
        for (int viewRow : grid.getSelectedRows()) {
            int row = grid.convertRowIndexToModel(viewRow);
            if (row != lead) rows.add(row);
        }
        return rows;
    }

    private int[] cellAt(Point point) {
        int viewRow = grid.rowAtPoint(point), viewColumn = grid.columnAtPoint(point);
        if (viewRow < 0 || viewColumn < 0) return null;
        return new int[]{grid.convertRowIndexToModel(viewRow), grid.convertColumnIndexToModel(viewColumn)};
    }

    private boolean isNull(int row, int column) { return model.getValueAt(row, column) == null; }

    /** The row as the footer names it: table and primary key values, or its row number. */
    private String rowName(int row) {
        List<String> keys = new ArrayList<>();
        for (String name : host.table().getPrimaryKeyColumnNames()) {
            int column = model.grid().columnIndex(name);
            if (column >= 0) keys.add(String.valueOf(model.getValueAt(row, column)));
        }
        return ForeignKeyJump.row(host.table().getName(), keys, row + 1);
    }

    private void repaint(int[] cell) {
        int viewRow = grid.convertRowIndexToView(cell[0]), viewColumn = grid.convertColumnIndexToView(cell[1]);
        if (viewRow >= 0 && viewColumn >= 0) grid.repaint(grid.getCellRect(viewRow, viewColumn, true));
    }

    private static KeyStroke shortcut(String actionId, KeyStroke fallback) {
        try {
            for (Shortcut shortcut : KeymapUtil.getActiveKeymapShortcuts(actionId).getShortcuts())
                if (shortcut instanceof KeyboardShortcut key && key.getSecondKeyStroke() == null) return key.getFirstKeyStroke();
        } catch (RuntimeException noKeymap) { /* previews without an application */ }
        return fallback;
    }

    private static String keyText(String actionId, String fallback) {
        try {
            String text = KeymapUtil.getFirstKeyboardShortcutText(actionId);
            return text.isEmpty() ? fallback : text;
        } catch (RuntimeException noKeymap) { return fallback; }
    }
}
