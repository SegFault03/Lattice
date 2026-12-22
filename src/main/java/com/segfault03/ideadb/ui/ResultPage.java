package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridClipboard;
import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.QueryResult;
import com.segfault03.ideadb.provider.DatabaseProviders;
import com.segfault03.ideadb.service.DdlService;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.run.SqlStatementKind;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.List;

/** The rows one statement returned, under a strip that says which statement and what can be done with them. */
final class ResultPage extends JPanel implements UiDataProvider {
    /** What the page asks of the tabs around it. */
    interface Host {
        void togglePin(ResultPage page);
        /** Shows, under {@code button}, the results this one can be compared with. */
        void chooseComparison(ResultPage page, JComponent button);
        void refuse(String title, String detail);
    }

    final ConsoleStatement statement;
    /** 0 while it is not pinned, else its place among the pinned ones. */
    private int pin;
    private final DatabaseTable table;
    private final GridFindBar findBar;
    private final GridClipboardActions clipboard;
    private final JBLabel outcome = new JBLabel();
    private final JButton pinButton = DatabaseUi.action("", AllIcons.General.Pin, "Pin"),
            compareButton = DatabaseUi.action("", AllIcons.Actions.Diff, "Compare With…");

    ResultPage(ConsoleStatement statement, ConnectionConfig config, Host host) {
        super(new BorderLayout());
        this.statement = statement;
        QueryResult result = statement.result;
        GridTableModel model = new GridTableModel(new GridModel(config.getType(), (index, name) -> column(result, index, name)), () -> false, () -> {});
        model.load(result.getColumnNames(), result.getColumnTypes(), result.getRows());
        table = new DatabaseTable(model);
        TableRowSorter<TableModel> rowFilter = new TableRowSorter<>(model) {
            @Override public boolean isSortable(int column) { return false; }
        };
        table.setRowSorter(rowFilter);
        table.setCellSelectionEnabled(true);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getColumnModel().getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setDefaultRenderer(Object.class, new GridCellRenderer(model, new GridCellRenderer.Inspection() {
            @Override public boolean headerSelected() { return false; }
            @Override public boolean cellInspected() { return false; }
            @Override public int row() { return -1; }
            @Override public int column() { return -1; }
        }));
        table.getEmptyText().setText("No rows");
        table.getAccessibleContext().setAccessibleName("Query result");
        table.sizeColumnsToContent();
        JBScrollPane scroll = table.createScrollPane();
        scroll.setRowHeaderView(new RowGutter(table, model, () -> 0));
        scroll.getRowHeader().setBackground(table.getTableHeader().getBackground());
        JPanel corner = new JPanel();
        corner.setBackground(table.getTableHeader().getBackground());
        scroll.setCorner(ScrollPaneConstants.UPPER_LEFT_CORNER, corner);

        findBar = new GridFindBar(table, model, rowFilter, null);
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_F, SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK), "lattice.find");
        table.getActionMap().put("lattice.find", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { findBar.open(); }
        });

        clipboard = new GridClipboardActions(table, model, new GridClipboardActions.Host() {
            @Override public boolean editable() { return false; }
            @Override public boolean finishEditing() { return true; }
            @Override public GridClipboard.Sql sql() { return copySql(statement, config); }
            @Override public List<String> primaryKeys() { return List.of(); }
            @Override public void pasted(String summary) {}
            @Override public void refuse(String title, String detail) { host.refuse(title, detail); }
        });
        JPopupMenu cellMenu = DatabaseUi.popupMenu();
        clipboard.installCopy(cellMenu);
        cellMenu.addPopupMenuListener(new com.intellij.ui.PopupMenuListenerAdapter() {
            @Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
                // A right-click outside the selection is about the cell under it.
                Point pointer = table.getMousePosition();
                int row = pointer == null ? -1 : table.rowAtPoint(pointer), column = pointer == null ? -1 : table.columnAtPoint(pointer);
                if (row >= 0 && column >= 0 && !table.isCellSelected(row, column)) table.changeSelection(row, column, false, false);
                clipboard.updateMenu();
            }
        });
        table.setComponentPopupMenu(cellMenu);

        JPanel strip = strip();
        JBLabel sql = RunSummary.plainLabel();
        sql.setText(statement.oneLine());
        sql.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        strip.add(sql, BorderLayout.CENTER);
        outcome.setForeground(DatabaseUi.SECONDARY_TEXT);
        outcome.setBorder(JBUI.Borders.emptyRight(4));
        JButton find = DatabaseUi.action("", AllIcons.Actions.Find, "Find");
        find.addActionListener(event -> findBar.open());
        pinButton.addActionListener(event -> host.togglePin(this));
        compareButton.addActionListener(event -> host.chooseComparison(this, compareButton));
        Box side = Box.createHorizontalBox();
        for (JComponent part : new JComponent[]{outcome, pinButton, compareButton, find}) side.add(part);
        strip.add(side, BorderLayout.EAST);
        JPanel heading = new JPanel(new BorderLayout());
        heading.add(strip, BorderLayout.NORTH);
        heading.add(findBar, BorderLayout.CENTER);
        add(heading, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
    }

    static JPanel strip() {
        JPanel strip = new JPanel(new WidthAwareBorderLayout(JBUI.scale(8), 0)) {
            @Override public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                return new Dimension(size.width, Math.max(size.height, JBUI.scale(31)));
            }
        };
        strip.setBorder(BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineBottom(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR), JBUI.Borders.empty(1, 10, 1, 6)));
        return strip;
    }

    private static ColumnMetadata column(QueryResult result, int index, String name) {
        boolean primary = result.getPrimaryKeyColumns().contains(index), foreign = result.getForeignKeyColumns().contains(index);
        return primary || foreign ? new ColumnMetadata(name, result.getColumnTypes().get(index), java.sql.Types.OTHER, 0, 0, true, primary, false, null).withForeignKey(foreign) : null;
    }

    private static GridClipboard.Sql copySql(ConsoleStatement statement, ConnectionConfig config) {
        return new GridClipboard.Sql() {
            @Override public String table() {
                List<SqlStatementKind.QualifiedName> tables = SqlStatementKind.targetTableNames(statement.sql, SqlDialects.of(config.getType()));
                if (tables.size() != 1) return "table_name";
                String schema = tables.getFirst().schema();
                return DdlService.formatTable(config, schema == null ? statement.database : schema, tables.getFirst().name());
            }
            @Override public String identifier(String name) { return DdlService.quoteIdentifier(config, name); }
            @Override public String literal(Object value, String type) { return DatabaseProviders.get(config.getType()).sqlLiteral(value, type); }
        };
    }

    int pin() { return pin; }

    void setPin(int pin) {
        this.pin = pin;
        pinButton.setIcon(pin > 0 ? AllIcons.General.PinSelected : AllIcons.General.Pin);
        pinButton.setToolTipText(pin > 0 ? "Unpin" : "Pin: keep this result when the console runs again");
        pinButton.getAccessibleContext().setAccessibleName(pin > 0 ? "Unpin" : "Pin");
    }

    /** @param current whether it is of the console's last run, where a line number still says which statement it is */
    void update(boolean current, boolean comparable) {
        outcome.setText((current ? "Line " + statement.line : "Run at " + statement.time()) + " · " + statement.outcome());
        compareButton.setEnabled(comparable);
        compareButton.setToolTipText(comparable ? "Compare With…" : "Nothing to compare with: pin this result and run again");
    }

    /** The IDE's Copy acts on the grid while the grid itself has the focus. */
    @Override public void uiDataSnapshot(@NotNull DataSink sink) {
        if (table != null && table.isFocusOwner()) sink.set(PlatformDataKeys.COPY_PROVIDER, clipboard);
    }
}
