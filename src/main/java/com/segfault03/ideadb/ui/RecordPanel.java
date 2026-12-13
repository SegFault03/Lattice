package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.TruncatedValue;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * The inspector's Record tab: every field of the grid's selected row, in column order, with its type and key, as an
 * editable value. Enter (or leaving the field) stages the text as a grid edit would; Escape restores it. Long, multi-line,
 * binary and truncated values are read-only here and open in the Cell tab. The record follows the grid's selection, and
 * previous/next move that selection.
 */
final class RecordPanel extends JPanel {
    private static final int LONG = 200;

    private final JTable table;
    private final GridTableModel model;
    private final BiConsumer<Integer, Integer> inspect;
    private final JBLabel title = new JBLabel();
    private final JButton previous, next;
    private final SearchTextField filter = new SearchTextField(false);
    private final JPanel fields = new ScrollableFields();
    private int row = -1;
    private int focusedColumn = -1;

    /** {@code inspect} opens a model row and column in the Cell tab; {@code close} hides the side panel. */
    RecordPanel(JTable table, GridTableModel model, BiConsumer<Integer, Integer> inspect, Runnable close) {
        super(new BorderLayout());
        this.table = table;
        this.model = model;
        this.inspect = inspect;
        getAccessibleContext().setAccessibleName("Record");
        setBorder(JBUI.Borders.empty(8, 10));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        previous = DatabaseUi.action("", AllIcons.Actions.PreviousOccurence, "Previous record (Alt+Up)");
        next = DatabaseUi.action("", AllIcons.Actions.NextOccurence, "Next record (Alt+Down)");
        JButton closeButton = DatabaseUi.action("", AllIcons.Actions.Close, "Close (Escape)");
        previous.addActionListener(event -> step(-1));
        next.addActionListener(event -> step(1));
        closeButton.addActionListener(event -> close.run());
        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        left.setOpaque(false);
        left.add(title);
        left.add(previous);
        left.add(next);
        titleRow.add(left, BorderLayout.WEST);
        titleRow.add(closeButton, BorderLayout.EAST);
        filter.getTextEditor().putClientProperty("JTextField.placeholderText", "Filter fields");
        filter.getTextEditor().getAccessibleContext().setAccessibleName("Filter fields");
        DatabaseUi.onTextChange(filter.getTextEditor(), this::rebuild);
        JPanel head = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        head.setOpaque(false);
        head.add(titleRow, BorderLayout.NORTH);
        head.add(filter, BorderLayout.SOUTH);
        add(head, BorderLayout.NORTH);
        fields.setOpaque(false);
        JBScrollPane scroll = new JBScrollPane(fields, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(JBUI.Borders.emptyTop(8));
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        add(scroll, BorderLayout.CENTER);
        JBLabel hint = new JBLabel("Alt+Up / Alt+Down: previous / next record");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        hint.setBorder(JBUI.Borders.emptyTop(6));
        add(hint, BorderLayout.SOUTH);
        InputMap keys = getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, KeyEvent.ALT_DOWN_MASK), "lattice.record.previous");
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, KeyEvent.ALT_DOWN_MASK), "lattice.record.next");
        getActionMap().put("lattice.record.previous", action(() -> step(-1)));
        getActionMap().put("lattice.record.next", action(() -> step(1)));
    }

    /** Shows the grid's selected row (or keeps the last one when nothing is selected). */
    void follow() {
        int selected = table.getSelectedRow();
        row = selected >= 0 ? table.convertRowIndexToModel(selected) : row >= 0 && row < model.getRowCount() ? row : -1;
        rebuild();
    }

    /** Moves the grid's selection, which the record follows. */
    void step(int delta) {
        int view = table.getSelectedRow();
        if (view < 0 && table.getRowCount() > 0) view = 0;
        int target = Math.max(0, Math.min(table.getRowCount() - 1, view + delta));
        if (target < 0) return;
        int column = Math.max(0, table.getSelectedColumn());
        table.changeSelection(target, column, false, false);
        follow();
    }

    int row() { return row; }

    private void rebuild() {
        Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        fields.removeAll();
        GridModel grid = model.grid();
        boolean present = row >= 0 && row < model.getRowCount();
        int viewRow = present ? table.convertRowIndexToView(row) : -1;
        title.setText(!present ? "No record" : grid.isNew(row) ? "New row" : "Record " + (viewRow + 1) + " of " + table.getRowCount());
        previous.setEnabled(present && viewRow > 0);
        next.setEnabled(present && viewRow < table.getRowCount() - 1);
        if (present) {
            String query = filter.getText().strip().toLowerCase(Locale.ROOT);
            GridBagConstraints c = new GridBagConstraints();
            c.anchor = GridBagConstraints.NORTHWEST;
            c.insets = JBUI.insets(3, 0, 3, 8);
            int line = 0;
            JComponent refocus = null;
            // Shown columns in the grid's order, then columns hidden in the grid: the record always has every field.
            List<Integer> order = new ArrayList<>();
            for (int view = 0; view < table.getColumnCount(); view++) order.add(table.convertColumnIndexToModel(view));
            int shown = order.size();
            for (int column = 0; column < grid.columnCount(); column++) if (!order.contains(column)) order.add(column);
            for (int at = 0; at < order.size(); at++) {
                int column = order.get(at);
                if (!query.isEmpty() && !grid.column(column).toLowerCase(Locale.ROOT).contains(query)) continue;
                c.gridy = line++;
                c.gridx = 0; c.weightx = 0; c.fill = GridBagConstraints.NONE;
                fields.add(name(grid, column, at >= shown), c);
                c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
                JComponent value = value(grid, column);
                fields.add(value, c);
                if (column == focusedColumn && focus != null && SwingUtilities.isDescendingFrom(focus, fields)) refocus = value;
            }
            if (line == 0) {
                JBLabel none = new JBLabel("No field matches '" + filter.getText().strip() + "'");
                none.setForeground(UIManager.getColor("Label.disabledForeground"));
                c.gridy = 0; c.gridx = 0; c.gridwidth = 2;
                fields.add(none, c);
                c.gridwidth = 1;
            }
            c.gridy = line + 1; c.weighty = 1;
            fields.add(Box.createGlue(), c);
            if (refocus != null) refocus.requestFocusInWindow();
        }
        fields.revalidate();
        fields.repaint();
    }

    private static JComponent name(GridModel grid, int column, boolean hidden) {
        JPanel name = new JPanel(new GridLayout(2, 1));
        name.setOpaque(false);
        name.add(new JBLabel(grid.column(column)));
        ColumnMetadata metadata = grid.columnMetadata(column);
        String type = grid.types().get(column).toLowerCase(Locale.ROOT);
        if (metadata != null && metadata.isPrimaryKey()) type += " · key";
        else if (metadata != null && metadata.isForeignKey()) type += " · foreign key";
        if (hidden) type += " · hidden in grid";
        JBLabel kind = new JBLabel(type);
        kind.setForeground(UIManager.getColor("Label.disabledForeground"));
        kind.setFont(kind.getFont().deriveFont(kind.getFont().getSize2D() - 1f));
        name.add(kind);
        name.setPreferredSize(new Dimension(JBUI.scale(120), name.getPreferredSize().height));
        name.setToolTipText(grid.column(column) + " · " + grid.types().get(column));
        return name;
    }

    private JComponent value(GridModel grid, int column) {
        Object value = model.getValueAt(row, column);
        ColumnMetadata metadata = grid.columnMetadata(column);
        boolean auto = value == RowDefaults.Value.USE_DEFAULT && grid.isNew(row) && metadata != null && metadata.isAutoIncrement();
        String text = value == null || value == RowDefaults.Value.USE_DEFAULT ? "" : CellValuePresentation.raw(value);
        boolean longValue = value instanceof byte[] || value instanceof TruncatedValue || text.length() > LONG || text.indexOf('\n') >= 0;
        if (longValue) {
            JPanel holder = new JPanel(new BorderLayout(JBUI.scale(6), 0));
            holder.setOpaque(false);
            String shown = value instanceof byte[] bytes ? CellValuePresentation.abbreviated(bytes) + " · " + bytes.length + " bytes"
                    : value instanceof TruncatedValue cut ? CellValuePresentation.abbreviated(cut)
                    : text.replace('\n', ' ').substring(0, Math.min(text.length(), 80)) + "…";
            holder.add(new JBLabel(shown), BorderLayout.CENTER);
            holder.add(new ActionLink("Open in Cell", (java.awt.event.ActionEvent event) -> inspect.accept(row, column)), BorderLayout.EAST);
            return holder;
        }
        JBTextField field = new JBTextField(text, 1);
        field.getAccessibleContext().setAccessibleName(grid.column(column));
        // SQL NULL and DEFAULT read as markers, italic as in the grid, never as text.
        field.getEmptyText().setText(value == null ? "NULL" : auto ? "(Auto)" : value == RowDefaults.Value.USE_DEFAULT ? "(Default)" : "",
                com.intellij.ui.SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES);
        boolean editable = model.isCellEditable(row, column);
        field.setEditable(editable);
        String error = grid.error(row, column);
        Color background = error != null ? GridCellRenderer.ERROR_BG : grid.isNew(row) ? GridCellRenderer.NEW_ROW_BG
                : grid.isModified(row, column) ? GridCellRenderer.MODIFIED_BG : null;
        if (background != null) field.setBackground(background);
        field.setToolTipText(error != null ? error : editable ? "Enter stages the value; Escape restores it" : null);
        int stagedRow = row;
        Runnable apply = () -> {
            if (!field.isEditable() || field.getText().equals(text) || stagedRow != row) return;
            focusedColumn = column;
            model.setValueAt(field.getText(), stagedRow, column);
        };
        field.addActionListener(event -> apply.run());
        field.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent event) { focusedColumn = column; }
            @Override public void focusLost(FocusEvent event) { if (!event.isTemporary()) apply.run(); }
        });
        field.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "lattice.record.restore");
        field.getActionMap().put("lattice.record.restore", action(() -> field.setText(text)));
        return field;
    }

    private static Action action(Runnable run) {
        return new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent event) { run.run(); } };
    }

    /** Fields wrap to the panel's width; only vertical scrolling. */
    private static final class ScrollableFields extends JPanel implements Scrollable {
        ScrollableFields() { super(new GridBagLayout()); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return JBUI.scale(16); }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return visible.height - JBUI.scale(32); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
