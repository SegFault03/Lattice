package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.colors.EditorColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.ui.JBColor;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridFind;
import com.segfault03.ideadb.grid.GridTableModel;

import javax.swing.*;
import javax.swing.event.TableModelListener;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The table editor's find bar (Ctrl+F): highlights the query in the loaded page, counts matches ("2 of 7 · this page"),
 * steps through them with Enter and Shift+Enter, and can show matching rows only. It never queries the database; with no
 * match on the page, a link hands the query to the editor to search all rows through WHERE.
 */
final class GridFindBar extends JPanel {
    static final String PROPERTY = "lattice.grid.find";
    private static final Color NO_MATCH = new JBColor(0xB3261E, 0xF2B8B5);
    private static final Color NO_MATCH_FIELD = new JBColor(0xFFDCDC, 0x5E3232);

    private final JTable table;
    private final GridTableModel model;
    private final TableRowSorter<TableModel> sorter;
    private final SearchTextField input = new SearchTextField(false);
    private final JBLabel count = new JBLabel();
    private final JBCheckBox matchCase = new JBCheckBox("Match case");
    private final JBCheckBox matchingOnly = new JBCheckBox("Matching rows only");
    private final ActionLink searchAll;
    /** What the bar searches: a page of the table, or the whole result of a query, which has no WHERE to search by. */
    private final String scope;
    private final Color fieldBackground;
    private final TableModelListener modelChanged = event -> SwingUtilities.invokeLater(this::refresh);
    private List<int[]> matches = List.of();

