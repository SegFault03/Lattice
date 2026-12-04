package com.segfault03.ideadb.editor;

import com.intellij.openapi.project.Project;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.TableMetadata;
import com.segfault03.ideadb.ui.TableDataEditorPanel;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;

public class TableDataVirtualFile extends DatabaseVirtualFile {
    private final ConnectionConfig config;
    private final String databaseName;
    private final TableMetadata tableMetadata;
    private TableDataEditorPanel panel;
    /** The foreign-key jump the table opens with, applied once by the first panel. */
    private com.segfault03.ideadb.ui.TableNavigation navigation;

    public TableDataVirtualFile(ConnectionConfig config, String databaseName, TableMetadata tableMetadata) { this(config, databaseName, tableMetadata, null); }

    public TableDataVirtualFile(ConnectionConfig config, String databaseName, TableMetadata tableMetadata, com.segfault03.ideadb.ui.TableNavigation navigation) {
        super(tableMetadata.getName() + " [" + config.getName() + "]",
              key(config.getId(),databaseName,tableMetadata.getName()),
              DatabaseFileTypes.TABLE);
        this.config = config;
        this.databaseName = databaseName;
        this.tableMetadata = tableMetadata;
        this.navigation = navigation;
    }

    public static String key(String id,String database,String table) { return "table:" + id + ":" + database + ":" + table; }
    public ConnectionConfig getConfig() {
        return config;
    }

    public String getDatabaseName() {
        return databaseName;
    }

    public TableMetadata getTableMetadata() {
        return tableMetadata;
    }

    @Override
    public JComponent createComponent(@NotNull Project project) {
        panel = new TableDataEditorPanel(project, config, databaseName, tableMetadata, navigation);
        navigation = null;
        return panel;
    }

    public TableDataEditorPanel getPanel() {
        return panel;
    }
}
