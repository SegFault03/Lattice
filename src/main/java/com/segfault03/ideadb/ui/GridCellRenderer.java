package com.segfault03.ideadb.ui;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.TruncatedValue;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.sql.Types;

/** Styles grid cells by staged state (invalid, new, modified, inspected); NULL and DEFAULT stay italic in every state. */
final class GridCellRenderer extends DefaultTableCellRenderer {
    /** The inspector's view of the grid, which the renderer highlights. */
    interface Inspection {
        /** A header (whole column) is selected, so no cell shows as selected. */
        boolean headerSelected();
        /** The inspector shows one cell, at {@link #row()} and {@link #column()}. */
        boolean cellInspected();
        int row();
        int column();
    }

    private final GridTableModel model;
    private final Inspection inspection;

    GridCellRenderer(GridTableModel model, Inspection inspection) {
        this.model = model;
        this.inspection = inspection;
    }

    // Modified existing cell (UPDATE): Ocean / Cyan highlight
    /** Staged-state backgrounds, shared with the inspector's Record tab. */
    static final JBColor MODIFIED_BG = new JBColor(new Color(205, 232, 255), new Color(24, 72, 115));
    private final JBColor modifiedBg = MODIFIED_BG;
    private final JBColor modifiedFg = new JBColor(new Color(0, 45, 120), new Color(175, 225, 255));
    private final JBColor modifiedBorder = new JBColor(new Color(28, 125, 225), new Color(65, 155, 250));
    private final JBColor modifiedSelBg = new JBColor(new Color(175, 215, 250), new Color(36, 96, 152));

    // New inserted row cell (INSERT): Mint / Emerald highlight
    static final JBColor NEW_ROW_BG = new JBColor(new Color(220, 245, 225), new Color(24, 70, 44));
    private final JBColor newRowBg = NEW_ROW_BG;
    private final JBColor newRowFg = new JBColor(new Color(15, 90, 40), new Color(145, 240, 175));
    private final JBColor newRowBorder = new JBColor(new Color(38, 155, 78), new Color(72, 190, 118));
    private final JBColor newRowSelBg = new JBColor(new Color(195, 235, 205), new Color(34, 92, 60));

    // Marked for deletion: rose tint, struck through, until Commit
    static final JBColor DELETED_BG = new JBColor(new Color(0xFCE8E8), new Color(0x4A2B2D)), DELETED_INK = new JBColor(new Color(0x9B2C2C), new Color(0xF2B8B5));
    private final JBColor deletedBg = DELETED_BG;
    private final JBColor deletedFg = DELETED_INK;
    private final JBColor deletedSelBg = new JBColor(new Color(0xF6CFCF), new Color(0x5C3336));

    // Validation Error: Rose / Red highlight
    static final JBColor ERROR_BG = new JBColor(new Color(255, 225, 225), new Color(90, 25, 30));
    private final JBColor errorBg = ERROR_BG;
    private final JBColor errorFg = new JBColor(new Color(180, 20, 20), new Color(255, 130, 130));
    private final JBColor errorBorder = new JBColor(new Color(220, 40, 40), new Color(240, 70, 70));
    private final JBColor errorSelBg = new JBColor(new Color(255, 200, 200), new Color(115, 35, 40));

