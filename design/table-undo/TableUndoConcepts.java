import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.ui.DatabaseUi;
import com.segfault03.ideadb.ui.TableDataEditorPanel;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Presentation-only concepts for roadmap T1.6 (undo and redo of staged edits). Each frame is the production table
 * editor with the preview fixture; the staged steps go through the real model (Set NULL on three emails, a nine-cell
 * paste, a deleted row), and an undone step is simply not applied. Undo controls are platform parts painted in place.
 */
public final class TableUndoConcepts {
    private static final int WIDTH = 1100, HEIGHT = 470, SCALE = 2;
    private static final String[][] PASTE = {{"aiden.d@example.org", "active", "12.00"}, {"charlotte.w@example.org", "inactive", "0.00"}, {"leo.g@example.org", "active", "88.25"}};
    private static final String[] STEPS = {"Set NULL on 3 cells", "Paste 9 cells", "Delete row 1007"};
    private static Path output;
    private static boolean dark, fontTwo;

    public static void main(String[] args) throws Exception {
        try {
            output = Path.of(args[0]);
            Files.createDirectories(output);
            dark = args[1].equals("dark");
            Class<?> preview = Class.forName("UiPreview");
            invokeStatic(preview, "initializePreviewApplication");
            Field out = preview.getDeclaredField("output"); out.setAccessible(true); out.set(null, output);
            if (!(boolean) invokeStatic(preview, "installIslandsTheme", dark)) {
                UIManager.setLookAndFeel(dark ? new FlatDarculaLaf() : new FlatIntelliJLaf());
                Font font = new javax.swing.plaf.FontUIResource((Font) invokeStatic(preview, "previewFont"));
                UIManager.put("defaultFont", font);
                for (String key : fontKeys()) UIManager.put(key, font);
            }
            JBColor.setDark(dark);
            com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager());
            IconLoader.activate();
            IconLoader.setUseDarkIcons(dark);
            String t = args[1];
            SwingUtilities.invokeAndWait(() -> {
                try {
                    List<String> defaults = List.of("a-01-staged", "b-02-history", "c-01-log");
                    if (dark) { for (String name : defaults) frame(name, t); built("f-01-menu", t); return; }
                    for (String name : List.of("00-baseline", "a-01-staged", "a-02-undone", "a-03-menu", "a-04-nothing",
                            "b-01-toolbar", "b-02-history", "b-03-undone-two", "c-01-log", "c-02-undone", "c-03-hover"))
                        frame(name, t);
                    for (String name : List.of("f-01-menu", "f-02-undo-to", "f-03-undone", "f-04-redone", "f-05-nothing")) built(name, t);
                    doubleFonts();
                    fontTwo = true;
                    for (String name : defaults) frame(name + "-font2", t);
                    built("f-01-menu-font2", t);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static List<String> fontKeys() {
        return List.of("Label.font", "Button.font", "CheckBox.font", "ComboBox.font", "TextField.font", "TextArea.font",
                "Table.font", "TableHeader.font", "List.font", "Menu.font", "MenuItem.font");
    }

    private static void doubleFonts() {
        Font base = UIManager.getFont("Label.font");
        Font doubled = new javax.swing.plaf.FontUIResource(base.getFamily(), Font.PLAIN, base.getSize() * 2);
        UIManager.put("defaultFont", doubled);
        for (String key : fontKeys()) UIManager.put(key, doubled);
    }

    enum Anchor { CELL, SUBMENU, UNDO_BUTTON, RIGHT }
    private record Overlay(Component component, Anchor anchor) {}

    private static void frame(String name, String theme) throws Exception {
        String step = name.replace("-font2", "");
        TableDataEditorPanel panel = (TableDataEditorPanel) invokeStatic(Class.forName("UiPreview"), "table", false);
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        JLabel status = (JLabel) field(panel, "statusLabel");
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));

        // How many of the three steps are staged in this frame.
        int applied = switch (step) {
            case "00-baseline", "a-04-nothing" -> 0;
            case "a-02-undone", "c-02-undone" -> 2;
            case "b-03-undone-two" -> 1;
            default -> 3;
        };
        if (applied >= 1) for (int row = 1; row <= 3; row++) model.setValueAt(null, row, 2);
        if (applied >= 2) model.paste(Arrays.stream(PASTE).map(List::of).toList(), new int[]{9, 10, 11}, new int[]{2, 3, 4}, List.of());
        if (applied >= 3) model.markDeleted(List.of(6));
        // Preview tables start read-locked; the model edits above still stage, and the footer is set per concept.
        Method pending = panel.getClass().getDeclaredMethod("updatePendingChangesState"); pending.setAccessible(true); pending.invoke(panel);

        List<Overlay> overlays = new ArrayList<>();
        Runnable select = () -> table.clearSelection();
        Set<int[]> hover = Set.of();
        switch (step) {
            case "00-baseline" -> DatabaseUi.status(status, "12 rows · 18 ms · Total: not counted", DatabaseUi.Tone.NORMAL);
            case "a-02-undone" -> {
                DatabaseUi.status(status, "Undid Delete row 1007 · Ctrl+Shift+Z redoes · 8 pending changes", DatabaseUi.Tone.WARNING);
                select = () -> table.changeSelection(6, 0, false, false);
            }
            case "a-03-menu" -> {
                select = () -> table.changeSelection(4, 1, false, false);
                JPopupMenu menu = table.getComponentPopupMenu();
                JMenuItem undo = new JMenuItem("Undo Delete Row 1007", AllIcons.Actions.Undo);
                undo.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK));
                undo.setArmed(true);
                JMenuItem redo = new JMenuItem("Redo", AllIcons.Actions.Redo);
                redo.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
                redo.setEnabled(false);
                menu.insert(undo, 0);
                menu.insert(redo, 1);
                menu.insert(new JPopupMenu.Separator(), 2);
                overlays.add(new Overlay(menu, Anchor.CELL));
            }
            case "a-04-nothing" -> DatabaseUi.status(status, "Nothing to undo", DatabaseUi.Tone.NORMAL);
            case "b-01-toolbar", "b-02-history", "b-03-undone-two", "b-01-toolbar-font2" -> {
                addUndoButtons(panel, applied);
                if (step.equals("b-02-history")) overlays.add(new Overlay(history(), Anchor.UNDO_BUTTON));
                if (step.equals("b-03-undone-two")) DatabaseUi.status(status, "Undid 2 steps · 2 pending changes", DatabaseUi.Tone.WARNING);
            }
            case "c-01-log", "c-02-undone", "c-03-hover" -> {
                overlays.add(new Overlay(log(applied, step.equals("c-03-hover") ? 1 : -1), Anchor.RIGHT));
                if (step.equals("c-03-hover")) hover = Set.of(new int[]{9, 2});
            }
            default -> { }
        }
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        boolean hovering = !hover.isEmpty();
        table.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) -> {
            Component cell = production.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column);
            // C: hovering a step outlines the cells it changed.
            if (hovering && row >= 9 && row <= 11 && column >= 2 && cell instanceof JComponent c)
                c.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new JBColor(0x3574F0, 0x548AF7), JBUI.scale(2)), JBUI.Borders.empty(0, 6)));
            return cell;
        });
        render(panel, table, select, overlays, name + "-" + theme);
    }

    /** The production build: real steps through the model, the real cell menu and the real undo. */
    private static void built(String name, String theme) throws Exception {
        String step = name.replace("-font2", "");
        TableDataEditorPanel panel = (TableDataEditorPanel) invokeStatic(Class.forName("UiPreview"), "table", false);
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        if (!step.equals("f-05-nothing")) {
            model.step("Set NULL on 3 Cells", () -> { for (int row = 1; row <= 3; row++) model.setValueAt(null, row, 2); });
            model.paste(Arrays.stream(PASTE).map(List::of).toList(), new int[]{9, 10, 11}, new int[]{2, 3, 4}, List.of());
            model.markDeleted(List.of(6));
        }
        Method pending = panel.getClass().getDeclaredMethod("updatePendingChangesState"); pending.setAccessible(true); pending.invoke(panel);
        List<Overlay> overlays = new ArrayList<>();
        Method undo = panel.getClass().getDeclaredMethod("undo", int.class); undo.setAccessible(true);
        Method redo = panel.getClass().getDeclaredMethod("redo"); redo.setAccessible(true);
        Runnable select = () -> table.clearSelection();
        switch (step) {
            case "f-01-menu", "f-02-undo-to" -> {
                table.changeSelection(4, 1, false, false);
                JPopupMenu menu = table.getComponentPopupMenu();
                Method items = panel.getClass().getDeclaredMethod("updateUndoItems", JMenuItem.class, JMenu.class, JMenuItem.class); items.setAccessible(true);
                items.invoke(panel, menu.getComponent(0), menu.getComponent(1), menu.getComponent(2));
                overlays.add(new Overlay(menu, Anchor.CELL));
                if (step.equals("f-02-undo-to")) {
                    JMenu to = (JMenu) menu.getComponent(1);
                    to.setArmed(true);
                    JPopupMenu sub = to.getPopupMenu();
                    ((JMenuItem) sub.getComponent(0)).setArmed(true);
                    ((JMenuItem) sub.getComponent(1)).setArmed(true);
                    overlays.add(new Overlay(sub, Anchor.SUBMENU));
                }
                select = () -> table.changeSelection(4, 1, false, false);
            }
            case "f-03-undone" -> { undo.invoke(panel, 1); select = () -> { }; }
            case "f-04-redone" -> { undo.invoke(panel, 2); redo.invoke(panel); select = () -> { }; }
            case "f-05-nothing" -> { undo.invoke(panel, 1); }
            default -> { }
        }
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        table.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) ->
                production.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column));
        render(panel, table, select, overlays, name + "-" + theme);
    }

    /** B: Undo (with a history arrow) and Redo after Revert in the editor's own toolbar. */
    private static void addUndoButtons(TableDataEditorPanel panel, int applied) throws Exception {
        JButton revert = (JButton) field(panel, "revertBtn");
        JButton undo = DatabaseUi.action("", AllIcons.Actions.Undo, applied > 0 ? "Undo " + STEPS[applied - 1] + " (Ctrl+Z)" : "Nothing to undo");
        JButton history = DatabaseUi.action("", AllIcons.General.ArrowDownSmall, "Undo several steps");
        JButton redo = DatabaseUi.action("", AllIcons.Actions.Redo, applied < 3 ? "Redo " + STEPS[applied] + " (Ctrl+Shift+Z)" : "Nothing to redo");
        undo.setEnabled(applied > 0);
        history.setEnabled(applied > 0);
        redo.setEnabled(applied < 3);
        undo.setName("lattice.undo");
        Class<?> controlType = Class.forName("com.segfault03.ideadb.ui.DatabaseActionToolbar$ControlAction");
        java.lang.reflect.Constructor<?> control = controlType.getDeclaredConstructor(JComponent.class, String.class);
        control.setAccessible(true);
        for (Component part : allComponents(panel)) {
            if (!(part instanceof ActionToolbar toolbar)) continue;
            DefaultActionGroup group = (DefaultActionGroup) toolbar.getActionGroup();
            List<AnAction> actions = new ArrayList<>(Arrays.asList(group.getChildActionsOrStubs()));
            int at = -1;
            for (int i = 0; i < actions.size(); i++) {
                Field source = controlType.getDeclaredField("source"); source.setAccessible(true);
                if (controlType.isInstance(actions.get(i)) && source.get(actions.get(i)) == revert) at = i;
            }
            if (at < 0) continue;
            actions.add(at + 1, (AnAction) control.newInstance(undo, null));
            actions.add(at + 2, (AnAction) control.newInstance(history, null));
            actions.add(at + 3, (AnAction) control.newInstance(redo, null));
            group.removeAll();
            for (AnAction action : actions) group.add(action);
            return;
        }
    }

    /** B: the Undo arrow lists staged steps, newest first; choosing one undoes it and every newer step. */
    private static JComponent history() {
        JPopupMenu menu = DatabaseUi.popupMenu();
        for (int i = STEPS.length - 1; i >= 0; i--) {
            JMenuItem item = new JMenuItem(STEPS[i]);
            item.setArmed(i >= 1);
            menu.add(item);
        }
        menu.addSeparator();
        JMenuItem footer = new JMenuItem("Undo 2 steps");
        footer.setEnabled(false);
        menu.add(footer);
        return menu;
    }

    /** C: a staged-changes log beside the grid, oldest first, with the current point marked; undone steps stay greyed for redo. */
    private static JComponent log(int applied, int hovered) {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(UIManager.getColor("Panel.background"));
        shell.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLine(JBColor.border(), 0, 1, 0, 0), JBUI.Borders.empty(10, 12)));
        JBLabel title = new JBLabel("Staged changes");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        title.setBorder(JBUI.Borders.emptyBottom(8));
        shell.add(title, BorderLayout.NORTH);
        JPanel list = new JPanel();
        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        String[] details = {"email · 1002, 1003, 1004", "email, status, balance · 1010-1012", "1007 · deleted on Commit"};
        for (int i = 0; i < STEPS.length; i++) {
            boolean undone = i >= applied;
            JPanel row = new JPanel(new BorderLayout(JBUI.scale(8), 0));
            row.setOpaque(i == hovered);
            row.setBackground(new JBColor(0xE8F0FE, 0x2E3A4D));
            row.setBorder(JBUI.Borders.empty(6, 6));
            JBLabel label = new JBLabel(STEPS[i], i == applied - 1 ? AllIcons.General.ArrowRight : AllIcons.Empty, SwingConstants.LEFT);
            label.setForeground(undone ? UIManager.getColor("Label.disabledForeground") : UIManager.getColor("Label.foreground"));
            JBLabel detail = new JBLabel(undone ? "undone · Ctrl+Shift+Z" : details[i]);
            detail.setForeground(UIManager.getColor("Label.disabledForeground"));
            detail.setBorder(JBUI.Borders.emptyLeft(JBUI.scale(20)));
            JPanel text = new JPanel(new GridLayout(2, 1));
            text.setOpaque(false);
            text.add(label);
            text.add(detail);
            row.add(text, BorderLayout.CENTER);
            if (i == hovered) row.add(new JBLabel("<html><a href='#'>Undo to here</a></html>"), BorderLayout.EAST);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
            list.add(row);
        }
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(list, BorderLayout.NORTH);
        shell.add(top, BorderLayout.CENTER);
        JBLabel hint = new JBLabel("Commit applies " + (applied == 0 ? "nothing" : "the steps above the arrow"));
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        shell.add(hint, BorderLayout.SOUTH);
        return shell;
    }

    private static void render(TableDataEditorPanel panel, JTable table, Runnable select, List<Overlay> overlays, String name) throws Exception {
        Class<?> preview = Class.forName("UiPreview");
        panel.setSize(WIDTH, fontTwo ? HEIGHT + 200 : HEIGHT);
        invokeStatic(preview, "updateToolbars", (Container) panel);
        for (int pass = 0; pass < 4; pass++) invokeStatic(preview, "layout", (Container) panel);
        select.run();
        BufferedImage image = new BufferedImage(WIDTH * SCALE, panel.getHeight() * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        panel.printAll(graphics);
        for (Overlay overlay : overlays) {
            Component part = overlay.component();
            Point p;
            Point grid = SwingUtilities.convertPoint(table.getParent(), new Point(0, 0), panel);
            if (overlay.anchor() == Anchor.RIGHT) {
                int width = fontTwo ? 520 : 300;
                part.setSize(width, table.getParent().getHeight() + table.getTableHeader().getHeight());
                p = new Point(WIDTH - width, grid.y - table.getTableHeader().getHeight());
            } else {
                part.setSize(part.getPreferredSize());
                if (overlay.anchor() == Anchor.UNDO_BUTTON) {
                    Component undo = allComponents(panel).stream().filter(c -> c instanceof AbstractButton b && b.getIcon() == AllIcons.General.ArrowDownSmall)
                            .findFirst().orElse(null);
                    Point at = undo == null ? new Point(220, 30) : SwingUtilities.convertPoint(undo.getParent(), undo.getLocation(), panel);
                    p = new Point(at.x, at.y + (undo == null ? 0 : undo.getHeight()));
                } else {
                    Rectangle cell = table.getCellRect(4, 1, true);
                    p = SwingUtilities.convertPoint(table, new Point(cell.x + cell.width / 2, cell.y + cell.height / 2), panel);
                    if (overlay.anchor() == Anchor.SUBMENU) {
                        Component menu = overlays.getFirst().component();
                        menu.setSize(menu.getPreferredSize());
                        ((Container) menu).doLayout();
                        p = new Point(Math.min(p.x, WIDTH - menu.getWidth()) + menu.getWidth() - 4, Math.max(8, Math.min(p.y, panel.getHeight() - menu.getHeight() - 8)) + ((Container) menu).getComponent(1).getY());
                    }
                }
            }
            for (int pass = 0; pass < 3; pass++) invokeStatic(preview, "layout", (Container) part);
            p = new Point(Math.max(0, Math.min(p.x, WIDTH - part.getWidth())), Math.max(8, Math.min(p.y, panel.getHeight() - part.getHeight() - 8)));
            Graphics2D g = (Graphics2D) graphics.create(p.x, p.y, part.getWidth(), part.getHeight());
            part.printAll(g);
            g.dispose();
        }
        graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name + ".png").toFile());
        System.out.println(name + ": " + image.getWidth() + " x " + image.getHeight());
    }

    private static List<Component> allComponents(Container root) {
        List<Component> all = new ArrayList<>();
        for (Component child : root.getComponents()) {
            all.add(child);
            if (child instanceof Container container) all.addAll(allComponents(container));
        }
        return all;
    }

    private static Object field(Object target, String name) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(target); }
            catch (NoSuchFieldException next) { /* look in the superclass */ }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object invokeStatic(Class<?> type, String name, Object... args) throws Exception {
        for (Method method : type.getDeclaredMethods())
            if (method.getName().equals(name) && method.getParameterCount() == args.length) { method.setAccessible(true); return method.invoke(null, args); }
        throw new NoSuchMethodException(name);
    }
}
