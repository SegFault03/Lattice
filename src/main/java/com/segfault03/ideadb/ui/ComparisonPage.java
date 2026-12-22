package com.segfault03.ideadb.ui;

import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.ResultDiff;
import com.segfault03.ideadb.grid.ResultDiff.Kind;
import com.segfault03.ideadb.model.TruncatedValue;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.font.TextAttribute;
import java.util.List;
import java.util.Map;

/** Two results in one grid: what changed, was added and was removed between them. */
final class ComparisonPage extends JPanel {
    final ConsoleStatement before, now;
    private final JComboBox<ResultDiff.Key> matchedBy;
    private final JBCheckBox onlyDifferences = new JBCheckBox("Only differences", true);
    private final JBLabel summary = RunSummary.plainLabel();
    private final String which;
    private final Rows model = new Rows();
    private final DatabaseTable table = new DatabaseTable(model);
    private ResultDiff diff;

    /** @param which says which two results these are: "Run at 14:02 and now" */
    ComparisonPage(ConsoleStatement before, ConsoleStatement now, String which) {
        super(new BorderLayout());
        this.before = before;
        this.now = now;
        this.which = which;
        matchedBy = DatabaseInputs.comboBox(ResultDiff.keys(before.result, now.result).toArray(ResultDiff.Key[]::new));
        matchedBy.addActionListener(event -> compare());
        onlyDifferences.addActionListener(event -> show(diff));
        onlyDifferences.setOpaque(false);

        table.setDefaultRenderer(Object.class, new Cell());
        table.setCellSelectionEnabled(true);
        table.getAccessibleContext().setAccessibleName("Compared results");
        JPanel strip = ResultPage.strip();
        strip.add(summary, BorderLayout.CENTER);
        JPanel side = new JPanel(new WrapLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
        side.setOpaque(false);
        JBLabel label = new JBLabel("Rows matched by");
        label.setForeground(DatabaseUi.SECONDARY_TEXT);
        label.setLabelFor(matchedBy);
        side.add(DatabaseUi.labeledInput(label, matchedBy));
        side.add(onlyDifferences);
        strip.add(side, BorderLayout.EAST);
        add(strip, BorderLayout.NORTH);
        add(table.createScrollPane(), BorderLayout.CENTER);
        compare();
    }

    private void compare() { show(new ResultDiff(before.result, now.result, (ResultDiff.Key) matchedBy.getSelectedItem())); }

    private void show(ResultDiff shown) {
        diff = shown;
        boolean cut = before.result.isTruncated() || now.result.isTruncated();
        summary.setText(which + ": " + diff.count(Kind.CHANGED) + " changed, " + diff.count(Kind.ADDED) + " added, "
                + diff.count(Kind.REMOVED) + " removed, " + diff.count(Kind.SAME) + " the same" + (cut ? " · Limit reached" : ""));
        summary.setToolTipText(cut ? "Max rows cut a result short, so a row past it can show as added or removed" : null);
        model.rows = onlyDifferences.isSelected() ? diff.rows().stream().filter(row -> row.kind() != Kind.SAME).toList() : diff.rows();
        table.getEmptyText().setText(diff.rows().isEmpty() ? "No rows" : "No differences");
        model.fireTableStructureChanged();
        table.sizeColumnsToContent();
    }

    private static String text(Object value) {
        return value == null ? "NULL" : value instanceof byte[] bytes ? CellValuePresentation.abbreviated(bytes)
                : value instanceof TruncatedValue cut ? CellValuePresentation.abbreviated(cut) : value.toString();
    }

    /** What happened to the row, then its cells; a changed cell reads "old  to  new", also when it is copied. */
    private final class Rows extends AbstractTableModel {
        private List<ResultDiff.Row> rows = List.of();
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return diff == null ? 0 : diff.columns().size() + 1; }
        @Override public String getColumnName(int column) { return column == 0 ? "" : diff.columns().get(column - 1); }
        @Override public Object getValueAt(int index, int column) {
            ResultDiff.Row row = rows.get(index);
            if (column == 0) return switch (row.kind()) { case SAME -> ""; case CHANGED -> "Changed"; case ADDED -> "Added"; case REMOVED -> "Removed"; };
            return diff.changed(row, column - 1) ? text(row.before().get(column - 1)) + "  to  " + text(row.now().get(column - 1)) : text(cell(row, column));
        }
        /** A column the newer result does not have still shows what the older one held. */
        private Object cell(ResultDiff.Row row, int column) { return diff.value(row, column - 1); }
    }

    private final class Cell extends DefaultTableCellRenderer {
        Cell() { putClientProperty("html.disable", Boolean.TRUE); }

        @Override public Component getTableCellRendererComponent(JTable owner, Object value, boolean selected, boolean focus, int index, int column) {
            super.getTableCellRendererComponent(owner, value, selected, focus, index, column);
            ResultDiff.Row row = model.rows.get(index);
            Object raw = column == 0 ? "" : model.cell(row, column);
            boolean removed = row.kind() == Kind.REMOVED, changed = column > 0 && diff.changed(row, column - 1);
            setBorder(JBUI.Borders.empty(0, 8));
            setHorizontalAlignment(raw instanceof Number ? RIGHT : LEFT);
            if (!selected) {
                setBackground(removed ? GridCellRenderer.DELETED_BG : row.kind() == Kind.ADDED ? GridCellRenderer.NEW_ROW_BG
                        : changed ? GridCellRenderer.MODIFIED_BG : owner.getBackground());
                setForeground(removed ? GridCellRenderer.DELETED_INK : owner.getForeground());
            }
            Font font = raw == null && !changed ? owner.getFont().deriveFont(Font.ITALIC) : owner.getFont();
            setFont(removed && column > 0 ? font.deriveFont(Map.of(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON)) : font);
            return this;
        }
    }
}