    private final JBColor autoFg = new JBColor(new Color(120, 120, 120), new Color(155, 155, 155));
    private final JBColor inspectedBg = new JBColor(new Color(232, 241, 255), new Color(40, 52, 71));
    private final JBColor inspectedRowBg = new JBColor(new Color(246, 249, 253), new Color(37, 42, 50));
    private final JBColor inspectedBorder = new JBColor(new Color(56, 104, 204), new Color(110, 163, 255));

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                   boolean hasFocus, int row, int column) {
        if (inspection.headerSelected()) {
            isSelected = false;
            hasFocus = false;
        }
        Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);

        setFont(table.getFont());
        setBorder(JBUI.Borders.empty(0, 8));
        int modelRow = table.convertRowIndexToModel(row);
        int modelCol = table.convertColumnIndexToModel(column);
        GridModel grid = model.grid();
        String errorMsg = grid.error(modelRow, modelCol);
        boolean isModified = grid.isModified(modelRow, modelCol);
        boolean isNewRow = grid.isNew(modelRow);
        ColumnMetadata cm = grid.columnMetadata(modelCol);
        boolean isAuto = cm != null && cm.isAutoIncrement();
        boolean numeric = cm != null && switch (cm.getDataType()) {
            case Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT,
                    Types.NUMERIC, Types.DECIMAL, Types.REAL, Types.FLOAT, Types.DOUBLE -> true;
            default -> false;
        };
        setHorizontalAlignment(numeric || value instanceof Number ? SwingConstants.RIGHT : SwingConstants.LEFT);

        if (grid.isDeleted(modelRow)) {
            c.setBackground(isSelected ? deletedSelBg : deletedBg);
            c.setForeground(deletedFg);
            setFont(table.getFont().deriveFont(java.util.Map.of(java.awt.font.TextAttribute.STRIKETHROUGH, java.awt.font.TextAttribute.STRIKETHROUGH_ON)));
        } else if (errorMsg != null) {
            c.setBackground(isSelected ? errorSelBg : errorBg);
            c.setForeground(errorFg);
            setFont(table.getFont());
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(errorBorder, JBUI.scale(2)),
                    JBUI.Borders.empty(0, 6)
            ));
        } else if (isNewRow) {
            c.setBackground(isSelected ? newRowSelBg : newRowBg);
            c.setForeground(newRowFg);
            setFont(table.getFont());
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, JBUI.scale(2), 0, 0, newRowBorder),
                    JBUI.Borders.empty(0, 6)
            ));
            if (isAuto && value == RowDefaults.Value.USE_DEFAULT) {
                c.setForeground(autoFg);
                setFont(getFont().deriveFont(Font.ITALIC));
            }
        } else if (isModified) {
            c.setBackground(isSelected ? modifiedSelBg : modifiedBg);
            c.setForeground(modifiedFg);
            setFont(table.getFont());
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, JBUI.scale(2), 0, 0, modifiedBorder),
                    JBUI.Borders.empty(0, 6)
            ));
        } else {
            if (isSelected) {
                c.setBackground(table.getSelectionBackground());
                c.setForeground(table.getSelectionForeground());
                setFont(getFont().deriveFont(Font.PLAIN));
            } else {
                c.setBackground(inspection.cellInspected() && modelRow == inspection.row() ? inspectedRowBg : table.getBackground());
                if (value == null) {
                    c.setForeground(table.getForeground());
                    setFont(getFont().deriveFont(Font.ITALIC));
                } else if (isAuto) {
                    c.setForeground(table.getForeground());
                    setFont(getFont().deriveFont(Font.PLAIN));
                } else {
                    c.setForeground(table.getForeground());
                    setFont(getFont().deriveFont(Font.PLAIN));
                }
            }
        }

        if (hasFocus && errorMsg == null) {
            setBorder(BorderFactory.createCompoundBorder(
                    JBUI.Borders.customLine(JBColor.namedColor("Component.focusColor", new JBColor(0x3574F0, 0x548AF7))),
                    JBUI.Borders.empty(0, 7)));
        }
        if (!inspection.headerSelected() && inspection.cellInspected()
                && modelRow == inspection.row() && modelCol == inspection.column() && errorMsg == null) {
            if (!isModified && !isNewRow) {
                setBackground(inspectedBg);
                setForeground(table.getForeground());
            }
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(inspectedBorder, JBUI.scale(2)), JBUI.Borders.empty(0, 6)));
        }
        // SQL NULL and DEFAULT stay italic in every row state, so they never read as the text 'NULL' or '(Default)'.
        if (value == null || value == RowDefaults.Value.USE_DEFAULT) setFont(getFont().deriveFont(Font.ITALIC));
        if (value == null) {
            setText("NULL");
        } else if (value instanceof byte[] bytes) {
            setText(CellValuePresentation.abbreviated(bytes));
        } else if (value instanceof TruncatedValue cut) {
            setText(CellValuePresentation.abbreviated(cut));
        } else if (isAuto && value == RowDefaults.Value.USE_DEFAULT) {
            setText("(Auto)");
        }
        if (value != null && value != RowDefaults.Value.USE_DEFAULT && table.getClientProperty(GridFindBar.PROPERTY) instanceof GridFindBar find
                && find.highlightQuery() != null) {
            String marked = find.highlight(getText());
            if (marked != null) setText(marked);
        }
        if (table.getClientProperty(PasteArrival.PROPERTY) instanceof PasteArrival arrival)
            c.setBackground(arrival.paint(c.getBackground(), modelRow, modelCol));
        // Holding Ctrl (Cmd) over a foreign key makes it a link, as the code editor does for a reference.
        if (table.getClientProperty(ForeignKeyActions.HOVER) instanceof int[] hovered && hovered[0] == modelRow && hovered[1] == modelCol) {
            setFont(getFont().deriveFont(java.util.Map.of(java.awt.font.TextAttribute.UNDERLINE, java.awt.font.TextAttribute.UNDERLINE_ON)));
            if (!isSelected) setForeground(JBUI.CurrentTheme.Link.Foreground.ENABLED);
        }
        return c;
    }
}
