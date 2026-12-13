package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.grid.ColumnLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.util.*;
import java.util.List;

/**
 * The Columns popup: every column of the table in the grid's order with its type, a checkbox that shows or hides it
 * and a pin. Typing filters by name, Space shows or hides, Alt+Up/Alt+Down moves, clicking the pin pins or unpins, and
 * Reset Layout returns to the table's own order. Changes apply to the grid at once; the popup stays open.
 */
final class ColumnsPopup {
    record Entry(String name, String type, boolean hidden, boolean pinned, String section) {}

    private final GridColumns columns;
    private final DefaultListModel<Entry> entries = new DefaultListModel<>();
    private final JBList<Entry> list = new JBList<>(entries);
    private final SearchTextField search = new SearchTextField(false);
    private final JPanel content = new JPanel(new BorderLayout());

    private ColumnsPopup(GridColumns columns) {
        this.columns = columns;
        search.getTextEditor().getEmptyText().setText("Find column");
        search.addDocumentListener(new com.intellij.ui.DocumentAdapter() {
            @Override protected void textChanged(javax.swing.event.DocumentEvent event) { rebuild(selectedName()); }
        });
        search.getTextEditor().addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.VK_DOWN || event.getKeyCode() == KeyEvent.VK_UP) {
                    list.requestFocusInWindow();
                    list.dispatchEvent(event);
                    event.consume();
                }
            }
        });
        list.getEmptyText().setText("No column matches");
        list.setCellRenderer(this::render);
        list.getAccessibleContext().setAccessibleName("Columns");
        list.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent event) {
                Entry entry = list.getSelectedValue();
                if (event.getKeyCode() == KeyEvent.VK_SPACE && entry != null) { toggleHidden(entry); event.consume(); }
                else if (event.isAltDown() && (event.getKeyCode() == KeyEvent.VK_UP || event.getKeyCode() == KeyEvent.VK_DOWN) && entry != null) {
                    move(entry, event.getKeyCode() == KeyEvent.VK_UP ? -1 : 1);
                    event.consume();
                } else if (event.getKeyCode() == KeyEvent.VK_BACK_SPACE && !search.getText().isEmpty()) {
                    search.setText(search.getText().substring(0, search.getText().length() - 1));
                    event.consume();
                }
            }
            @Override public void keyTyped(KeyEvent event) {
                char typed = event.getKeyChar();
                if (typed == ' ' || Character.isISOControl(typed) || event.isAltDown() || event.isControlDown() || event.isMetaDown()) return;
                search.setText(search.getText() + typed);
                event.consume();
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseReleased(MouseEvent event) {
                int index = list.locationToIndex(event.getPoint());
                if (index < 0 || !SwingUtilities.isLeftMouseButton(event)) return;
                Rectangle cell = list.getCellBounds(index, index);
                if (cell == null || !cell.contains(event.getPoint())) return;
                Entry entry = entries.get(index);
                int x = event.getX() - cell.x;
                if (x < JBUI.scale(34)) toggleHidden(entry);
                else if (x > cell.width - JBUI.scale(30)) togglePin(entry);
            }
        });
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.setBorder(JBUI.Borders.empty(6, 6, 4, 6));
        top.add(search);
        content.add(top, BorderLayout.NORTH);
        JBScrollPane scroll = new JBScrollPane(list);
        scroll.setBorder(JBUI.Borders.empty());
        content.add(scroll, BorderLayout.CENTER);
        content.add(footer(), BorderLayout.SOUTH);
        content.setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
        list.setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
        rebuild(null);
        list.setVisibleRowCount(Math.min(18, Math.max(4, entries.size() + 2)));
        content.setPreferredSize(new Dimension(JBUI.scale(320), content.getPreferredSize().height));
    }

    /** Opens the popup under {@code anchor} when it is showing, else in the middle of {@code fallback}. */
    static void show(GridColumns columns, Component anchor, JComponent fallback) {
        ColumnsPopup popup = new ColumnsPopup(columns);
        if (!popup.entries.isEmpty()) popup.list.setSelectedIndex(0);
        JBPopup shown = JBPopupFactory.getInstance().createComponentPopupBuilder(popup.content, popup.list)
                .setRequestFocus(true).setFocusable(true).setCancelOnClickOutside(true).setResizable(true)
                .setTitle(null).setAdText(null).createPopup();
        if (anchor != null && anchor.isShowing()) shown.showUnderneathOf(anchor);
        else shown.showInCenterOf(fallback);
    }

    private JComponent footer() {
        JPanel footer = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        footer.setBackground(JBUI.CurrentTheme.Advertiser.background());
        footer.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLineTop(JBUI.CurrentTheme.Popup.separatorColor()), JBUI.Borders.empty(5, 10)));
        JBLabel hint = new JBLabel("Space: show/hide · Alt+↑↓: move");
        hint.setForeground(JBUI.CurrentTheme.Advertiser.foreground());
        hint.setFont(JBUI.Fonts.smallFont());
        footer.add(hint, BorderLayout.CENTER);
        ActionLink reset = new ActionLink("Reset Layout", event -> { columns.reset(); rebuild(selectedName()); });
        reset.setFont(JBUI.Fonts.smallFont());
        reset.setToolTipText("Table order, every column shown, nothing pinned");
        footer.add(reset, BorderLayout.EAST);
        return footer;
    }

    private String selectedName() { Entry entry = list.getSelectedValue(); return entry == null ? null : entry.name(); }

    private void rebuild(String select) {
        ColumnLayout layout = columns.layout();
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        boolean sections = query.isEmpty() && !layout.pinned().isEmpty();
        entries.clear();
        boolean pinnedSeen = false, scrollingSeen = false;
        for (String name : layout.order()) {
            if (!query.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(query)) continue;
            boolean pinned = layout.pinned().contains(name);
            String section = null;
            if (sections && pinned && !pinnedSeen) { section = "Pinned"; pinnedSeen = true; }
            if (sections && !pinned && !scrollingSeen) { section = "Scrolling"; scrollingSeen = true; }
            entries.addElement(new Entry(name, columns.typeOf(name), layout.hidden().contains(name), pinned, section));
        }
        int index = -1;
        for (int i = 0; i < entries.size() && select != null; i++) if (entries.get(i).name().equals(select)) index = i;
        if (index < 0 && !entries.isEmpty()) index = 0;
        if (index >= 0) { list.setSelectedIndex(index); list.ensureIndexIsVisible(index); }
    }

    private void toggleHidden(Entry entry) {
        if (entry.hidden()) columns.show(List.of(entry.name()));
        else columns.hide(List.of(entry.name()));
        rebuild(entry.name());
    }

    private void togglePin(Entry entry) {
        if (entry.pinned()) columns.unpin(entry.name()); else columns.pin(entry.name());
        rebuild(entry.name());
    }

    private void move(Entry entry, int step) {
        if (entry.hidden()) return;
        int at = columns.layout().shown().indexOf(entry.name());
        columns.move(entry.name(), at + step);
        rebuild(entry.name());
    }

    private Component render(JList<? extends Entry> source, Entry entry, int index, boolean selected, boolean focused) {
        JPanel cell = new JPanel(new BorderLayout());
        cell.setOpaque(false);
        if (entry.section() != null) {
            JBLabel section = new JBLabel(entry.section());
            section.setForeground(UIUtil.getContextHelpForeground());
            section.setFont(JBUI.Fonts.smallFont());
            section.setBorder(JBUI.Borders.empty(6, 10, 2, 10));
            cell.add(section, BorderLayout.NORTH);
        }
        JPanel row = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        row.setOpaque(true);
        row.setBackground(selected ? JBUI.CurrentTheme.List.Selection.background(source.hasFocus()) : source.getBackground());
        row.setBorder(JBUI.Borders.empty(1, 10));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        left.setOpaque(false);
        JCheckBox box = new JCheckBox();
        box.setSelected(!entry.hidden());
        box.setOpaque(false);
        left.add(box);
        JBLabel name = new JBLabel(entry.name());
        Color foreground = selected ? JBUI.CurrentTheme.List.Selection.foreground(source.hasFocus()) : source.getForeground();
        name.setForeground(entry.hidden() && !selected ? UIUtil.getContextHelpForeground() : foreground);
        if (entry.hidden()) {
            Map<TextAttribute, Object> strike = new HashMap<>(name.getFont().getAttributes());
            strike.put(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON);
            name.setFont(name.getFont().deriveFont(strike));
        }
        left.add(name);
        JBLabel type = new JBLabel(entry.type().toLowerCase(Locale.ROOT));
        type.setForeground(selected ? foreground : UIUtil.getContextHelpForeground());
        type.setFont(JBUI.Fonts.smallFont());
        left.add(type);
        row.add(left, BorderLayout.CENTER);
        JBLabel pin = new JBLabel(entry.pinned() ? AllIcons.General.PinSelected : selected ? AllIcons.General.Pin : null);
        pin.setPreferredSize(new Dimension(JBUI.scale(18), JBUI.scale(16)));
        pin.setToolTipText(entry.pinned() ? "Unpin" : "Pin");
        row.add(pin, BorderLayout.EAST);
        cell.add(row, BorderLayout.CENTER);
        cell.getAccessibleContext().setAccessibleName(entry.name() + ", " + entry.type() + (entry.hidden() ? ", hidden" : ", shown") + (entry.pinned() ? ", pinned" : ""));
        return cell;
    }
}
