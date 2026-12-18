package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import com.intellij.util.ui.JBUI;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.segfault03.ideadb.editor.DatabaseEditorManager;
import com.segfault03.ideadb.grid.CellValue;
import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.grid.SortOrder;
import com.segfault03.ideadb.dialog.AlterTableDialog;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.model.QueryResult;
import com.segfault03.ideadb.model.TableMetadata;
import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.TruncatedValue;
import com.segfault03.ideadb.model.CellValueConverter;
import com.segfault03.ideadb.service.DataService;
import com.segfault03.ideadb.service.DatabaseConnectionManager;
import com.segfault03.ideadb.service.DdlService;
import com.segfault03.ideadb.service.ExportService;
import com.segfault03.ideadb.service.MetadataService;
import com.segfault03.ideadb.service.DatabaseChange;
import com.segfault03.ideadb.service.DatabaseChangeListener;
import com.segfault03.ideadb.sql.completion.SqlIdentifiers;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.view.EmbeddedSqlInput;
import com.segfault03.ideadb.sql.view.SqlInput;
import com.segfault03.ideadb.sql.view.SwingSqlInput;
import com.segfault03.ideadb.sql.view.ViewedSqlInput;
import com.segfault03.ideadb.state.TableDraftState;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.sql.Connection;
import java.util.*;
import java.util.List;

public class TableDataEditorPanel extends JPanel implements AutoCloseable, com.intellij.openapi.actionSystem.UiDataProvider {
    private final com.segfault03.ideadb.service.DatabaseTaskScope tasks=com.segfault03.ideadb.service.DatabaseTaskService.getInstance().newScope();
    private final Project project;
    private final ConnectionConfig config;
    private final String databaseName;
    private final TableMetadata tableMetadata;

    /** The WHERE and ORDER BY inputs: IDE editors with Lattice SQL support in the IDE, plain text fields where there is no project. */
    private SqlInput whereInput;
    private SqlInput orderInput;
    /** The text fields behind the inputs when there is no project to build editors in; null otherwise. */
    private JBTextField whereField;
    private JBTextField orderField;
    private JComboBox<String> pageSizeCombo;
    private JComboBox<String> autoRefreshCombo;
    private javax.swing.Timer autoRefreshTimer;

    private JButton prevPageBtn;
    private JButton nextPageBtn;
    private JBLabel pageLabel;
    private JBLabel statusLabel;
    // Banner subjects: a later success of the same operation clears its banner.
    private static final String BANNER_LOAD = "load", BANNER_COMMIT = "commit", BANNER_DELETE = "delete",
            BANNER_TRUNCATE = "truncate", BANNER_DDL = "ddl", BANNER_EXPORT = "export", BANNER_CLIPBOARD = "clipboard", BANNER_NAVIGATE = "navigate", BANNER_VALUE_FILE = "valueFile";
    private ErrorBanner banner;
    // A finished write the reload that follows it would otherwise overwrite in the footer.
    private String successNote;
    /** The last load's summary, which the footer returns to after showing a selection count. */
    private String loadSummary = "Ready";
    private DatabaseUi.Tone loadTone = DatabaseUi.Tone.NORMAL;
    private JButton saveBtn;
    private JButton revertBtn;
    private JButton filterBtn;
    private JButton clearFilterBtn;
    private JButton delRowBtn;
    private JButton addRowBtn;

    private DatabaseTable dataTable;
    private GridColumns gridColumns;
    private JButton columnsBtn;
    private GridTableModel tableModel;
    private GridClipboardActions clipboard;
    private ForeignKeyActions foreignKeys;
    private SelectionAggregateReadout aggregates;
    private javax.swing.Timer copiedStatus;
    /** The foreign-key jump the next load lands; cleared by that load. */
    private TableNavigation pendingNavigation;
    private GridFindBar findBar;
    private final com.intellij.openapi.Disposable clipboardShortcuts = com.intellij.openapi.util.Disposer.newDisposable("Lattice table clipboard");
    private WrappingLabel validationDetails;
    private CellDetailsPanel cellDetails;
    private RecordPanel recordPanel;
    /** The inspector's side panel: the Cell tab ({@link #cellDetails}) and the Record tab ({@link #recordPanel}). */
    private com.intellij.ui.components.JBTabbedPane sidePanel;
    private JLayeredPane gridOverlay;
    private ResizeHandle inspectorResizeHandle;
    private int inspectorWidth = -1;
    private JBScrollPane dataScroll;
    private JPanel tableWorkspace;
    private boolean inspectorVisible;
    private JButton inspectBtn;
    private String inspectedHeaderName;

    private int currentPage = 1;
    private int pageSize = 100;
    private boolean columnsFittedToRows;
    private long totalRowCount = -1;
    private String appliedWhere = "";
    private String appliedOrder = "";
    private enum ExportScope { PAGE, SELECTED, ALL_PERSISTED }
    private boolean mutationRunning;
    private boolean readRunning;
    private final List<JComponent> operationControls = new ArrayList<>();
    private final Map<JComponent, Boolean> enabledBeforeOperation = new IdentityHashMap<>();
    private long loadGeneration;
    private volatile boolean disposed;
    private boolean wasModified;
    private boolean refreshPending, refreshScheduled;
    private boolean tableUnavailable;
    private boolean restoringDraft;
    private boolean syncingPageSize;
    // Draft capture copies the whole page, so keystrokes are coalesced; close() flushes.
    private final javax.swing.Timer draftTimer = new javax.swing.Timer(400, event -> captureDraft());
    private com.intellij.util.messages.MessageBusConnection changeSubscription;

    public TableDataEditorPanel(Project project, ConnectionConfig config, String databaseName, TableMetadata tableMetadata) {
        this(project, config, databaseName, tableMetadata, null);
    }

