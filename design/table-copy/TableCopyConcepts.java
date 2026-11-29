import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.ui.DatabaseUi;
import com.segfault03.ideadb.ui.TableDataEditorPanel;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Presentation-only concepts for roadmap T1.4 (copy as TSV, CSV, Markdown, JSON, SQL INSERT/UPDATE; multi-cell paste
 * into staged edits). Each frame is the production table editor with the preview fixture (shop.customers, 12 rows);
 * pasted values go through the real model, so modified, new and invalid cells use the production renderer. Menus are
 * real popup menus painted over the editor; popups are platform parts. No listeners, clipboard access or connections.
 */
public final class TableCopyConcepts {
    private static final int WIDTH = 1100, HEIGHT = 470, SCALE = 2;
    /** Copy fixture: rows 1002-1004 (Noah's email is NULL), columns id, name, email. */
    private static final int COPY_FIRST = 1, COPY_LAST = 3;
    /** Paste fixture: four spreadsheet rows into email, status, balance from row 1010; the fourth row is past the page. */
    private static final int PASTE_ROW = 9, EMAIL = 2;
    private static final String[][] CLIPBOARD = {
            {"aiden.d@example.org", "active", "12.00"},
            {"charlotte.w@example.org", "inactive", "0.00"},
            {"leo.g@example.org", "active", "88.25"},
            {"maya.ortiz@example.org", "active", "40.00"}};
    private static Path output;
    private static boolean dark;
    private static boolean fontTwo;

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
                    frame("0", "00-baseline-menu", t);
                    if (dark) {
                        for (String name : List.of("a-01-menu", "b-01-chooser", "c-01-copy")) frame(name.substring(0, 1), name, t);
                        built("f-01-menu", t);
                        built("f-04-paste-settled", t);
                        return;
                    }
                    for (String name : List.of("a-01-menu", "a-02-paste", "a-03-new-rows",
                            "b-01-chooser", "b-02-copied", "b-03-paste", "b-04-paste-0ms", "b-05-paste-400ms",
                            "c-01-copy", "c-02-copy-update", "c-03-paste-preview", "c-04-pasted"))
                        frame(name.substring(0, 1), name, t);
                    for (String name : List.of("f-01-menu", "f-02-paste-0ms", "f-03-paste-400ms", "f-04-paste-settled", "f-05-new-rows"))
                        built(name, t);
                    doubleFonts();
                    fontTwo = true;
                    for (String name : List.of("a-01-menu", "b-01-chooser", "c-01-copy")) frame(name.substring(0, 1), name + "-font2", t);
                    built("f-01-menu-font2", t);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static List<String> fontKeys() {
        return List.of("Label.font", "Button.font", "ToggleButton.font", "CheckBox.font", "RadioButton.font", "ComboBox.font",
                "TextField.font", "TextArea.font", "Table.font", "TableHeader.font", "List.font", "Menu.font", "MenuItem.font",
                "CheckBoxMenuItem.font", "RadioButtonMenuItem.font");
    }

    /** Font scale 2.0 at UI scale 1.0, as the preview harness renders it: one doubled text font, icons unchanged. */
    private static void doubleFonts() {
        Font base = UIManager.getFont("Label.font");
        Font doubled = new javax.swing.plaf.FontUIResource(base.getFamily(), Font.PLAIN, base.getSize() * 2);
        UIManager.put("defaultFont", doubled);
        for (String key : fontKeys()) UIManager.put(key, doubled);
    }

    enum Anchor { POINTER, SUBMENU, EXPORT, BELOW_COPY, ABOVE_PASTE }
    private record Overlay(Component component, Anchor anchor, int dx, int dy) {}

