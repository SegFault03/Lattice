import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.ui.DatabaseUi;
import com.segfault03.ideadb.ui.TableDataEditorPanel;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Presentation-only concepts for roadmap T1.5 (find in grid; quick filter from a cell). Each frame is the production
 * table editor with the preview fixture (shop.customers, 12 rows). Find highlights are painted by a wrapping renderer;
 * filtered frames load the rows the filter would return. No listeners, SQL execution or connections.
 */
public final class TableFindConcepts {
    private static final int WIDTH = 1100, HEIGHT = 470, SCALE = 2;
    private static final String QUERY = "li";
    private static final int STATUS = 3, OLIVIA = 4;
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
                    List<String> defaults = List.of("a-01-find", "b-01-filter-rows", "c-01-speed");
                    if (dark) { for (String name : defaults) frame(name, t); built("f-01-find", t); built("f-04-menu", t); return; }
                    for (String name : List.of("00-baseline-menu", "a-01-find", "a-02-matching-only", "a-03-no-match", "a-04-menu", "a-05-filtered",
                            "b-01-filter-rows", "b-02-whole-table", "b-03-menu", "b-04-filtered",
                            "c-01-speed", "c-02-no-match", "c-03-menu", "c-04-filtered", "c-05-exclude-null"))
                        frame(name, t);
                    for (String name : List.of("f-01-find", "f-02-matching-only", "f-03-no-match", "f-04-menu", "f-05-filtered", "f-06-menu-null"))
                        built(name, t);
                    doubleFonts();
                    fontTwo = true;
                    for (String name : defaults) frame(name + "-font2", t);
                    built("f-01-find-font2", t);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static List<String> fontKeys() {
        return List.of("Label.font", "Button.font", "ToggleButton.font", "CheckBox.font", "ComboBox.font", "TextField.font",
                "TextArea.font", "Table.font", "TableHeader.font", "List.font", "Menu.font", "MenuItem.font");
    }

    private static void doubleFonts() {
        Font base = UIManager.getFont("Label.font");
        Font doubled = new javax.swing.plaf.FontUIResource(base.getFamily(), Font.PLAIN, base.getSize() * 2);
        UIManager.put("defaultFont", doubled);
        for (String key : fontKeys()) UIManager.put(key, doubled);
    }

    enum Anchor { STATUS_CELL, SUBMENU, GRID_TOP_LEFT }
    private record Overlay(Component component, Anchor anchor, int dx, int dy) {}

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
        List<List<Object>> rows = new ArrayList<>(model.grid().currentRows());
        JComponent heading = (JComponent) ((JComponent) field(panel, "banner")).getParent();
        Object where = field(panel, "whereInput");
        Method setText = where.getClass().getMethod("setText", String.class); setText.setAccessible(true);