    /** With {@code navigation}, the table opens as a foreign-key jump lands: filtered by the key, the target rows selected. */
    public TableDataEditorPanel(Project project, ConnectionConfig config, String databaseName, TableMetadata tableMetadata, TableNavigation navigation) {
        super(new WidthAwareBorderLayout());
        this.project = project;
        this.config = config;
        this.databaseName = databaseName;
        this.tableMetadata = tableMetadata;
        draftTimer.setRepeats(false);

        initUI();
        dataTable.addPropertyChangeListener("tableCellEditor", event -> scheduleRefresh());
        if (project != null) {
            changeSubscription = com.intellij.openapi.application.ApplicationManager.getApplication().getMessageBus().connect();
            changeSubscription.subscribe(DatabaseChangeListener.TOPIC, change -> {
                if (change.affects(config.getId(), databaseName, tableMetadata.getName())) requestRefresh();
            });
        }
        TableDraftState.Draft draft = project == null ? null : TableDraftState.getInstance(project).get(draftKey());
        if (draft == null && navigation != null) {
            whereInput.setText(navigation.where());
            pendingNavigation = navigation;
        }
        if (draft == null) loadData();
        else {
            restoringDraft = true;
            try {
                tableModel.restoreDraft(draft);
                if (draft.inspectorText != null) {
                    CellDetailsPanel.Cell cell = cellSnapshot(draft.inspectorRow, draft.inspectorColumn);
                    if (cell != null) {
                        cellDetails.restoreDraft(cell, draft.inspectorText, draft.inspectorKind);
                        setInspectorVisible(true);
                    }
                }
            } finally { restoringDraft = false; }
            updatePendingChangesState();
            setReadRunning(true);
            DatabaseUi.status(statusLabel, "Restoring draft · Loading columns…", DatabaseUi.Tone.BUSY);
            tasks.submit(() -> {
                try (var read = tasks.openRead(config)) {
                    Connection conn=read.connection();
                    List<ColumnMetadata> columns = MetadataService.getInstance().getColumns(conn, config, databaseName, tableMetadata.getName());
                    SwingUtilities.invokeLater(() -> {
                        if (disposed) return;
                        tableMetadata.setColumns(columns);
                        DatabaseUi.status(statusLabel, "Draft restored · Review changes before committing", DatabaseUi.Tone.NORMAL);
                        tableModel.refreshColumns();
                        setReadRunning(false);
                    });
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() -> { if (!disposed) { setReadRunning(false); DatabaseUi.status(statusLabel, "Draft preserved · Could not load columns", DatabaseUi.Tone.WARNING); statusLabel.setToolTipText(e.getMessage()); } });
                }
            });
        }
    }


    private void initUI() {
        tableWorkspace = new JPanel(new BorderLayout());
        JPanel heading = new JPanel(new WidthAwareBorderLayout());

        JButton refreshBtn = DatabaseUi.action("", AllIcons.Actions.Refresh, "Refresh table data");
        refreshBtn.addActionListener(e -> loadData());
        autoRefreshCombo = DatabaseInputs.comboBox(new String[]{"Auto: Off", "10s", "15s", "20s", "30s", "60s"});
        autoRefreshCombo.setToolTipText("Periodic auto-refresh interval");
        autoRefreshCombo.addActionListener(e -> onAutoRefreshChanged());

        whereInput = filterInput("where", 20, "SQL WHERE condition; press Enter to apply", "SQL WHERE condition");
        orderInput = filterInput("order by", 14, "SQL ORDER BY clause; blank uses the primary key when available", "SQL ORDER BY clause");
        whereInput.onSubmit(() -> loadData(1, pageSize));
        orderInput.onSubmit(() -> loadData(1, pageSize));
        filterBtn = DatabaseUi.action("Apply", AllIcons.Actions.Execute, "Apply filter and sort");
        filterBtn.addActionListener(e -> loadData(1, pageSize));
        whereInput.onChange(this::updateContextActions);
        orderInput.onChange(this::updateContextActions);
        clearFilterBtn = DatabaseUi.action("Clear", Icons.CLEAR, "Clear WHERE and ORDER BY clauses");
        clearFilterBtn.addActionListener(event -> {
            whereInput.setText("");
            orderInput.setText("");
        });
        JBLabel whereLabel = new JBLabel("WHERE");
        JBLabel orderLabel = new JBLabel("ORDER BY");
        JPanel filters = new TableFilterPanel(DatabaseUi.labeledInput(whereLabel, whereInput.component()),
                DatabaseUi.labeledInput(orderLabel, orderInput.component()), DatabaseUi.group(filterBtn, clearFilterBtn));
        filters.setBorder(BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineBottom(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR),
                JBUI.Borders.empty(2, 12, 6, 12)));

        pageSizeCombo = DatabaseInputs.comboBox(new String[]{"50", "100", "250", "500", "1000"});
        pageSizeCombo.setSelectedItem("100");
        pageSizeCombo.setToolTipText("Rows per page");
        pageSizeCombo.addActionListener(e -> {
            if (syncingPageSize) return;
            // A refused load must not leave the combo showing a size the grid does not use.
            if (!loadData(1, Integer.parseInt((String) pageSizeCombo.getSelectedItem()), false, false)) {
                syncingPageSize = true;
                try { pageSizeCombo.setSelectedItem(String.valueOf(pageSize)); } finally { syncingPageSize = false; }
            }
        });
        prevPageBtn = DatabaseUi.action("", AllIcons.Actions.Back, "Previous page");
        prevPageBtn.setEnabled(false);
        prevPageBtn.addActionListener(e -> { if (currentPage > 1) loadData(currentPage - 1, pageSize); });
        pageLabel = new JBLabel("Page 1");
        nextPageBtn = DatabaseUi.action("", AllIcons.Actions.Forward, "Next page");
        nextPageBtn.addActionListener(e -> loadData(currentPage + 1, pageSize));

        addRowBtn = DatabaseUi.action("", AllIcons.General.Add, "Add a new row");
        addRowBtn.addActionListener(e -> {
            if (tableModel != null && !isBusy() && !tableUnavailable) {
                tableModel.addRow();
                updatePendingChangesState();
            }
        });

        delRowBtn = DatabaseUi.action("", AllIcons.General.Remove, "Delete selected rows");
        delRowBtn.setToolTipText("Mark the selected rows for deletion; Commit applies it");
        delRowBtn.addActionListener(e -> deleteSelectedRows());
        JMenuItem nullBtn=new JMenuItem("Set to NULL");
        nullBtn.setToolTipText("Set every selected cell that allows it to SQL NULL");
        nullBtn.addActionListener(event -> {
            if(isBusy() || disposed || !finishCellEditing()) return;
            List<int[]> cells = selectedCells().stream().filter(cell -> canSetNull(cell[0], cell[1])).toList();
            tableModel.step("Set NULL on " + cells.size() + (cells.size() == 1 ? " Cell" : " Cells"),
                    () -> cells.forEach(cell -> tableModel.setValueAt(null, cell[0], cell[1])));
        });
        JMenuItem defaultBtn=new JMenuItem("Use database default");
        defaultBtn.setToolTipText("Use the database default for every selected cell whose column has one");
        defaultBtn.addActionListener(event -> {
            if(isBusy() || disposed || !finishCellEditing()) return;
            List<int[]> cells = selectedCells().stream().filter(cell -> canUseDefault(cell[0], cell[1])).toList();
            tableModel.step("Use Default in " + cells.size() + (cells.size() == 1 ? " Cell" : " Cells"),
                    () -> cells.forEach(cell -> tableModel.setValueAt(RowDefaults.Value.USE_DEFAULT, cell[0], cell[1])));
        });
        JMenuItem revertSelectedItem=new JMenuItem("Revert Selected", AllIcons.Actions.Rollback);
        revertSelectedItem.setToolTipText("Undo the staged changes and deletion marks of the selection");
        revertSelectedItem.addActionListener(event -> {
            if(isBusy() || disposed || !finishCellEditing()) return;
            List<int[]> cells=selectedCells();
            tableModel.revert(cells.stream().map(cell -> cell[0]).distinct().toList(), cells.stream().map(cell -> cell[1]).distinct().toList());
            updatePendingChangesState();
        });
        saveBtn = DatabaseUi.action("Commit", AllIcons.Actions.Checked, "Commit pending changes to the database");
        saveBtn.setBorder(JBUI.Borders.empty(4, 7));
        saveBtn.setIconTextGap(JBUI.scale(3));
        saveBtn.setEnabled(false);
        saveBtn.addActionListener(e -> commitChanges());
        revertBtn = DatabaseUi.action("Revert", AllIcons.Actions.Rollback, "Revert pending changes");
        revertBtn.setBorder(JBUI.Borders.empty(4, 7));
        revertBtn.setIconTextGap(JBUI.scale(3));
        revertBtn.setEnabled(false);
        revertBtn.addActionListener(e -> {
            if (isBusy()) return;
            if (cellDetails != null) cellDetails.cancelEditing();
            if (dataTable.isEditing()) dataTable.getCellEditor().cancelCellEditing();
            tableModel.revert();
            updatePendingChangesState();
            loadData();
        });

        JButton exportBtn = DatabaseUi.action("Export", AllIcons.ToolbarDecorator.Export, "Export data");
        exportBtn.setBorder(JBUI.Borders.empty(4, 3));
        exportBtn.setIconTextGap(JBUI.scale(3));
        exportBtn.setToolTipText("Choose current page, selected rows, or all persisted rows for export");
        exportBtn.addActionListener(e -> showExportMenu((Component) e.getSource()));

        JMenuItem truncateBtn = new JMenuItem("Truncate table…", AllIcons.General.Remove);
        truncateBtn.setToolTipText("Truncate table (permanently delete all rows)");
        truncateBtn.addActionListener(e -> truncateCurrentTable());

        JButton consoleBtn = DatabaseUi.action("", Icons.CONSOLE, "Open SQL console");
        consoleBtn.setToolTipText("Open interactive query console for " + (databaseName != null ? databaseName : "this database"));
        consoleBtn.addActionListener(e -> openSqlConsole());

        JButton optionsBtn = DatabaseUi.action("", AllIcons.Actions.MoreHorizontal, "Table options");
        JPopupMenu options = DatabaseUi.popupMenu();
        JMenuItem countItem = new JMenuItem("Count rows");
        countItem.addActionListener(e -> countRows());
        options.add(countItem);
        JMenuItem scriptItem = new JMenuItem("Run SQL script…", Icons.SQL_FILE);
        scriptItem.setToolTipText("Run a SQL script file against " + (databaseName != null ? databaseName : "this database"));
        scriptItem.addActionListener(e -> com.segfault03.ideadb.dialog.SqlScriptDialog.show(project, config, databaseName));
        options.add(scriptItem);
        options.addSeparator();
        options.add(truncateBtn);
        optionsBtn.addActionListener(e -> {
            Component invoker = (Component) e.getSource();
            options.show(invoker, 0, invoker.getHeight());
        });
        columnsBtn = DatabaseUi.action("Columns", AllIcons.Nodes.DataColumn, "Show, hide, order and pin columns (Ctrl+F12)");
        columnsBtn.setBorder(JBUI.Borders.empty(4, 7));
        columnsBtn.setIconTextGap(JBUI.scale(3));
        columnsBtn.getAccessibleContext().setAccessibleName("Columns");
        columnsBtn.addActionListener(e -> showColumnsPopup((Component) e.getSource()));
        inspectBtn = DatabaseUi.action("Inspect", AllIcons.Actions.Preview, "Show cell inspector (Alt+Enter)");
        inspectBtn.getAccessibleContext().setAccessibleName("Toggle cell inspector (Alt+Enter)");
        inspectBtn.addActionListener(e -> toggleInspector());
        JComponent toolbar = DatabaseActionToolbar.create(this, "Table actions",
                refreshBtn, null, addRowBtn, delRowBtn, null, saveBtn, revertBtn, null,
                exportBtn, consoleBtn, optionsBtn, columnsBtn, inspectBtn, null, autoRefreshCombo);
        operationControls.addAll(List.of(refreshBtn, filterBtn, clearFilterBtn, addRowBtn, delRowBtn, exportBtn,
                consoleBtn, optionsBtn, autoRefreshCombo, whereInput.component(), orderInput.component(),
                pageSizeCombo, prevPageBtn, nextPageBtn));
        heading.add(toolbar, BorderLayout.NORTH);
        heading.add(filters, BorderLayout.CENTER);
        banner = new ErrorBanner(project, new Insets(8, 12, 8, 12));
        JPanel belowFilters = new JPanel(new BorderLayout());
        belowFilters.setOpaque(false);
        belowFilters.add(banner, BorderLayout.NORTH);
        heading.add(belowFilters, BorderLayout.SOUTH);
        tableWorkspace.add(heading, BorderLayout.NORTH);

        tableModel = new GridTableModel(new GridModel(config.getType(), tableMetadata::getColumn),
                () -> !isBusy() && !disposed && !tableMetadata.isView(), this::updatePendingChangesState);
        dataTable = new DatabaseTable(tableModel);
        // Sorting is server side (ORDER BY); the sorter only hides rows for the find bar's Matching rows only.
        javax.swing.table.TableRowSorter<javax.swing.table.TableModel> rowFilter = new javax.swing.table.TableRowSorter<>(tableModel) {
            @Override public boolean isSortable(int column) { return false; }
        };
        dataTable.setRowSorter(rowFilter);
        findBar = new GridFindBar(dataTable, tableModel, rowFilter, this::searchAllRows);
        belowFilters.add(findBar, BorderLayout.SOUTH);
        KeyStroke find = KeyStroke.getKeyStroke(KeyEvent.VK_F, com.intellij.openapi.util.SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK);
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(find, "lattice.find");
        dataTable.getActionMap().put("lattice.find", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { if (finishGridCellEditing()) findBar.open(); }
        });
        dataTable.putClientProperty("lattice.showColumnIcons", Boolean.TRUE);
        dataTable.setCellSelectionEnabled(true);
        dataTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        dataTable.getColumnModel().getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        dataTable.setDefaultRenderer(Object.class, new GridCellRenderer(tableModel, new GridCellRenderer.Inspection() {
            @Override public boolean headerSelected() { return dataTable.getSelectedHeaderColumn() >= 0; }
            @Override public boolean cellInspected() { return inspectorVisible && cellDetails != null && !recordTab() && !cellDetails.isColumnMode(); }
            @Override public int row() { return cellDetails.inspectedRow(); }
            @Override public int column() { return cellDetails.inspectedColumn(); }
        }));
        JPopupMenu cellMenu = DatabaseUi.popupMenu();
        clipboard = new GridClipboardActions(dataTable, tableModel, new GridClipboardActions.Host() {
            @Override public boolean editable() { return !isBusy() && !disposed && !tableUnavailable && !tableMetadata.isView(); }
            @Override public boolean finishEditing() { return finishCellEditing(); }
            @Override public com.segfault03.ideadb.grid.GridClipboard.Sql sql() {
                return new com.segfault03.ideadb.grid.GridClipboard.Sql() {
                    @Override public String table() { return DdlService.formatTable(config, databaseName, tableMetadata.getName()); }
                    @Override public String identifier(String name) { return DdlService.quoteIdentifier(config, name); }
                    @Override public String literal(Object value, String type) {
                        return com.segfault03.ideadb.provider.DatabaseProviders.get(config.getType()).sqlLiteral(value, type);
                    }
                };
            }
            @Override public List<String> primaryKeys() { return tableMetadata.getPrimaryKeyColumnNames(); }
            @Override public void pasted(String summary) {
                banner.clear(BANNER_CLIPBOARD);
                // Invalid cells keep the footer that names them; the paste summary would hide them.
                if (tableModel.grid().errors().isEmpty()) DatabaseUi.status(statusLabel, summary, DatabaseUi.Tone.WARNING);
            }
            @Override public void refuse(String title, String detail) { banner.warning(BANNER_CLIPBOARD, title, detail, Map.of()); }
        });
        installUndoKeys();
        try { clipboard.registerShortcuts(clipboardShortcuts); }
        catch (RuntimeException noActionSystem) { /* previews without an action manager keep the table's own binding */ }
        JMenuItem inspectItem = new JMenuItem("Inspect", AllIcons.Actions.Preview);
        inspectItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.ALT_DOWN_MASK));
        inspectItem.addActionListener(event -> { if (!inspectorVisible) toggleInspector(); else if (recordTab()) sidePanel.setSelectedIndex(0); });
        JMenuItem recordItem = new JMenuItem("Show Record");
        recordItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK));
        recordItem.setToolTipText("Every field of this row in the inspector's Record tab");
        recordItem.addActionListener(event -> openRecord());
        JMenuItem deleteItem = new JMenuItem("Delete Rows", AllIcons.General.Remove);
        deleteItem.addActionListener(event -> deleteSelectedRows());
        cellMenu.add(inspectItem);
        cellMenu.add(recordItem);
        cellMenu.addSeparator();
        cellMenu.add(nullBtn);
        cellMenu.add(defaultBtn);
        cellMenu.add(revertSelectedItem);
        cellMenu.addSeparator();
        cellMenu.add(deleteItem);
        clipboard.install(cellMenu);
        JMenuItem undoItem = new JMenuItem("Undo", AllIcons.Actions.Undo);
        undoItem.setAccelerator(shortcut(com.intellij.openapi.actionSystem.IdeActions.ACTION_UNDO, KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
        undoItem.addActionListener(event -> undo(1));
        JMenu undoToMenu = DatabaseUi.submenu("Undo To");
        JMenuItem redoItem = new JMenuItem("Redo", AllIcons.Actions.Redo);
        redoItem.setAccelerator(shortcut(com.intellij.openapi.actionSystem.IdeActions.ACTION_REDO, KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK)));
        redoItem.addActionListener(event -> redo());
        cellMenu.insert(new JPopupMenu.Separator(), 0);
        cellMenu.insert(redoItem, 0);
        cellMenu.insert(undoToMenu, 0);
        cellMenu.insert(undoItem, 0);
        cellMenu.insert(new JPopupMenu.Separator(), 8);
        JMenuItem filterItem = new JMenuItem("Filter", AllIcons.General.Filter);
        filterItem.addActionListener(event -> quickFilter(false));
        JMenuItem excludeItem = new JMenuItem("Exclude");
        excludeItem.addActionListener(event -> quickFilter(true));
        cellMenu.insert(filterItem, 9);
        cellMenu.insert(excludeItem, 10);
        cellMenu.insert(new JPopupMenu.Separator(), 11);
        foreignKeys = new ForeignKeyActions(dataTable, tableModel, new ForeignKeyActions.Host() {
            @Override public ConnectionConfig config() { return config; }
            @Override public String database() { return databaseName; }
            @Override public TableMetadata table() { return tableMetadata; }
            @Override public com.segfault03.ideadb.service.DatabaseTaskScope tasks() { return tasks; }
            @Override public boolean finishEditing() { return finishCellEditing(); }
            @Override public String literal(Object value, String type) { return readableLiteral(value, type); }
            @Override public void status(String text, DatabaseUi.Tone tone) { DatabaseUi.status(statusLabel, text, tone); }
            @Override public void open(String namespace, String table, TableNavigation navigation) {
                ForeignKeyActions.openInEditor(project, config, namespace, table, navigation);
            }
            @Override public Runnable back() {
                return () -> { if (project != null && !project.isDisposed()) DatabaseEditorManager.getInstance(project).openTableData(config, databaseName, tableMetadata); };
            }
        });
        foreignKeys.install(cellMenu);
        registerColumnShortcuts();
        try { foreignKeys.registerShortcuts(clipboardShortcuts); }
        catch (RuntimeException noActionSystem) { /* previews: the table's own bindings */ }
        dataTable.setComponentPopupMenu(cellMenu);
        dataTable.addMouseListener(new MouseAdapter() {
            private void selectPopupCell(MouseEvent event) {
                if (!event.isPopupTrigger() || !finishCellEditing()) return;
                int row = dataTable.rowAtPoint(event.getPoint());
                int column = dataTable.columnAtPoint(event.getPoint());
                if (row >= 0 && column >= 0) {
                    // A right-click inside the selection acts on all of it.
                    if (!dataTable.isCellSelected(row, column)) dataTable.changeSelection(row, column, false, false);
                } else {
                    dataTable.clearSelection();
                }
            }
            @Override public void mousePressed(MouseEvent event) { selectPopupCell(event); }
            @Override public void mouseReleased(MouseEvent event) { selectPopupCell(event); }
        });
        cellMenu.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent event) {
                // The platform opens a component popup before the table's mouse listeners run, so the clicked cell
                // is selected here; otherwise the menu would act on the previous selection.
                Point pointer = dataTable.getMousePosition();
                if (pointer != null && finishCellEditing()) {
                    int clickedRow = dataTable.rowAtPoint(pointer), clickedColumn = dataTable.columnAtPoint(pointer);
                    if (clickedRow >= 0 && clickedColumn >= 0 && !dataTable.isCellSelected(clickedRow, clickedColumn))
                        dataTable.changeSelection(clickedRow, clickedColumn, false, false);
                }
                int row = dataTable.getSelectedRow();
                int col = dataTable.getSelectedColumn();
                boolean editable = row >= 0 && col >= 0 && !isBusy() && !disposed;
                List<int[]> cells = selectedCells();
                nullBtn.setEnabled(editable && cells.stream().anyMatch(cell -> canSetNull(cell[0], cell[1])));
                clipboard.updateMenu();
                foreignKeys.updateMenu();
                updateUndoItems(undoItem, undoToMenu, redoItem);
                updateQuickFilterItems(filterItem, excludeItem);
                inspectItem.setEnabled(row >= 0 && col >= 0 && !disposed);
                deleteItem.setEnabled(editable && delRowBtn.isEnabled());
                defaultBtn.setEnabled(editable && cells.stream().anyMatch(cell -> canUseDefault(cell[0], cell[1])));
                revertSelectedItem.setEnabled(editable && cells.stream().anyMatch(cell -> tableModel.grid().isNew(cell[0])
                        || tableModel.grid().isDeleted(cell[0]) || tableModel.grid().isModified(cell[0], cell[1])));
                deleteItem.setText(dataTable.getSelectedRowCount() > 1 ? "Delete Rows" : "Delete Row");
            }
            @Override public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent event) {}
            @Override public void popupMenuCanceled(javax.swing.event.PopupMenuEvent event) {}
        });
        dataScroll = dataTable.createScrollPane();
        dataScroll.setRowHeaderView(new RowGutter(dataTable, tableModel, () -> (currentPage - 1) * pageSize));
        dataScroll.getRowHeader().setBackground(dataTable.getTableHeader().getBackground());
        JPanel gutterCorner = new JPanel();
        gutterCorner.setBackground(dataTable.getTableHeader().getBackground());
        dataScroll.setCorner(ScrollPaneConstants.UPPER_LEFT_CORNER, gutterCorner);
        gridColumns = new GridColumns(dataTable, dataScroll,
                project == null ? null : com.segfault03.ideadb.state.ColumnLayoutState.getInstance(project).get(draftKey()), this::columnLayoutChanged);
        updateColumnsButton();
        cellDetails = new CellDetailsPanel(new CellDetailsPanel.Actions() {
            @Override public void apply(CellDetailsPanel.Cell cell, String text) { changeInspectedCell(cell, text); }
            @Override public void setNull(CellDetailsPanel.Cell cell) { changeInspectedCell(cell, null); }
            @Override public void useDefault(CellDetailsPanel.Cell cell) {
                if (cell != null && cell.column() != null
                        && (cell.column().getDefaultValue() != null
                        || cell.newRow() && cell.column().isAutoIncrement()))
                    changeInspectedCell(cell, RowDefaults.Value.USE_DEFAULT);
            }
            @Override public void revert(CellDetailsPanel.Cell cell) {
                if (!validInspectedCell(cell) || !finishGridCellEditing()) return;
                Object original = cell.newRow() ? RowDefaults.initialValue(cell.column())
                        : tableModel.grid().original(cell.modelRow(), cell.modelColumn()).toObject();
                tableModel.setValueAt(original, cell.modelRow(), cell.modelColumn());
                refreshInspector();
            }
            @Override public void editTable() {
                if (!isBusy() && !tableMetadata.isView())
                    new AlterTableDialog(project, config, databaseName, tableMetadata).showAndGet();
            }
            @Override public void close() { setInspectorVisible(false); }
            @Override public void draftChanged() { updatePendingChangesState(cellDetails.hasDraftChange()); }
            @Override public void saveToFile(CellDetailsPanel.Cell cell) { saveValueToFile(cell); }
            @Override public void loadFromFile(CellDetailsPanel.Cell cell) { loadValueFromFile(cell); }
        });
        recordPanel = new RecordPanel(dataTable, tableModel, (row, column) -> {
            int viewRow = dataTable.convertRowIndexToView(row), viewColumn = dataTable.convertColumnIndexToView(column);
            sidePanel.setSelectedIndex(0);
            dataTable.changeSelection(viewRow, viewColumn, false, false);
            openCellDetails(viewRow, viewColumn);
        }, () -> setInspectorVisible(false));
        sidePanel = new com.intellij.ui.components.JBTabbedPane();
        sidePanel.addTab("Cell", cellDetails);
        sidePanel.addTab("Record", recordPanel);
        sidePanel.setToolTipTextAt(0, "The selected cell (Alt+Enter)");
        sidePanel.setToolTipTextAt(1, "Every field of the selected row (Shift+Enter)");
        sidePanel.setBorder(JBUI.Borders.customLineLeft(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR));
        sidePanel.getModel().addChangeListener(event -> {
            if (recordTab()) { cellDetails.finishEditing(); recordPanel.follow(); }
            else followGridSelection();
            dataTable.repaint();
        });
        gridOverlay = new JLayeredPane() {
            // The inspector is docked to the right edge for the full height of the editor (toolbar to
            // status bar); the table workspace gives up that width while it is shown.
            @Override public void doLayout() {
                int width = Math.min(getWidth(), Math.max(JBUI.scale(360),
                        Math.min(JBUI.scale(520), Math.round(getWidth() * 0.28f))));
                if (inspectorWidth >= 0) width = Math.min(getWidth(), Math.max(JBUI.scale(320),
                        Math.min(Math.max(JBUI.scale(320), getWidth() - JBUI.scale(160)), inspectorWidth)));
                int docked = inspectorVisible ? width : 0;
                tableWorkspace.setBounds(0, 0, getWidth() - docked, getHeight());
                sidePanel.setBounds(getWidth() - width, 0, width, getHeight());
                if (inspectorResizeHandle != null) inspectorResizeHandle.setBounds(
                        getWidth() - width - JBUI.scale(3), 0, JBUI.scale(6), getHeight());
            }
            @Override public Dimension getPreferredSize() { return tableWorkspace.getPreferredSize(); }
            @Override public Dimension getMinimumSize() { return tableWorkspace.getMinimumSize(); }
        };
        gridOverlay.add(tableWorkspace, JLayeredPane.DEFAULT_LAYER);
        gridOverlay.add(sidePanel, JLayeredPane.PALETTE_LAYER);
        inspectorResizeHandle = new ResizeHandle("Resize inspector horizontally", true, -1,
                () -> inspectorWidth < 0 ? sidePanel.getWidth() : Math.min(inspectorWidth,
                        Math.max(JBUI.scale(320), gridOverlay.getWidth() - JBUI.scale(160))), width -> {
                    cellDetails.dismissCopiedHint();
                    inspectorWidth = Math.max(JBUI.scale(320), Math.min(
                            Math.max(JBUI.scale(320), gridOverlay.getWidth() - JBUI.scale(160)), width));
                    gridOverlay.revalidate(); gridOverlay.repaint();
                });
        gridOverlay.add(inspectorResizeHandle, JLayeredPane.MODAL_LAYER);
        inspectorResizeHandle.setVisible(false);
        sidePanel.setVisible(false);
        tableWorkspace.add(dataScroll, BorderLayout.CENTER);
        add(gridOverlay, BorderLayout.CENTER);
        dataTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                int row = dataTable.rowAtPoint(event.getPoint());
                int col = dataTable.columnAtPoint(event.getPoint());
                if (row < 0 || col < 0) return;
                dataTable.setSelectedHeaderColumn(-1);
                if (!inspectorVisible) return;
                SwingUtilities.invokeLater(() -> openCellDetails(row, col));
            }
        });
        dataTable.setSortMarkers(this::sortMarker);
        MouseAdapter headerSort = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent event) {
                int view = dataTable.getTableHeader().columnAtPoint(event.getPoint());
                dataTable.setSortHoverColumn(view < 0 ? -1 : dataTable.convertColumnIndexToModel(view));
            }
            @Override public void mouseExited(MouseEvent event) { dataTable.setSortHoverColumn(-1); }
            @Override public void mousePressed(MouseEvent event) { showHeaderMenu(event); }
            @Override public void mouseReleased(MouseEvent event) { showHeaderMenu(event); }
            private void showHeaderMenu(MouseEvent event) {
                if (!event.isPopupTrigger()) return;
                int view = dataTable.getTableHeader().columnAtPoint(event.getPoint());
                if (view >= 0 && finishGridCellEditing())
                    headerMenu(dataTable.convertColumnIndexToModel(view)).show(event.getComponent(), event.getX(), event.getY());
            }
        };
        dataTable.getTableHeader().addMouseListener(headerSort);
        dataTable.getTableHeader().addMouseMotionListener(headerSort);
        dataTable.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || event.getClickCount() != 1) return;
                // The arrow at the trailing edge sorts; the rest of the header selects the column for the inspector.
                int sortColumn = dataTable.sortMarkerColumnAt(event.getPoint());
                if (sortColumn >= 0) {
                    if (finishGridCellEditing()) sortBy(SortOrder.click(sortKeys(), tableModel.grid().column(sortColumn), event.isAltDown()));
                    return;
                }
                int viewCol = dataTable.getTableHeader().columnAtPoint(event.getPoint());
                if (viewCol < 0) return;
                Rectangle bounds = dataTable.getTableHeader().getHeaderRect(viewCol);
                int resizeZone = JBUI.scale(4);
                if (event.getX() - bounds.x <= resizeZone && viewCol > 0
                        || bounds.x + bounds.width - event.getX() <= resizeZone) return;
                if (!finishGridCellEditing()) return;
                dataTable.setSelectedHeaderColumn(dataTable.convertColumnIndexToModel(viewCol));
                if (inspectorVisible) openColumnDetails(viewCol);
            }
        });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(
                KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.ALT_DOWN_MASK), "openCellDetails");
        getActionMap().put("openCellDetails", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                toggleInspector();
            }
        });
        // Shift+Enter in the grid opens the Record tab (JTable's own binding moves the selection up a row).
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), "lattice.record");
        dataTable.getActionMap().put("lattice.record", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { openRecord(); }
        });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closeCellDetails");
        getActionMap().put("closeCellDetails", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                if (inspectorVisible && recordTab()) setInspectorVisible(false);
                else if (inspectorVisible) cellDetails.handleEscape();
            }
        });

        JPanel footer = new JPanel(new WidthAwareBorderLayout(0, JBUI.scale(4)));
        footer.setBorder(BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineTop(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR), JBUI.Borders.empty(4, 12)));
        statusLabel = new WrappingLabel("Ready");
        statusLabel.getAccessibleContext().setAccessibleName("Table operation status");
        validationDetails = new WrappingLabel("");
        validationDetails.getAccessibleContext().setAccessibleName("Cell validation details");
        validationDetails.setVisible(false);
        JPanel navigation = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        navigation.setOpaque(false);
        navigation.add(DatabaseUi.group(new JBLabel("Rows"), pageSizeCombo));
        navigation.add(DatabaseUi.group(prevPageBtn, pageLabel, nextPageBtn));
        JPanel statusRow = new JPanel(new WidthAwareBorderLayout(JBUI.scale(8), 0));
        statusRow.setOpaque(false);
        // Centred on the Rows combo and page controls, which are taller than a text line.
        statusLabel.setVerticalAlignment(SwingConstants.CENTER);
        statusRow.add(statusLabel, BorderLayout.CENTER);
        aggregates = new SelectionAggregateReadout(dataTable,
                (row, column) -> tableModel.grid().typed(dataTable.convertColumnIndexToModel(column), dataTable.getValueAt(row, column)),
                row -> tableModel.grid().isDeleted(dataTable.convertRowIndexToModel(row)), this::aggregateCopied);
        JPanel east = new JPanel(new WidthAwareBorderLayout(JBUI.scale(12), 0));
        east.setOpaque(false);
        JPanel readoutCell = new JPanel(new GridBagLayout()); // centres the readout's line on the navigation row
        readoutCell.setOpaque(false);
        readoutCell.add(aggregates);
        east.add(readoutCell, BorderLayout.CENTER);
        east.add(navigation, BorderLayout.EAST);
        statusRow.add(east, BorderLayout.EAST);
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(SelectionAggregateReadout.COPY, "lattice.copyAggregate");
        dataTable.getActionMap().put("lattice.copyAggregate", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { aggregates.copyShown(); }
        });
        try {
            // Ctrl+Shift+C is the IDE's Copy Path. A component shortcut lost to it in IntelliJ 2026.3, so the key is
            // taken ahead of the keymap, and only while the grid or the aggregate chooser has focus.
            com.intellij.ide.IdeEventQueue.getInstance().addDispatcher(
                    event -> event instanceof java.awt.event.KeyEvent key && aggregates.copyKey(key), clipboardShortcuts);
        } catch (RuntimeException noApplication) { /* previews: the table's own binding */ }
        footer.add(statusRow, BorderLayout.CENTER);
        footer.add(validationDetails, BorderLayout.SOUTH);
        tableWorkspace.add(footer, BorderLayout.SOUTH);
        dataTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                showSelectionCount();
                aggregates.update();
                updateValidationDetails(tableModel.grid().errors());
                updateContextActions();
                if (dataTable.getSelectedRow() >= 0) dataTable.setSelectedHeaderColumn(-1);
                if (inspectorVisible) followGridSelection();
            }
        });
        dataTable.getColumnModel().getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                showSelectionCount();
                aggregates.update();
                updateValidationDetails(tableModel.grid().errors());
                if (dataTable.getSelectedRow() >= 0) dataTable.setSelectedHeaderColumn(-1);
                if (inspectorVisible) followGridSelection();
            }
        });
        tableModel.addTableModelListener(event -> {
            updateContextActions();
            aggregates.update();
            if (inspectorVisible) SwingUtilities.invokeLater(this::refreshInspector);
        });
        updateContextActions();
    }

    private void setInspectorVisible(boolean visible) {
        if (cellDetails == null || inspectorVisible == visible) return;
        if (!visible && cellDetails.isEditing() && !cellDetails.finishEditing()) return;
        inspectorVisible = visible;
        sidePanel.setVisible(visible);
        inspectorResizeHandle.setVisible(visible);
        if (!visible) cellDetails.dismissCopiedHint();
        if (!visible) inspectedHeaderName = null;
        inspectBtn.setSelected(visible);
        inspectBtn.setToolTipText((visible ? "Hide" : "Show") + " cell inspector (Alt+Enter)");
        gridOverlay.revalidate();
        gridOverlay.repaint();
        dataTable.repaint();
    }

    private boolean recordTab() { return sidePanel != null && sidePanel.getSelectedIndex() == 1; }

    /** Opens the Record tab on the selected row (the first row when none is selected). */
    private void openRecord() {
        if (recordPanel == null || dataTable.getRowCount() == 0 || !finishGridCellEditing()) return;
        if (dataTable.getSelectedRow() < 0) dataTable.changeSelection(0, Math.max(0, dataTable.getSelectedColumn()), false, false);
        sidePanel.setSelectedIndex(1);
        recordPanel.follow();
        setInspectorVisible(true);
    }

    private void toggleInspector() {
        if (inspectorVisible) { if (recordTab()) setInspectorVisible(false); else cellDetails.handleEscape(); return; }
        if (sidePanel != null) sidePanel.setSelectedIndex(0);
        if (dataTable.getSelectedHeaderColumn() >= 0 && dataTable.getSelectedHeaderColumn() < tableModel.getColumnCount()) {
            openColumnDetails(dataTable.convertColumnIndexToView(dataTable.getSelectedHeaderColumn()));
            return;
        }
        if (dataTable.getRowCount() > 0 && dataTable.getColumnCount() > 0) {
            int row = Math.max(0, dataTable.getSelectedRow());
            int column = Math.max(0, dataTable.getSelectedColumn());
            dataTable.changeSelection(row, column, false, false);
            openCellDetails(row, column);
        } else if (dataTable.getColumnCount() > 0) openColumnDetails(0);
    }

    private void openCellDetails(int viewRow, int viewColumn) {
        if (cellDetails == null || viewRow < 0 || viewColumn < 0
                || viewRow >= dataTable.getRowCount() || viewColumn >= dataTable.getColumnCount()) return;
        int row = dataTable.convertRowIndexToModel(viewRow);
        int col = dataTable.convertColumnIndexToModel(viewColumn);
        CellDetailsPanel.Cell cell = cellSnapshot(row, col);
        if (cell == null) return;
        if (!cellDetails.showCell(cell)) return;
        dataTable.setSelectedHeaderColumn(-1);
        inspectedHeaderName = null;
        setInspectorVisible(true);
        dataTable.repaint();
    }

    private void openColumnDetails(int viewColumn) {
        if (cellDetails == null || viewColumn < 0
                || viewColumn >= dataTable.getColumnCount()) return;
        int col = dataTable.convertColumnIndexToModel(viewColumn);
        if (!cellDetails.showColumn(columnSnapshot(col))) return;
        dataTable.setSelectedHeaderColumn(col);
        inspectedHeaderName = tableModel.grid().column(col);
        setInspectorVisible(true);
        dataTable.repaint();
    }

    private CellDetailsPanel.Cell cellSnapshot(int row, int col) {
        if (row < 0 || col < 0 || row >= tableModel.getRowCount() || col >= tableModel.getColumnCount()) return null;
        ColumnMetadata column = tableModel.grid().columnMetadata(col);
        boolean newRow = tableModel.grid().isNew(row);
        boolean editable = tableModel.isCellEditable(row, col)
                && (newRow || !tableMetadata.getPrimaryKeyColumnNames().isEmpty());
        String hint = tableModel.grid().isDeleted(row) ? "Marked for deletion · Revert Selected keeps the row"
                : tableMetadata.isView() ? "Views are read-only"
                : tableModel.getValueAt(row, col) instanceof TruncatedValue ? "Value is too large to edit here"
                : column != null && column.isGenerated() ? "Generated columns are read-only"
                : isBusy() ? "Wait for the current table operation to finish"
                : !newRow && tableMetadata.getPrimaryKeyColumnNames().isEmpty()
                    ? "A primary key is required to update this row" : "";
        StringBuilder rowLabel = new StringBuilder(newRow ? "New row" : "Row " + (row + 1));
        for (String key : tableMetadata.getPrimaryKeyColumnNames()) {
            int keyColumn = tableModel.grid().columnIndex(key);
            if (keyColumn >= 0) {
                String value = CellValuePresentation.raw(tableModel.getValueAt(row, keyColumn));
                rowLabel.append(" · ").append(key).append(" = ")
                        .append(value.length() > 36 ? value.substring(0, 33) + "…" : value);
            }
        }
        return new CellDetailsPanel.Cell(tableMetadata.getName(), row, col, column, tableModel.getValueAt(row, col),
                newRow, tableModel.grid().isModified(row, col) || newRow
                        && !tableModel.grid().sameValue(column, CellValue.of(RowDefaults.initialValue(column)), tableModel.grid().value(row, col)),
                editable, tableMetadata.isView(),
                tableModel.grid().error(row, col), rowLabel.toString(), hint);
    }

    private CellDetailsPanel.Column columnSnapshot(int col) {
        return new CellDetailsPanel.Column(tableMetadata.getName(), col, tableModel.grid().columnMetadata(col), tableMetadata.isView());
    }

    private boolean validInspectedCell(CellDetailsPanel.Cell cell) {
        return cell != null && !disposed && !isBusy() && cell.modelRow() >= 0 && cell.modelColumn() >= 0
                && cell.modelRow() < tableModel.getRowCount() && cell.modelColumn() < tableModel.getColumnCount()
                && cell.editable() && cell.newRow() == tableModel.grid().isNew(cell.modelRow())
                && Objects.equals(cell.tableName(), tableMetadata.getName())
                && (cell.column() == null || tableModel.grid().column(cell.modelColumn()).equalsIgnoreCase(cell.column().getName()))
                && tableModel.isCellEditable(cell.modelRow(), cell.modelColumn());
    }

    private void changeInspectedCell(CellDetailsPanel.Cell cell, Object value) {
        if (!validInspectedCell(cell) || !finishGridCellEditing()) return;
        if (value == null && cell.column() != null && !cell.column().isNullable()) return;
        tableModel.setValueAt(value, cell.modelRow(), cell.modelColumn());
        refreshInspector();
    }

    private void followGridSelection() {
        if (!inspectorVisible) return;
        if (recordTab()) { recordPanel.follow(); return; }
        int viewRow = dataTable.getSelectedRow();
        int viewColumn = dataTable.getSelectedColumn();
        if (viewRow >= 0 && viewColumn >= 0) openCellDetails(viewRow, viewColumn);
    }

    private void refreshInspector() {
        if (!inspectorVisible || cellDetails == null || disposed) return;
        if (recordTab()) { recordPanel.follow(); return; }
        int col = cellDetails.inspectedColumn();
        if (cellDetails.isColumnMode()) {
            if (inspectedHeaderName != null) col = tableModel.grid().columnIndex(inspectedHeaderName);
            if (col < 0 || col >= tableModel.getColumnCount()) { setInspectorVisible(false); return; }
            cellDetails.showColumn(columnSnapshot(col));
        } else {
            int row = cellDetails.inspectedRow();
            int selectedRow = dataTable.getSelectedRow(), selectedColumn = dataTable.getSelectedColumn();
            if (selectedRow >= 0 && selectedColumn >= 0) {
                row = dataTable.convertRowIndexToModel(selectedRow);
                col = dataTable.convertColumnIndexToModel(selectedColumn);
            }
            CellDetailsPanel.Cell snapshot = cellSnapshot(row, col);
            if (snapshot == null) { setInspectorVisible(false); return; }
            cellDetails.showCell(snapshot);
        }
        cellDetails.setBusy(isBusy());
        dataTable.repaint();
    }

    /**
     * One of the two filter inputs. In the IDE it is an editor that completes and checks against the table's connection,
     * reading what it holds as the end of {@code select * from <table> <clause>}; without a project, a plain text field.
     */
    private SqlInput filterInput(String clause, int columns, String tooltip, String accessibleName) {
        if (EmbeddedSqlInput.isAvailable(project)) {
            var dialect = SqlDialects.of(config.getType());
            String table = SqlIdentifiers.forInsertion(tableMetadata.getName(), dialect);
            String qualified = databaseName == null || databaseName.isEmpty() ? table : SqlIdentifiers.forInsertion(databaseName, dialect) + "." + table;
            SqlInput editor = EmbeddedSqlInput.create(project, config, databaseName, "select * from " + qualified + " " + clause + " ", false, "", accessibleName);
            JComponent framed = DatabaseInputs.editorField(editor.component(), columns);
            framed.setToolTipText(tooltip);
            editor.component().setToolTipText(tooltip);
            return new ViewedSqlInput(editor, framed);
        }
        JBTextField field = DatabaseInputs.textField(columns);
        field.setToolTipText(tooltip);
        if (clause.equals("where")) whereField = field; else orderField = field;
        return new SwingSqlInput(field, field);
    }

    private void updateContextActions() {
        if (dataTable == null) return;
        boolean available = !isBusy() && !disposed;
        delRowBtn.setEnabled(available && dataTable.getSelectedRowCount() > 0);
        clearFilterBtn.setEnabled(available && (!whereInput.text().isEmpty() || !orderInput.text().isEmpty()));
        filterBtn.setEnabled(available && !tableModel.grid().hasChanges()
                && canApplyFilter(whereInput.text(), orderInput.text(), appliedWhere, appliedOrder));
        dataTable.setSortEnabled(canSort());
    }

    /** Sorting reloads the page, so it waits for pending edits to be committed or reverted, like Apply. */
    private boolean canSort() {
        return !isBusy() && !disposed && !tableUnavailable && !tableModel.grid().hasChanges();
    }

    /** The applied ORDER BY as header keys; empty when it is blank or not a plain list of this page's columns. */
    private List<SortOrder.Key> sortKeys() {
        List<SortOrder.Key> keys = SortOrder.parse(appliedOrder, tableModel.grid().columns());
        return keys == null ? List.of() : keys;
    }

    private DatabaseTable.SortMarker sortMarker(int modelColumn) {
        List<SortOrder.Key> keys = sortKeys();
        int index = SortOrder.indexOf(keys, tableModel.grid().column(modelColumn));
        return index < 0 ? null : new DatabaseTable.SortMarker(keys.get(index).ascending(), keys.size() > 1 ? index + 1 : 0);
    }

    /** Writes the new keys into ORDER BY, the one source of truth, and reloads from the first page. */
    private void sortBy(List<SortOrder.Key> keys) {
        if (!canSort()) {
            if (tableModel.grid().hasChanges()) DatabaseUi.status(statusLabel, "Commit or revert to sort", DatabaseUi.Tone.WARNING);
            return;
        }
        orderInput.setText(SortOrder.format(keys, SqlDialects.of(config.getType())));
        if (loadData(1, pageSize, false, false) && !keys.isEmpty())
            DatabaseUi.status(statusLabel, "Sorting by " + String.join(", ", keys.stream().map(SortOrder.Key::column).toList()) + "…", DatabaseUi.Tone.BUSY);
    }

    private JPopupMenu headerMenu(int modelColumn) {
        String column = tableModel.grid().column(modelColumn);
        List<SortOrder.Key> keys = sortKeys();
        boolean sortable = canSort(), key = SortOrder.indexOf(keys, column) >= 0;
        JPopupMenu menu = DatabaseUi.popupMenu();
        JMenuItem ascending = new JMenuItem("Sort Ascending", AllIcons.General.ArrowUp);
        ascending.addActionListener(event -> sortBy(SortOrder.set(keys, column, true, false)));
        JMenuItem descending = new JMenuItem("Sort Descending", AllIcons.General.ArrowDown);
        descending.addActionListener(event -> sortBy(SortOrder.set(keys, column, false, false)));
        JMenuItem add = new JMenuItem("Add to Sort");
        add.setToolTipText("Sort by this column after the current ones; Alt+click its arrow does the same");
        add.addActionListener(event -> sortBy(SortOrder.set(keys, column, true, true)));
        JMenuItem clear = new JMenuItem("Clear Sort");
        clear.addActionListener(event -> sortBy(List.of()));
        for (JMenuItem item : List.of(ascending, descending)) item.setEnabled(sortable);
        add.setEnabled(sortable && !keys.isEmpty() && !key);
        clear.setEnabled(sortable && !appliedOrder.isBlank());
        menu.add(ascending); menu.add(descending); menu.add(add); menu.add(clear);
        menu.addSeparator();
        JMenuItem hide = new JMenuItem("Hide Column", AllIcons.Actions.ToggleVisibility);
        hide.setAccelerator(HIDE_COLUMN);
        hide.addActionListener(event -> hideColumns(List.of(column)));
        hide.setEnabled(dataTable.getColumnCount() > 1);
        boolean pinned = gridColumns.layout().pinned().contains(column);
        JMenuItem pin = new JMenuItem(pinned ? "Unpin Column" : "Pin Column", AllIcons.General.Pin);
        pin.setToolTipText(pinned ? null : "Keep this column in view while the grid scrolls sideways");
        pin.addActionListener(event -> { if (pinned) gridColumns.unpin(column); else gridColumns.pin(column); });
        int hiddenCount = gridColumns.hiddenCount();
        JMenuItem showAll = new JMenuItem(hiddenCount == 0 ? "Show All Columns" : "Show All Columns (" + hiddenCount + " hidden)");
        showAll.setEnabled(hiddenCount > 0);
        showAll.addActionListener(event -> gridColumns.showAll());
        JMenuItem manage = new JMenuItem("Columns…", AllIcons.Nodes.DataColumn);
        manage.setAccelerator(COLUMNS_POPUP);
        manage.addActionListener(event -> showColumnsPopup(null));
        menu.add(hide); menu.add(pin); menu.add(showAll); menu.add(manage);
        menu.addSeparator();
        JMenuItem inspect = new JMenuItem("Inspect Column", AllIcons.Actions.Preview);
        inspect.addActionListener(event -> {
            if (!finishGridCellEditing()) return;
            int view = dataTable.convertColumnIndexToView(modelColumn);
            dataTable.setSelectedHeaderColumn(modelColumn);
            if (inspectorVisible) openColumnDetails(view); else toggleInspector();
        });
        menu.add(inspect);
        return menu;
    }

    private static final KeyStroke HIDE_COLUMN = KeyStroke.getKeyStroke(KeyEvent.VK_0,
            com.intellij.openapi.util.SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK);
    private static final KeyStroke COLUMNS_POPUP = KeyStroke.getKeyStroke(KeyEvent.VK_F12,
            com.intellij.openapi.util.SystemInfo.isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK);

    /** Ctrl+0 hides the selected columns (Excel's binding); Ctrl+F12 opens the Columns popup (the JetBrains data editor's). */
    private void registerColumnShortcuts() {
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(HIDE_COLUMN, "lattice.hideColumns");
        dataTable.getActionMap().put("lattice.hideColumns", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { hideSelectedColumns(); }
        });
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(COLUMNS_POPUP, "lattice.columns");
        dataTable.getActionMap().put("lattice.columns", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { showColumnsPopup(null); }
        });
        try {
            // The IDE keymap binds both keys (Go to Bookmark 0, File Structure); inside the grid these win.
            new com.intellij.openapi.project.DumbAwareAction() {
                @Override public void actionPerformed(@org.jetbrains.annotations.NotNull com.intellij.openapi.actionSystem.AnActionEvent event) { hideSelectedColumns(); }
                @Override public @org.jetbrains.annotations.NotNull com.intellij.openapi.actionSystem.ActionUpdateThread getActionUpdateThread() {
                    return com.intellij.openapi.actionSystem.ActionUpdateThread.EDT;
                }
            }.registerCustomShortcutSet(new com.intellij.openapi.actionSystem.CustomShortcutSet(HIDE_COLUMN), dataTable, clipboardShortcuts);
            new com.intellij.openapi.project.DumbAwareAction() {
                @Override public void actionPerformed(@org.jetbrains.annotations.NotNull com.intellij.openapi.actionSystem.AnActionEvent event) { showColumnsPopup(null); }
                @Override public @org.jetbrains.annotations.NotNull com.intellij.openapi.actionSystem.ActionUpdateThread getActionUpdateThread() {
                    return com.intellij.openapi.actionSystem.ActionUpdateThread.EDT;
                }
            }.registerCustomShortcutSet(new com.intellij.openapi.actionSystem.CustomShortcutSet(COLUMNS_POPUP), dataTable, clipboardShortcuts);
        } catch (RuntimeException noActionSystem) { /* previews: the table's own bindings above */ }
    }

    private void hideSelectedColumns() {
        if (dataTable.getSelectedHeaderColumn() >= 0) { hideColumns(List.of(tableModel.grid().column(dataTable.getSelectedHeaderColumn()))); return; }
        List<String> names = new ArrayList<>();
        for (int view : dataTable.getSelectedColumns()) names.add(tableModel.grid().column(dataTable.convertColumnIndexToModel(view)));
        if (!names.isEmpty()) hideColumns(names);
    }

    private void hideColumns(List<String> names) {
        if (!finishGridCellEditing()) return;
        int before = gridColumns.hiddenCount();
        gridColumns.hide(names);
        if (gridColumns.hiddenCount() == before)
            DatabaseUi.status(statusLabel, "At least one column stays shown", DatabaseUi.Tone.WARNING);
    }

    private void showColumnsPopup(Component anchor) {
        if (!finishGridCellEditing()) return;
        Component target = anchor;
        if (target == null) {
            // The toolbar shows a copy of the button when it overflows; open under whichever one is on screen.
            target = columnsBtn.isShowing() ? columnsBtn : null;
        }
        ColumnsPopup.show(gridColumns, target, dataScroll);
    }

    private void columnLayoutChanged(com.segfault03.ideadb.grid.ColumnLayout layout) {
        if (project != null) {
            var store = com.segfault03.ideadb.state.ColumnLayoutState.getInstance(project);
            store.put(draftKey(), layout.isNatural(gridColumns.allColumns()) ? null : layout);
        }
        updateColumnsButton();
        int total = gridColumns.allColumns().size(), hidden = gridColumns.hiddenCount();
        DatabaseUi.status(statusLabel, (total - hidden) + " of " + total + " columns shown"
                + (hidden > 0 ? " · " + hidden + " hidden" : "")
                + (layout.pinnedShown() > 0 ? " · " + layout.pinnedShown() + " pinned" : ""), DatabaseUi.Tone.NORMAL);
        if (recordTab()) recordPanel.follow();
        findBar.refresh();
        updatePendingChangesState();
    }

    private void updateColumnsButton() {
        int hidden = gridColumns == null ? 0 : gridColumns.hiddenCount();
        columnsBtn.setText(hidden == 0 ? "Columns" : "Columns · " + hidden + " hidden");
        columnsBtn.getAccessibleContext().setAccessibleDescription(hidden == 0 ? null : hidden + " columns hidden");
        columnsBtn.revalidate();
    }

    /** " · 3 of 14 columns hidden" while any column is hidden, so hidden data is never silently missing. */
    private String hiddenColumnsNote() {
        int hidden = gridColumns == null ? 0 : gridColumns.hiddenCount();
        return hidden == 0 ? "" : " · " + hidden + " of " + gridColumns.allColumns().size() + " columns hidden";
    }

    static boolean canApplyFilter(String where, String order, String appliedWhere, String appliedOrder) {
        return !where.isBlank() || !order.isBlank() || !appliedWhere.isBlank() || !appliedOrder.isBlank();
    }

    private void onAutoRefreshChanged() {
        if (autoRefreshTimer != null) {
            autoRefreshTimer.stop();
            autoRefreshTimer = null;
        }
        if (disposed || !isDisplayable()) return;
        String sel = (String) autoRefreshCombo.getSelectedItem();
        if (sel == null || sel.contains("Off")) {
            return;
        }
        int seconds = 0;
        if (sel.contains("10")) seconds = 10;
        else if (sel.contains("15")) seconds = 15;
        else if (sel.contains("20")) seconds = 20;
        else if (sel.contains("30")) seconds = 30;
        else if (sel.contains("60")) seconds = 60;

        if (seconds > 0) {
            autoRefreshTimer = new javax.swing.Timer(seconds * 1000, e -> {
                if (tableModel.grid().hasChanges()) {
                    DatabaseUi.status(statusLabel, "Auto-refresh paused · Commit or revert pending edits", DatabaseUi.Tone.WARNING);
                } else {
                    loadData(currentPage,pageSize,false,true);
                }
            });
            autoRefreshTimer.setRepeats(true);
            autoRefreshTimer.start();
        }
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (autoRefreshCombo != null) onAutoRefreshChanged();
    }

    @Override
    public void removeNotify() {
        super.removeNotify();
        if (autoRefreshTimer != null) {
            autoRefreshTimer.stop();
            autoRefreshTimer = null;
        }
    }

    public void loadData() { loadData(currentPage,pageSize,true); }

    /** Coalesce notifications and keep the refresh pending until reads, writes and drafts settle. */
    public void requestRefresh() {
        if (disposed) return;
        refreshPending = true;
        totalRowCount = -1;
        scheduleRefresh();
    }

    private void scheduleRefresh() {
        if (!refreshPending || refreshScheduled || disposed || isBusy()) return;
        if (hasPendingChanges()) {
            DatabaseUi.status(statusLabel, "Database changed · Commit or revert pending edits to refresh", DatabaseUi.Tone.WARNING);
            return;
        }
        refreshScheduled = true;
        SwingUtilities.invokeLater(() -> {
            refreshScheduled = false;
            if (refreshPending && !disposed && !isBusy() && !hasPendingChanges()) loadData();
        });
    }

    private void notifyTableChanged() {
        DatabaseChangeListener.publish(DatabaseChange.table(config.getId(), databaseName, tableMetadata.getName()));
        // Standalone previews have no message bus subscription.
        if (changeSubscription == null) SwingUtilities.invokeLater(this::requestRefresh);
    }

    private void loadData(int requestedPage,int requestedSize) { loadData(requestedPage,requestedSize,false); }
    private static final class MissingTableException extends java.sql.SQLException {
        MissingTableException() { super("The table no longer exists. Create it again or close this editor."); }
    }
    private void loadData(int requestedPage, int requestedSize, boolean refreshMetadata) { loadData(requestedPage,requestedSize,refreshMetadata,false); }
    /** Returns false when the request was refused and nothing is loading. */
    private boolean loadData(int requestedPage, int requestedSize, boolean refreshMetadata, boolean autoRefresh) {
        if (isBusy() || disposed || !finishCellEditing()) return false;
        if (tableModel.grid().hasChanges()) {
            statusLabel.setText("Pending edits preserved. Commit or Revert before reloading.");
            return false;
        }
        if (refreshPending) refreshMetadata = true;
        refreshPending = false;
        final boolean reloadMetadata = refreshMetadata;
        long generation = ++loadGeneration;
        String where = whereInput.text().trim();
        String order = orderInput.text().trim();
        List<ColumnMetadata> knownColumns=new ArrayList<>(tableMetadata.getColumns());
        long knownCount=!refreshMetadata && where.equals(appliedWhere) ? totalRowCount : -1;
        setReadRunning(true);
        DatabaseUi.status(statusLabel, "Loading table data…", DatabaseUi.Tone.BUSY);
        tasks.submit(() -> {
            try (var read = tasks.openRead(config)) {
                Connection conn=read.connection();

                if (reloadMetadata && MetadataService.getInstance().getTables(conn, config, databaseName).stream()
                        .noneMatch(table -> table.getName().equals(tableMetadata.getName()))) throw new MissingTableException();

                // Keep table columns metadata up to date
                List<ColumnMetadata> cols = reloadMetadata || knownColumns.isEmpty() ? MetadataService.getInstance().getColumns(conn,config,databaseName,tableMetadata.getName()) : knownColumns;
                int offset = Math.multiplyExact(requestedPage - 1, requestedSize);
                List<String> keys=cols.stream().filter(ColumnMetadata::isPrimaryKey).map(ColumnMetadata::getName).toList();
                QueryResult fetched = DataService.getInstance().fetchData(conn,config,databaseName,tableMetadata.getName(),where,order,requestedSize+1,offset,keys);
                if(fetched.hasError()) throw new java.sql.SQLException(fetched.getError());
                if(fetched.isTruncated()) throw new java.sql.SQLException("Page exceeds the display limit; reduce the row limit.");
                boolean hasNext=fetched.getRows().size()>requestedSize;
                QueryResult result=QueryResult.forResultSet(fetched.getColumnNames(),fetched.getColumnTypes(),fetched.getRows().subList(0,Math.min(requestedSize,fetched.getRows().size())),fetched.getExecutionTimeMs());

                SwingUtilities.invokeLater(() -> {
                    if (disposed || generation != loadGeneration || mutationRunning || dataTable.isEditing() || tableModel.grid().hasChanges()) return;
                    tableUnavailable = false;
                    setReadRunning(false);
                    banner.clear(BANNER_LOAD);
                    tableMetadata.setColumns(cols);
                    totalRowCount = knownCount;
                    appliedWhere = where;
                    appliedOrder = order;
                    boolean samePage = currentPage == requestedPage && pageSize == requestedSize;
                    currentPage = requestedPage;
                    pageSize = requestedSize;
                    int selectedRow = dataTable.getSelectedRow(), selectedColumn = dataTable.getSelectedColumn();
                    boolean schemaChanged = tableModel.load(result.getColumnNames(), result.getColumnTypes(), result.getRows());
                    // A saved layout is applied when the columns arrive; the button must say what it hid.
                    updateColumnsButton();
                    // Columns sized while the table was empty fit only their headers; fit them once more when loaded rows arrive.
                    if (schemaChanged || !columnsFittedToRows && !result.getRows().isEmpty()) {
                        dataTable.sizeColumnsToContent();
                        gridColumns.restoreWidths();
                        columnsFittedToRows = !result.getRows().isEmpty();
                    }
                    else if (samePage && selectedRow >= 0 && selectedRow < dataTable.getRowCount() && selectedColumn >= 0) {
                        dataTable.setRowSelectionInterval(selectedRow, selectedRow);
                        dataTable.setColumnSelectionInterval(selectedColumn, selectedColumn);
                    }
                    updatePendingChangesState();

                    long maxPage = totalRowCount >= 0 ? Math.max(1,(totalRowCount + pageSize - 1) / pageSize) : -1;
                    prevPageBtn.setEnabled(currentPage > 1);
                    nextPageBtn.setEnabled(hasNext);
                    pageLabel.setText("Page " + currentPage + (maxPage > 0 ? " of " + maxPage : ""));

                    boolean unstablePages = keys.isEmpty() && order.isEmpty();
                    String note = successNote == null ? "" : successNote + " · ";
                    List<SortOrder.Key> sorted = sortKeys();
                    dataTable.getTableHeader().repaint();
                    DatabaseUi.status(statusLabel, note + String.format("%s · %d ms · Total: %s",
                            QueryResult.formatRowCount(result.getRows().size()), result.getExecutionTimeMs(),
                            totalRowCount >= 0 ? String.valueOf(totalRowCount) : "not counted")
                            + (sorted.isEmpty() ? "" : " · Sorted by " + String.join(", ", sorted.stream().map(SortOrder.Key::column).toList()))
                            + hiddenColumnsNote()
                            + (unstablePages ? " · No primary key: set ORDER BY for stable pages" : ""),
                            unstablePages ? DatabaseUi.Tone.WARNING : successNote != null ? DatabaseUi.Tone.SUCCESS : DatabaseUi.Tone.NORMAL);
                    loadSummary = statusLabel.getText();
                    loadTone = unstablePages ? DatabaseUi.Tone.WARNING : DatabaseUi.Tone.NORMAL;
                    successNote = null;
                    if (pendingNavigation != null) { TableNavigation landed = pendingNavigation; pendingNavigation = null; land(landed); }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    if (disposed || generation != loadGeneration || mutationRunning) return;
                    setReadRunning(false);
                    successNote = null;
                    pendingNavigation = null;
                    if (ex instanceof MissingTableException) {
                        tableUnavailable = true;
                        tableMetadata.setColumns(List.of());
                        tableModel.load(List.of(), List.of(), List.of());
                        totalRowCount = -1;
                        pageLabel.setText("Table unavailable");
                        prevPageBtn.setEnabled(false);
                        nextPageBtn.setEnabled(false);
                        DatabaseUi.status(statusLabel, "Table no longer exists · Refresh after recreating it", DatabaseUi.Tone.WARNING);
                        updateOperationControls();
                        return;
                    }
                    statusReady();
                    // A failing timer would otherwise report every tick; stop it.
                    if (autoRefresh) autoRefreshCombo.setSelectedIndex(0);
                    var actions = new LinkedHashMap<String, Runnable>();
                    actions.put("Retry", () -> loadData(requestedPage, requestedSize, true));
                    if (!where.isEmpty()) actions.put("Clear filter", () -> {
                        whereInput.setText("");
                        orderInput.setText("");
                        loadData(1, pageSize);
                    });
                    else if (!order.isEmpty()) actions.put("Clear sort", () -> {
                        orderInput.setText("");
                        loadData(1, pageSize);
                    });
                    banner.error(BANNER_LOAD, autoRefresh ? "Auto-refresh stopped" : "Could not load data", ex.getMessage(), actions);
                });
            }
        });
        return true;
    }

    /**
     * Applies a foreign-key jump to this open tab: filters by the key and reloads from the first page. Pending edits stay
     * and block the jump, as they block every reload.
     */
    public void navigate(TableNavigation navigation) {
        if (disposed) return;
        if (hasPendingChanges()) {
            banner.warning(BANNER_NAVIGATE, tableMetadata.getName() + " has pending edits. Commit or revert them, then go to the row again.", null,
                    navigation.back() == null ? Map.of() : Map.of("Back", navigation.back()));
            return;
        }
        if (isBusy()) { DatabaseUi.status(statusLabel, "Busy · Go to the row again when the table has loaded", DatabaseUi.Tone.WARNING); return; }
        whereInput.setText(navigation.where());
        pendingNavigation = navigation;
        if (!loadData(1, pageSize, false, false)) pendingNavigation = null;
    }

    /** Selects the rows the jump was for, tints them with the table's arrival moment, and names the origin in the footer. */
    private void land(TableNavigation navigation) {
        banner.clear(BANNER_NAVIGATE);
        int column = tableModel.grid().columnIndex(navigation.column());
        List<int[]> cells = new ArrayList<>();
        List<Integer> rows = new ArrayList<>();
        for (int row = 0; column >= 0 && row < tableModel.getRowCount(); row++) {
            Object value = tableModel.getValueAt(row, column);
            if (value != null && navigation.values().contains(String.valueOf(value))) {
                rows.add(row);
                for (int c = 0; c < tableModel.getColumnCount(); c++) cells.add(new int[]{row, c});
            }
        }
        if (rows.isEmpty()) {
            if (navigation.missing() != null)
                banner.warning(BANNER_NAVIGATE, navigation.missing(), null,
                        navigation.back() == null ? Map.of() : Map.of("Back to " + navigation.origin().split(" · ")[0], navigation.back()));
            return;
        }
        dataTable.clearSelection();
        int viewColumn = dataTable.convertColumnIndexToView(column);
        for (int row : rows) {
            int viewRow = dataTable.convertRowIndexToView(row);
            if (viewRow >= 0 && viewColumn >= 0) dataTable.changeSelection(viewRow, viewColumn, true, false);
        }
        int first = dataTable.convertRowIndexToView(rows.getFirst());
        if (first >= 0) dataTable.scrollRectToVisible(dataTable.getCellRect(first, Math.max(viewColumn, 0), true));
        if (dataTable.getClientProperty(PasteArrival.PROPERTY) instanceof PasteArrival arrival) arrival.start(cells);
        DatabaseUi.status(statusLabel, statusLabel.getText() + " · From " + navigation.origin(), loadTone);
        loadSummary = statusLabel.getText();
        dataTable.requestFocusInWindow();
    }

    private void countRows() {
        if(disposed || isBusy()) return;
        long generation=loadGeneration; String where=appliedWhere;
        setReadRunning(true);
        DatabaseUi.status(statusLabel, "Counting saved rows…", DatabaseUi.Tone.BUSY);
        tasks.submit(() -> {
            try(var read=tasks.openRead(config)) {
                long count=DataService.getInstance().countRows(read.connection(),config,databaseName,tableMetadata.getName(),where);
                SwingUtilities.invokeLater(() -> {
                    if(disposed || mutationRunning || generation!=loadGeneration) return;
                    setReadRunning(false);
                    totalRowCount=count;
                    long pages=Math.max(1,(count+pageSize-1)/pageSize);
                    pageLabel.setText("Page " + currentPage + " of " + pages);
                    DatabaseUi.status(statusLabel, count == 1 ? "1 saved row matches the filter" : count + " saved rows match the filter", DatabaseUi.Tone.NORMAL);
                });
            } catch(Exception error) {
                SwingUtilities.invokeLater(() -> { if(!disposed && generation==loadGeneration) { setReadRunning(false); DatabaseUi.status(statusLabel, "Row count failed: " + error.getMessage(), DatabaseUi.Tone.ERROR); } });
            }
        });
    }

    private void updatePendingChangesState() { updatePendingChangesState(false); }
    /** Only inspector typing is debounced; discrete actions (stage, cancel, edits, commit) record the draft at once. */
    private void updatePendingChangesState(boolean typing) {
        boolean hasPending = tableModel.grid().hasChanges();
        if (wasModified != hasPending) {
            firePropertyChange("pendingChanges", wasModified, hasPending);
            wasModified = hasPending;
        }
        if (project != null && !restoringDraft) { if (typing) draftTimer.restart(); else captureDraft(); }
        List<GridModel.CellError> errors = tableModel.grid().errors();
        boolean hasErrors = !errors.isEmpty();
        revertBtn.setEnabled(hasPending && !isBusy());
        DatabaseUi.setActionEmphasis(revertBtn, null);

        if (isBusy()) {
            saveBtn.setEnabled(false);
        } else if (hasErrors) {
            saveBtn.setEnabled(false);
            String firstError = errors.getFirst().message();
            DatabaseUi.status(statusLabel, (errors.size() == 1 ? "1 invalid cell" : errors.size() + " invalid cells") + " · Fix before committing", DatabaseUi.Tone.ERROR);
            statusLabel.setToolTipText(firstError);
            saveBtn.setToolTipText("Fix invalid cells before committing");
            saveBtn.setText("Commit");
        } else {
            saveBtn.setEnabled(hasPending && !isBusy());
            saveBtn.setToolTipText("Commit pending changes to the database");
            String previousStatus = statusLabel.getText();
            if (previousStatus.contains("invalid cell") || previousStatus.contains("Fix before committing")) {
                DatabaseUi.status(statusLabel, " ", DatabaseUi.Tone.NORMAL);
                statusLabel.setToolTipText(null);
            } else {
                DatabaseUi.status(statusLabel, previousStatus, DatabaseUi.Tone.NORMAL);
            }
            if (hasPending) {
                saveBtn.setText("Commit");
                GridModel grid = tableModel.grid();
                int count = grid.editCount() + grid.insertCount();
                String deletes = grid.deleteCount() == 0 ? "" : grid.deleteCount() + (grid.deleteCount() == 1 ? " row to delete" : " rows to delete");
                String pending = count == 0 ? "" : count + (count == 1 ? " pending change" : " pending changes");
                DatabaseUi.status(statusLabel, pending + (!pending.isEmpty() && !deletes.isEmpty() ? ", " : "") + deletes + " · Commit to save", DatabaseUi.Tone.WARNING);
            } else {
                saveBtn.setText("Commit");
            }
        }
        DatabaseUi.setActionEmphasis(
                saveBtn,
                saveBtn.isEnabled() ? DatabaseUi.PRIMARY_ACTION_COLOR : null
        );
        updateValidationDetails(errors);
        updateContextActions();
        scheduleRefresh();
    }

    private void captureDraft() {
        draftTimer.stop();
        if (project == null || restoringDraft) return;
        TableDraftState.Draft recovery = tableModel.grid().captureDraft();
        if (cellDetails != null && cellDetails.hasDraftChange()) {
            recovery.inspectorRow = cellDetails.inspectedRow();
            recovery.inspectorColumn = cellDetails.inspectedColumn();
            recovery.inspectorText = cellDetails.draftText();
            recovery.inspectorKind = cellDetails.draftKind();
        }
        if (tableModel.grid().hasChanges() || recovery.inspectorText != null) TableDraftState.getInstance(project).put(draftKey(), recovery);
        else TableDraftState.getInstance(project).remove(draftKey());
    }

    private void updateValidationDetails(List<GridModel.CellError> errors) {
        if (validationDetails == null) return;
        if (errors.isEmpty()) {
            validationDetails.setText("");
            validationDetails.setVisible(false);
            return;
        }
        int selectedRow = dataTable.getSelectedRow() < 0 ? -1 : dataTable.convertRowIndexToModel(dataTable.getSelectedRow());
        int selectedColumn = dataTable.getSelectedColumn() < 0 ? -1 : dataTable.convertColumnIndexToModel(dataTable.getSelectedColumn());
        // The selected cell's error when it has one, otherwise the first in reading order.
        GridModel.CellError error = errors.stream().filter(cell -> cell.row() == selectedRow && cell.column() == selectedColumn)
                .findFirst().orElse(errors.getFirst());
        ColumnMetadata metadata = tableModel.grid().columnMetadata(error.column());
        String type = metadata == null ? "unknown type" : metadata.getFormattedType();
        String detail = "Row " + (dataTable.convertRowIndexToView(error.row()) + 1) + " · "
                + tableModel.grid().column(error.column()) + " (" + type + ") · " + error.message();
        // Keep exceptionally long invalid values from filling the editor with text.
        validationDetails.setText(detail.length() > 240 ? detail.substring(0, 237) + "…" : detail);
        validationDetails.setToolTipText(detail);
        validationDetails.setVisible(true);
    }

    private void truncateCurrentTable() {
        if (isBusy() || disposed || !finishCellEditing()) return;
        if (tableModel.grid().hasChanges()) {
            statusLabel.setText("Commit or Revert pending edits before truncating.");
            return;
        }
        if (!DatabaseUi.confirmDestructive(project, "Truncate table",
                "Truncate table '" + tableMetadata.getName() + "'?\nAll rows will be permanently deleted. The table structure will be kept.",
                "Truncate table")) return;

        setMutationRunning(true);
        DatabaseUi.status(statusLabel, "Truncating table…", DatabaseUi.Tone.BUSY);
        tasks.submitMutation(() -> {
            try {
                DataService.getInstance().withMutationConnection(DatabaseConnectionManager.getInstance().openConnection(config), conn -> {
                    DdlService.getInstance().truncateTable(conn, config, databaseName, tableMetadata.getName());
                    return null;
                });
                notifyTableChanged();
                SwingUtilities.invokeLater(() -> {
                    if (disposed) return;
                    setMutationRunning(false);
                    banner.clear(BANNER_TRUNCATE);
                    successNote = "Truncated " + tableMetadata.getName();
                    DatabaseUi.status(statusLabel, successNote, DatabaseUi.Tone.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    if (disposed) return;
                    setMutationRunning(false);
                    statusReady();
                    banner.error(BANNER_TRUNCATE, "Could not truncate " + tableMetadata.getName(), ex.getMessage(), Map.of());
                });
            }
        });
    }

    private void openSqlConsole() {
        String sampleSql = "SELECT * FROM " + DdlService.formatTable(config, databaseName, tableMetadata.getName()) + " LIMIT 100;\n";
        DatabaseEditorManager.getInstance(project).openConsole(config, databaseName, sampleSql);
    }

    private void showCreateTableDialog() {
        if (disposed || isBusy()) return;
        setReadRunning(true);
        DatabaseUi.status(statusLabel, "Loading CREATE TABLE statement…", DatabaseUi.Tone.BUSY);
        tasks.submit(() -> {
            try (var read=tasks.openRead(config)) {
                Connection conn=read.connection();
                String ddl = DdlService.getInstance().getCreateTableStatement(conn, config, databaseName, tableMetadata);
                SwingUtilities.invokeLater(() -> {
                    if(disposed) return;
                    setReadRunning(false);
                    DatabaseUi.status(statusLabel, "CREATE TABLE statement loaded", DatabaseUi.Tone.NORMAL);
                    banner.clear(BANNER_DDL);
                    new GeneratedSqlDialog(project, "CREATE TABLE DDL - " + tableMetadata.getName(), config, databaseName, ddl,
                            () -> DatabaseEditorManager.getInstance(project).openConsole(config, databaseName, ddl + "\n")).show();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    if(disposed) return;
                    setReadRunning(false);
                    statusReady();
                    banner.error(BANNER_DDL, "Could not load the CREATE TABLE statement", ex.getMessage(),
                            Map.of("Retry", TableDataEditorPanel.this::showCreateTableDialog));
                });
            }
        });
    }

    /**
     * With two or more whole rows selected the footer counts them; cell selections are counted by the aggregate readout.
     * Pending changes and running work keep their message.
     */
    private void showSelectionCount() {
        if (isBusy() || tableModel.grid().hasChanges()) return;
        int rows = dataTable.getSelectedRowCount();
        if (rows > 1 && dataTable.getSelectedColumnCount() == dataTable.getColumnCount()) DatabaseUi.status(statusLabel, rows + " rows selected", DatabaseUi.Tone.NORMAL);
        else if (statusLabel.getText().endsWith(" rows selected")) DatabaseUi.status(statusLabel, loadSummary, loadTone);
    }

    /** Names a copied aggregate in the footer for 1.8 s, then returns to what the footer said, unless something replaced it. */
    private void aggregateCopied(String label, String value) {
        String before = statusLabel.getText(), copiedText = "Copied " + label + " " + value;
        Icon icon = statusLabel.getIcon();
        DatabaseUi.status(statusLabel, copiedText, DatabaseUi.Tone.NORMAL);
        if (copiedStatus != null) copiedStatus.stop();
        copiedStatus = new javax.swing.Timer(1800, event -> {
            if (copiedText.equals(statusLabel.getText())) { statusLabel.setText(before); statusLabel.setToolTipText(before); statusLabel.setIcon(icon); }
        });
        copiedStatus.setRepeats(false);
        copiedStatus.start();
    }

    /** Marks the selected rows for deletion (new rows go at once); Commit deletes them with the other changes. */
    private void deleteSelectedRows() {
        if (isBusy() || !finishCellEditing()) return;
        List<Integer> rows = Arrays.stream(dataTable.getSelectedRows()).map(dataTable::convertRowIndexToModel).boxed().toList();
        if (rows.isEmpty()) return;
        List<String> keys = tableMetadata.getPrimaryKeyColumnNames();
        try {
            for (int row : rows) if (!tableModel.grid().isNew(row)) tableModel.grid().originalKeys(row, keys);
        } catch (IllegalStateException e) {
            banner.warning(BANNER_DELETE, "Cannot delete", e.getMessage(), Map.of()); return;
        }
        banner.clear(BANNER_DELETE);
        tableModel.markDeleted(rows);
        updatePendingChangesState();
    }

    /** The selected cells, as model coordinates. */
    private List<int[]> selectedCells() {
        List<int[]> cells = new ArrayList<>();
        for (int row : dataTable.getSelectedRows())
            for (int column : dataTable.getSelectedColumns())
                if (dataTable.isCellSelected(row, column))
                    cells.add(new int[]{dataTable.convertRowIndexToModel(row), dataTable.convertColumnIndexToModel(column)});
        return cells;
    }

    private boolean canSetNull(int row, int column) {
        ColumnMetadata metadata = tableModel.grid().columnMetadata(column);
        return tableModel.isCellEditable(row, column) && metadata != null && metadata.isNullable();
    }

    /** New rows take any default (including auto-increment); saved rows only a declared default, never a generated key. */
    private boolean canUseDefault(int row, int column) {
        ColumnMetadata metadata = tableModel.grid().columnMetadata(column);
        if (!tableModel.isCellEditable(row, column) || metadata == null) return false;
        return tableModel.grid().isNew(row) ? metadata.getDefaultValue() != null || metadata.isAutoIncrement()
                : metadata.getDefaultValue() != null && !metadata.isAutoIncrement();
    }

    /** "2 edits, 1 new row": the pending changes other than deletes, as the commit confirmation names them. */
    private String editsAndInserts() {
        GridModel grid = tableModel.grid();
        List<String> parts = new ArrayList<>();
        if (grid.editCount() > 0) parts.add(grid.editCount() + (grid.editCount() == 1 ? " edit" : " edits"));
        if (grid.insertCount() > 0) parts.add(grid.insertCount() + (grid.insertCount() == 1 ? " new row" : " new rows"));
        return String.join(", ", parts);
    }

    /** One confirmation before a commit that deletes, naming the rows by their loaded keys. */
    private boolean confirmDeletes(GridModel.CommitPlan plan) {
        if (plan.deletes().isEmpty()) return true;
        int deletes = plan.deletes().size();
        String rows = deletes == 1 ? "1 row" : deletes + " rows";
        String others = editsAndInserts();
        String question = others.isEmpty() ? "Delete " + rows + " from '" + tableMetadata.getName() + "'?"
                : "Commit " + others + " and delete " + rows + " in '" + tableMetadata.getName() + "'?";
        List<String> keys = plan.deletes().stream().limit(5).map(key -> key.size() == 1 ? String.valueOf(key.values().iterator().next())
                : key.entrySet().stream().map(entry -> entry.getKey() + " = " + entry.getValue()).collect(java.util.stream.Collectors.joining(", ", "(", ")"))).toList();
        String keyName = plan.deletes().getFirst().size() == 1 ? plan.deletes().getFirst().keySet().iterator().next() + " " : "";
        String listed = "Deleted rows: " + keyName + String.join(", ", keys) + (deletes > keys.size() ? " and " + (deletes - keys.size()) + " more" : "") + ".";
        return DatabaseUi.confirmDestructive(project, "Commit changes", question + "\n" + listed + "\nDeleted rows cannot be restored in this editor after Commit.",
                others.isEmpty() ? "Delete " + rows : "Commit");
    }

    private void commitChanges() {
        if (isBusy() || !finishCellEditing()) return;
        if (!tableModel.grid().hasChanges()) return;

        // The footer and validation line already name the invalid cells, and Commit is disabled while they exist.
        if (!tableModel.grid().errors().isEmpty()) return;
        GridModel.CommitPlan plan;
        try {
            plan = tableModel.grid().commitPlan(tableMetadata.getPrimaryKeyColumnNames());
        } catch (Exception e) {
            banner.warning(BANNER_COMMIT, "Cannot commit", e.getMessage(), Map.of()); return;
        }
        if (!confirmDeletes(plan)) return;
        List<Map<String, Object>> inserts = plan.inserts();
        List<DataService.RowUpdate> updates = plan.updates();
        List<Map<String, Object>> deletes = plan.deletes();
        TableDraftState draftStore = project == null ? null : TableDraftState.getInstance(project);
        setMutationRunning(true);
        DatabaseUi.status(statusLabel, "Committing changes…", DatabaseUi.Tone.BUSY);
        tasks.submitMutation(() -> {
            try {
                DataService.getInstance().withMutationConnection(DatabaseConnectionManager.getInstance().openConnection(config), conn -> {
                    DataService.getInstance().commitChanges(conn, config, databaseName, tableMetadata.getName(), inserts, updates, deletes);
                    return null;
                });
                SwingUtilities.invokeLater(() -> {
                    draftTimer.stop();
                    if (draftStore != null) draftStore.remove(draftKey());
                    notifyTableChanged();
                    if (disposed) return;
                    tableModel.markCommitted();
                    setMutationRunning(false);
                    banner.clear(BANNER_COMMIT);
                    successNote = deletes.isEmpty() ? "Changes committed"
                            : "Changes committed · " + (deletes.size() == 1 ? "1 row deleted" : deletes.size() + " rows deleted");
                    DatabaseUi.status(statusLabel, successNote, DatabaseUi.Tone.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    if (disposed) return;
                    setMutationRunning(false);
                    DatabaseUi.status(statusLabel, "Commit failed · Pending edits kept", DatabaseUi.Tone.ERROR);
                    // No Retry: after a lost connection the commit may have applied; check the table before committing again.
                    banner.error(BANNER_COMMIT, "Commit failed", ex.getMessage(), Map.of());
                });
            }
        });
    }

    /** The footer after a failure the banner already names: it repeats only what the banner does not say. */
    private void statusReady() {
        DatabaseUi.status(statusLabel, "Ready", DatabaseUi.Tone.NORMAL);
    }

    private boolean finishCellEditing() {
        return (cellDetails == null || cellDetails.finishEditing()) && finishGridCellEditing();
    }

    private boolean finishGridCellEditing() {
        return !dataTable.isEditing() || dataTable.getCellEditor().stopCellEditing();
    }

    private String draftKey() { return "table:" + config.getId() + ":" + databaseName + ":" + tableMetadata.getName(); }
    public boolean hasPendingChanges() {
        return tableModel.grid().hasChanges() || dataTable.isEditing() || cellDetails != null && cellDetails.isEditing();
    }
    @Override public void close() {
        if (cellDetails != null) cellDetails.dismissCopiedHint();
        finishGridCellEditing();
        updatePendingChangesState();
        captureDraft();
        disposed = true; loadGeneration++;
        if (whereInput != null) whereInput.dispose();
        if (orderInput != null) orderInput.dispose();
        if (changeSubscription != null) changeSubscription.disconnect();
        tasks.cancelPending();
        com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread(tasks::close);
        if (autoRefreshTimer != null) autoRefreshTimer.stop();
        if (clipboard != null) clipboard.stop();
        if (aggregates != null) aggregates.stop();
        if (copiedStatus != null) copiedStatus.stop();
        if (foreignKeys != null) foreignKeys.stop();
        com.intellij.openapi.util.Disposer.dispose(clipboardShortcuts);
    }

    /** The IDE's Copy and Paste act on the grid only while the grid itself has focus, not its cell editor or the filters. */
    @Override public void uiDataSnapshot(@org.jetbrains.annotations.NotNull com.intellij.openapi.actionSystem.DataSink sink) {
        if (clipboard == null || dataTable == null || !dataTable.isFocusOwner()) return;
        sink.set(com.intellij.openapi.actionSystem.PlatformDataKeys.COPY_PROVIDER, clipboard);
        sink.set(com.intellij.openapi.actionSystem.PlatformDataKeys.PASTE_PROVIDER, clipboard);
    }

    private boolean isBusy() { return mutationRunning || readRunning; }

    private boolean canUndo() { return !isBusy() && !disposed && !tableUnavailable && !tableMetadata.isView() && !dataTable.isEditing(); }

    /** The keymap's shortcut for an IDE action, so menus show what the user's keymap uses. */
    private static KeyStroke shortcut(String actionId, KeyStroke fallback) {
        try {
            for (var shortcut : com.intellij.openapi.keymap.KeymapUtil.getActiveKeymapShortcuts(actionId).getShortcuts())
                if (shortcut instanceof com.intellij.openapi.actionSystem.KeyboardShortcut key && key.getSecondKeyStroke() == null) return key.getFirstKeyStroke();
        } catch (RuntimeException noKeymap) { /* previews without an application */ }
        return fallback;
    }

    /**
     * The IDE's Undo and Redo shortcuts act on staged edits while the grid has focus (component actions win over the
     * global ones); while a cell is being edited they pass to the editor's text. The table's own bindings cover previews.
     */
    private void installUndoKeys() {
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK), "lattice.undo");
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), "lattice.redo");
        dataTable.getActionMap().put("lattice.undo", new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent e) { undo(1); } });
        dataTable.getActionMap().put("lattice.redo", new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent e) { redo(); } });
        try {
            for (boolean isRedo : new boolean[]{false, true}) {
                String id = isRedo ? com.intellij.openapi.actionSystem.IdeActions.ACTION_REDO : com.intellij.openapi.actionSystem.IdeActions.ACTION_UNDO;
                new com.intellij.openapi.project.DumbAwareAction() {
                    @Override public void actionPerformed(@org.jetbrains.annotations.NotNull com.intellij.openapi.actionSystem.AnActionEvent event) { if (isRedo) redo(); else undo(1); }
                    @Override public void update(@org.jetbrains.annotations.NotNull com.intellij.openapi.actionSystem.AnActionEvent event) {
                        event.getPresentation().setEnabled(canUndo() && (isRedo ? tableModel.grid().redoLabel() != null : !tableModel.grid().undoLabels().isEmpty()));
                    }
                    @Override public @org.jetbrains.annotations.NotNull com.intellij.openapi.actionSystem.ActionUpdateThread getActionUpdateThread() {
                        return com.intellij.openapi.actionSystem.ActionUpdateThread.EDT;
                    }
                }.registerCustomShortcutSet(com.intellij.openapi.keymap.KeymapUtil.getActiveKeymapShortcuts(id), dataTable, clipboardShortcuts);
            }
        } catch (RuntimeException noActionSystem) { /* previews: the table's own bindings above */ }
    }

    /** Undo and Redo name their step; Undo To lists the steps, newest first, when there are two or more. */
    private void updateUndoItems(JMenuItem undoItem, JMenu undoToMenu, JMenuItem redoItem) {
        List<String> steps = tableModel.grid().undoLabels();
        String redoLabel = tableModel.grid().redoLabel();
        boolean allowed = canUndo();
        undoItem.setText(steps.isEmpty() ? "Undo" : "Undo " + steps.getFirst());
        undoItem.setEnabled(allowed && !steps.isEmpty());
        redoItem.setText(redoLabel == null ? "Redo" : "Redo " + redoLabel);
        redoItem.setEnabled(allowed && redoLabel != null);
        undoToMenu.removeAll();
        undoToMenu.setVisible(steps.size() > 1);
        undoToMenu.setEnabled(allowed);
        for (int i = 0; i < steps.size(); i++) {
            int count = i + 1;
            JMenuItem item = new JMenuItem(steps.get(i));
            item.setToolTipText(count == 1 ? "Undo this step" : "Undo this step and the " + (count - 1) + " after it");
            item.addActionListener(event -> undo(count));
            undoToMenu.add(item);
        }
    }

    private void undo(int steps) {
        if (!canUndo()) return;
        List<String> labels = tableModel.grid().undoLabels();
        if (labels.isEmpty()) { DatabaseUi.status(statusLabel, "Nothing to undo", DatabaseUi.Tone.NORMAL); return; }
        String undone = steps == 1 ? labels.getFirst() : Math.min(steps, labels.size()) + " steps";
        restored(tableModel.undo(steps), "Undid " + undone + " · " + keyText(com.intellij.openapi.actionSystem.IdeActions.ACTION_REDO, "Ctrl+Shift+Z") + " redoes");
    }

    private void redo() {
        if (!canUndo()) return;
        String label = tableModel.grid().redoLabel();
        if (label == null) { DatabaseUi.status(statusLabel, "Nothing to redo", DatabaseUi.Tone.NORMAL); return; }
        restored(tableModel.redo(), "Redid " + label);
    }

    /** Selects and scrolls to the changed cells, tints them as a paste does, and names the step in the footer. */
    private void restored(List<int[]> cells, String summary) {
        if (!cells.isEmpty()) {
            dataTable.clearSelection();
            for (int[] cell : cells) {
                int row = dataTable.convertRowIndexToView(cell[0]), column = dataTable.convertColumnIndexToView(cell[1]);
                if (row >= 0 && column >= 0) dataTable.changeSelection(row, column, true, false);
            }
            int first = dataTable.convertRowIndexToView(cells.getFirst()[0]);
            if (first >= 0) dataTable.scrollRectToVisible(dataTable.getCellRect(first, dataTable.convertColumnIndexToView(cells.getFirst()[1]), true));
            if (dataTable.getClientProperty(PasteArrival.PROPERTY) instanceof PasteArrival arrival) arrival.start(cells);
        }
        if (tableModel.grid().errors().isEmpty())
            DatabaseUi.status(statusLabel, summary, tableModel.grid().hasChanges() ? DatabaseUi.Tone.WARNING : DatabaseUi.Tone.NORMAL);
    }

    private static String keyText(String actionId, String fallback) {
        try {
            String text = com.intellij.openapi.keymap.KeymapUtil.getFirstKeyboardShortcutText(actionId);
            return text.isEmpty() ? fallback : text;
        } catch (RuntimeException noKeymap) { return fallback; }
    }

    /** Names the exact condition each item adds to WHERE, for the selected cell. */
    private void updateQuickFilterItems(JMenuItem filterItem, JMenuItem excludeItem) {
        for (boolean exclude : new boolean[]{false, true}) {
            JMenuItem item = exclude ? excludeItem : filterItem;
            String condition = quickFilterCondition(exclude);
            item.setText((exclude ? "Exclude: " : "Filter: ") + (condition == null ? "this value" : abbreviate(condition)));
            item.setEnabled(condition != null && canSort());
            item.setToolTipText(condition == null ? "Not available for new rows, defaults and truncated values"
                    : !canSort() ? "Commit or revert to filter" : "Add " + condition + " to WHERE and reload");
        }
    }

    /** The selected cell's quick filter, or null where it has no value to filter by (new row, DEFAULT, truncated). */
    private String quickFilterCondition(boolean exclude) {
        int viewRow = dataTable.getSelectionModel().getLeadSelectionIndex(), viewColumn = dataTable.getColumnModel().getSelectionModel().getLeadSelectionIndex();
        if (viewRow < 0 || viewColumn < 0 || viewRow >= dataTable.getRowCount() || viewColumn >= dataTable.getColumnCount()) return null;
        int row = dataTable.convertRowIndexToModel(viewRow), column = dataTable.convertColumnIndexToModel(viewColumn);
        GridModel grid = tableModel.grid();
        Object value = tableModel.getValueAt(row, column);
        if (grid.isNew(row) || value == RowDefaults.Value.USE_DEFAULT || value instanceof TruncatedValue) return null;
        ColumnMetadata metadata = grid.columnMetadata(column);
        String literal = value == null ? null : readableLiteral(value, grid.types().get(column));
        return com.segfault03.ideadb.grid.GridFind.quickFilter(DdlService.quoteIdentifier(config, grid.column(column)), literal, exclude,
                metadata == null || metadata.isNullable());
    }

    /** Adds the selected cell's condition to WHERE, the one source of truth, and reloads from the first page. */
    private void quickFilter(boolean exclude) {
        String condition = quickFilterCondition(exclude);
        if (condition == null) return;
        if (!canSort()) { DatabaseUi.status(statusLabel, "Commit or revert to filter", DatabaseUi.Tone.WARNING); return; }
        whereInput.setText(com.segfault03.ideadb.grid.GridFind.and(whereInput.text(), condition));
        loadData(1, pageSize);
    }

    /** The find bar's fallback: the query as a WHERE over the text columns, added to the current WHERE text. */
    private void searchAllRows(String query, boolean matchCase) {
        if (!canSort()) { DatabaseUi.status(statusLabel, "Commit or revert to search all rows", DatabaseUi.Tone.WARNING); return; }
        GridModel grid = tableModel.grid();
        List<String> text = new ArrayList<>();
        for (int column = 0; column < grid.columnCount(); column++) {
            ColumnMetadata metadata = grid.columnMetadata(column);
            if (metadata != null && TEXT_TYPES.contains(metadata.getDataType())) text.add(grid.column(column));
        }
        if (text.isEmpty()) { DatabaseUi.status(statusLabel, "No text columns to search", DatabaseUi.Tone.WARNING); return; }
        whereInput.setText(com.segfault03.ideadb.grid.GridFind.and(whereInput.text(), com.segfault03.ideadb.grid.GridFind.searchAll(
                text, query, matchCase, name -> DdlService.quoteIdentifier(config, name), value -> readableLiteral(value, "VARCHAR"))));
        loadData(1, pageSize);
    }

    private static final Set<Integer> TEXT_TYPES = Set.of(java.sql.Types.CHAR, java.sql.Types.VARCHAR, java.sql.Types.LONGVARCHAR,
            java.sql.Types.NCHAR, java.sql.Types.NVARCHAR, java.sql.Types.LONGNVARCHAR, java.sql.Types.CLOB, java.sql.Types.NCLOB);

    /**
     * A literal for WHERE text the user reads and edits: plain strings as '…' (safe on every supported database when they
     * hold no backslash or control character, which MySQL may treat as escapes); anything else as the provider writes it.
     */
    private String readableLiteral(Object value, String type) {
        if (value instanceof String text && text.chars().noneMatch(ch -> ch == '\\' || ch < 0x20))
            return "'" + text.replace("'", "''") + "'";
        return com.segfault03.ideadb.provider.DatabaseProviders.get(config.getType()).sqlLiteral(value, type);
    }

    private static String abbreviate(String text) { return text.length() <= 60 ? text : text.substring(0, 59) + "…"; }

    private void setReadRunning(boolean running) {
        readRunning = running;
        updateOperationControls();
        if (cellDetails != null) cellDetails.setBusy(isBusy());
        if (!running) scheduleRefresh();
    }

    private void setMutationRunning(boolean running) {
        if (running) loadGeneration++;
        mutationRunning = running;
        updateOperationControls();
        if (cellDetails != null) cellDetails.setBusy(isBusy());
        if (!running) scheduleRefresh();
    }

    private void updateOperationControls() {
        if (isBusy()) {
            for (JComponent control : operationControls) {
                enabledBeforeOperation.putIfAbsent(control, control.isEnabled());
                control.setEnabled(false);
            }
        } else {
            enabledBeforeOperation.forEach(JComponent::setEnabled);
            enabledBeforeOperation.clear();
        }
        dataTable.setEnabled(!isBusy() && !tableUnavailable);
        addRowBtn.setEnabled(!isBusy() && !tableUnavailable && !tableMetadata.isView());
        updatePendingChangesState();
        updateContextActions();
    }

    private void showExportMenu(Component invoker) {
        JPopupMenu menu = DatabaseUi.popupMenu();

        addExportFormats(menu,"Current page (includes pending edits)",ExportScope.PAGE);
        addExportFormats(menu,"Selected rows (includes pending edits)",ExportScope.SELECTED);
        addExportFormats(menu,"All persisted rows (current filter)",ExportScope.ALL_PERSISTED);

        menu.addSeparator();

        JMenuItem viewCreateItem = new JMenuItem("View CREATE TABLE…", AllIcons.Actions.ShowAsTree);
        viewCreateItem.addActionListener(e -> showCreateTableDialog());
        menu.add(viewCreateItem);

        menu.show(invoker, 0, invoker.getHeight());
    }

    private void addExportFormats(JPopupMenu menu,String label,ExportScope scope) {
        JMenu submenu=DatabaseUi.submenu(label);
        boolean available = !isBusy() && !disposed
                && (scope != ExportScope.SELECTED || dataTable.getSelectedRowCount() > 0)
                && (scope != ExportScope.PAGE || tableModel.getRowCount() > 0);
        submenu.setEnabled(available);
        for(String format:new String[]{"csv","json","sql"}) {
            JMenuItem item=new JMenuItem(format.toUpperCase(java.util.Locale.ROOT) + "…");
            item.setEnabled(available);
            item.addActionListener(event -> exportData(format,scope)); submenu.add(item);
        }
        menu.add(submenu);
    }

    private void exportData(String format,ExportScope scope) {
        if(disposed || isBusy() || !finishCellEditing()) return;
        List<List<Object>> rows = new ArrayList<>();
        if(scope==ExportScope.SELECTED) {
            for(int selected:dataTable.getSelectedRows()) rows.add(tableModel.grid().currentRow(dataTable.convertRowIndexToModel(selected)));
            if(rows.isEmpty()) { statusLabel.setText("Select rows to export."); return; }
        } else if(scope==ExportScope.PAGE) rows.addAll(tableModel.grid().currentRows());
        if(rows.stream().anyMatch(row -> row.stream().anyMatch(TruncatedValue.class::isInstance))) {
            banner.warning(BANNER_EXPORT, "Some displayed values are truncated and would export incomplete",
                    "Export all persisted rows instead; it fails rather than truncating oversized values.",
                    Map.of("Export all persisted rows", () -> exportData(format, ExportScope.ALL_PERSISTED)));
            return;
        }
        String filter=appliedWhere;
        FileSaverDescriptor descriptor = new FileSaverDescriptor("Export " + (scope==ExportScope.ALL_PERSISTED ? "All Persisted Rows" : "Displayed Rows Including Pending Edits"), "Save as ." + format, format);
        VirtualFileWrapper targetWrapper = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project)
                .save((com.intellij.openapi.vfs.VirtualFile) null, tableMetadata.getName() + "." + format);
        if (targetWrapper == null) return;

        File targetFile = targetWrapper.getFile();
        QueryResult result = QueryResult.forResultSet(new ArrayList<>(tableModel.grid().columns()), new ArrayList<>(tableModel.grid().types()), rows, 0);
        setReadRunning(true);
        DatabaseUi.status(statusLabel, "Exporting " + (scope == ExportScope.ALL_PERSISTED ? "persisted rows" : "displayed rows") + "…", DatabaseUi.Tone.BUSY);
        tasks.submit(() -> {
            try {
                long count=result.getRows().size();
                if(scope==ExportScope.ALL_PERSISTED) {
                    try(var read=tasks.openRead(config)) {
                        Connection connection=read.connection();
                        count=ExportService.getInstance().exportPersisted(connection,config,databaseName,tableMetadata.getName(),filter,format,targetFile);
                    }
                } else if ("csv".equalsIgnoreCase(format)) ExportService.getInstance().exportToCsv(result,targetFile);
                else if ("json".equalsIgnoreCase(format)) ExportService.getInstance().exportToJson(result,targetFile);
                else ExportService.getInstance().exportToSqlInsert(config,databaseName,tableMetadata.getName(),result,targetFile);
                long exported=count;
                SwingUtilities.invokeLater(() -> { if (!disposed) { setReadRunning(false); banner.clear(BANNER_EXPORT); DatabaseUi.status(statusLabel, "Exported " + QueryResult.formatRowCount(exported) + " to " + targetFile.getName(), DatabaseUi.Tone.SUCCESS); } });
            } catch(Exception error) {
                SwingUtilities.invokeLater(() -> { if (!disposed) { setReadRunning(false); statusReady();
                        banner.error(BANNER_EXPORT, "Export failed", error.getMessage(), Map.of("Retry", () -> exportData(format, scope))); } });
            }
        });
    }

    /** Values loaded from a file stay within what the grid shows in full, so the staged value is never a preview. */
    private static final long MAX_LOADED_FILE_BYTES = 2L * 1024 * 1024;

    /** Saves the inspected value to a file; a truncated preview is read again in full from the saved row. */
    private void saveValueToFile(CellDetailsPanel.Cell cell) {
        if (disposed || cell == null || cell.value() == null || cell.value() == RowDefaults.Value.USE_DEFAULT) return;
        Object value = cell.value();
        boolean truncated = value instanceof TruncatedValue;
        List<String> keys = tableMetadata.getPrimaryKeyColumnNames();
        if (truncated && (keys.isEmpty() || cell.newRow())) {
            banner.warning(BANNER_VALUE_FILE, "Only the preview of this value is loaded", "Reading the whole value needs the row's primary key.", Map.of());
            return;
        }
        String extension = valueFileExtension(value);
        String column = cell.column() == null ? "value" : cell.column().getName();
        FileSaverDescriptor descriptor = new FileSaverDescriptor("Save Value to File", "Save " + column + " as ." + extension, extension);
        VirtualFileWrapper target = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project)
                .save((com.intellij.openapi.vfs.VirtualFile) null, tableMetadata.getName() + "-" + column + "." + extension);
        if (target == null) return;
        java.nio.file.Path file = target.getFile().toPath();
        Map<String, Object> rowKeys = truncated ? tableModel.grid().originalKeys(cell.modelRow(), keys) : Map.of();
        DatabaseUi.status(statusLabel, "Saving " + column + " to " + file.getFileName() + "…", DatabaseUi.Tone.BUSY);
        tasks.submit(() -> {
            try {
                long written;
                if (truncated) {
                    try (var read = tasks.openRead(config)) {
                        written = DataService.getInstance().writeValue(read.connection(), config, databaseName, tableMetadata.getName(), column, rowKeys, file);
                    }
                } else {
                    byte[] bytes = value instanceof byte[] binary ? binary : CellValuePresentation.raw(value).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    java.nio.file.Files.write(file, bytes);
                    written = bytes.length;
                }
                long size = written;
                SwingUtilities.invokeLater(() -> { if (!disposed) { banner.clear(BANNER_VALUE_FILE);
                        DatabaseUi.status(statusLabel, "Saved " + column + " to " + file.getFileName() + " · " + CellValuePresentation.size(size), DatabaseUi.Tone.SUCCESS); } });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> { if (!disposed) { statusReady();
                        banner.error(BANNER_VALUE_FILE, "Could not save " + column, error.getMessage(), Map.of("Retry", () -> saveValueToFile(cell))); } });
            }
        });
    }

    private static String valueFileExtension(Object value) {
        byte[] bytes = value instanceof byte[] binary ? binary : value instanceof TruncatedValue cut && cut.preview() instanceof byte[] preview ? preview : null;
        if (bytes == null) return CellValuePresentation.isStructured(value) ? "json" : "txt";
        String format = CellValuePresentation.binaryFormat(bytes);
        return format == null ? "bin" : switch (format) {
            case "JPEG" -> "jpg";
            case "gzip" -> "gz";
            default -> format.toLowerCase(java.util.Locale.ROOT);
        };
    }

    /** Stages a file's bytes as the inspected binary value, like any edit (undo, Revert and Commit apply). */
    private void loadValueFromFile(CellDetailsPanel.Cell cell) {
        if (!validInspectedCell(cell)) return;
        com.intellij.openapi.vfs.VirtualFile chosen = com.intellij.openapi.fileChooser.FileChooser.chooseFile(
                com.intellij.openapi.fileChooser.FileChooserDescriptorFactory.createSingleFileDescriptor().withTitle("Load Value from File"), project, null);
        if (chosen == null) return;
        String column = cell.column() == null ? "value" : cell.column().getName();
        if (chosen.getLength() > MAX_LOADED_FILE_BYTES) {
            banner.warning(BANNER_VALUE_FILE, chosen.getName() + " is " + CellValuePresentation.size(chosen.getLength()),
                    "Values up to 2 MB can be loaded from a file.", Map.of());
            return;
        }
        try {
            byte[] bytes = chosen.contentsToByteArray();
            banner.clear(BANNER_VALUE_FILE);
            changeInspectedCell(cell, bytes);
            DatabaseUi.status(statusLabel, "Staged " + chosen.getName() + " in " + column + " · " + CellValuePresentation.size(bytes.length) + " · Commit saves it", DatabaseUi.Tone.NORMAL);
        } catch (java.io.IOException error) {
            banner.error(BANNER_VALUE_FILE, "Could not read " + chosen.getName(), error.getMessage(), Map.of());
        }
    }

    public static String validateCellValue(ColumnMetadata column,Object value) { return CellValueConverter.validate(DatabaseType.MYSQL,column,value); }
    public static Object parseTypedValue(ColumnMetadata column,Object value) { return CellValueConverter.convert(DatabaseType.MYSQL,column,value); }

}