    private static void frame(String concept, String name, String theme) throws Exception {
        TableDataEditorPanel panel = (TableDataEditorPanel) invokeStatic(Class.forName("UiPreview"), "table", false);
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        JLabel status = (JLabel) field(panel, "statusLabel");
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        String step = name.substring(2);
        boolean copySelection = step.startsWith("01") || step.startsWith("02-copied") || step.startsWith("02-copy-update")
                || step.endsWith("baseline-menu") || step.startsWith("01-menu") || step.startsWith("01-chooser") || step.startsWith("01-copy");
        boolean pasted = step.startsWith("02-paste") || step.startsWith("03-paste") && !concept.equals("c")
                || step.startsWith("04-paste") || step.startsWith("05-paste") || step.startsWith("04-pasted");
        int pastedRows = 0;
        if (pasted) {
            // A and C's default overwrite rows 1010-1012; B and C add the fourth clipboard row as a new row.
            boolean addRest = !concept.equals("a");
            for (int i = 0; i < CLIPBOARD.length; i++) {
                int row = PASTE_ROW + i;
                if (row >= model.getRowCount()) {
                    if (!addRest) break;
                    model.addRow();
                }
                for (int c = 0; c < 3; c++) model.setValueAt(value(CLIPBOARD[i][c], c), row, EMAIL + c);
                pastedRows++;
            }
        }
        if (step.startsWith("03-new-rows")) {
            for (String[] line : new String[][]{CLIPBOARD[3], {"jonah.f@example.org", "active", "0.00"}}) {
                model.addRow();
                int row = model.getRowCount() - 1;
                for (int c = 0; c < 3; c++) model.setValueAt(value(line[c], c), row, EMAIL + c);
            }
        }
        Runnable select;
        if (copySelection && !step.startsWith("01-chooser") || step.startsWith("02-copied")) {
            select = () -> { multi(table); table.setRowSelectionInterval(COPY_FIRST, COPY_LAST); table.setColumnSelectionInterval(0, 2); };
        } else if (step.startsWith("01-chooser")) {
            select = () -> { multi(table); table.setRowSelectionInterval(COPY_FIRST, COPY_LAST); table.setColumnSelectionInterval(0, 2); };
        } else if (pasted) {
            // Pasted cells show their staged state; the grid scrolls to the rows the paste touched.
            select = () -> { table.clearSelection(); table.scrollRectToVisible(table.getCellRect(table.getRowCount() - 1, 0, true)); };
        } else if (step.startsWith("03-paste-preview")) {
            select = () -> { table.changeSelection(PASTE_ROW, EMAIL, false, false); table.scrollRectToVisible(table.getCellRect(table.getRowCount() - 1, 0, true)); };
        } else if (step.startsWith("03-new-rows")) {
            select = () -> { table.clearSelection(); table.scrollRectToVisible(table.getCellRect(table.getRowCount() - 1, 0, true)); };
        } else {
            select = () -> table.changeSelection(COPY_FIRST, 1, false, false);
        }
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        long flash = step.startsWith("04-paste-0ms") ? 0 : step.startsWith("05-paste-400ms") ? 400 : -1;
        int flashRows = pastedRows;
        table.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) -> {
            // Frames paint through printAll, where JTable paints no selection; hand the renderer the real state.
            boolean inFlash = flash >= 0 && row >= PASTE_ROW && row < PASTE_ROW + flashRows && column >= EMAIL;
            Component cell = production.getTableCellRendererComponent(t, value, !inFlash && t.isCellSelected(row, column), focus, row, column);
            if (inFlash) cell.setBackground(tint(cell.getBackground(), flash));
            return cell;
        });

        List<Overlay> overlays = new ArrayList<>();
        switch (name.replace("-font2", "")) {
            case "00-baseline-menu" -> overlays.add(at(baselineMenu(), Anchor.POINTER, 0, 0));
            case "a-01-menu" -> {
                JPopupMenu menu = menuA();
                overlays.add(at(menu, Anchor.POINTER, 0, 0));
                overlays.add(at(copyAsMenu(), Anchor.SUBMENU, menu.getPreferredSize().width - 4, itemY(menu, 1)));
                DatabaseUi.status(status, "3 rows × 3 columns selected", DatabaseUi.Tone.NORMAL);
            }
            case "a-02-paste" -> DatabaseUi.status(status, "Pasted 9 cells · 1 clipboard row skipped: past the last row · Commit to save", DatabaseUi.Tone.WARNING);
            case "a-03-new-rows" -> DatabaseUi.status(status, "Pasted 2 new rows · Commit to save", DatabaseUi.Tone.WARNING);
            case "b-01-chooser" -> {
                overlays.add(at(exportMenuB(), Anchor.EXPORT, 0, 0));
                DatabaseUi.status(status, "3 rows × 3 columns selected", DatabaseUi.Tone.NORMAL);
            }
            case "b-02-copied" -> DatabaseUi.status(status, "Copied 3 rows × 3 columns as Markdown", DatabaseUi.Tone.SUCCESS);
            case "b-03-paste", "b-04-paste-0ms", "b-05-paste-400ms", "c-04-pasted" ->
                    DatabaseUi.status(status, "Pasted 4 rows from TSV · 3 changed, 1 new · name is required on the new row", DatabaseUi.Tone.WARNING);
            case "c-01-copy" -> overlays.add(at(copyPopup("Markdown", markdown()), Anchor.BELOW_COPY, 0, 0));
            case "c-02-copy-update" -> overlays.add(at(copyPopup("SQL UPDATE", update()), Anchor.BELOW_COPY, 0, 0));
            case "c-03-paste-preview" -> overlays.add(at(pastePopup(), Anchor.ABOVE_PASTE, 0, 0));
            default -> { }
        }
        render(panel, table, select, overlays, name + "-" + theme);
    }

    /**
     * The production build (concept A with B's paste tint): the real cell menu and the real paste and tint, driven
     * without a clipboard. The tint runs on a fixed clock so each frame is one moment of the fade.
     */
    private static void built(String name, String theme) throws Exception {
        TableDataEditorPanel panel = (TableDataEditorPanel) invokeStatic(Class.forName("UiPreview"), "table", false);
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        JLabel status = (JLabel) field(panel, "statusLabel");
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        Object actions = field(panel, "clipboard");
        long[] now = {0};
        Class<?> arrivalType = Class.forName("com.segfault03.ideadb.ui.PasteArrival");
        java.lang.reflect.Constructor<?> make = arrivalType.getDeclaredConstructor(JTable.class, java.util.function.LongSupplier.class);
        make.setAccessible(true);
        Object arrival = make.newInstance(table, (java.util.function.LongSupplier) () -> now[0]);
        Field held = actions.getClass().getDeclaredField("arrival"); held.setAccessible(true); held.set(actions, arrival);
        Method start = arrivalType.getDeclaredMethod("start", List.class); start.setAccessible(true);
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        table.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) ->
                production.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column));
        List<List<String>> clipboard = java.util.Arrays.stream(CLIPBOARD).map(List::of).toList();
        Runnable select;
        List<Overlay> overlays = new ArrayList<>();
        String step = name.replace("-font2", "");
        if (step.equals("f-01-menu")) {
            select = () -> { multi(table); table.setRowSelectionInterval(COPY_FIRST, COPY_LAST); table.setColumnSelectionInterval(0, 2); };
            select.run();
            Method update = actions.getClass().getDeclaredMethod("updateMenu"); update.setAccessible(true); update.invoke(actions);
            JPopupMenu menu = table.getComponentPopupMenu();
            JMenu copyAs = (JMenu) field(actions, "copyAsMenu");
            copyAs.setArmed(true);
            overlays.add(at(menu, Anchor.POINTER, 0, 0));
            overlays.add(at(copyAs.getPopupMenu(), Anchor.SUBMENU, menu.getPreferredSize().width - 4, itemY(menu, 1)));
            DatabaseUi.status(status, "3 rows × 3 columns selected", DatabaseUi.Tone.NORMAL);
        } else if (step.equals("f-05-new-rows")) {
            GridTableModel.PasteResult result = model.pasteAsNewRows(List.of(clipboard.get(3), List.of("jonah.f@example.org", "active", "0.00")), new int[]{EMAIL, EMAIL + 1, EMAIL + 2});
            start.invoke(arrival, result.cells());
            now[0] = 700_000_000L;
            select = () -> { table.clearSelection(); table.scrollRectToVisible(table.getCellRect(table.getRowCount() - 1, 0, true)); };
        } else {
            GridTableModel.PasteResult result = model.paste(clipboard, new int[]{PASTE_ROW, PASTE_ROW + 1, PASTE_ROW + 2}, new int[]{EMAIL, EMAIL + 1, EMAIL + 2}, List.of());
            start.invoke(arrival, result.cells());
            now[0] = step.endsWith("0ms") && !step.endsWith("400ms") ? 0 : step.endsWith("400ms") ? 400_000_000L : 700_000_000L;
            Method summary = actions.getClass().getDeclaredMethod("summary", GridTableModel.PasteResult.class); summary.setAccessible(true);
            if (model.grid().errors().isEmpty()) DatabaseUi.status(status, (String) summary.invoke(null, result), DatabaseUi.Tone.WARNING);
            select = () -> { table.changeSelection(PASTE_ROW, EMAIL, false, false); table.scrollRectToVisible(table.getCellRect(table.getRowCount() - 1, 0, true)); };
        }
        render(panel, table, select, overlays, name + "-" + theme);
    }

    private static Object value(String text, int offset) { return offset == 2 ? new java.math.BigDecimal(text) : text; }

    private static void multi(JTable table) {
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getColumnModel().getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
    }

    /** B and C's paste moment: the accent tint (22%, as in the explorer's arrival) holds 200 ms and fades over 400 ms. */
    private static Color tint(Color under, long ms) {
        Color accent = new JBColor(0x3574F0, 0x548AF7);
        double alpha = ms <= 200 ? 0.22 : 0.22 * (1 - easeOutQuart((ms - 200) / 400.0));
        return mix(under, accent, alpha);
    }

    private static double easeOutQuart(double t) { t = Math.max(0, Math.min(1, t)); return 1 - Math.pow(1 - t, 4); }

    private static Color mix(Color a, Color b, double alpha) {
        return new Color((int) Math.round(a.getRed() * (1 - alpha) + b.getRed() * alpha),
                (int) Math.round(a.getGreen() * (1 - alpha) + b.getGreen() * alpha),
                (int) Math.round(a.getBlue() * (1 - alpha) + b.getBlue() * alpha));
    }

    private static Overlay at(Component component, Anchor anchor, int dx, int dy) { return new Overlay(component, anchor, dx, dy); }

    private static JMenuItem item(String text, Icon icon, KeyStroke key) {
        JMenuItem item = new JMenuItem(text, icon);
        if (key != null) item.setAccelerator(key);
        return item;
    }

    private static KeyStroke key(int code, int modifiers) { return KeyStroke.getKeyStroke(code, modifiers); }

    /** Production cell menu today: one cell's raw value. */
    private static JPopupMenu baselineMenu() {
        JPopupMenu menu = DatabaseUi.popupMenu();
        menu.add(item("Copy value", AllIcons.Actions.Copy, null));
        menu.add(item("Inspect", AllIcons.Actions.Preview, key(java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.ALT_DOWN_MASK)));
        tail(menu);
        return menu;
    }

    private static void tail(JPopupMenu menu) {
        menu.addSeparator();
        menu.add(item("Set NULL", null, null));
        menu.add(item("Use Database Default", null, null));
        menu.add(item("Revert Selected", AllIcons.Actions.Rollback, null));
        menu.addSeparator();
        menu.add(item("Delete Rows", AllIcons.General.Remove, null));
    }

    /** Concept A: Copy (TSV, as spreadsheets expect), a Copy As submenu, Paste and Paste as New Rows. */
    private static JPopupMenu menuA() {
        int ctrl = java.awt.event.InputEvent.CTRL_DOWN_MASK, shift = java.awt.event.InputEvent.SHIFT_DOWN_MASK;
        JPopupMenu menu = DatabaseUi.popupMenu();
        menu.add(item("Copy", AllIcons.Actions.Copy, key(java.awt.event.KeyEvent.VK_C, ctrl)));
        JMenuItem copyAs = DatabaseUi.submenu("Copy As");
        copyAs.setArmed(true);
        menu.add(copyAs);
        menu.add(item("Paste", AllIcons.Actions.MenuPaste, key(java.awt.event.KeyEvent.VK_V, ctrl)));
        menu.add(item("Paste as New Rows", null, key(java.awt.event.KeyEvent.VK_V, ctrl | shift)));
        menu.addSeparator();
        menu.add(item("Inspect", AllIcons.Actions.Preview, key(java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.ALT_DOWN_MASK)));
        tail(menu);
        return menu;
    }

    private static int itemY(JPopupMenu menu, int index) {
        menu.setSize(menu.getPreferredSize());
        menu.doLayout();
        return menu.getComponent(index).getY();
    }

    private static JPopupMenu copyAsMenu() {
        JPopupMenu menu = DatabaseUi.popupMenu();
        for (String format : List.of("TSV", "CSV", "Markdown Table", "JSON", "SQL INSERT", "SQL UPDATE")) menu.add(item(format, null, null));
        menu.addSeparator();
        JCheckBoxMenuItem header = new JCheckBoxMenuItem("Include Column Names", true);
        menu.add(header);
        return menu;
    }

    /** Concept B: Export's menu also holds the one format Ctrl+C copies, as the JetBrains data extractor list does. */
    private static JPopupMenu exportMenuB() {
        JPopupMenu menu = DatabaseUi.popupMenu();
        for (String label : List.of("Current page (includes pending edits)", "Selected rows (includes pending edits)", "All persisted rows (current filter)"))
            menu.add(DatabaseUi.submenu(label));
        menu.addSeparator();
        JMenuItem heading = new JMenuItem("Ctrl+C copies as");
        heading.setEnabled(false);
        menu.add(heading);
        ButtonGroup group = new ButtonGroup();
        for (String format : List.of("TSV", "CSV", "Markdown Table", "JSON", "SQL INSERT", "SQL UPDATE")) {
            JRadioButtonMenuItem option = new JRadioButtonMenuItem(format, format.startsWith("Markdown"));
            group.add(option);
            menu.add(option);
        }
        menu.add(new JCheckBoxMenuItem("Include Column Names", true));
        menu.addSeparator();
        menu.add(item("View CREATE TABLE…", AllIcons.Actions.ShowAsTree, null));
        return menu;
    }

    private static String markdown() {
        return """
                | id   | name          | email             |
                |------|---------------|-------------------|
                | 1002 | Liam Chen     | liam@example.com  |
                | 1003 | Sofia Patel   | sofia@example.com |
                | 1004 | Noah Williams | NULL              |""";
    }

    private static String update() {
        return """
                UPDATE shop.customers SET name = 'Liam Chen', email = 'liam@example.com' WHERE id = 1002;
                UPDATE shop.customers SET name = 'Sofia Patel', email = 'sofia@example.com' WHERE id = 1003;
                UPDATE shop.customers SET name = 'Noah Williams', email = NULL WHERE id = 1004;""";
    }

    /** Concept C: Copy As… opens a popup with the formats, the options and exactly what the clipboard will hold. */
    private static JComponent copyPopup(String selected, String text) {
        JPanel shell = popupShell();
        JBLabel title = new JBLabel("Copy 3 rows × 3 columns");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        title.setBorder(JBUI.Borders.empty(10, 12, 8, 12));
        shell.add(title, BorderLayout.NORTH);
        List<String> formats = List.of("TSV", "CSV", "Markdown Table", "JSON", "SQL INSERT", "SQL UPDATE");
        JBList<String> list = new JBList<>(formats);
        list.setSelectedIndex(formats.indexOf(selected.equals("Markdown") ? "Markdown Table" : selected));
        list.setBorder(JBUI.Borders.empty(0, 4));
        list.setBackground(shell.getBackground());
        JPanel center = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        center.setOpaque(false);
        center.setBorder(JBUI.Borders.empty(0, 8, 0, 12));
        center.add(list, BorderLayout.WEST);
        JBTextArea preview = new JBTextArea(text);
        preview.setEditable(false);
        preview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIManager.getFont("Label.font").getSize() - 1));
        preview.setBorder(JBUI.Borders.empty(8, 10));
        preview.setBackground(new JBColor(0xF7F8FA, 0x1E1F22));
        JPanel code = new JPanel(new BorderLayout());
        code.setBorder(BorderFactory.createLineBorder(new JBColor(0xDFE1E5, 0x393B40)));
        code.add(preview);
        center.add(code, BorderLayout.CENTER);
        shell.add(center, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.setBorder(JBUI.Borders.empty(10, 12, 10, 12));
        JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        options.setOpaque(false);
        options.add(new JBCheckBox("Column names", !selected.startsWith("SQL")));
        options.add(Box.createHorizontalStrut(JBUI.scale(16)));
        options.add(new JBLabel("NULL as "));
        options.add(new JComboBox<>(new String[]{selected.startsWith("SQL") ? "NULL" : "NULL", "empty"}));
        south.add(options, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
        buttons.setOpaque(false);
        JBLabel hint = new JBLabel("Esc closes");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        buttons.add(hint);
        JButton copy = new JButton("Copy");
        copy.putClientProperty("JButton.buttonType", "default");
        buttons.add(copy);
        south.add(buttons, BorderLayout.EAST);
        shell.add(south, BorderLayout.SOUTH);
        size(shell, 640);
        return shell;
    }

    /** Concept C: a paste whose shape does not fit the selection asks how before staging anything. */
    private static JComponent pastePopup() {
        JPanel shell = popupShell();
        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.setBorder(JBUI.Borders.empty(10, 12, 8, 12));
        JBLabel title = new JBLabel("Paste 4 rows × 3 columns (TSV)");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        JBLabel target = new JBLabel("Into email, status, balance from id 1010; the page ends after 3 rows");
        target.setForeground(UIManager.getColor("Label.disabledForeground"));
        head.add(title);
        head.add(Box.createVerticalStrut(JBUI.scale(4)));
        head.add(target);
        shell.add(head, BorderLayout.NORTH);
        DefaultTableModel rows = new DefaultTableModel(new Object[]{"Row", "email", "status", "balance"}, 0);
        String[] keys = {"1010", "1011", "1012", "new"};
        for (int i = 0; i < CLIPBOARD.length; i++) rows.addRow(new Object[]{keys[i], CLIPBOARD[i][0], CLIPBOARD[i][1], CLIPBOARD[i][2]});
        JBTable grid = new JBTable(rows);
        grid.getColumnModel().getColumn(0).setPreferredWidth(JBUI.scale(50));
        grid.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(200));
        JScrollPane scroll = new JScrollPane(grid);
        scroll.setColumnHeaderView(grid.getTableHeader());
        scroll.setPreferredSize(new Dimension(JBUI.scale(520), grid.getRowHeight() * 5 + JBUI.scale(8)));
        JPanel center = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        center.setOpaque(false);
        center.setBorder(JBUI.Borders.empty(0, 12));
        center.add(scroll, BorderLayout.NORTH);
        JPanel choices = new JPanel();
        choices.setOpaque(false);
        choices.setLayout(new BoxLayout(choices, BoxLayout.Y_AXIS));
        ButtonGroup group = new ButtonGroup();
        for (String label : List.of("Change 3 rows, add 1 new row", "Add 4 new rows", "Change 3 rows, skip the last")) {
            JBRadioButton choice = new JBRadioButton(label, label.startsWith("Change 3 rows, add"));
            choice.setOpaque(false);
            group.add(choice);
            choices.add(choice);
        }
        center.add(choices, BorderLayout.CENTER);
        shell.add(center, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
        buttons.setOpaque(false);
        buttons.setBorder(JBUI.Borders.empty(10, 12));
        JBLabel hint = new JBLabel("Staged until Commit");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        buttons.add(hint);
        JButton paste = new JButton("Paste");
        paste.putClientProperty("JButton.buttonType", "default");
        buttons.add(paste);
        shell.add(buttons, BorderLayout.SOUTH);
        size(shell, 0);
        return shell;
    }

    private static JPanel popupShell() {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(UIManager.getColor("PopupMenu.background") != null ? UIManager.getColor("PopupMenu.background") : UIManager.getColor("Panel.background"));
        shell.setBorder(BorderFactory.createLineBorder(new JBColor(0xC9CCD6, 0x5A5D63)));
        return shell;
    }

    private static void size(JComponent shell, int minWidth) {
        // Headless layout measures text narrower than it paints; widen text components as the preview harness does.
        for (Component part : allComponents(shell))
            if (part instanceof JLabel || part instanceof AbstractButton) {
                Dimension d = part.getPreferredSize();
                Dimension wide = new Dimension((int) Math.ceil(d.width * 1.12), d.height);
                ((JComponent) part).setPreferredSize(wide);
                ((JComponent) part).setMaximumSize(wide);
            }
        Dimension preferred = shell.getPreferredSize();
        shell.setSize(Math.max(preferred.width + JBUI.scale(48), fontTwo ? 0 : minWidth), preferred.height);
    }

    private static void render(TableDataEditorPanel panel, JTable table, Runnable select, List<Overlay> overlays, String name) throws Exception {
        Class<?> preview = Class.forName("UiPreview");
        panel.setSize(WIDTH, fontTwo ? HEIGHT + 200 : HEIGHT);
        invokeStatic(preview, "updateToolbars", (Container) panel);
        for (int pass = 0; pass < 4; pass++) invokeStatic(preview, "layout", (Container) panel);
        select.run();
        int height = panel.getHeight();
        BufferedImage image = new BufferedImage(WIDTH * SCALE, height * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        panel.printAll(graphics);
        for (Overlay overlay : overlays) {
            Component part = overlay.component();
            if (part.getWidth() == 0) part.setSize(part.getPreferredSize());
            for (int pass = 0; pass < 3; pass++) invokeStatic(preview, "layout", (Container) part);
            Point anchor = anchor(panel, table, part, overlay);
            Graphics2D g = (Graphics2D) graphics.create(anchor.x, anchor.y, part.getWidth(), part.getHeight());
            part.printAll(g);
            g.dispose();
        }
        graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name + ".png").toFile());
        System.out.println(name + ": " + image.getWidth() + " x " + image.getHeight());
    }

    /** Menus open at the pointer (over Sofia Patel's name); B's menu drops from Export; C's popups sit beside the selection. */
    private static Point anchor(TableDataEditorPanel panel, JTable table, Component part, Overlay overlay) {
        Rectangle copyCell = table.getCellRect(COPY_FIRST + 1, 1, true);
        Point pointer = SwingUtilities.convertPoint(table, new Point(copyCell.x + copyCell.width / 2, copyCell.y + copyCell.height / 2), panel);
        Point p = switch (overlay.anchor()) {
            case POINTER -> pointer;
            case SUBMENU -> new Point(pointer.x + overlay.dx(), pointer.y + overlay.dy());
            case EXPORT -> allComponents(panel).stream()
                    .filter(c -> c instanceof AbstractButton button && "Export".equals(button.getText()))
                    .findFirst().map(c -> { Point at = SwingUtilities.convertPoint(c.getParent(), c.getLocation(), panel); return new Point(at.x, at.y + c.getHeight()); })
                    .orElseThrow();
            case BELOW_COPY -> {
                Rectangle last = table.getCellRect(COPY_LAST, 0, true);
                Point at = SwingUtilities.convertPoint(table, last.getLocation(), panel);
                yield new Point(at.x + 8, at.y + last.height + 4);
            }
            case ABOVE_PASTE -> {
                Rectangle anchorCell = table.getCellRect(PASTE_ROW, EMAIL, true);
                Point at = SwingUtilities.convertPoint(table, anchorCell.getLocation(), panel);
                yield new Point(at.x, at.y - part.getHeight() - 4);
            }
        };
        return new Point(Math.max(8, Math.min(p.x, WIDTH - part.getWidth() - 8)), Math.max(8, Math.min(p.y, panel.getHeight() - part.getHeight() - 8)));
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
