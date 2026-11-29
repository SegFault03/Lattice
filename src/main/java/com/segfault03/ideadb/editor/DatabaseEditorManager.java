package com.segfault03.ideadb.editor;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.TableMetadata;
import com.segfault03.ideadb.state.RecentItemsState;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DatabaseEditorManager implements com.intellij.openapi.Disposable {
    private volatile boolean disposed;
    private final com.segfault03.ideadb.service.DatabaseTaskScope tasks=com.segfault03.ideadb.service.DatabaseTaskService.getInstance().newScope();
    private final Project project;
    private final Map<String, DatabaseVirtualFile> openFiles = new ConcurrentHashMap<>();

    public DatabaseEditorManager(Project project) {
        this.project = project;
        project.getMessageBus().connect(this).subscribe(TableRenameListener.TOPIC,this::tableRenamed);
        project.getMessageBus().connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, new FileEditorManagerListener() {
            @Override
            public void fileClosed(@NotNull FileEditorManager source, @NotNull VirtualFile file) {
                if (file instanceof DatabaseVirtualFile dbFile) {
                    openFiles.remove(dbFile.getFileKey());
                }
            }
        });
    }

    public static DatabaseEditorManager getInstance(@NotNull Project project) {
        return project.getService(DatabaseEditorManager.class);
    }

    private void tableRenamed(ConnectionConfig config,String database,String oldName,TableMetadata renamed) {
        String oldKey=TableDataVirtualFile.key(config.getId(),database,oldName), newKey=TableDataVirtualFile.key(config.getId(),database,renamed.getName());
        DatabaseVirtualFile oldFile=openFiles.remove(oldKey);
        boolean reopen=oldFile!=null && FileEditorManager.getInstance(project).isFileOpen(oldFile);
        if(reopen) FileEditorManager.getInstance(project).closeFile(oldFile);
        boolean moved=com.segfault03.ideadb.state.TableDraftState.getInstance(project).move(oldKey,newKey);
        // The renamed table's tab is already closed, so the conflict has no surface of its own.
        if(!moved) com.intellij.notification.NotificationGroupManager.getInstance().getNotificationGroup("Lattice tables")
                .createNotification("Draft conflict","Pending edits for both table names were preserved. Resolve the existing draft for '"
                        +com.intellij.openapi.util.text.StringUtil.escapeXmlEntities(renamed.getName())+"' before restoring the renamed table's draft.",com.intellij.notification.NotificationType.WARNING).notify(project);
        if(reopen && moved) openTableData(config,database,renamed);
    }

    public void openTableData(ConnectionConfig config, String databaseName, TableMetadata tableMetadata) {
        String key = "table:" + config.getId() + ":" + databaseName + ":" + tableMetadata.getName();
        RecentItemsState.getInstance(project).record(RecentItemsState.Item.table(config.getId(), databaseName,
                tableMetadata.getCatalog(), tableMetadata.getSchema(), tableMetadata.getName(), tableMetadata.getType()));
        ApplicationManager.getApplication().invokeLater(() -> {
            if(disposed || project.isDisposed()) return;
            DatabaseVirtualFile vf = openFiles.get(key);
            if (vf == null || !FileEditorManager.getInstance(project).isFileOpen(vf)) {
                vf = new TableDataVirtualFile(config, databaseName, tableMetadata);
                openFiles.put(key, vf);
            }
            new OpenFileDescriptor(project, vf).navigate(true);
        });
    }

    public void openConsole(ConnectionConfig config, String initialDb, String initialSql) { openConsole(config, initialDb, initialSql, false); }

    /** With {@code run}, the console also runs {@code initialSql} as soon as it can. */
    public void openConsole(ConnectionConfig config, String initialDb, String initialSql, boolean run) {
        String key = "console:" + config.getId() + ":" + (initialDb != null ? initialDb : "");
        RecentItemsState.getInstance(project).record(RecentItemsState.Item.console(config.getId(), initialDb));
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || project.isDisposed()) return;
            DatabaseVirtualFile vf = openFiles.get(key);
            if (vf instanceof SqlConsoleVirtualFile console && FileEditorManager.getInstance(project).isFileOpen(vf)) {
                new OpenFileDescriptor(project, vf).navigate(true);
                if (initialSql != null && console.getPanel() != null) {
                    if (run) console.getPanel().runSqlText(initialSql);
                    else console.getPanel().setSqlText(initialSql);
                }
                return;
            }
            // Open immediately. The production panel loads its database picker with visible feedback.
            SqlConsoleVirtualFile console = new SqlConsoleVirtualFile(config, initialDb, null);
            openFiles.put(key, console);
            new OpenFileDescriptor(project, console).navigate(true);
            if (initialSql != null) ApplicationManager.getApplication().invokeLater(() -> {
                if (disposed || project.isDisposed() || console.getPanel() == null) return;
                console.getPanel().setSqlText(initialSql);
                if (run) console.getPanel().runSqlText(initialSql);
            });
        });
    }

    @Override public void dispose() {
        disposed=true; openFiles.clear(); tasks.cancelPending();
        ApplicationManager.getApplication().executeOnPooledThread(tasks::close);
    }

    public void openReleaseNotes() {
        String key = "release-notes:" + com.segfault03.ideadb.release.ReleaseNotesContent.version();
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || project.isDisposed()) return;
            DatabaseVirtualFile file = openFiles.get(key);
            if (file == null || !FileEditorManager.getInstance(project).isFileOpen(file)) {
                file = new ReleaseNotesVirtualFile(); openFiles.put(key, file);
            }
            new OpenFileDescriptor(project, file).navigate(true);
        });
    }
}
