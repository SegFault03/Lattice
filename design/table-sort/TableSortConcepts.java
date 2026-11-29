import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.RoundedLineBorder;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.sql.view.SqlInput;
import com.segfault03.ideadb.ui.DatabaseUi;
import com.segfault03.ideadb.ui.TableDataEditorPanel;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Presentation-only concepts for roadmap T1.2 (server-side sort from the column header). Each frame is the production
 * table editor with the preview fixture (shop.customers, 12 rows), its rows put in the order the database would return,
 * and the concept's header, menu and ORDER BY presentation painted over it. No listeners, no SQL, no connections.
 */
public final class TableSortConcepts {
    enum Concept { BASELINE, GLYPH, CLICK, CHIPS }
    record Sort(String column, boolean ascending) {}

    private static final int WIDTH = 1100, HEIGHT = 470, SCALE = 2;
    private static Path output;
    private static boolean dark;

    public static void main(String[] args) throws Exception {
        try {
            output = Path.of(args[0]);
            Files.createDirectories(output);
            dark = args[1].equals("dark");
            Class<?> preview = Class.forName("UiPreview");
            invokeStatic(preview, "initializePreviewApplication");
            Field out = preview.getDeclaredField("output"); out.setAccessible(true); out.set(null, output);
            boolean islands = (boolean) invokeStatic(preview, "installIslandsTheme", dark);
            if (!islands) {
                UIManager.setLookAndFeel(dark ? new FlatDarculaLaf() : new FlatIntelliJLaf());
                Font font = new javax.swing.plaf.FontUIResource((Font) invokeStatic(preview, "previewFont"));
                UIManager.put("defaultFont", font);
                for (String key : List.of("Label.font", "Button.font", "ToggleButton.font", "CheckBox.font", "ComboBox.font",
                        "TextField.font", "TextArea.font", "Table.font", "TableHeader.font", "Menu.font", "MenuItem.font"))
                    UIManager.put(key, font);
            }
            JBColor.setDark(dark);
            com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager());
            IconLoader.activate();
            IconLoader.setUseDarkIcons(dark);
            String t = args[1];
            SwingUtilities.invokeAndWait(() -> {
                try {
                    List<Sort> none = List.of(), byName = List.of(new Sort("name", true)),
                            multi = List.of(new Sort("status", true), new Sort("balance", false));
                    frame(Concept.BASELINE, none, null, false, false, false, "00-baseline-" + t);
                    for (Concept concept : List.of(Concept.GLYPH, Concept.CLICK, Concept.CHIPS)) {
                        String p = switch (concept) { case GLYPH -> "a"; case CLICK -> "b"; default -> "c"; };
                        frame(concept, none, null, false, false, false, p + "-01-unsorted-" + t);
                        if (dark) { frame(concept, multi, null, false, false, false, p + "-04-multi-" + t); continue; }
                        frame(concept, none, "name", false, false, false, p + "-02-hover-" + t);
                        frame(concept, byName, null, false, false, false, p + "-03-sorted-" + t);
                        frame(concept, multi, null, false, false, false, p + "-04-multi-" + t);
                        frame(concept, byName, "status", false, false, true, p + "-05-menu-" + t);
                        frame(concept, byName, null, true, false, false, p + "-06-pending-" + t);
                        frame(concept, multi, null, false, true, false, p + "-07-loading-" + t);
                    }
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static void frame(Concept concept, List<Sort> sorts, String hover, boolean pending, boolean loading, boolean menu, String name) throws Exception {
        TableDataEditorPanel panel = (TableDataEditorPanel) invokeStatic(Class.forName("UiPreview"), "table", false);
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        // The rows the database returns for this ORDER BY (MySQL: NULL first ascending).
        List<List<Object>> rows = new ArrayList<>(model.grid().currentRows());
        Comparator<List<Object>> order = null;
        for (Sort sort : sorts) {
            int column = model.grid().columnIndex(sort.column());
            Comparator<List<Object>> key = Comparator.comparing(row -> (Comparable<Object>) comparable(row.get(column)),
                    Comparator.nullsFirst(Comparator.naturalOrder()));
            if (!sort.ascending()) key = key.reversed();
            order = order == null ? key : order.thenComparing(key);
        }
        if (order != null) rows.sort(order);
        model.load(model.grid().columns(), model.grid().types(), rows);
        int[] widths = {148, 190, 280, 150, 150};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        String clause = sorts.stream().map(s -> "`" + s.column() + "` " + (s.ascending() ? "ASC" : "DESC")).reduce((a, b) -> a + ", " + b).orElse("");
        SqlInput orderInput = (SqlInput) field(panel, "orderInput");
        if (concept != Concept.BASELINE) {
            orderInput.setText(clause);
            setField(panel, "appliedOrder", clause);
            invoke(panel, "updateContextActions");
            JTableHeader header = table.getTableHeader();
            header.setDefaultRenderer(new SortHeader(header.getDefaultRenderer(), concept, sorts, hover, pending));
            if (concept == Concept.CHIPS) chips(orderInput.component(), sorts, pending);
        }
        if (pending) {
            int amelia = 0;
            while (!Long.valueOf(1001L).equals(model.getValueAt(amelia, 0))) amelia++;
            model.setValueAt("Amelia Stone", amelia, 1);
        }
        JLabel status = (JLabel) field(panel, "statusLabel");
        if (loading) {
            invoke(panel, "setReadRunning", true);
            DatabaseUi.status(status, "Sorting by status, balance…", DatabaseUi.Tone.BUSY);
        } else if (!pending) {
            DatabaseUi.status(status, sorts.isEmpty() ? "12 rows · 18 ms · Total: not counted"
                    : "12 rows · 21 ms · Sorted by " + String.join(", ", sorts.stream().map(Sort::column).toList()), DatabaseUi.Tone.NORMAL);
        }
        if (menu) invoke(panel, "updateContextActions");
        render(panel, table, concept, menu ? "status" : null, name);
    }

    private static Object comparable(Object value) {
        return value instanceof BigDecimal || value instanceof String || value instanceof Long ? value : value == null ? null : value.toString();
    }

    /** The production header cell with the concept's sort marker at its trailing edge. */
    private static final class SortHeader implements TableCellRenderer {
        private final TableCellRenderer base;
        private final Concept concept;
        private final List<Sort> sorts;
        private final String hover;
        private final boolean disabled;

        SortHeader(TableCellRenderer base, Concept concept, List<Sort> sorts, String hover, boolean disabled) {
            this.base = base; this.concept = concept; this.sorts = sorts; this.hover = hover; this.disabled = disabled;
        }

        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            JComponent cell = (JComponent) base.getTableCellRendererComponent(table, value, selected, focus, row, column);
            String name = table.getColumnName(column);
            int index = -1;
            for (int i = 0; i < sorts.size(); i++) if (sorts.get(i).column().equals(name)) index = i;
            Icon glyph = null;
            String priority = null;
            if (index >= 0) {
                glyph = sorts.get(index).ascending() ? AllIcons.General.ArrowUp : AllIcons.General.ArrowDown;
                if (sorts.size() > 1) priority = String.valueOf(index + 1);
            } else if (name.equals(hover) && concept != Concept.CHIPS) {
                glyph = IconLoader.getDisabledIcon(AllIcons.General.ArrowUp);
            }
            if (glyph == null) return cell;
            if (disabled) glyph = IconLoader.getDisabledIcon(glyph);
            // The production renderer is a shared DefaultTableCellRenderer that cannot be reparented; copy its look.
            JLabel source = (JLabel) cell;
            JBLabel title = new JBLabel(source.getText(), source.getIcon(), SwingConstants.LEFT);
            title.setIconTextGap(source.getIconTextGap());
            title.setFont(source.getFont());
            title.setForeground(source.getForeground());
            JPanel wrapper = new JPanel(new BorderLayout());
            wrapper.setBackground(cell.getBackground());
            wrapper.setBorder(cell.getBorder());
            JBLabel marker = new JBLabel(priority == null ? "" : priority, glyph, SwingConstants.RIGHT);
            marker.setHorizontalTextPosition(SwingConstants.RIGHT);
            marker.setIconTextGap(JBUI.scale(1));
            marker.setFont(table.getFont().deriveFont(Font.BOLD, table.getFont().getSize2D() - 2));
            marker.setForeground(disabled ? UIManager.getColor("Label.disabledForeground") : table.getForeground());
            marker.setBorder(JBUI.Borders.emptyLeft(6));
            wrapper.add(title, BorderLayout.CENTER);
            wrapper.add(marker, BorderLayout.EAST);
            // The header paints renderers without validating them, so lay the wrapper out at the cell's size here.
            wrapper.setSize(table.getColumnModel().getColumn(column).getWidth(), Math.max(table.getTableHeader().getHeight(), wrapper.getPreferredSize().height));
            wrapper.doLayout();
            return wrapper;
        }
    }

    /** Concept C: the ORDER BY field becomes the sort keys themselves. */
    private static void chips(JComponent orderField, List<Sort> sorts, boolean disabled) {
        Container parent = orderField.getParent();
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        bar.setOpaque(false);
        if (sorts.isEmpty()) {
            JBLabel implicit = new JBLabel("Primary key order");
            implicit.setForeground(UIManager.getColor("Label.disabledForeground"));
            bar.add(implicit);
        }
        for (int i = 0; i < sorts.size(); i++) {
            Sort sort = sorts.get(i);
            JPanel chip = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(3), 0));
            chip.setOpaque(true);
            chip.setBackground(new JBColor(0xEDF3FF, 0x2B3546));
            chip.setBorder(BorderFactory.createCompoundBorder(new RoundedLineBorder(new JBColor(0xA8C2F0, 0x4A6491), JBUI.scale(8), 1),
                    JBUI.Borders.empty(2, 6, 2, 4)));
            JBLabel label = new JBLabel((sorts.size() > 1 ? (i + 1) + "  " : "") + sort.column(),
                    sort.ascending() ? AllIcons.General.ArrowUp : AllIcons.General.ArrowDown, SwingConstants.LEFT);
            label.setHorizontalTextPosition(SwingConstants.LEFT);
            label.setIconTextGap(JBUI.scale(4));
            label.setEnabled(!disabled);
            chip.add(label);
            chip.add(new JBLabel(disabled ? IconLoader.getDisabledIcon(AllIcons.Actions.Close) : AllIcons.Actions.Close));
            bar.add(chip);
        }
        ActionLink add = new ActionLink("Add sort");
        add.setIcon(AllIcons.General.Add);
        add.setEnabled(!disabled);
        bar.add(add);
        bar.add(Box.createHorizontalStrut(JBUI.scale(8)));
        ActionLink sql = new ActionLink("Edit as SQL");
        sql.setEnabled(!disabled);
        bar.add(sql);
        bar.setPreferredSize(new Dimension(JBUI.scale(430), orderField.getPreferredSize().height));
        Object constraints = parent.getLayout() instanceof BorderLayout layout ? layout.getConstraints(orderField) : null;
        parent.remove(orderField);
        parent.add(bar, constraints);
    }

    private static JPopupMenu headerMenu(Concept concept) {
        JPopupMenu menu = DatabaseUi.popupMenu();
        menu.add(new JMenuItem("Sort Ascending", AllIcons.General.ArrowUp));
        menu.add(new JMenuItem("Sort Descending", AllIcons.General.ArrowDown));
        if (concept != Concept.CHIPS) menu.add(new JMenuItem("Add to Sort"));
        menu.add(new JMenuItem("Clear Sort"));
        menu.addSeparator();
        JMenuItem inspect = new JMenuItem("Inspect Column", AllIcons.Actions.Preview);
        if (concept == Concept.CLICK)
            inspect.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.ALT_DOWN_MASK));
        menu.add(inspect);
        return menu;
    }

    private static void render(TableDataEditorPanel panel, JTable table, Concept concept, String menuColumn, String name) throws Exception {
        Class<?> preview = Class.forName("UiPreview");
        panel.setSize(WIDTH, HEIGHT);
        invokeStatic(preview, "updateToolbars", (Container) panel);
        for (int pass = 0; pass < 4; pass++) invokeStatic(preview, "layout", (Container) panel);
        BufferedImage image = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        panel.printAll(graphics);
        if (menuColumn != null) {
            JTableHeader header = table.getTableHeader();
            Rectangle cell = header.getHeaderRect(table.getColumnModel().getColumnIndex(menuColumn));
            Point at = SwingUtilities.convertPoint(header, cell.x + JBUI.scale(36), cell.y + cell.height - JBUI.scale(4), panel);
            JPopupMenu menu = headerMenu(concept);
            menu.setSize(menu.getPreferredSize());
            for (int pass = 0; pass < 3; pass++) invokeStatic(preview, "layout", (Container) menu);
            Graphics2D popup = (Graphics2D) graphics.create(at.x, at.y, menu.getWidth(), menu.getHeight());
            menu.printAll(popup);
            popup.dispose();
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

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object invoke(Object target, String name, Object... args) throws Exception {
        for (Method method : target.getClass().getDeclaredMethods())
            if (method.getName().equals(name) && method.getParameterCount() == args.length) { method.setAccessible(true); return method.invoke(target, args); }
        throw new NoSuchMethodException(name);
    }

    private static Object invokeStatic(Class<?> type, String name, Object... args) throws Exception {
        for (Method method : type.getDeclaredMethods())
            if (method.getName().equals(name) && method.getParameterCount() == args.length) { method.setAccessible(true); return method.invoke(null, args); }
        throw new NoSuchMethodException(name);
    }
}
