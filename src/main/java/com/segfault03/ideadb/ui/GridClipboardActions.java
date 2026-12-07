package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.ide.CopyProvider;
import com.intellij.ide.PasteProvider;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.segfault03.ideadb.grid.GridClipboard;
import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.TruncatedValue;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Copy, Copy As and Paste for the table editor's grid. Ctrl+C copies TSV without column names, as spreadsheets expect;
 * Copy As writes one of {@link GridClipboard.Format}. Paste stages values from the anchor cell (the selection's top-left)
 * and counts what it could not place; Paste as New Rows stages one new row per clipboard row. Nothing reaches the
 * database before Commit.
 */
final class GridClipboardActions implements CopyProvider, PasteProvider {
    /** What the editor lends the grid's clipboard actions. */
    interface Host {
        /** The table accepts edits now (not busy, not a view, not closed). */
        boolean editable();
        boolean finishEditing();
        GridClipboard.Sql sql();
        List<String> primaryKeys();
        /** States a finished paste in the footer. */
        void pasted(String summary);
        /** Says why a copy or paste was refused, in the editor's banner. */
        void refuse(String title, String detail);
    }

    static final String COLUMN_NAMES_KEY = "lattice.grid.copyColumnNames";
    private static final KeyStroke COPY = KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK);
    private static final KeyStroke PASTE = KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK);
    private static final KeyStroke PASTE_ROWS = KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);

    private final JTable table;
    private final GridTableModel model;
    private final Host host;
    private final PasteArrival arrival;
    private final JMenuItem copyItem = new JMenuItem("Copy", AllIcons.Actions.Copy);
    private final JMenu copyAsMenu = DatabaseUi.submenu("Copy As");
    private final Map<GridClipboard.Format, JMenuItem> formatItems = new LinkedHashMap<>();
    private final JCheckBoxMenuItem columnNamesItem = new JCheckBoxMenuItem("Include Column Names");
    private final JMenuItem pasteItem = new JMenuItem("Paste", AllIcons.Actions.MenuPaste);
    private final JMenuItem pasteRowsItem = new JMenuItem("Paste as New Rows");

    GridClipboardActions(JTable table, GridTableModel model, Host host) {
        this.table = table;
        this.model = model;
        this.host = host;
        arrival = new PasteArrival(table);
        copyItem.setAccelerator(COPY);
        copyItem.addActionListener(event -> copy(GridClipboard.Format.TSV, false));
        for (GridClipboard.Format format : GridClipboard.Format.values()) {
            JMenuItem item = new JMenuItem(format.label());
            item.addActionListener(event -> copy(format, columnNames()));
            formatItems.put(format, item);
            copyAsMenu.add(item);
        }
        copyAsMenu.addSeparator();
        columnNamesItem.setToolTipText("For TSV, CSV, Markdown and JSON; SQL always names its columns");
        columnNamesItem.addActionListener(event -> setColumnNames(columnNamesItem.isSelected()));
        copyAsMenu.add(columnNamesItem);
        pasteItem.setAccelerator(PASTE);
        pasteItem.setToolTipText("Overwrite from the selected cell; staged until Commit");
        pasteItem.addActionListener(event -> paste());
        pasteRowsItem.setAccelerator(PASTE_ROWS);
        pasteRowsItem.setToolTipText("Add a new row per clipboard row; staged until Commit");
        pasteRowsItem.addActionListener(event -> pasteAsNewRows());
        // Outside the IDE's keymap (previews, tests) the table's own bindings run the same commands.
        table.getActionMap().put("copy", action(() -> copy(GridClipboard.Format.TSV, false)));
        table.getActionMap().put("paste", action(this::paste));
        table.getInputMap(JComponent.WHEN_FOCUSED).put(PASTE_ROWS, "lattice.pasteAsNewRows");
        table.getActionMap().put("lattice.pasteAsNewRows", action(this::pasteAsNewRows));
    }

    /** Ctrl+Shift+V is the IDE's Paste from History; inside the grid it pastes new rows. */
    void registerShortcuts(com.intellij.openapi.Disposable parent) {
        new DumbAwareAction() {
            @Override public void actionPerformed(@NotNull AnActionEvent event) { pasteAsNewRows(); }
            @Override public void update(@NotNull AnActionEvent event) { event.getPresentation().setEnabled(canPaste()); }
            @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
        }.registerCustomShortcutSet(new CustomShortcutSet(PASTE_ROWS), table, parent);
    }

    /** Adds Copy, Copy As, Paste and Paste as New Rows at the top of the cell menu. */
    void install(JPopupMenu menu) {
        menu.insert(pasteRowsItem, 0);
        menu.insert(pasteItem, 0);
        menu.insert(copyAsMenu, 0);
        menu.insert(copyItem, 0);
    }

    /** Called as the cell menu opens. */
    void updateMenu() {
        boolean selection = hasSelection();
        copyItem.setEnabled(selection);
        copyAsMenu.setEnabled(selection);
        columnNamesItem.setSelected(columnNames());
        String noUpdate = updateRefusal();
        JMenuItem update = formatItems.get(GridClipboard.Format.SQL_UPDATE);
        update.setEnabled(noUpdate == null);
        update.setToolTipText(noUpdate);
        pasteItem.setEnabled(selection && canPaste());
        pasteRowsItem.setEnabled(canPaste());
    }

    void stop() { arrival.stop(); }

    // CopyProvider and PasteProvider: the IDE's Copy and Paste actions while the grid has focus.
    @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
    @Override public void performCopy(@NotNull DataContext context) { copy(GridClipboard.Format.TSV, false); }
    @Override public boolean isCopyEnabled(@NotNull DataContext context) { return hasSelection(); }
    @Override public boolean isCopyVisible(@NotNull DataContext context) { return true; }
    @Override public void performPaste(@NotNull DataContext context) { paste(); }
    @Override public boolean isPastePossible(@NotNull DataContext context) { return hasSelection() && host.editable(); }
    @Override public boolean isPasteEnabled(@NotNull DataContext context) { return hasSelection() && canPaste(); }

    void copy(GridClipboard.Format format, boolean columnNames) {
        if (!hasSelection() || !host.finishEditing()) return;
        int[] rows = table.getSelectedRows(), columns = table.getSelectedColumns();
        GridModel grid = model.grid();
        List<String> names = new ArrayList<>(), types = new ArrayList<>();
        int[] modelColumns = IntStream.of(columns).map(table::convertColumnIndexToModel).toArray();
        for (int column : modelColumns) { names.add(grid.column(column)); types.add(grid.types().get(column)); }
        List<List<Object>> values = new ArrayList<>();
        List<Map<String, Object>> keys = new ArrayList<>();
        Map<String, String> keyTypes = new LinkedHashMap<>();
        List<String> primaryKeys = host.primaryKeys();
        for (String key : primaryKeys) { int index = grid.columnIndex(key); if (index >= 0) keyTypes.put(key, grid.types().get(index)); }
        for (int row : rows) {
            int modelRow = table.convertRowIndexToModel(row);
            List<Object> line = new ArrayList<>();
            for (int column : modelColumns) {
                Object value = model.getValueAt(modelRow, column);
                if (value instanceof TruncatedValue) {
                    host.refuse("Some selected values are truncated and would copy incomplete",
                            "Open the cell in the inspector to load its full value, or export all persisted rows.");
                    return;
                }
                line.add(value);
            }
            values.add(line);
            if (format == GridClipboard.Format.SQL_UPDATE && !grid.isNew(modelRow)) keys.add(grid.originalKeys(modelRow, primaryKeys));
        }
        try {
            String text = GridClipboard.format(format, new GridClipboard.Block(names, types, values, keys, keyTypes),
                    columnNames && format.optionalHeader(), host.sql());
            CopyPasteManager.getInstance().setContents(new StringSelection(text));
        } catch (IllegalArgumentException refused) {
            host.refuse("Cannot copy as " + format.label(), refused.getMessage());
        }
    }

    void paste() {
        List<List<String>> clipboard = clipboard();
        if (clipboard == null || !hasSelection() || !canPaste() || !host.finishEditing()) return;
        int anchorRow = table.getSelectedRows()[0], anchorColumn = table.getSelectedColumns()[0];
        int[] rows = IntStream.range(anchorRow, table.getRowCount()).map(table::convertRowIndexToModel).toArray();
        int[] columns = IntStream.range(anchorColumn, table.getColumnCount()).map(table::convertColumnIndexToModel).toArray();
        List<int[]> fill = new ArrayList<>();
        for (int row : table.getSelectedRows())
            for (int column : table.getSelectedColumns())
                if (table.isCellSelected(row, column)) fill.add(new int[]{table.convertRowIndexToModel(row), table.convertColumnIndexToModel(column)});
        GridTableModel.PasteResult result = model.paste(clipboard, rows, columns, fill);
        arrival.start(result.cells());
        host.pasted(summary(result));
    }

    void pasteAsNewRows() {
        List<List<String>> clipboard = clipboard();
        if (clipboard == null || !canPaste() || !host.finishEditing()) return;
        int width = clipboard.stream().mapToInt(List::size).max().orElse(0);
        int[] selected = table.getSelectedColumns();
        // The selected columns when they hold every field; otherwise every column from the first selected one.
        int[] views = selected.length >= width && selected.length > 1 ? selected
                : IntStream.range(selected.length == 0 ? 0 : selected[0], table.getColumnCount()).toArray();
        int first = table.getRowCount();
        GridTableModel.PasteResult result = model.pasteAsNewRows(clipboard, IntStream.of(views).map(table::convertColumnIndexToModel).toArray());
        if (table.getRowCount() > first) {
            table.setRowSelectionInterval(first, table.getRowCount() - 1);
            table.setColumnSelectionInterval(0, table.getColumnCount() - 1);
            table.scrollRectToVisible(table.getCellRect(table.getRowCount() - 1, 0, true));
        }
        arrival.start(result.cells());
        int added = table.getRowCount() - first;
        host.pasted(skips(added == 1 ? "Pasted 1 new row" : "Pasted " + added + " new rows", result));
    }

    /** "Pasted 9 cells · 1 clipboard row skipped: past the last row · Commit to save". */
    static String summary(GridTableModel.PasteResult result) {
        int count = result.cells().size();
        return skips(count == 0 ? "Nothing pasted" : count == 1 ? "Pasted 1 cell" : "Pasted " + count + " cells", result);
    }

    private static String skips(String head, GridTableModel.PasteResult result) {
        StringBuilder text = new StringBuilder(head);
        if (result.readOnly() > 0) text.append(" · ").append(plural(result.readOnly(), "read-only cell")).append(" skipped");
        if (result.rowsPastEnd() > 0) text.append(" · ").append(plural(result.rowsPastEnd(), "clipboard row")).append(" skipped: past the last row");
        if (result.cellsPastEnd() > 0) text.append(" · ").append(plural(result.cellsPastEnd(), "cell")).append(" skipped: past the last column");
        if (!result.cells().isEmpty()) text.append(" · Commit to save");
        return text.toString();
    }

    private static String plural(int count, String noun) { return count + " " + noun + (count == 1 ? "" : "s"); }

    private List<List<String>> clipboard() {
        String text = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
        List<List<String>> rows = GridClipboard.parse(text);
        return rows.isEmpty() ? null : rows;
    }

    private boolean canPaste() {
        return host.editable() && CopyPasteManager.getInstance().areDataFlavorsAvailable(DataFlavor.stringFlavor);
    }

    private boolean hasSelection() { return table.getSelectedRowCount() > 0 && table.getSelectedColumnCount() > 0; }

    /** Why SQL UPDATE cannot be copied for this selection, or null. */
    private String updateRefusal() {
        if (host.primaryKeys().isEmpty()) return "SQL UPDATE needs a primary key";
        for (int row : table.getSelectedRows())
            if (model.grid().isNew(table.convertRowIndexToModel(row))) return "New rows are not in the database yet; copy them as SQL INSERT";
        return null;
    }

    private static boolean columnNames() {
        try { return PropertiesComponent.getInstance().getBoolean(COLUMN_NAMES_KEY, true); }
        catch (RuntimeException unavailable) { return true; }
    }

    private static void setColumnNames(boolean value) {
        try { PropertiesComponent.getInstance().setValue(COLUMN_NAMES_KEY, value, true); }
        catch (RuntimeException unavailable) { /* no application: keep the default */ }
    }

    private static Action action(Runnable run) {
        return new AbstractAction() { @Override public void actionPerformed(ActionEvent event) { run.run(); } };
    }
}
