import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.model.TableMetadata;
import com.segfault03.ideadb.ui.DatabaseTable;
import com.segfault03.ideadb.ui.DatabaseUi;
import com.segfault03.ideadb.ui.TableDataEditorPanel;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.*;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.*;
import java.util.List;

/**
 * Presentation-only concepts for roadmap T1.10 (column hide, reorder, pin; per-table layout memory). The fixture is a
 * synthetic, labelled 14-column shop.customers loaded into the production table editor. Hidden columns are removed from
 * the real column model, pinned columns sit in a second DatabaseTable over the same model in the row header beside the
 * row gutter (the build's intended structure), and popups, menus and the Columns tab are platform parts painted in place.
 */
public final class TableColumnsConcepts {
    private static final int WIDTH = 1100, HEIGHT = 540, SCALE = 2;
    private static final List<String> NAMES = List.of("id", "name", "email", "phone", "status", "balance", "country", "city",
            "postcode", "created_at", "updated_at", "notes", "preferences", "avatar");
    private static final List<String> TYPES = List.of("BIGINT", "VARCHAR", "VARCHAR", "VARCHAR", "VARCHAR", "DECIMAL", "CHAR",
            "VARCHAR", "VARCHAR", "TIMESTAMP", "TIMESTAMP", "TEXT", "JSON", "BLOB");
    private static final Set<Integer> HIDDEN = Set.of(3, 8, 13);
    private static final int PINNED = 2;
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
            // Composite list renderers paint their children through double buffering, which needs a showing window.
            RepaintManager.currentManager((JComponent) null).setDoubleBufferingEnabled(false);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    if (args.length > 2 && args[2].equals("production")) {
                        List<String> built = List.of("p-01-popup", "p-02-pinned", "p-03-menu", "p-04-grip", "p-05-record", "p-06-filter", "p-07-grip-hover");
                        for (String name : dark ? List.of("p-01-popup", "p-02-pinned", "p-04-grip") : built) frame(name, t);
                        if (!dark) { doubleFonts(); fontTwo = true; for (String name : List.of("p-01-popup", "p-02-pinned")) frame(name + "-font2", t); }
                        return;
                    }
                    List<String> defaults = List.of("a-02-popup", "b-01-stubs", "c-01-tab");
                    if (dark) { for (String name : List.of("00-baseline", "a-02-popup", "a-04-pinned", "b-01-stubs", "b-03-pinned", "c-01-tab")) frame(name, t); return; }
                    for (String name : List.of("00-baseline", "a-01-menu", "a-02-popup", "a-03-filter", "a-04-pinned", "a-05-drag",
                            "b-01-stubs", "b-02-freeze", "b-03-pinned", "b-04-menu",
                            "c-01-tab", "c-02-filter", "c-03-pinned", "c-04-drag",
                            "m-01-show-start", "m-02-show-hold", "m-03-show-fade"))
                        frame(name, t);
                    doubleFonts();
                    fontTwo = true;
                    for (String name : defaults) frame(name + "-font2", t);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static List<String> fontKeys() {
        return List.of("Label.font", "Button.font", "CheckBox.font", "ComboBox.font", "TextField.font", "TextArea.font",
                "Table.font", "TableHeader.font", "List.font", "Menu.font", "MenuItem.font", "PopupMenu.font");
    }

    private static void doubleFonts() {
        Font base = UIManager.getFont("Label.font");
        Font doubled = new javax.swing.plaf.FontUIResource(base.getFamily(), Font.PLAIN, base.getSize() * 2);
        UIManager.put("defaultFont", doubled);
        for (String key : fontKeys()) UIManager.put(key, doubled);
    }

    private static int s(int px) { return JBUI.scale(px) * (fontTwo ? 2 : 1); }