        int cells = (int) rows.stream().flatMap(List::stream).filter(v -> v != null && String.valueOf(v).toLowerCase(Locale.ROOT).contains(QUERY)).count();
        int matchRows = filter(rows, QUERY).size();
        String query = null;
        boolean noMatch = step.contains("no-match");
        int current = -1;
        List<Overlay> overlays = new ArrayList<>();
        Runnable select = () -> table.changeSelection(1, 1, false, false);
        switch (step) {
            case "a-01-find", "a-02-matching-only", "a-03-no-match" -> {
                query = noMatch ? "zz" : QUERY;
                boolean only = step.equals("a-02-matching-only");
                if (only) reload(model, filter(rows, QUERY));
                heading.add(findBar(query, noMatch ? "No matches on this page" : only ? matchRows + " of 12 rows on this page match" : "2 of " + cells + " · this page", noMatch, only), BorderLayout.SOUTH);
                current = 1;
                if (noMatch) DatabaseUi.status(status, "12 rows · 18 ms · Total: not counted", DatabaseUi.Tone.NORMAL);
                select = () -> table.clearSelection();
            }
            case "b-01-filter-rows", "b-02-whole-table" -> {
                boolean whole = step.equals("b-02-whole-table");
                query = QUERY;
                List<List<Object>> matches = filter(rows, QUERY);
                if (whole) {
                    setText.invoke(where, "name LIKE '%li%' OR email LIKE '%li%' OR status LIKE '%li%'");
                    reload(model, matches);
                    DatabaseUi.status(status, matchRows + " rows · 21 ms · Filtered: name, email or status contains 'li'", DatabaseUi.Tone.NORMAL);
                } else {
                    reload(model, matches);
                    DatabaseUi.status(status, matchRows + " of 12 rows on this page match", DatabaseUi.Tone.NORMAL);
                }
                heading.add(filterBar(whole), BorderLayout.SOUTH);
                select = () -> table.clearSelection();
            }
            case "c-01-speed", "c-02-no-match" -> {
                query = noMatch ? "liz" : QUERY;
                current = noMatch ? -1 : 1;
                overlays.add(new Overlay(speedSearch(query, noMatch, cells), Anchor.GRID_TOP_LEFT, 0, 0));
                // Speed search moves the selection to the current match (Liam's name); typing past it leaves the last one.
                select = () -> table.changeSelection(1, 1, false, false);
            }
            case "00-baseline-menu", "a-04-menu", "b-03-menu", "c-03-menu" -> {
                select = () -> table.changeSelection(OLIVIA, STATUS, false, false);
                JPopupMenu menu = table.getComponentPopupMenu();
                if (step.startsWith("b")) {
                    JMenu by = DatabaseUi.submenu("Filter by");
                    by.setArmed(true);
                    menu.insert(new JPopupMenu.Separator(), 4);
                    menu.insert(by, 5);
                    JPopupMenu sub = DatabaseUi.popupMenu();
                    for (String item : List.of("status = 'inactive'", "status <> 'inactive'", "status < 'inactive'", "status > 'inactive'"))
                        sub.add(new JMenuItem(item));
                    sub.addSeparator();
                    sub.add(new JMenuItem("status IS NULL"));
                    sub.add(new JMenuItem("status IS NOT NULL"));
                    overlays.add(new Overlay(menu, Anchor.STATUS_CELL, 0, 0));
                    overlays.add(new Overlay(sub, Anchor.SUBMENU, menu.getPreferredSize().width - 4, itemY(menu, 5)));
                } else if (!step.startsWith("00")) {
                    menu.insert(new JPopupMenu.Separator(), 4);
                    JMenuItem only = new JMenuItem("Filter: status = 'inactive'", AllIcons.General.Filter);
                    only.setArmed(true);
                    menu.insert(only, 5);
                    menu.insert(new JMenuItem("Exclude: status <> 'inactive'"), 6);
                    overlays.add(new Overlay(menu, Anchor.STATUS_CELL, 0, 0));
                } else {
                    overlays.add(new Overlay(menu, Anchor.STATUS_CELL, 0, 0));
                }
            }
            case "a-05-filtered", "b-04-filtered", "c-04-filtered" -> {
                setText.invoke(where, "status = 'inactive'");
                reload(model, rows.stream().filter(row -> "inactive".equals(row.get(STATUS))).toList());
                DatabaseUi.status(status, "1 row · 9 ms · Filtered by status", DatabaseUi.Tone.NORMAL);
                select = () -> table.changeSelection(0, STATUS, false, false);
            }
            case "c-05-exclude-null" -> {
                setText.invoke(where, "email IS NOT NULL");
                reload(model, rows.stream().filter(row -> row.get(2) != null).toList());
                DatabaseUi.status(status, "11 rows · 12 ms · Filtered by email", DatabaseUi.Tone.NORMAL);
                select = () -> table.changeSelection(0, 2, false, false);
            }
            default -> throw new IllegalArgumentException(step);
        }
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        String q = query;
        int currentRow = current;
        table.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) -> {
            Component cell = production.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column);
            if (q != null && !q.equals("zz") && !q.equals("liz") && cell instanceof JLabel label && value != null)
                highlight(label, String.valueOf(value), q, !step.startsWith("c") && row == currentRow && column == 2);
            return cell;
        });
        render(panel, table, select, overlays, name + "-" + theme);
    }

    /** The production build (concept A): the real find bar, highlights, row filter and quick filter items. */
    private static void built(String name, String theme) throws Exception {
        String step = name.replace("-font2", "");
        TableDataEditorPanel panel = (TableDataEditorPanel) invokeStatic(Class.forName("UiPreview"), "table", false);
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        Object bar = field(panel, "findBar");
        List<Overlay> overlays = new ArrayList<>();
        Runnable select = () -> { };
        if (step.startsWith("f-0") && List.of("f-01-find", "f-02-matching-only", "f-03-no-match").contains(step)) {
            Method open = bar.getClass().getDeclaredMethod("open"); open.setAccessible(true); open.invoke(bar);
            if (step.equals("f-02-matching-only")) ((JCheckBox) field(bar, "matchingOnly")).doClick();
            SearchTextField input = (SearchTextField) field(bar, "input");
            input.setText(step.equals("f-03-no-match") ? "zz" : QUERY);
            Method refresh = bar.getClass().getDeclaredMethod("refresh"); refresh.setAccessible(true);
            select = () -> { try { refresh.invoke(bar); if (!step.equals("f-03-no-match")) ((JButton) ((Container) bar).getComponent(3)).doClick(); } catch (Exception e) { throw new RuntimeException(e); } };
        } else if (step.startsWith("f-04-menu") || step.equals("f-06-menu-null")) {
            int column = step.equals("f-06-menu-null") ? 2 : STATUS, row = step.equals("f-06-menu-null") ? 3 : OLIVIA;
            table.changeSelection(row, column, false, false);
            JPopupMenu menu = table.getComponentPopupMenu();
            // Headless AWT has no pointer, so the menu's own listener cannot run; update its items as it would.
            Method items = panel.getClass().getDeclaredMethod("updateQuickFilterItems", JMenuItem.class, JMenuItem.class); items.setAccessible(true);
            items.invoke(panel, menu.getComponent(5), menu.getComponent(6));
            ((JMenuItem) menu.getComponent(5)).setArmed(true);
            overlays.add(new Overlay(menu, Anchor.STATUS_CELL, 0, 0));
            select = () -> table.changeSelection(row, column, false, false);
        } else if (step.equals("f-05-filtered")) {
            table.changeSelection(OLIVIA, STATUS, false, false);
            Method quick = panel.getClass().getDeclaredMethod("quickFilter", boolean.class); quick.setAccessible(true);
            quick.invoke(panel, false);
            // The preview task service runs no query; load the row the WHERE returns.
            List<List<Object>> rows = new ArrayList<>(model.grid().currentRows());
            reload(model, rows.stream().filter(r -> "inactive".equals(r.get(STATUS))).toList());
            Method ready = panel.getClass().getDeclaredMethod("setReadRunning", boolean.class); ready.setAccessible(true); ready.invoke(panel, false);
            DatabaseUi.status((JLabel) field(panel, "statusLabel"), "1 row · 9 ms · Filtered by status", DatabaseUi.Tone.NORMAL);
            select = () -> table.changeSelection(0, STATUS, false, false);
        }
        render(panel, table, select, overlays, name + "-" + theme);
    }

    private static List<List<Object>> filter(List<List<Object>> rows, String query) {
        return rows.stream().filter(row -> row.stream().anyMatch(v -> v != null && String.valueOf(v).toLowerCase(Locale.ROOT).contains(query))).toList();
    }

    private static void reload(GridTableModel model, List<List<Object>> rows) {
        model.load(model.grid().columns(), model.grid().types(), rows.stream().map(row -> (List<Object>) new ArrayList<>(row)).toList());
    }

    /** Matches painted as the editor paints search results; the current match is stronger. Colours approximate the IDE's. */
    private static void highlight(JLabel label, String text, String query, boolean current) {
        String lower = text.toLowerCase(Locale.ROOT);
        int at = lower.indexOf(query);
        if (at < 0) return;
        Color match = current ? new JBColor(0xF5B041, 0x8A5A12) : new JBColor(0xFFE58A, 0x5C4A1E);
        StringBuilder html = new StringBuilder("<html><nobr>");
        int from = 0;
        while (at >= 0) {
            html.append(escape(text.substring(from, at)))
                    .append("<span style='background:#").append(String.format("%06x", match.getRGB() & 0xffffff)).append("'>")
                    .append(escape(text.substring(at, at + query.length()))).append("</span>");
            from = at + query.length();
            at = lower.indexOf(query, from);
        }
        label.setText(html.append(escape(text.substring(from))).append("</nobr></html>").toString());
    }

    private static String escape(String text) { return text.replace("&", "&amp;").replace("<", "&lt;"); }

    private static void widen(Container root) {
        for (Component part : root.getComponents()) {
            if (part instanceof JLabel || part instanceof AbstractButton) {
                Dimension d = part.getPreferredSize();
                ((JComponent) part).setPreferredSize(new Dimension((int) Math.ceil(d.width * 1.12), d.height));
            } else if (part instanceof Container child && !(part instanceof SearchTextField)) widen(child);
        }
    }

    /** Concept A: a find bar under the filters, as the editor's find bar sits over its text; scope stated beside the count. */
    private static JComponent findBar(String query, String count, boolean noMatch, boolean only) {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(4)));
        bar.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLine(new JBColor(0xDFE1E5, 0x393B40), 1, 0, 0, 0), JBUI.Borders.empty(0, 4)));
        SearchTextField field = new SearchTextField(false);
        field.setText(query);
        field.getTextEditor().setColumns(18);
        if (noMatch) field.getTextEditor().setBackground(new JBColor(0xFFDCDC, 0x5E3232));
        bar.add(field);
        JBLabel matches = new JBLabel(count);
        matches.setForeground(noMatch ? new JBColor(0xB3261E, 0xF2B8B5) : UIManager.getColor("Label.disabledForeground"));
        bar.add(matches);
        bar.add(new JBLabel(AllIcons.Actions.PreviousOccurence));
        bar.add(new JBLabel(AllIcons.Actions.NextOccurence));
        bar.add(new JBCheckBox("Match case", false));
        bar.add(new JBCheckBox("Matching rows only", only));
        if (noMatch) {
            JBLabel all = new JBLabel("<html><a href='#'>Search all rows with WHERE</a></html>");
            bar.add(all);
        }
        widen(bar);
        return bar;
    }

    /** Concept B: Ctrl+F filters the page's rows; one link turns the text into a WHERE over the text columns. */
    private static JComponent filterBar(boolean whole) {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(4)));
        bar.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLine(new JBColor(0xDFE1E5, 0x393B40), 1, 0, 0, 0), JBUI.Borders.empty(0, 4)));
        bar.add(new JBLabel(AllIcons.General.Filter));
        SearchTextField field = new SearchTextField(false);
        field.setText(QUERY);
        field.getTextEditor().setColumns(18);
        bar.add(field);
        JBLabel scope = new JBLabel(whole ? "Applied to all rows as WHERE" : "Filter rows on this page");
        scope.setForeground(UIManager.getColor("Label.disabledForeground"));
        bar.add(scope);
        if (!whole) bar.add(new JBLabel("<html><a href='#'>Search all rows</a></html>"));
        widen(bar);
        return bar;
    }

    /** Concept C: the IDE's speed search: typing in the grid opens a small field over its top-left corner. */
    private static JComponent speedSearch(String query, boolean noMatch, int cells) {
        JPanel pop = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        pop.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new JBColor(0xC9CCD6, 0x5A5D63)), JBUI.Borders.empty(3, 6)));
        pop.setBackground(noMatch ? new JBColor(0xFFDCDC, 0x5E3232) : UIManager.getColor("TextField.background"));
        pop.add(new JBLabel(AllIcons.Actions.Search), BorderLayout.WEST);
        JBLabel text = new JBLabel(query + (noMatch ? "   no match on this page" : "   2 of " + cells));
        if (noMatch) text.setForeground(new JBColor(0xB3261E, 0xF2B8B5));
        pop.add(text, BorderLayout.CENTER);
        Dimension d = pop.getPreferredSize();
        pop.setSize((int) (d.width * 1.15), d.height);
        return pop;
    }

    private static int itemY(JPopupMenu menu, int index) {
        menu.setSize(menu.getPreferredSize());
        menu.doLayout();
        return menu.getComponent(index).getY();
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
            if (part.getWidth() == 0) part.setSize(part.getPreferredSize());
            for (int pass = 0; pass < 3; pass++) invokeStatic(preview, "layout", (Container) part);
            Point p = switch (overlay.anchor()) {
                case STATUS_CELL, SUBMENU -> {
                    Rectangle cell = table.getCellRect(OLIVIA, STATUS, true);
                    Point at = SwingUtilities.convertPoint(table, new Point(cell.x + cell.width / 3, cell.y + cell.height / 2), panel);
                    yield overlay.anchor() == Anchor.SUBMENU ? new Point(at.x + overlay.dx(), at.y + overlay.dy()) : at;
                }
                case GRID_TOP_LEFT -> {
                    // Over the header's top-left corner, where the IDE opens speed search on tables and trees.
                    Point at = SwingUtilities.convertPoint(table.getTableHeader(), new Point(0, 0), panel);
                    yield new Point(at.x, at.y - part.getHeight() / 2);
                }
            };
            p = new Point(Math.max(8, Math.min(p.x, WIDTH - part.getWidth() - 8)), Math.max(8, Math.min(p.y, panel.getHeight() - part.getHeight() - 8)));
            Graphics2D g = (Graphics2D) graphics.create(p.x, p.y, part.getWidth(), part.getHeight());
            part.printAll(g);
            g.dispose();
        }
        graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name + ".png").toFile());
        System.out.println(name + ": " + image.getWidth() + " x " + image.getHeight());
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
