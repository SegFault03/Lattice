package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.ide.HelpTooltip;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.ex.CustomComponentAction;
import com.intellij.openapi.keymap.KeymapUtil;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.util.Key;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The table editor's commands as IDE actions: registered in plugin.xml, so the keymap, Find Action, the toolbar, menus
 * and tooltips share one shortcut. They read {@link Context}, which the focused editor puts into the data context.
 */
public final class TableEditorActions {
    private TableEditorActions() {}

    static final DataKey<Context> CONTEXT = DataKey.create("lattice.table.editor");

    /** Where the keyboard focus must be for a command's shortcut; menus, toolbars and Find Action ignore it. */
    private enum Keys {
        /** The grid itself: not its cell editor, the filters or the inspector, where the key has its own meaning. */
        GRID,
        /** The grid or its cell editor, whose value is staged first. */
        GRID_OR_CELL_EDITOR,
        /** Anywhere but the WHERE and ORDER BY editors. */
        EDITOR
    }

    enum Command {
        RELOAD("reload", "Reload Page", AllIcons.Actions.Refresh, Keys.EDITOR),
        PREVIOUS_PAGE("previousPage", "Previous Page", null, Keys.EDITOR),
        NEXT_PAGE("nextPage", "Next Page", null, Keys.EDITOR),
        COUNT_ROWS("countRows", "Count Rows", null, Keys.EDITOR),
        ADD_ROW("addRow", "Add Row", AllIcons.General.Add, Keys.GRID),
        DELETE_ROWS("deleteRows", "Delete Rows", AllIcons.General.Remove, Keys.GRID),
        PASTE_ROWS("pasteAsNewRows", "Paste as New Rows", null, Keys.GRID),
        SET_NULL("setNull", "Set to NULL", null, Keys.GRID),
        USE_DEFAULT("useDefault", "Use Database Default", null, Keys.GRID),
        COMMIT("commit", "Commit", AllIcons.Actions.Checked, Keys.GRID_OR_CELL_EDITOR),
        REVERT_ALL("revertAll", "Revert All", AllIcons.Actions.Rollback, Keys.GRID),
        REVERT_SELECTED("revertSelected", "Revert Selected", null, Keys.GRID),
        COLUMNS("columns", "Columns", AllIcons.Nodes.DataColumn, Keys.GRID),
        HIDE_COLUMN("hideColumn", "Hide Column", null, Keys.GRID),
        INSPECT("inspect", "Inspect", AllIcons.Actions.Preview, Keys.EDITOR),
        SHOW_RECORD("showRecord", "Show Record", null, Keys.GRID),
        COPY_AGGREGATE("copyAggregate", "Copy Aggregate", null, Keys.GRID),
        EXPORT("export", "Export", AllIcons.ToolbarDecorator.Export, Keys.EDITOR),
        CONSOLE("console", "Open Console", Icons.CONSOLE, Keys.EDITOR),
        RUN_SCRIPT("runScript", "Run SQL Script…", null, Keys.EDITOR),
        VIEW_DDL("viewDdl", "View CREATE TABLE…", null, Keys.EDITOR),
        TRUNCATE("truncate", "Truncate Table…", null, Keys.EDITOR);

        final String id;
        final String text;
        final Icon icon;
        private final Keys keys;

        Command(String id, String text, Icon icon, Keys keys) {
            this.id = "com.segfault03.lattice.table." + id;
            this.text = text;
            this.icon = icon;
            this.keys = keys;
        }
    }

    /** What an editor can do now, taken on the EDT when the data context is built, so updates can run in the background. */
    record Context(TableDataEditorPanel editor, Set<Command> enabled, boolean gridFocused, boolean cellEditorFocused, boolean filterFocused,
                   int pending, boolean invalid, int hiddenColumns, boolean inspectorOpen, int autoRefresh, boolean hasRows, boolean rowsSelected, String table) {
        boolean accepts(Command command, boolean fromKeyboard) {
            if (!fromKeyboard) return enabled.contains(command);
            return switch (command.keys) {
                case GRID -> gridFocused && enabled.contains(command);
                // A value still being typed is not staged yet, so Commit does not count it until its shortcut finishes the edit.
                case GRID_OR_CELL_EDITOR -> gridFocused && enabled.contains(command) || cellEditorFocused && !invalid;
                case EDITOR -> !filterFocused && enabled.contains(command);
            };
        }
    }

