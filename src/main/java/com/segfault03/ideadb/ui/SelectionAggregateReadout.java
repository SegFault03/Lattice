package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.PopupChooserBuilder;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.grid.SelectionAggregates;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The footer's selection readout: the selected cell count and one aggregate ("12 cells · Sum 2,239.08"), shown from
 * two selected cells up. Clicking it lists every aggregate with its value; choosing one shows it in the footer for every
 * table. Ctrl+Shift+C on the grid or in the list copies a value; the readout takes the table editor's arrival tint.
 * Rows marked for deletion are left out, as Commit will remove them.
 */
final class SelectionAggregateReadout extends JPanel {
    static final KeyStroke COPY = KeyStroke.getKeyStroke(KeyEvent.VK_C,
            (com.intellij.openapi.util.SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK) | InputEvent.SHIFT_DOWN_MASK);
    private static final String KIND_KEY = "lattice.grid.selectionAggregate";

    /** Reads a cell for the aggregates, by view row and column: typed as stored, so staged text edits count as numbers. */
    interface CellReader { Object read(int row, int column); }

    private final JTable table;
    private final CellReader cells;
    /** View rows to leave out: rows marked for deletion. */
    private final java.util.function.IntPredicate excluded;
    /** Reports a copy to the footer: the label, lower-cased, and the value as shown. */
    private final BiConsumer<String, String> copied;
    private final JBLabel lead = new JBLabel();
    private final JBLabel value = new JBLabel();
    private final Timer tint;
    private SelectionAggregates aggregates;
    private long tintStarted;
    /** The open chooser's list, while it is showing; Ctrl+Shift+C there copies its highlighted aggregate. */
    private JBList<SelectionAggregates.Kind> chooser;
    private SelectionAggregates chooserAggregates;

    SelectionAggregateReadout(JTable table, java.util.function.IntPredicate excluded, BiConsumer<String, String> copied) {
        this(table, table::getValueAt, excluded, copied);
    }