    /** {@code onSearchAll} receives the query and the match case choice when the link is used; null for a query's result. */
    GridFindBar(JTable table, GridTableModel model, TableRowSorter<TableModel> sorter, BiConsumer<String, Boolean> onSearchAll) {
        super(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        this.table = table;
        this.model = model;
        this.sorter = sorter;
        scope = onSearchAll == null ? "this result" : "this page";
        setBorder(JBUI.Borders.compound(JBUI.Borders.customLine(JBColor.border(), 1, 0, 0, 0), JBUI.Borders.empty(4, 8)));
        getAccessibleContext().setAccessibleName("Find in table");
        input.getTextEditor().setColumns(18);
        input.getTextEditor().getAccessibleContext().setAccessibleName("Find in " + scope);
        input.getTextEditor().putClientProperty("JTextField.placeholderText", "Find in " + scope);
        fieldBackground = input.getTextEditor().getBackground();
        count.getAccessibleContext().setAccessibleName("Find results");
        JButton previous = DatabaseUi.action("", AllIcons.Actions.PreviousOccurence, "Previous match (Shift+Enter)");
        JButton next = DatabaseUi.action("", AllIcons.Actions.NextOccurence, "Next match (Enter)");
        JButton close = DatabaseUi.action("", AllIcons.Actions.Close, "Close (Escape)");
        previous.addActionListener(event -> step(false));
        next.addActionListener(event -> step(true));
        close.addActionListener(event -> close());
        matchCase.addActionListener(event -> refresh());
        matchingOnly.setToolTipText(onSearchAll == null ? "Hide the other rows" : "Hide the other rows on this page; rows with staged changes stay visible");
        matchingOnly.addActionListener(event -> refresh());
        searchAll = new ActionLink("Search all rows with WHERE", (ActionEvent event) -> onSearchAll.accept(query(), matchCase.isSelected()));
        searchAll.setToolTipText("Search the text columns of every row with a WHERE condition");
        for (Component part : new Component[]{input, count, previous, next, matchCase, matchingOnly, searchAll, close}) add(part);
        DatabaseUi.onTextChange(input.getTextEditor(), () -> { refresh(); selectFrom(lead(), true); });
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close", this::close);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "next", () -> step(true));
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), "previous", () -> step(false));
        setVisible(false);
        table.putClientProperty(PROPERTY, this);
    }

    private void bind(KeyStroke key, String name, Runnable action) {
        input.getTextEditor().getInputMap().put(key, name);
        input.getTextEditor().getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { action.run(); }
        });
    }

    void open() {
        if (!isVisible()) {
            setVisible(true);
            model.addTableModelListener(modelChanged);
            refresh();
        }
        input.getTextEditor().selectAll();
        input.getTextEditor().requestFocusInWindow();
    }

    void close() {
        if (!isVisible()) return;
        setVisible(false);
        model.removeTableModelListener(modelChanged);
        matches = List.of();
        sorter.setRowFilter(null);
        table.repaint();
        table.requestFocusInWindow();
    }

    String query() { return input.getText(); }

    /** The query the renderer highlights, or null while the bar is closed or empty. */
    String highlightQuery() { return isVisible() && !query().isEmpty() ? query() : null; }

    boolean matchCase() { return matchCase.isSelected(); }

    /** Recounts matches after typing, an option change or new rows, and reapplies Matching rows only. */
    void refresh() {
        if (!isVisible()) return;
        String query = query();
        boolean caseSensitive = matchCase.isSelected();
        sorter.setRowFilter(matchingOnly.isSelected() && !query.isEmpty() ? new RowFilter<>() {
            @Override public boolean include(Entry<? extends TableModel, ? extends Integer> row) {
                int index = row.getIdentifier();
                // Staged rows stay in view, so an edit never makes its own row disappear.
                if (model.grid().isNew(index) || model.grid().isDeleted(index)) return true;
                for (int column = 0; column < model.getColumnCount(); column++) if (model.grid().isModified(index, column)) return true;
                // Hidden columns are not searched: a row kept for a match must show it.
                for (int view = 0; view < table.getColumnCount(); view++)
                    if (GridFind.matches(model.getValueAt(index, table.convertColumnIndexToModel(view)), query, caseSensitive)) return true;
                return false;
            }
        } : null);
        List<int[]> found = new ArrayList<>();
        if (!query.isEmpty())
            for (int row = 0; row < table.getRowCount(); row++)
                for (int column = 0; column < table.getColumnCount(); column++)
                    if (GridFind.matches(table.getValueAt(row, column), query, caseSensitive)) found.add(new int[]{row, column});
        matches = found;
        boolean none = !query.isEmpty() && found.isEmpty();
        searchAll.setVisible(none && scope.equals("this page"));
        input.getTextEditor().setBackground(none ? NO_MATCH_FIELD : fieldBackground);
        count.setForeground(none ? NO_MATCH : UIManager.getColor("Label.disabledForeground"));
        updateCount();
        table.repaint();
    }

    private void updateCount() {
        if (query().isEmpty()) { count.setText(" "); return; }
        if (matches.isEmpty()) { count.setText("No matches " + (scope.equals("this page") ? "on " : "in ") + scope); return; }
        int current = indexOf(lead());
        count.setText((current < 0 ? matches.size() + (matches.size() == 1 ? " match" : " matches") : current + 1 + " of " + matches.size()) + " · " + scope);
    }

    private void step(boolean forward) {
        if (matches.isEmpty()) return;
        int[] lead = lead();
        int current = indexOf(lead);
        if (current >= 0) select(matches.get(Math.floorMod(current + (forward ? 1 : -1), matches.size())));
        else selectFrom(lead, forward);
    }

    /** Selects the first match at or after {@code from} (or before it, going back), wrapping at the ends. */
    private void selectFrom(int[] from, boolean forward) {
        if (matches.isEmpty()) return;
        if (forward) {
            for (int[] match : matches) if (compare(match, from) >= 0) { select(match); return; }
            select(matches.getFirst());
        } else {
            for (int i = matches.size() - 1; i >= 0; i--) if (compare(matches.get(i), from) <= 0) { select(matches.get(i)); return; }
            select(matches.getLast());
        }
    }

    private void select(int[] match) {
        table.changeSelection(match[0], match[1], false, false);
        updateCount();
    }

    private int[] lead() {
        int row = table.getSelectionModel().getLeadSelectionIndex(), column = table.getColumnModel().getSelectionModel().getLeadSelectionIndex();
        return new int[]{Math.max(0, row), Math.max(0, column)};
    }

    private int indexOf(int[] cell) {
        if (!table.isCellSelected(cell[0], cell[1])) return -1;
        for (int i = 0; i < matches.size(); i++) if (compare(matches.get(i), cell) == 0) return i;
        return -1;
    }

    private static int compare(int[] a, int[] b) { return a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]); }

    /** {@code text} as HTML with each occurrence of the query marked in the editor's search-result colour. */
    String highlight(String text) {
        String query = highlightQuery();
        List<Integer> found = GridFind.occurrences(text, query, matchCase.isSelected());
        if (found.isEmpty()) return null;
        Color mark = searchResultColor();
        String background = String.format("#%06x", mark.getRGB() & 0xffffff);
        StringBuilder html = new StringBuilder("<html><nobr>");
        int from = 0;
        for (int at : found) {
            html.append(escape(text.substring(from, at))).append("<span style='background:").append(background).append("'>")
                    .append(escape(text.substring(at, at + query.length()))).append("</span>");
            from = at + query.length();
        }
        return html.append(escape(text.substring(from))).append("</nobr></html>").toString();
    }

    private static Color searchResultColor() {
        try {
            TextAttributes attributes = EditorColorsManager.getInstance().getGlobalScheme().getAttributes(EditorColors.SEARCH_RESULT_ATTRIBUTES);
            if (attributes != null && attributes.getBackgroundColor() != null) return attributes.getBackgroundColor();
        } catch (RuntimeException noEditorColors) { /* previews without an application */ }
        return new JBColor(0xFFE58A, 0x5C4A1E);
    }

    private static String escape(String text) { return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
}