    /** The registered action, or a plain instance where no plugin descriptor is loaded (previews). */
    static AnAction get(Command command) {
        AnAction registered = ActionManager.getInstance().getAction(command.id);
        return registered != null ? registered : command == Command.COMMIT ? new Commit() : new TableAction(command);
    }

    /** The keymap's first shortcut for a menu item, or null. */
    static @Nullable KeyStroke keyStroke(Command command) {
        try {
            for (Shortcut shortcut : KeymapUtil.getActiveKeymapShortcuts(command.id).getShortcuts())
                if (shortcut instanceof KeyboardShortcut key && key.getSecondKeyStroke() == null) return key.getFirstKeyStroke();
        } catch (RuntimeException noKeymap) { /* previews without an application */ }
        return null;
    }

    /** "Previous page (Ctrl+Alt+Up)", or the text alone when the command has no shortcut. */
    static String withShortcut(String text, Command command) {
        String keys = shortcutText(command);
        return keys.isEmpty() ? text : text + " (" + keys + ")";
    }

    static String shortcutText(Command command) {
        try { return KeymapUtil.getFirstKeyboardShortcutText(command.id); }
        catch (RuntimeException noKeymap) { return ""; }
    }

    static class TableAction extends DumbAwareAction {
        final Command command;

        TableAction(Command command) {
            super(command.text, null, command.icon);
            this.command = command;
        }

        @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

        @Override public void update(@NotNull AnActionEvent event) {
            Context context = event.getData(CONTEXT);
            Presentation presentation = event.getPresentation();
            presentation.setEnabled(context != null && context.accepts(command, ActionPlaces.KEYBOARD_SHORTCUT.equals(event.getPlace())));
            if (context != null) describe(presentation, context);
        }

        void describe(Presentation presentation, Context context) {
            switch (command) {
                case COLUMNS -> presentation.setDescription(context.hiddenColumns() == 0 ? "Show, hide, order and pin columns"
                        : context.hiddenColumns() == 1 ? "1 column hidden" : context.hiddenColumns() + " columns hidden");
                case INSPECT -> Toggleable.setSelected(presentation, context.inspectorOpen());
                default -> { }
            }
        }

        @Override public void actionPerformed(@NotNull AnActionEvent event) {
            Context context = event.getData(CONTEXT);
            if (context != null) context.editor().perform(command, anchor(event));
        }
    }

    /** The toolbar button that was clicked, or null for a shortcut, a menu item or Find Action. */
    private static @Nullable Component anchor(AnActionEvent event) {
        return event.getInputEvent() instanceof java.awt.event.MouseEvent mouse && !(mouse.getComponent() instanceof JMenuItem)
                && event.isFromActionToolbar() ? mouse.getComponent() : null;
    }

    /** Commit keeps its label in the toolbar, counts what it writes and fills with the primary colour when it can run. */
    public static final class Commit extends TableAction implements CustomComponentAction {
        private static final Key<Integer> PENDING = Key.create("lattice.table.pending");

        public Commit() { super(Command.COMMIT); }

        @Override void describe(Presentation presentation, Context context) {
            presentation.putClientProperty(PENDING, context.invalid() ? 0 : context.pending());
            presentation.setDescription(context.invalid() ? "Fix invalid cells before committing"
                    : context.pending() == 1 ? "Write 1 pending change to " + context.table()
                    : context.pending() > 1 ? "Write " + context.pending() + " pending changes to " + context.table() : "Write pending changes to " + context.table());
        }

        @Override public @NotNull JComponent createCustomComponent(@NotNull Presentation presentation, @NotNull String place) {
            JButton button = DatabaseUi.action(command.text, command.icon, command.text);
            button.setToolTipText(null);
            button.setBorder(JBUI.Borders.empty(4, 7));
            button.setIconTextGap(JBUI.scale(3));
            button.putClientProperty("lattice.toolbar.control", Boolean.TRUE);
            button.addActionListener(event -> {
                Context context = ActionToolbar.getDataContextFor(button).getData(CONTEXT);
                if (context != null && context.accepts(command, false)) context.editor().perform(command, null);
            });
            JPanel padded = new JPanel(new BorderLayout());
            padded.setOpaque(false);
            padded.setBorder(JBUI.Borders.empty(0, 2));
            padded.add(button);
            updateCustomComponent(padded, presentation);
            return padded;
        }