    SelectionAggregateReadout(JTable table, CellReader cells, java.util.function.IntPredicate excluded, BiConsumer<String, String> copied) {
        super(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        this.table = table;
        this.cells = cells;
        this.excluded = excluded;
        this.copied = copied;
        setOpaque(false);
        setBorder(JBUI.Borders.empty(1, 6));
        lead.setForeground(UIUtil.getContextHelpForeground());
        add(lead);
        add(value);
        add(new JBLabel(AllIcons.General.ArrowDown));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setToolTipText("Show all aggregates · " + KeyEvent.getModifiersExText(COPY.getModifiers()) + "+C copies");
        getAccessibleContext().setAccessibleName("Selection aggregates");
        setFocusable(true);
        addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) { if (SwingUtilities.isLeftMouseButton(event)) showChooser(); }
        });
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "lattice.aggregates");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "lattice.aggregates");
        getActionMap().put("lattice.aggregates", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { showChooser(); }
        });
        tint = new Timer(16, event -> {
            if (elapsed() > 600) ((Timer) event.getSource()).stop();
            repaint();
        });
        setVisible(false);
    }

    /** Recomputes from the grid's selected cells, as shown; hidden below two cells. */
    void update() {
        List<Object> values = new ArrayList<>();
        int[] rows = table.getSelectedRows(), columns = table.getSelectedColumns();
        if ((long) rows.length * columns.length >= 2)
            for (int row : rows) {
                if (excluded.test(row)) continue;
                for (int column : columns) if (table.isCellSelected(row, column)) values.add(cells.read(row, column));
            }
        aggregates = values.size() >= 2 ? SelectionAggregates.of(values) : null;
        setVisible(aggregates != null);
        if (aggregates == null) return;
        SelectionAggregates.Readout readout = aggregates.readout(preferred());
        lead.setText(count(aggregates.cells()) + "  ·  " + readout.label());
        value.setText(readout.text());
        getAccessibleContext().setAccessibleDescription(lead.getText() + " " + readout.text());
        revalidate();
        repaint();
    }

    /** Copies the aggregate the footer shows; false when no selection has one. */
    boolean copyShown() {
        if (aggregates == null) return false;
        SelectionAggregates.Readout readout = aggregates.readout(preferred());
        copy(readout.label(), readout.text(), readout.copyText());
        return true;
    }

    void stop() { tint.stop(); }

    /**
     * Ctrl+Shift+C (Cmd+Shift+C) with the grid or the open chooser focused. Called for every key event ahead of the
     * IDE's keymap, where Copy Path owns the keystroke; consumes it only when it copied something.
     */
    boolean copyKey(KeyEvent event) {
        if (event.getID() != KeyEvent.KEY_PRESSED || event.getKeyCode() != COPY.getKeyCode()) return false;
        int mask = InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK | InputEvent.ALT_DOWN_MASK;
        if ((event.getModifiersEx() & mask) != (COPY.getModifiers() & mask)) return false;
        Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        boolean done = chooser != null && focus == chooser ? copyHighlighted() : focus == table && isShowing() && copyShown();
        if (done) event.consume();
        return done;
    }

    private boolean copyHighlighted() {
        SelectionAggregates.Kind kind = chooser.getSelectedValue();
        if (kind == null || !chooserAggregates.applies(kind)) return false;
        copy(kind.label(), chooserAggregates.text(kind), chooserAggregates.copyText(kind));
        return true;
    }

    private void copy(String label, String shown, String text) {
        try { CopyPasteManager.getInstance().setContents(new StringSelection(text)); }
        catch (RuntimeException noApplication) { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null); }
        tintStarted = System.nanoTime();
        if (!tint.isRunning()) tint.start();
        repaint();
        copied.accept(label.toLowerCase(java.util.Locale.ROOT), shown);
    }

    private void showChooser() {
        if (aggregates == null) return;
        SelectionAggregates current = aggregates;
        JBList<SelectionAggregates.Kind> list = new JBList<>(SelectionAggregates.Kind.values());
        list.setCellRenderer((owner, kind, index, selected, focused) -> {
            JPanel row = new JPanel(new BorderLayout(JBUI.scale(24), 0));
            row.setBorder(JBUI.Borders.empty(3, 10));
            row.setBackground(UIUtil.getListBackground(selected, true));
            JBLabel name = new JBLabel(kind.label(), kind == preferred() ? AllIcons.Actions.Checked : com.intellij.util.ui.EmptyIcon.create(AllIcons.Actions.Checked), SwingConstants.LEFT);
            JBLabel text = new JBLabel(current.text(kind));
            Color foreground = current.applies(kind) ? UIUtil.getListForeground(selected, true) : UIUtil.getContextHelpForeground();
            name.setForeground(UIUtil.getListForeground(selected, true));
            text.setForeground(selected ? UIUtil.getListForeground(true, true) : foreground);
            row.add(name, BorderLayout.WEST);
            row.add(text, BorderLayout.EAST);
            return row;
        });
        list.setSelectedValue(preferred(), true);
        chooser = list;
        chooserAggregates = current;
        // Without an application (previews) no dispatcher runs, so the list keeps its own binding too.
        list.getInputMap(WHEN_FOCUSED).put(COPY, "lattice.copyAggregate");
        list.getActionMap().put("lattice.copyAggregate", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { copyHighlighted(); }
        });
        JBPopup popup = new PopupChooserBuilder<>(list)
                .setAdText("Enter shows it in the footer · " + KeyEvent.getModifiersExText(COPY.getModifiers()) + "+C copies")
                .setItemChosenCallback(kind -> { setPreferred(kind); update(); })
                .createPopup();
        popup.addListener(new com.intellij.openapi.ui.popup.JBPopupListener() {
            @Override public void onClosed(@org.jetbrains.annotations.NotNull com.intellij.openapi.ui.popup.LightweightWindowEvent event) {
                if (chooser == list) { chooser = null; chooserAggregates = null; }
            }
        });
        // The footer sits at the bottom of the editor, so the list opens above the readout.
        popup.show(new RelativePoint(this, new Point(0, -popup.getContent().getPreferredSize().height)));
    }

    @Override protected void paintComponent(Graphics g) {
        float alpha = tint.isRunning() ? PasteArrival.tint(elapsed()) : 0f;
        if (alpha > 0) {
            Color accent = ConnectionArrival.ACCENT;
            g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), Math.round(alpha * 255)));
            g.fillRect(0, 0, getWidth(), getHeight());
        }
        super.paintComponent(g);
    }

    private long elapsed() { return (System.nanoTime() - tintStarted) / 1_000_000; }

    private static String count(int cells) { return cells + " cells"; }

    static SelectionAggregates.Kind preferred() {
        try { return SelectionAggregates.Kind.valueOf(PropertiesComponent.getInstance().getValue(KIND_KEY, SelectionAggregates.Kind.SUM.name())); }
        catch (RuntimeException unavailable) { return SelectionAggregates.Kind.SUM; }
    }

    private static void setPreferred(SelectionAggregates.Kind kind) {
        try { PropertiesComponent.getInstance().setValue(KIND_KEY, kind.name(), SelectionAggregates.Kind.SUM.name()); }
        catch (RuntimeException unavailable) { /* no application: keep the default */ }
    }
}