    /** Synthetic demo data: 12 customers across 14 columns, wide enough to scroll. */
    private static TableDataEditorPanel widePanel() throws Exception {
        TableMetadata meta = new TableMetadata("shop", null, "customers", "TABLE");
        int[] sqlTypes = {Types.BIGINT, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.DECIMAL, Types.CHAR, Types.VARCHAR,
                Types.VARCHAR, Types.TIMESTAMP, Types.TIMESTAMP, Types.LONGVARCHAR, Types.LONGVARCHAR, Types.BLOB};
        boolean[] nullable = {false, false, true, true, false, false, false, true, true, false, true, true, true, true};
        for (int i = 0; i < NAMES.size(); i++)
            meta.addColumn(new ColumnMetadata(NAMES.get(i), TYPES.get(i), sqlTypes[i], i == 5 ? 10 : 255, i == 5 ? 2 : 0, nullable[i], i == 0, i == 0,
                    i == 4 ? "'active'" : i == 5 ? "0" : i == 9 ? "CURRENT_TIMESTAMP" : null));
        ConnectionConfig config = (ConnectionConfig) invokeStatic(Class.forName("UiPreview"), "config", DatabaseType.MYSQL);
        TableDataEditorPanel panel = new TableDataEditorPanel(null, config, "shop", meta);
        String[] names = {"Amelia Brooks", "Liam Chen", "Sofia Patel", "Noah Williams", "Olivia Reyes", "Ethan Kim", "Isabella Rossi", "Lucas Martin",
                "Mia Thompson", "Aiden Davis", "Charlotte Wilson", "Leo Garcia"};
        String[][] places = {{"GB", "London", "EC1A 1BB"}, {"SG", "Singapore", "018956"}, {"IN", "Pune", "411001"}, {"US", "Austin", "78701"},
                {"MX", "Guadalajara", "44100"}, {"KR", "Seoul", "04524"}, {"IT", "Bologna", "40121"}, {"FR", "Lyon", "69002"}, {"AU", "Perth", "6000"},
                {"CA", "Toronto", "M5V 2T6"}, {"NZ", "Wellington", "6011"}, {"ES", "Valencia", "46001"}};
        List<List<Object>> rows = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            String first = names[i].split(" ")[0].toLowerCase(Locale.ROOT);
            rows.add(new ArrayList<>(Arrays.asList(1001L + i, names[i], i == 3 ? null : first + "@example.com", i % 4 == 1 ? null : "+44 20 7946 0" + (100 + i * 7),
                    i == 4 ? "inactive" : "active", new BigDecimal(i % 3 == 0 ? "240.50" : "0.00"), places[i][0], places[i][1], places[i][2],
                    Timestamp.valueOf("2026-0" + (1 + i % 9) + "-1" + (i % 9) + " 09:3" + (i % 6) + ":00"), i % 2 == 0 ? null : Timestamp.valueOf("2026-11-2" + (i % 9) + " 16:05:00"),
                    i == 4 ? "Asked to pause the subscription while travelling; reopen in March." : i == 7 ? "VAT number pending" : null,
                    "{\"newsletter\": " + (i % 2 == 0) + ", \"locale\": \"" + (i == 4 ? "es-MX" : "en-GB") + "\"}",
                    i % 3 == 0 ? new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D} : null)));
        }
        Object model = field(panel, "tableModel");
        Method load = model.getClass().getMethod("load", List.class, List.class, List.class);
        load.invoke(model, NAMES, TYPES, rows);
        Method ready = panel.getClass().getDeclaredMethod("setReadRunning", boolean.class); ready.setAccessible(true); ready.invoke(panel, false);
        JTable table = (JTable) field(panel, "dataTable");
        ((JScrollPane) table.getParent().getParent()).setColumnHeaderView(table.getTableHeader());
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] widths = {84, 140, 190, 150, 124, 130, 130, 110, 130, 170, 170, 220, 230, 140};
        for (int i = 0; i < widths.length; i++) {
            TableColumn column = table.getColumnModel().getColumn(i);
            column.setPreferredWidth(s(widths[i]));
            column.setWidth(s(widths[i]));
        }
        ((JButton) field(panel, "nextPageBtn")).setEnabled(false);
        DatabaseUi.status((JLabel) field(panel, "statusLabel"), "12 rows · 21 ms", DatabaseUi.Tone.NORMAL);
        return panel;
    }

    private static void frame(String name, String theme) throws Exception {
        String step = name.replace("-font2", "");
        if (step.startsWith("p-")) { production(step, name + "-" + theme); return; }
        sideOverlay = null;
        TableDataEditorPanel panel = widePanel();
        DatabaseTable table = (DatabaseTable) field(panel, "dataTable");
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        JScrollPane gutterScroll = (JScrollPane) field(panel, "dataScroll");
        // Known gap (HANDOFF): the gutter keeps its old row height at font 2.0; matched here so the frames compare columns only.
        if (fontTwo) ((JTable) gutterScroll.getRowHeader().getView()).setRowHeight(table.getRowHeight());
        JLabel status = (JLabel) field(panel, "statusLabel");
        JScrollPane scroll = (JScrollPane) field(panel, "dataScroll");
        table.putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        table.setDefaultRenderer(Object.class, (t, value, isSelected, focus, row, column) ->
                production.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column));

        boolean concept = !step.equals("00-baseline");
        boolean stubs = step.startsWith("b-");
        boolean hide = concept && !step.startsWith("m-") && !step.equals("a-01-menu") && !step.equals("b-04-menu");
        boolean pin = step.contains("pinned") || step.equals("b-02-freeze") || step.startsWith("c-") || step.equals("a-05-drag");
        if (hide) {
            if (stubs) stub(table); else hideColumns(table);
        }
        int scrollX = 0;
        DatabaseTable fixed = null;
        if (pin && !step.equals("b-02-freeze")) {
            fixed = pinColumns(panel, table, scroll, PINNED);
            if (step.contains("pinned")) scrollX = s(stubs ? 560 : 430);
        }
        if (step.startsWith("m-")) scrollX = 0;
        if (concept) {
            int shown = NAMES.size() - (hide && !stubs ? HIDDEN.size() : 0);
            String columns = hide ? (NAMES.size() - HIDDEN.size()) + " of 14 columns · " + HIDDEN.size() + " hidden" : "14 columns";
            DatabaseUi.status(status, "12 rows · 21 ms · " + columns, DatabaseUi.Tone.NORMAL);
            if (shown < 0) throw new IllegalStateException();
        }
        Component overlay = null;
        Point at = null;
        Runnable select = () -> { };
        List<Runnable> paintAfter = new ArrayList<>();
        switch (step) {
            case "a-01-menu" -> {
                select = () -> table.setSelectedHeaderColumn(3);
                overlay = headerMenu(List.of("Sort Ascending", "Sort Descending", "Add to Sort", "Clear Sort", "-", "Hide Column\tCtrl+0", "Pin Column",
                        "Show All Columns", "Columns…\tCtrl+F12", "-", "Inspect Column"), Set.of("Add to Sort", "Clear Sort", "Show All Columns"), "Hide Column");
                at = headerPoint(panel, table, 3, 40);
            }
            case "a-02-popup", "a-03-filter" -> {
                columnsButton(panel, true);
                overlay = columnsPopup(step.equals("a-03-filter") ? "at" : "");
                at = new Point(-1, -1); // resolved after layout
            }
            case "a-04-pinned", "a-05-drag" -> {
                columnsButton(panel, true);
                if (step.equals("a-05-drag")) {
                    select = () -> {
                        JTableHeader header = table.getTableHeader();
                        TableColumn email = table.getColumnModel().getColumn(0);
                        header.setDraggedColumn(email);
                        header.setDraggedDistance(s(230));
                    };
                }
            }
            case "b-02-freeze" -> paintAfter.add(() -> { });
            case "b-04-menu" -> {
                select = () -> table.setSelectedHeaderColumn(3);
                overlay = headerMenu(List.of("Sort Ascending", "Sort Descending", "Add to Sort", "Clear Sort", "-", "Hide Column\tCtrl+0",
                        "Pin Columns Up to Here", "Unpin All", "-", "Inspect Column"), Set.of("Add to Sort", "Clear Sort", "Unpin All"), "Pin Columns Up to Here");
                at = headerPoint(panel, table, 3, 40);
            }
            case "c-01-tab", "c-02-filter", "c-03-pinned", "c-04-drag" -> {
                showColumnsTab(panel, step.equals("c-02-filter") ? "at" : "", step.equals("c-04-drag"));
            }
            default -> { }
        }
        String motion = step.startsWith("m-") ? step : null;
        render(panel, table, fixed, scroll, scrollX, select, overlay, at, stubs, step, motion, name + "-" + theme);
    }

    private static JButton overlayAnchor;

    /** The built feature: production GridColumns, ColumnsPopup and header menu, driven through their package-private API. */
    private static void production(String step, String name) throws Exception {
        sideOverlay = null;
        TableDataEditorPanel panel = widePanel();
        DatabaseTable table = (DatabaseTable) field(panel, "dataTable");
        if (fontTwo) {
            table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
            ((JTable) ((JScrollPane) field(panel, "dataScroll")).getRowHeader().getView()).setRowHeight(table.getRowHeight());
        }
        table.putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        TableCellRenderer renderer = table.getDefaultRenderer(Object.class);
        table.setDefaultRenderer(Object.class, (t, value, isSelected, focus, row, column) ->
                renderer.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column));
        JScrollPane scroll = (JScrollPane) field(panel, "dataScroll");
        Object columns = field(panel, "gridColumns");
        if (!step.equals("p-03-menu") && !step.equals("p-07-grip-hover")) {
            call(columns, "hide", List.of("phone", "postcode", "avatar"));
            call(columns, "pin", "id");
            call(columns, "pin", "name");
        }
        int scrollX = step.equals("p-02-pinned") ? s(430) : 0;
        Component overlay = null;
        Point at = null;
        Runnable select = () -> { };
        switch (step) {
            case "p-01-popup", "p-06-filter" -> {
                Class<?> type = Class.forName("com.segfault03.ideadb.ui.ColumnsPopup");
                var make = type.getDeclaredConstructor(Class.forName("com.segfault03.ideadb.ui.GridColumns")); make.setAccessible(true);
                Object popup = make.newInstance(columns);
                if (step.equals("p-06-filter")) ((SearchTextField) field(popup, "search")).setText("at");
                JList<?> list = (JList<?>) field(popup, "list");
                list.setSelectedIndex(step.equals("p-06-filter") ? 0 : 4);
                JComponent content = (JComponent) field(popup, "content");
                content.setBorder(BorderFactory.createLineBorder(JBUI.CurrentTheme.Popup.borderColor(true)));
                overlay = content;
                overlayAnchor = (JButton) field(panel, "columnsBtn");
                at = new Point(-1, -1);
            }
            case "p-03-menu" -> {
                Method menu = panel.getClass().getDeclaredMethod("headerMenu", int.class); menu.setAccessible(true);
                JPopupMenu popup = (JPopupMenu) menu.invoke(panel, 3);
                for (Component item : popup.getComponents()) if (item instanceof JMenuItem menuItem && menuItem.getText().equals("Hide Column")) menuItem.setArmed(true);
                select = () -> table.setSelectedHeaderColumn(3);
                overlay = popup;
                at = new Point(-2 - 3, 40);
            }
            case "p-04-grip" -> {
                Field grip = columns.getClass().getDeclaredField("gripTarget"); grip.setAccessible(true); grip.set(columns, 3);
            }
            case "p-07-grip-hover" -> {
                Field hover = columns.getClass().getDeclaredField("gripHover"); hover.setAccessible(true); hover.set(columns, true);
            }
            case "p-05-record" -> {
                Method visible = panel.getClass().getDeclaredMethod("setInspectorVisible", boolean.class); visible.setAccessible(true);
                visible.invoke(panel, true);
                com.intellij.ui.components.JBTabbedPane side = (com.intellij.ui.components.JBTabbedPane) field(panel, "sidePanel");
                side.setSelectedIndex(1);
                sideOverlay = side;
                select = () -> table.changeSelection(4, 2, false, false);
            }
            default -> { }
        }
        if (step.equals("p-05-record")) inspectorWidth(panel);
        render(panel, table, null, scroll, scrollX, select, overlay, at, false, step, null, name);
    }

    /**
     * Headless renderer components have no peer, so CellRendererPane's validate() never lays out a composite cell and the
     * list prints blank rows. The study lays out and paints the production renderer's cells itself, in list order.
     */
    @SuppressWarnings("unchecked")
    private static void paintListCells(Graphics2D graphics, JComponent root, JList<?> list) {
        JList<Object> raw = (JList<Object>) list;
        Rectangle view = SwingUtilities.convertRectangle(list.getParent(), new Rectangle(0, 0, list.getParent().getWidth(), list.getParent().getHeight()), root);
        Graphics2D clip = (Graphics2D) graphics.create(view.x, view.y, view.width, view.height);
        int y = 0;
        for (int index = 0; index < raw.getModel().getSize() && y < view.height; index++) {
            Component cell = raw.getCellRenderer().getListCellRendererComponent(raw, raw.getModel().getElementAt(index), index, raw.isSelectedIndex(index), false);
            int height = cell.getPreferredSize().height;
            cell.setSize(view.width, height);
            for (int pass = 0; pass < 2; pass++) layoutTree(cell);
            Graphics2D row = (Graphics2D) clip.create(0, y, view.width, height);
            cell.printAll(row);
            row.dispose();
            y += height;
        }
        clip.dispose();
    }

    private static Object call(Object target, String method, Object argument) throws Exception {
        for (Method candidate : target.getClass().getDeclaredMethods())
            if (candidate.getName().equals(method) && candidate.getParameterCount() == 1) { candidate.setAccessible(true); return candidate.invoke(target, argument); }
        throw new NoSuchMethodException(method);
    }
    private static JComponent sideOverlay;

    private static Point headerPoint(JComponent panel, JTable table, int modelColumn, int dx) {
        int view = table.convertColumnIndexToView(modelColumn);
        Rectangle rect = table.getTableHeader().getHeaderRect(view);
        return new Point(-2 - modelColumn, dx); // resolved after layout
    }

    // ---- shared mechanics -------------------------------------------------------------------------------------------

    private static void hideColumns(JTable table) {
        TableColumnModel columns = table.getColumnModel();
        for (int model : HIDDEN) columns.removeColumn(columns.getColumn(table.convertColumnIndexToView(model)));
    }

    /** B: hidden columns stay in place as 10 px stubs that paint a double rule; the header stub carries the count on hover. */
    private static void stub(DatabaseTable table) {
        TableColumnModel columns = table.getColumnModel();
        TableCellRenderer cells = table.getDefaultRenderer(Object.class);
        TableCellRenderer header = table.getTableHeader().getDefaultRenderer();
        for (int model : HIDDEN) {
            TableColumn column = columns.getColumn(table.convertColumnIndexToView(model));
            column.setMinWidth(s(10)); column.setPreferredWidth(s(10)); column.setWidth(s(10)); column.setMaxWidth(s(10));
            column.setCellRenderer((t, v, sel, f, r, c) -> stubCell(false));
            column.setHeaderRenderer((t, v, sel, f, r, c) -> stubCell(true));
        }
        if (cells == null || header == null) throw new IllegalStateException();
    }

    private static JComponent stubCell(boolean header) {
        JComponent stub = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(new JBColor(0xF2F3F5, 0x2B2D30));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(new JBColor(0xB4B8BF, 0x5A5D63));
                int mid = getWidth() / 2;
                g2.fillRect(mid - JBUI.scale(2), 0, JBUI.scale(1), getHeight());
                g2.fillRect(mid + JBUI.scale(1), 0, JBUI.scale(1), getHeight());
                if (header) {
                    g2.setColor(JBColor.namedColor("Table.gridColor", new JBColor(0xE8E9ED, 0x393B40)));
                    g2.fillRect(0, getHeight() - 1, getWidth(), 1);
                }
                g2.dispose();
            }
        };
        stub.setOpaque(true);
        return stub;
    }

    /** Pinned columns: a second grid over the same model, beside the row gutter in the row header, with its own header. */
    private static DatabaseTable pinColumns(TableDataEditorPanel panel, DatabaseTable table, JScrollPane scroll, int count) {
        DatabaseTable fixed = new DatabaseTable((GridTableModel) table.getModel());
        fixed.setAutoCreateColumnsFromModel(false);
        TableColumnModel main = table.getColumnModel();
        while (fixed.getColumnModel().getColumnCount() > 0) fixed.getColumnModel().removeColumn(fixed.getColumnModel().getColumn(0));
        int width = 0;
        for (int i = 0; i < count; i++) {
            TableColumn column = main.getColumn(0);
            main.removeColumn(column);
            fixed.getColumnModel().addColumn(column);
            width += column.getPreferredWidth();
        }
        fixed.setRowHeight(table.getRowHeight());
        fixed.setSelectionModel(table.getSelectionModel());
        fixed.setDefaultRenderer(Object.class, table.getDefaultRenderer(Object.class));
        fixed.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        fixed.setPreferredScrollableViewportSize(new Dimension(width, 10));
        JComponent gutter = (JComponent) scroll.getRowHeader().getView();
        JPanel side = new JPanel(new BorderLayout());
        side.add(gutter, BorderLayout.WEST);
        side.add(fixed, BorderLayout.CENTER);
        side.setBorder(JBUI.Borders.customLineRight(pinEdge()));
        side.setBackground(table.getBackground());
        side.setPreferredSize(new Dimension(gutter.getPreferredSize().width + width + 1, fixed.getPreferredSize().height));
        scroll.setRowHeaderView(side);
        JPanel corner = new JPanel(new BorderLayout());
        corner.setBackground(table.getTableHeader().getBackground());
        JPanel gutterCorner = new JPanel();
        gutterCorner.setOpaque(false);
        gutterCorner.setPreferredSize(new Dimension(gutter.getPreferredSize().width, 1));
        corner.add(gutterCorner, BorderLayout.WEST);
        corner.add(fixed.getTableHeader(), BorderLayout.CENTER);
        corner.setBorder(JBUI.Borders.customLineRight(pinEdge()));
        scroll.setCorner(ScrollPaneConstants.UPPER_LEFT_CORNER, corner);
        return fixed;
    }

    /** The pinned edge: the border colour one step stronger than the grid lines, so the frozen area reads as one block. */
    private static Color pinEdge() { return new JBColor(0xC9CCD6, 0x4E5157); }

    // ---- A: Columns popup -------------------------------------------------------------------------------------------

    private static JButton columnsButton(TableDataEditorPanel panel, boolean hidden) throws Exception {
        JButton columns = DatabaseUi.action("Columns", AllIcons.Nodes.DataColumn, "Show, hide, order and pin columns (Ctrl+F12)");
        columns.setBorder(JBUI.Borders.empty(4, 7));
        columns.setIconTextGap(JBUI.scale(3));
        if (hidden) columns.setText("Columns · 3 hidden");
        com.intellij.openapi.actionSystem.ActionToolbar toolbar = find(panel, com.intellij.openapi.actionSystem.ActionToolbar.class);
        com.intellij.openapi.actionSystem.DefaultActionGroup group = (com.intellij.openapi.actionSystem.DefaultActionGroup) toolbar.getActionGroup();
        com.intellij.openapi.actionSystem.AnAction[] children = group.getChildActionsOrStubs();
        group.removeAll();
        class ColumnsAction extends com.intellij.openapi.actionSystem.AnAction implements com.intellij.openapi.actionSystem.ex.CustomComponentAction {
            @Override public void actionPerformed(com.intellij.openapi.actionSystem.AnActionEvent event) { }
            @Override public JComponent createCustomComponent(com.intellij.openapi.actionSystem.Presentation presentation, String place) { return columns; }
        }
        for (com.intellij.openapi.actionSystem.AnAction child : children) {
            if ("Inspect".equals(child.getTemplateText())) group.add(new ColumnsAction());
            group.add(child);
        }
        overlayAnchor = columns;
        return columns;
    }

    private static <T> T find(Component root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (root instanceof Container container) for (Component child : container.getComponents()) { T found = find(child, type); if (found != null) return found; }
        return null;
    }

    private static JComponent columnsPopup(String filter) {
        JPanel shell = popupShell();
        SearchTextField search = new SearchTextField(false);
        search.setText(filter);
        search.getTextEditor().putClientProperty("JTextField.placeholderText", "Find column");
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.setBorder(JBUI.Borders.empty(6, 6, 4, 6));
        top.add(search);
        shell.add(top, BorderLayout.NORTH);
        JPanel list = new JPanel(new GridLayout(0, 1));
        list.setOpaque(false);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < NAMES.size(); i++) order.add(i);
        if (filter.isEmpty()) list.add(section("Pinned"));
        for (int i : order) {
            if (!filter.isEmpty() && !NAMES.get(i).contains(filter)) continue;
            if (filter.isEmpty() && i == PINNED) list.add(section("Scrolling"));
            list.add(columnRow(i, i < PINNED, HIDDEN.contains(i), filter.isEmpty() && i == 4, true));
        }
        shell.add(list, BorderLayout.CENTER);
        shell.add(popupFooter("Space shows or hides · Alt+↑/↓ moves", "Reset Layout"), BorderLayout.SOUTH);
        shell.setPreferredSize(new Dimension(s(300), shell.getPreferredSize().height));
        return shell;
    }

    private static JPanel popupShell() {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
        shell.setBorder(BorderFactory.createLineBorder(JBUI.CurrentTheme.Popup.borderColor(true)));
        return shell;
    }

    private static JComponent section(String text) {
        JBLabel label = new JBLabel(text);
        label.setForeground(UIUtil.getContextHelpForeground());
        label.setFont(label.getFont().deriveFont(label.getFont().getSize2D() - 1f));
        label.setBorder(JBUI.Borders.empty(6, 10, 2, 10));
        return label;
    }

    private static JComponent columnRow(int column, boolean pinned, boolean hidden, boolean selected, boolean popup) {
        JPanel row = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        row.setOpaque(selected);
        if (selected) row.setBackground(popup ? JBUI.CurrentTheme.List.Selection.background(true) : JBUI.CurrentTheme.Table.Selection.background(true));
        row.setBorder(JBUI.Borders.empty(1, 10));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        left.setOpaque(false);
        if (!popup) left.add(new JBLabel(AllIcons.General.Drag));
        JCheckBox box = new JCheckBox();
        box.setSelected(!hidden);
        box.setOpaque(false);
        if (popup) left.add(box);
        JBLabel name = new JBLabel(NAMES.get(column));
        if (hidden) {
            Map<TextAttribute, Object> strike = new HashMap<>(name.getFont().getAttributes());
            strike.put(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON);
            name.setFont(name.getFont().deriveFont(strike));
            name.setForeground(UIUtil.getContextHelpForeground());
        }
        if (selected) name.setForeground(popup ? JBUI.CurrentTheme.List.Selection.foreground(true) : JBUI.CurrentTheme.Table.Selection.foreground(true));
        left.add(name);
        JBLabel type = new JBLabel(TYPES.get(column).toLowerCase(Locale.ROOT));
        type.setForeground(UIUtil.getContextHelpForeground());
        type.setFont(type.getFont().deriveFont(type.getFont().getSize2D() - 1f));
        left.add(type);
        row.add(left, BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(6), 0));
        right.setOpaque(false);
        if (!popup) right.add(new JBLabel(hidden ? AllIcons.Actions.ToggleVisibility : AllIcons.Actions.Show));
        if (pinned || selected) right.add(new JBLabel(pinned ? AllIcons.General.PinSelected : AllIcons.General.Pin));
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private static JComponent popupFooter(String hint, String link) {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(true);
        footer.setBackground(JBUI.CurrentTheme.Advertiser.background());
        footer.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLineTop(JBUI.CurrentTheme.Popup.separatorColor()), JBUI.Borders.empty(5, 10)));
        JBLabel left = new JBLabel(hint);
        left.setForeground(JBUI.CurrentTheme.Advertiser.foreground());
        left.setFont(left.getFont().deriveFont(left.getFont().getSize2D() - 1f));
        footer.add(left, fontTwo ? BorderLayout.NORTH : BorderLayout.WEST);
        JBLabel reset = new JBLabel(link);
        reset.setForeground(JBUI.CurrentTheme.Link.Foreground.ENABLED);
        reset.setFont(reset.getFont().deriveFont(reset.getFont().getSize2D() - 1f));
        footer.add(reset, fontTwo ? BorderLayout.SOUTH : BorderLayout.EAST);
        return footer;
    }

    private static JComponent headerMenu(List<String> items, Set<String> disabled, String highlighted) {
        JPopupMenu menu = DatabaseUi.popupMenu();
        for (String item : items) {
            if (item.equals("-")) { menu.addSeparator(); continue; }
            String[] parts = item.split("\t");
            Icon icon = switch (parts[0]) {
                case "Sort Ascending" -> AllIcons.General.ArrowUp;
                case "Sort Descending" -> AllIcons.General.ArrowDown;
                case "Inspect Column" -> AllIcons.Actions.Preview;
                case "Hide Column" -> AllIcons.Actions.ToggleVisibility;
                case "Pin Column", "Pin Columns Up to Here" -> AllIcons.General.Pin;
                case "Columns…" -> AllIcons.Nodes.DataColumn;
                default -> null;
            };
            JMenuItem menuItem = new JMenuItem(parts[0], icon);
            if (parts.length > 1) menuItem.setAccelerator(KeyStroke.getKeyStroke(parts[1].replace("Ctrl+", "ctrl ").replace("0", "0")));
            menuItem.setEnabled(!disabled.contains(parts[0]));
            menuItem.setArmed(parts[0].equals(highlighted));
            menu.add(menuItem);
        }
        return menu;
    }

    // ---- C: Columns tab -------------------------------------------------------------------------------------------------

    private static void showColumnsTab(TableDataEditorPanel panel, String filter, boolean drag) throws Exception {
        com.intellij.ui.components.JBTabbedPane side = new com.intellij.ui.components.JBTabbedPane();
        side.addTab("Cell", new JPanel());
        side.addTab("Record", new JPanel());
        side.addTab("Columns", columnsTab(filter, drag));
        side.setSelectedIndex(2);
        side.setBorder(JBUI.Borders.customLineLeft(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR));
        sideOverlay = side;
        Field visible = panel.getClass().getDeclaredField("inspectorVisible"); visible.setAccessible(true); visible.set(panel, true);
        inspectorWidth(panel);
    }

    private static void inspectorWidth(TableDataEditorPanel panel) throws Exception {
        Field width = panel.getClass().getDeclaredField("inspectorWidth"); width.setAccessible(true); width.set(panel, s(340));
    }

    private static JComponent columnsTab(String filter, boolean drag) {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBorder(JBUI.Borders.empty(8, 0, 0, 0));
        SearchTextField search = new SearchTextField(false);
        search.setText(filter);
        search.getTextEditor().putClientProperty("JTextField.placeholderText", "Find column");
        JPanel top = new JPanel(new BorderLayout());
        top.setBorder(JBUI.Borders.empty(0, 10, 4, 10));
        top.add(search);
        shell.add(top, BorderLayout.NORTH);
        JPanel list = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.anchor = GridBagConstraints.NORTH;
        int y = 0;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < NAMES.size(); i++) if (!HIDDEN.contains(i)) order.add(i);
        if (drag) { order.remove(Integer.valueOf(2)); order.add(order.indexOf(5) + 1, 2); }
        if (filter.isEmpty()) { c.gridy = y++; list.add(section("Pinned · stay in view while scrolling"), c); }
        for (int i : order) {
            if (!filter.isEmpty() && !NAMES.get(i).contains(filter)) continue;
            if (filter.isEmpty() && i == order.get(PINNED)) { c.gridy = y++; list.add(section("Shown"), c); }
            c.gridy = y++;
            JComponent row = columnRow(i, i < PINNED, false, drag ? i == 2 : i == 4, false);
            if (drag && i == 2) row.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLineTop(JBUI.CurrentTheme.Focus.focusColor()), JBUI.Borders.empty(2, 10, 3, 10)));
            list.add(row, c);
        }
        if (filter.isEmpty() || HIDDEN.stream().anyMatch(i -> NAMES.get(i).contains(filter))) { c.gridy = y++; list.add(section("Hidden · " + HIDDEN.size()), c); }
        for (int i : new TreeSet<>(HIDDEN)) {
            if (!filter.isEmpty() && !NAMES.get(i).contains(filter)) continue;
            c.gridy = y++; list.add(columnRow(i, false, true, false, false), c);
        }
        c.gridy = y; c.weighty = 1; list.add(Box.createGlue(), c);
        shell.add(new JScrollPane(list) {{ setBorder(null); }}, BorderLayout.CENTER);
        shell.add(popupFooter("Drag to reorder · 14 columns", "Reset Layout"), BorderLayout.SOUTH);
        return shell;
    }

    // ---- painting ---------------------------------------------------------------------------------------------------

    private static void render(TableDataEditorPanel panel, DatabaseTable table, DatabaseTable fixed, JScrollPane scroll, int scrollX, Runnable select,
                               Component overlay, Point at, boolean stubs, String step, String motion, String name) throws Exception {
        Class<?> preview = Class.forName("UiPreview");
        panel.setSize(WIDTH, fontTwo ? HEIGHT + 200 : HEIGHT);
        invokeStatic(preview, "updateToolbars", (Container) panel);
        for (int pass = 0; pass < 4; pass++) invokeStatic(preview, "layout", (Container) panel);
        layoutTree(panel);
        if (fixed != null) { fixed.setSize(fixed.getPreferredSize()); fixed.doLayout(); }
        table.setSize(table.getPreferredSize());
        table.setAutoscrolls(false);
        select.run();
        if (step.equals("p-05-record")) { }
        else if (step.equals("c-03-pinned") || step.equals("c-01-tab")) table.changeSelection(4, 2, false, false);
        else if (step.contains("pinned")) table.changeSelection(4, table.convertColumnIndexToView(7), false, false);
        else if (!step.startsWith("m-") && !step.contains("menu")) table.changeSelection(4, 0, false, false);
        if (step.contains("menu")) table.getSelectionModel().clearSelection();
        scroll.getViewport().setViewPosition(new Point(scrollX, 0));
        if (scroll.getColumnHeader() != null) scroll.getColumnHeader().setViewPosition(new Point(scrollX, 0));
        BufferedImage image = new BufferedImage(WIDTH * SCALE, panel.getHeight() * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        panel.printAll(graphics);
        if (motion != null) tint(graphics, panel, table, 3, motion);
        if (step.equals("b-02-freeze")) freezeHandle(graphics, panel, table, true);
        else if (stubs) {
            freezeHandle(graphics, panel, fixed != null ? fixed : table, false);
            if (step.equals("b-01-stubs")) stubHint(graphics, panel, table);
        }
        if (sideOverlay != null) {
            JComponent workspace = (JComponent) field(panel, "tableWorkspace");
            Point left = SwingUtilities.convertPoint(workspace, new Point(workspace.getWidth(), 0), panel);
            Rectangle rect = new Rectangle(left.x, left.y, WIDTH - left.x, workspace.getHeight());
            sideOverlay.setBounds(rect);
            for (int pass = 0; pass < 3; pass++) layoutTree(sideOverlay);
            Graphics2D g = (Graphics2D) graphics.create(rect.x, rect.y, rect.width, rect.height);
            sideOverlay.printAll(g);
            g.dispose();
        }
        if (overlay != null) {
            Point origin;
            if (at.x == -1) origin = SwingUtilities.convertPoint(overlayAnchor.getParent(), new Point(overlayAnchor.getX(), overlayAnchor.getY() + overlayAnchor.getHeight() + JBUI.scale(2)), panel);
            else {
                int model = -2 - at.x;
                Rectangle rect = table.getTableHeader().getHeaderRect(table.convertColumnIndexToView(model));
                origin = SwingUtilities.convertPoint(table.getTableHeader(), new Point(rect.x + s(at.y), rect.y + rect.height - JBUI.scale(6)), panel);
            }
            Dimension size = overlay.getPreferredSize();
            if (origin.x + size.width > WIDTH - 8) origin.x = WIDTH - 8 - size.width;
            Rectangle rect = new Rectangle(origin.x, origin.y, size.width, size.height);
            overlay.setBounds(rect);
            for (int pass = 0; pass < 3; pass++) layoutTree(overlay);
            Graphics2D g = (Graphics2D) graphics.create(rect.x, rect.y, rect.width, rect.height);
            overlay.printAll(g);
            if (overlay instanceof JComponent box && find(box, JList.class) instanceof JList<?> list) paintListCells(g, box, list);
            g.dispose();
        }
        graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name + ".png").toFile());
        System.out.println(name + ": " + image.getWidth() + " x " + image.getHeight());
    }

    /** The table editor's one authored moment, reused: a shown column takes the paste tint (22%), holds 200 ms, fades 400 ms. */
    private static void tint(Graphics2D graphics, JComponent panel, JTable table, int model, String motion) {
        float alpha = switch (motion) { case "m-01-show-start" -> 0f; case "m-02-show-hold" -> 0.22f; default -> 0.09f; };
        if (alpha == 0f) return;
        int view = table.convertColumnIndexToView(model);
        Rectangle header = table.getTableHeader().getHeaderRect(view);
        Point top = SwingUtilities.convertPoint(table.getTableHeader(), header.getLocation(), panel);
        Rectangle cells = table.getCellRect(table.getRowCount() - 1, view, true);
        Point bottom = SwingUtilities.convertPoint(table, new Point(cells.x, cells.y + cells.height), panel);
        Color accent = new JBColor(new Color(0x3574F0), new Color(0x548AF7)); // ConnectionArrival.ACCENT
        graphics.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), Math.round(alpha * 255)));
        graphics.fillRect(top.x, top.y, header.width, bottom.y - top.y);
    }

    /** B: the freeze edge is a 3 px grip on the header's pinned boundary; dragging it shows where the boundary lands. */
    private static void freezeHandle(Graphics2D graphics, JComponent panel, JTable reference, boolean dragging) {
        JTableHeader header = reference.getTableHeader();
        int boundary;
        Point origin;
        if (dragging) {
            Rectangle after = header.getHeaderRect(PINNED - 1);
            origin = SwingUtilities.convertPoint(header, new Point(after.x + after.width, 0), panel);
            Rectangle start = header.getHeaderRect(0);
            Point from = SwingUtilities.convertPoint(header, new Point(start.x, 0), panel);
            JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, reference);
            Point bottom = SwingUtilities.convertPoint(scroll, new Point(0, scroll.getHeight()), panel);
            Color accent = JBUI.CurrentTheme.Focus.focusColor();
            graphics.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 28));
            graphics.fillRect(from.x, origin.y, origin.x - from.x, bottom.y - origin.y);
            graphics.setColor(accent);
            graphics.fillRect(origin.x - JBUI.scale(1), origin.y, JBUI.scale(2), bottom.y - origin.y);
            graphics.fillRoundRect(origin.x - JBUI.scale(3), origin.y + JBUI.scale(6), JBUI.scale(6), header.getHeight() - JBUI.scale(12), JBUI.scale(4), JBUI.scale(4));
            JBLabel label = new JBLabel("Pin 2 columns");
            label.setOpaque(true);
            label.setBackground(UIManager.getColor("ToolTip.background"));
            label.setForeground(UIManager.getColor("ToolTip.foreground"));
            label.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(JBUI.CurrentTheme.Tooltip.borderColor()), JBUI.Borders.empty(3, 8)));
            Dimension size = label.getPreferredSize();
            label.setBounds(origin.x + JBUI.scale(8), origin.y + header.getHeight() + JBUI.scale(8), size.width, size.height);
            label.doLayout();
            Graphics2D g = (Graphics2D) graphics.create(label.getX(), label.getY(), size.width, size.height);
            label.printAll(g); g.dispose();
            return;
        }
        Rectangle last = header.getHeaderRect(reference.getColumnCount() == NAMES.size() ? 0 : reference.getColumnCount() - 1);
        boundary = reference.getColumnCount() == NAMES.size() ? last.x : last.x + last.width;
        origin = SwingUtilities.convertPoint(header, new Point(boundary, 0), panel);
        graphics.setColor(new JBColor(0x9AA0AB, 0x6F737A));
        graphics.fillRoundRect(origin.x - JBUI.scale(2), origin.y + JBUI.scale(8), JBUI.scale(3), header.getHeight() - JBUI.scale(16), JBUI.scale(3), JBUI.scale(3));
    }

    private static void stubHint(Graphics2D graphics, JComponent panel, JTable table) {
        int view = table.convertColumnIndexToView(3);
        Rectangle rect = table.getTableHeader().getHeaderRect(view);
        Point at = SwingUtilities.convertPoint(table.getTableHeader(), new Point(rect.x + rect.width / 2, rect.y + rect.height), panel);
        JPanel tip = new JPanel(new BorderLayout(0, JBUI.scale(2)));
        tip.setBackground(UIManager.getColor("ToolTip.background"));
        tip.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(JBUI.CurrentTheme.Tooltip.borderColor()), JBUI.Borders.empty(5, 9)));
        JBLabel title = new JBLabel("phone · hidden");
        title.setForeground(UIManager.getColor("ToolTip.foreground"));
        JBLabel how = new JBLabel("Click to show · Ctrl+Shift+0 shows all 3");
        how.setForeground(JBUI.CurrentTheme.Tooltip.shortcutForeground());
        tip.add(title, BorderLayout.NORTH); tip.add(how, BorderLayout.SOUTH);
        Dimension size = tip.getPreferredSize();
        tip.setBounds(at.x - JBUI.scale(12), at.y + JBUI.scale(4), size.width, size.height);
        layoutTree(tip);
        Graphics2D g = (Graphics2D) graphics.create(tip.getX(), tip.getY(), size.width, size.height);
        tip.printAll(g); g.dispose();
    }

    private static int footerHeight(JComponent panel) { return 0; }

    private static void layoutTree(Component component) {
        if (!(component instanceof Container container)) return;
        container.doLayout();
        for (Component child : container.getComponents()) layoutTree(child);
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