        @Override public void updateCustomComponent(@NotNull JComponent component, @NotNull Presentation presentation) {
            JButton button = (JButton) component.getComponent(0);
            Integer pending = presentation.getClientProperty(PENDING);
            String text = pending == null || pending == 0 ? command.text : command.text + " " + pending;
            if (!text.equals(button.getText())) { button.setText(text); component.revalidate(); }
            button.setEnabled(presentation.isEnabled());
            DatabaseUi.setActionEmphasis(button, presentation.isEnabled() ? DatabaseUi.PRIMARY_ACTION_COLOR : null);
            String tip = shortcutText(command) + "\n" + presentation.getDescription();
            if (Objects.equals(tip, button.getClientProperty("lattice.commit.tip"))) return;
            button.putClientProperty("lattice.commit.tip", tip);
            button.getAccessibleContext().setAccessibleDescription(presentation.getDescription());
            HelpTooltip.dispose(button);
            new HelpTooltip().setTitle(command.text).setShortcut(shortcutText(command)).setDescription(presentation.getDescription()).installOn(button);
        }
    }

    /** A toolbar button that opens a menu under itself. */
    static class MenuButton extends DefaultActionGroup implements DumbAware {
        private final Command enabledWith;

        MenuButton(String text, Icon icon, Command enabledWith, AnAction... items) {
            super(items);
            this.enabledWith = enabledWith;
            Presentation template = getTemplatePresentation();
            template.setText(text);
            template.setIcon(icon);
            template.setPopupGroup(true);
            template.setPerformGroup(true);
        }

        @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

        @Override public void update(@NotNull AnActionEvent event) {
            Context context = event.getData(CONTEXT);
            event.getPresentation().setEnabled(context != null && (enabledWith == null || context.enabled().contains(enabledWith)));
        }

        @Override public void actionPerformed(@NotNull AnActionEvent event) {
            Component button = anchor(event);
            Context context = event.getData(CONTEXT);
            if (context != null) show(this, context.editor(), button == null ? context.editor() : button);
        }
    }

    static void show(ActionGroup group, JComponent editor, Component anchor) {
        ActionPopupMenu menu = ActionManager.getInstance().createActionPopupMenu("Lattice.Table menu", group);
        menu.setTargetComponent(editor);
        menu.getComponent().show(anchor, 0, anchor == editor ? 0 : anchor.getHeight());
    }

    /** Reload Page, then the auto-refresh intervals; the button stays pressed while auto-refresh is on. */
    static MenuButton refreshMenu() {
        MenuButton menu = new MenuButton("Refresh", AllIcons.Actions.Refresh, Command.RELOAD, get(Command.RELOAD), Separator.getInstance()) {
            @Override public void update(@NotNull AnActionEvent event) {
                super.update(event);
                Context context = event.getData(CONTEXT);
                int seconds = context == null ? 0 : context.autoRefresh();
                Toggleable.setSelected(event.getPresentation(), seconds > 0);
                event.getPresentation().setDescription(seconds == 0 ? "Reload the page or set auto-refresh" : "Auto-refresh: " + interval(seconds).toLowerCase(java.util.Locale.ROOT));
            }
        };
        for (int seconds : new int[]{0, 10, 15, 20, 30, 60}) menu.add(new AutoRefresh(seconds));
        return menu;
    }

    private static String interval(int seconds) {
        return seconds == 0 ? "Auto-Refresh Off" : seconds == 60 ? "Every Minute" : "Every " + seconds + " Seconds";
    }

    private static final class AutoRefresh extends ToggleAction implements DumbAware {
        private final int seconds;

        AutoRefresh(int seconds) { super(interval(seconds)); this.seconds = seconds; }

        @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
        @Override public boolean isSelected(@NotNull AnActionEvent event) {
            Context context = event.getData(CONTEXT);
            return context != null && context.autoRefresh() == seconds;
        }
        @Override public void setSelected(@NotNull AnActionEvent event, boolean selected) {
            Context context = event.getData(CONTEXT);
            if (context != null) context.editor().setAutoRefresh(seconds);
        }
    }

