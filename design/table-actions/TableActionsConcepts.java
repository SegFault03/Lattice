import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.ui.*;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;

/**
 * Presentation-only concepts for roadmap T1.12 (platform actions and toolbar for the table editor). The production table
 * editor is loaded with the preview harness's synthetic shop.customers page; each concept swaps its toolbar for native
 * ActionToolbars holding inert actions. Menus, tooltips and floating bars are Swing parts painted in place.
 */
public final class TableActionsConcepts {
    private static final int SCALE = 2;
    private static final Color SECONDARY = DatabaseUi.SECONDARY_TEXT;
    private static Path output;
    private static boolean dark, fontTwo;

    /** Something painted over the editor: a menu, a tooltip or a floating bar. */
    private record Overlay(JComponent component, Point at, float alpha) {}

    public static void main(String[] args) throws Exception {
        try {
            output = Path.of(args[0]);
            Files.createDirectories(output);
            dark = args[1].equals("dark");
            preview("initializePreviewApplication");
            if (!(boolean) preview("installIslandsTheme", dark)) {
                UIManager.setLookAndFeel(dark ? new FlatDarculaLaf() : new FlatIntelliJLaf());
                fonts(new javax.swing.plaf.FontUIResource((Font) preview("previewFont")));
            }
            JBColor.setDark(dark);
            com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager());
            IconLoader.activate();
            IconLoader.setUseDarkIcons(dark);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    List<String> both = List.of("0-idle", "0-pending", "a-idle", "a-pending", "b-idle", "b-pending", "c-idle", "c-pending", "c-selection");
                    List<String> light = List.of("a-menu", "a-refresh", "a-more", "a-tooltip", "a-invalid", "a-narrow", "a-view",
                            "b-menu", "b-tooltip", "b-invalid", "b-narrow", "b-view", "b-m0", "b-m1", "b-m2",
                            "c-menu", "c-tooltip", "c-invalid", "c-narrow", "c-view", "c-more", "c-m0", "c-m1", "c-m2", "k-keymap");
                    for (String name : both) frame(name);
                    if (dark) { frame("k-keymap"); return; }
                    for (String name : light) frame(name);
                    Font base = UIManager.getFont("Label.font");
                    fonts(new javax.swing.plaf.FontUIResource(base.getFamily(), Font.PLAIN, base.getSize() * 2));
                    fontTwo = true;
                    for (String name : List.of("a-pending", "b-pending", "c-selection")) frame(name);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static void fonts(Font font) {
        UIManager.put("defaultFont", font);
        for (String key : List.of("Label.font", "Button.font", "CheckBox.font", "ComboBox.font", "TextField.font", "TextArea.font", "TextPane.font",
                "Table.font", "TableHeader.font", "List.font", "Menu.font", "MenuItem.font", "MenuItem.acceleratorFont", "ToggleButton.font", "TabbedPane.font", "Tree.font"))
            UIManager.put(key, font);
    }

    // ---- frames -----------------------------------------------------------------------------------------------------

    private static void frame(String name) throws Exception {
        if (name.equals("k-keymap")) { paint(keymap(), 760, 640, List.of(), name); return; }
        char concept = name.charAt(0);
        String state = name.substring(2);
        boolean view = state.equals("view"), motion = state.matches("m\\d");
        boolean invalid = state.equals("invalid"), pending = invalid || List.of("pending", "tooltip", "narrow").contains(state) || motion && concept == 'b';
        int width = state.equals("narrow") ? 640 : fontTwo ? 1500 : 1100, height = fontTwo ? 760 : 520;
        TableDataEditorPanel panel = UiPreview.table(view);
        panel.setSize(width, height);
        JTable table = (JTable) UiPreview.field(panel, "dataTable");
        GridTableModel model = (GridTableModel) UiPreview.field(panel, "tableModel");
        select(table);
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        if (pending) stage(model, invalid);
        table.changeSelection(4, 3, false, false);
        boolean many = state.equals("selection") || motion && concept == 'c';
        if (many) table.changeSelection(6, 4, false, true);

        if (concept != '0') swapToolbar(panel, concept, pending, invalid, view);
        if (concept == 'b' && pending) footerCommit(panel, invalid, motion ? state.charAt(1) - '0' : 2, state.equals("narrow"));

        List<Overlay> overlays = new ArrayList<>();
        prepare(panel);
        switch (state) {
            case "menu" -> overlays.add(new Overlay(cellMenu(), below(table, 4, 3, panel, 40), 1));
            case "refresh" -> overlays.add(new Overlay(refreshMenu(), new Point(10, 36), 1));
            case "more" -> overlays.add(new Overlay(concept == 'c' ? fullMenu() : moreMenu(), new Point(width - 262, 36), 1));
            case "tooltip" -> {
                JComponent tip = tooltip("Commit", "Ctrl+Enter", "Write 4 pending changes to shop.customers");
                overlays.add(new Overlay(tip, concept == 'a' ? new Point(150, 40) : new Point(200, height - 96), 1));
            }
            default -> { }
        }
        if (concept == 'c') {
            if (pending) {
                overlays.add(new Overlay(commitBar(invalid), null, 1));
                // The bar says it; the footer keeps the page summary.
                DatabaseUi.status((JLabel) UiPreview.field(panel, "statusLabel"), "12 rows · 18 ms · Total: not counted", DatabaseUi.Tone.NORMAL);
            }
            if (many) {
                float alpha = motion ? new float[]{0, .55f, 1}[state.charAt(1) - '0'] : 1;
                int rise = motion ? new int[]{4, 1, 0}[state.charAt(1) - '0'] : 0;
                Point at = below(table, 6, 3, panel, 0);
                overlays.add(new Overlay(selectionBar(), new Point(at.x, at.y + 6 + rise), alpha));
            }
        }
        paint(panel, width, height, overlays, name + (fontTwo ? "-font2" : ""));
    }

    /** One bad number, or two edits, one new row and one row marked for deletion. */
    private static void stage(GridTableModel model, boolean invalid) {
        if (invalid) { model.setValueAt("12,5x", 2, 4); return; }
        model.setValueAt("inactive", 1, 3);
        model.setValueAt("310.00", 1, 4);
        model.markDeleted(List.of(7));
        model.addRow();
        int row = model.getRowCount() - 1;
        model.setValueAt("Hana Sato", row, 1);
        model.setValueAt("hana@example.com", row, 2);
    }

    private static void select(JTable table) {
        table.putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        var production = table.getDefaultRenderer(Object.class);
        // printAll paints no selection, so it is passed in.
        table.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) ->
                production.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column));
    }

    private static Point below(JTable table, int row, int column, JComponent panel, int dx) {
        Rectangle cell = table.getCellRect(row, column, true);
        Point point = SwingUtilities.convertPoint(table, cell.x + dx, cell.y + cell.height, panel);
        return point;
    }

    // ---- toolbars ---------------------------------------------------------------------------------------------------

    private static void swapToolbar(TableDataEditorPanel panel, char concept, boolean pending, boolean invalid, boolean view) throws Exception {
        JPanel workspace = (JPanel) UiPreview.field(panel, "tableWorkspace");
        JPanel heading = (JPanel) ((BorderLayout) workspace.getLayout()).getLayoutComponent(BorderLayout.NORTH);
        Component old = heading.getComponent(0), filters = heading.getComponent(1);
        heading.remove(old);
        AnAction refresh = menu("Reload Page", AllIcons.Actions.Refresh, true);
        AnAction add = action("Add Row", AllIcons.General.Add, !view), delete = action("Delete Rows", AllIcons.General.Remove, !view);
        AnAction revert = action("Revert All", AllIcons.Actions.Rollback, pending);
        AnAction columns = action("Columns", AllIcons.Nodes.DataColumn, true), export = menu("Export", AllIcons.ToolbarDecorator.Export, true);
        AnAction console = action("Open Console", Icons.CONSOLE, true), inspect = action("Inspect", AllIcons.Actions.Preview, true);
        AnAction more = menu("More", AllIcons.Actions.MoreHorizontal, true);
        if (concept == 'c') {
            // The filter row is the only chrome above the grid; its trailing edge holds what is not about a selection.
            JPanel row = new JPanel(new BorderLayout());
            heading.remove(filters);
            ((JComponent) filters).setBorder(JBUI.Borders.empty(6, 12, 6, 4));
            row.add(filters, BorderLayout.CENTER);
            JPanel centred = new JPanel(new GridBagLayout());
            centred.add(toolbar(panel, "Table actions", refresh, add, columns, inspect, more));
            row.add(centred, BorderLayout.EAST);
            row.setBorder(JBUI.Borders.customLineBottom(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR));
            heading.add(row, BorderLayout.CENTER);
            return;
        }
        JPanel bar = new JPanel(new BorderLayout());
        if (concept == 'a') {
            JButton commit = DatabaseUi.action(pending && !invalid ? "Commit 4" : "Commit", AllIcons.Actions.Checked, "Commit");
            commit.setEnabled(pending && !invalid);
            DatabaseUi.setActionEmphasis(commit, pending && !invalid ? DatabaseUi.PRIMARY_ACTION_COLOR : null);
            bar.add(toolbar(panel, "Table actions", refresh, null, add, delete, null, commit, revert), BorderLayout.CENTER);
        } else bar.add(toolbar(panel, "Table actions", refresh, null, add, delete), BorderLayout.CENTER);
        bar.add(toolbar(panel, "Table view", columns, export, console, inspect, more), BorderLayout.EAST);
        heading.add(bar, BorderLayout.NORTH);
    }

    private static JComponent toolbar(JComponent target, String title, Object... actions) {
        return DatabaseActionToolbar.create(target, title, actions);
    }

    private static AnAction action(String text, Icon icon, boolean enabled) {
        return new DumbAwareAction(text, null, icon) {
            @Override public void actionPerformed(AnActionEvent event) { }
            @Override public void update(AnActionEvent event) { event.getPresentation().setEnabled(enabled); }
            @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
        };
    }

    private static AnAction menu(String text, Icon icon, boolean enabled) {
        DefaultActionGroup group = new DefaultActionGroup(text, true);
        group.getTemplatePresentation().setIcon(icon);
        group.add(action("Item", null, enabled));
        return group;
    }

    // ---- B: the footer commits --------------------------------------------------------------------------------------

    private static void footerCommit(TableDataEditorPanel panel, boolean invalid, int step, boolean narrow) throws Exception {
        JLabel status = (JLabel) UiPreview.field(panel, "statusLabel");
        JPanel row = (JPanel) status.getParent();
        row.remove(status);
        float alpha = new float[]{0, .5f, 1}[step];
        JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0)) {
            @Override public void paint(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
                super.paint(g); g.dispose();
            }
        };
        strip.setOpaque(false);
        strip.add(summary(invalid));
        strip.add(commitButton(!invalid));
        strip.add(narrow ? DatabaseUi.action("", AllIcons.Actions.Rollback, "Revert All") : DatabaseUi.dialogAction("Revert All", null, "Revert All"));
        if (alpha == 0) { row.add(status, BorderLayout.CENTER); DatabaseUi.status(status, "12 rows · 18 ms · Total: not counted", DatabaseUi.Tone.NORMAL); }
        else row.add(strip, BorderLayout.CENTER);
    }

    private static JLabel summary(boolean invalid) {
        JBLabel label = new JBLabel();
        DatabaseUi.status(label, invalid ? "1 invalid cell" : "3 changes, 1 row to delete", invalid ? DatabaseUi.Tone.ERROR : DatabaseUi.Tone.WARNING);
        return label;
    }

    private static JButton commitButton(boolean enabled) {
        JButton commit = DatabaseUi.dialogAction("Commit", null, "Commit");
        commit.setEnabled(enabled);
        DatabaseUi.setActionEmphasis(commit, enabled ? DatabaseUi.PRIMARY_ACTION_COLOR : null);
        return commit;
    }

    // ---- C: floating bars -------------------------------------------------------------------------------------------

    private static JComponent selectionBar() {
        JComponent bar = toolbar(new JPanel(), "Selection", action("Copy", AllIcons.Actions.Copy, true), action("Filter", AllIcons.General.Filter, true), null,
                labelled("NULL"), labelled("Default"), null, action("Revert Selected", AllIcons.Actions.Rollback, false),
                action("Delete Rows", AllIcons.General.Remove, true), menu("More", AllIcons.Actions.MoreHorizontal, true));
        bar.setBorder(JBUI.Borders.empty(2, 4));
        return shell(bar);
    }

    private static AnAction labelled(String text) {
        AnAction action = action(text, null, true);
        action.getTemplatePresentation().putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true);
        return action;
    }

    private static JComponent commitBar(boolean invalid) {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(4)));
        bar.setOpaque(false);
        bar.add(summary(invalid));
        bar.add(commitButton(!invalid));
        bar.add(DatabaseUi.dialogAction("Revert All", null, "Revert All"));
        return shell(bar);
    }

    /** The rounded surface of a floating toolbar. */
    private static JComponent shell(JComponent content) {
        JPanel shell = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(new JBColor(0xFFFFFF, 0x2B2D30));
                g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, JBUI.scale(12), JBUI.scale(12));
                g.setColor(new JBColor(0xC9CCD6, 0x4E5157));
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, JBUI.scale(12), JBUI.scale(12));
                g.dispose();
            }
        };
        shell.setOpaque(false);
        content.setOpaque(false);
        shell.add(content);
        return shell;
    }

    // ---- menus, tooltip, keymap -------------------------------------------------------------------------------------

    private static JPopupMenu cellMenu() {
        return popup("Copy\tcontrol C", "Copy As\t>", "Paste\tcontrol V", "Paste as New Rows\tcontrol shift V", "-",
                "Undo\tcontrol Z", "Redo\tcontrol shift Z", "-", "Filter by status = 'inactive'", "Exclude status = 'inactive'", "-",
                "Set NULL\t\toff", "Use Database Default", "Revert Selected\tcontrol alt Z\toff", "Delete Row\tcontrol Y", "-",
                "Inspect\talt ENTER", "Show Record\tshift ENTER");
    }

    private static JPopupMenu refreshMenu() {
        return popup("Reload Page\tcontrol F5", "-", "Auto-Refresh Off\t\tcheck", "Every 10 Seconds", "Every 15 Seconds", "Every 20 Seconds", "Every 30 Seconds", "Every Minute");
    }

    private static JPopupMenu moreMenu() {
        return popup("Previous Page\tcontrol alt UP\toff", "Next Page\tcontrol alt DOWN", "Count Rows", "-", "Run SQL Script…", "View CREATE TABLE…", "-", "Truncate Table…");
    }

    /** Without a toolbar, More also carries export and the console. */
    private static JPopupMenu fullMenu() {
        return popup("Export\t>", "Open Console", "-", "Previous Page\tcontrol alt UP\toff", "Next Page\tcontrol alt DOWN", "Count Rows", "-",
                "Run SQL Script…", "View CREATE TABLE…", "-", "Truncate Table…");
    }

    private static JPopupMenu popup(String... items) {
        JPopupMenu menu = DatabaseUi.popupMenu();
        for (String item : items) {
            if (item.equals("-")) { menu.addSeparator(); continue; }
            String[] parts = item.split("\t", -1);
            String key = parts.length > 1 ? parts[1] : "", flag = parts.length > 2 ? parts[2] : "";
            JMenuItem entry = key.equals(">") ? DatabaseUi.submenu(parts[0]) : flag.equals("check") ? new JCheckBoxMenuItem(parts[0], true) : new JMenuItem(parts[0]);
            if (!key.isEmpty() && !key.equals(">")) entry.setAccelerator(KeyStroke.getKeyStroke(key));
            entry.setEnabled(!flag.equals("off"));
            menu.add(entry);
        }
        return menu;
    }

    private static JComponent tooltip(String title, String key, String text) {
        JPanel lines = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        lines.setOpaque(false);
        JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        head.setOpaque(false);
        JLabel shortcut = new JBLabel("  " + key);
        shortcut.setForeground(SECONDARY);
        head.add(new JBLabel(title)); head.add(shortcut);
        JLabel detail = new JBLabel(text);
        detail.setForeground(SECONDARY);
        lines.add(head, BorderLayout.NORTH); lines.add(detail, BorderLayout.CENTER);
        lines.setBorder(JBUI.Borders.empty(8, 12));
        return shell(lines);
    }

    /** A stand-in for Settings | Keymap: the actions T1.12 registers and the shortcuts they would ship with. */
    private static JComponent keymap() {
        String[][] rows = {{"Commit", "Ctrl+Enter"}, {"Revert All", ""}, {"Revert Selected", "Ctrl+Alt+Z"}, {"Add Row", "Alt+Insert"}, {"Delete Rows", "Ctrl+Y"},
                {"Set NULL", ""}, {"Use Database Default", ""}, {"Paste as New Rows", "Ctrl+Shift+V"}, {"Reload Page", "Ctrl+F5"},
                {"Previous Page", "Ctrl+Alt+Up"}, {"Next Page", "Ctrl+Alt+Down"}, {"Columns", "Ctrl+F12"}, {"Hide Column", "Ctrl+0"}, {"Inspect", "Alt+Enter"},
                {"Show Record", "Shift+Enter"}, {"Copy Aggregate", "Ctrl+Shift+C"}, {"Export", ""}, {"Open Console", ""}, {"Count Rows", ""}};
        JPanel list = new JPanel(new GridLayout(0, 1));
        list.setBackground(UIManager.getColor("Table.background"));
        list.setBorder(JBUI.Borders.empty(12, 16));
        list.add(line("Plugins  ›  Lattice  ›  Table Editor", "", true));
        for (String[] row : rows) list.add(line("      " + row[0], row[1] + "   ", false));
        return list;
    }

    private static JComponent line(String name, String key, boolean bold) {
        JPanel line = new JPanel(new BorderLayout());
        line.setOpaque(false);
        JLabel label = new JBLabel(name), shortcut = new JBLabel(key);
        if (bold) label.setFont(label.getFont().deriveFont(Font.BOLD));
        shortcut.setForeground(SECONDARY);
        line.add(label, BorderLayout.WEST); line.add(shortcut, BorderLayout.EAST);
        return line;
    }

    // ---- painting ---------------------------------------------------------------------------------------------------

    private static void prepare(JComponent component) throws Exception {
        UiPreview.updateToolbars(component);
        for (int pass = 0; pass < 5; pass++) UiPreview.layout(component);
    }

    private static void paint(JComponent component, int width, int height, List<Overlay> overlays, String name) throws Exception {
        component.setSize(width, height);
        prepare(component);
        BufferedImage image = new BufferedImage(width * SCALE, height * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        widen(component);
        component.printAll(graphics);
        for (Overlay overlay : overlays) {
            JComponent part = overlay.component();
            part.setSize(part.getPreferredSize());
            prepare(part);
            Dimension size = part.getPreferredSize();
            size.width += 6; // text measured for layout is a few pixels narrower than text painted at 2x
            part.setSize(size);
            prepare(part);
            Point at = overlay.at() == null ? new Point((width - size.width) / 2, height - size.height - (fontTwo ? 84 : 52)) : overlay.at();
            int x = Math.max(8, Math.min(at.x, width - size.width - 8)), y = Math.max(8, Math.min(at.y, height - size.height - 8));
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, overlay.alpha()));
            for (int i = 8; i > 0; i--) {
                g.setColor(new Color(0, 0, 0, dark ? 14 : 6));
                g.fillRoundRect(x - i, y - i + 3, size.width + 2 * i, size.height + 2 * i, 12 + i, 12 + i);
            }
            BufferedImage layer = new BufferedImage(size.width * SCALE, size.height * SCALE, BufferedImage.TYPE_INT_ARGB);
            Graphics2D l = layer.createGraphics();
            l.scale(SCALE, SCALE);
            l.setRenderingHints(graphics.getRenderingHints());
            widen(part);
            part.printAll(l);
            l.dispose();
            g.drawImage(layer, x, y, size.width, size.height, null);
            g.dispose();
        }
        graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name + (dark ? "-dark" : "") + ".png").toFile());
        System.out.println(name);
    }

    private static void widen(Component component) throws Exception {
        preview("widenLabels", component, new java.awt.font.FontRenderContext(java.awt.geom.AffineTransform.getScaleInstance(SCALE, SCALE), true, true));
    }

    private static Object preview(String name, Object... args) throws Exception {
        for (Method method : UiPreview.class.getDeclaredMethods())
            if (method.getName().equals(name) && method.getParameterCount() == args.length) { method.setAccessible(true); return method.invoke(null, args); }
        throw new NoSuchMethodException(name);
    }
}