    static MenuButton exportMenu() {
        MenuButton menu = new MenuButton(Command.EXPORT.text, Command.EXPORT.icon, Command.EXPORT);
        for (TableDataEditorPanel.ExportScope scope : TableDataEditorPanel.ExportScope.values()) {
            DefaultActionGroup formats = new DefaultActionGroup(scope.label, true) {
                @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
                @Override public void update(@NotNull AnActionEvent event) {
                    Context context = event.getData(CONTEXT);
                    event.getPresentation().setEnabled(context != null && switch (scope) {
                        case PAGE -> context.hasRows();
                        case SELECTED -> context.rowsSelected();
                        case ALL_PERSISTED -> true;
                    });
                }
            };
            for (String format : List.of("csv", "json", "sql")) formats.add(new DumbAwareAction(format.toUpperCase(java.util.Locale.ROOT) + "…") {
                @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
                @Override public void actionPerformed(@NotNull AnActionEvent event) {
                    Context context = event.getData(CONTEXT);
                    if (context != null) context.editor().exportData(format, scope);
                }
            });
            menu.add(formats);
        }
        return menu;
    }

    static MenuButton moreMenu() {
        return new MenuButton("More", AllIcons.Actions.MoreHorizontal, null, get(Command.PREVIOUS_PAGE), get(Command.NEXT_PAGE), get(Command.COUNT_ROWS),
                Separator.create(), get(Command.RUN_SCRIPT), get(Command.VIEW_DDL), Separator.create(), get(Command.TRUNCATE));
    }

    /** Lattice's action first while a table editor has focus: the IDE binds most of these keys to its own actions. */
    public static final class Promoter implements ActionPromoter {
        @Override public @NotNull List<AnAction> promote(@NotNull List<? extends AnAction> actions, @NotNull DataContext context) {
            if (context.getData(CONTEXT) == null) return List.of();
            return List.copyOf(actions.stream().filter(TableAction.class::isInstance).toList());
        }
    }

    // One class per plugin.xml entry.
    public static final class Reload extends TableAction { public Reload() { super(Command.RELOAD); } }
    public static final class PreviousPage extends TableAction { public PreviousPage() { super(Command.PREVIOUS_PAGE); } }
    public static final class NextPage extends TableAction { public NextPage() { super(Command.NEXT_PAGE); } }
    public static final class CountRows extends TableAction { public CountRows() { super(Command.COUNT_ROWS); } }
    public static final class AddRow extends TableAction { public AddRow() { super(Command.ADD_ROW); } }
    public static final class DeleteRows extends TableAction { public DeleteRows() { super(Command.DELETE_ROWS); } }
    public static final class PasteRows extends TableAction { public PasteRows() { super(Command.PASTE_ROWS); } }
    public static final class SetNull extends TableAction { public SetNull() { super(Command.SET_NULL); } }
    public static final class UseDefault extends TableAction { public UseDefault() { super(Command.USE_DEFAULT); } }
    public static final class RevertAll extends TableAction { public RevertAll() { super(Command.REVERT_ALL); } }
    public static final class RevertSelected extends TableAction { public RevertSelected() { super(Command.REVERT_SELECTED); } }
    public static final class Columns extends TableAction { public Columns() { super(Command.COLUMNS); } }
    public static final class HideColumn extends TableAction { public HideColumn() { super(Command.HIDE_COLUMN); } }
    public static final class Inspect extends TableAction { public Inspect() { super(Command.INSPECT); } }
    public static final class ShowRecord extends TableAction { public ShowRecord() { super(Command.SHOW_RECORD); } }
    public static final class CopyAggregate extends TableAction { public CopyAggregate() { super(Command.COPY_AGGREGATE); } }
    public static final class Export extends TableAction { public Export() { super(Command.EXPORT); } }
    public static final class Console extends TableAction { public Console() { super(Command.CONSOLE); } }
    public static final class RunScript extends TableAction { public RunScript() { super(Command.RUN_SCRIPT); } }
    public static final class ViewDdl extends TableAction { public ViewDdl() { super(Command.VIEW_DDL); } }
    public static final class Truncate extends TableAction { public Truncate() { super(Command.TRUNCATE); } }
}
