import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.model.TableMetadata;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Presentation-only concepts for roadmap T1.7 (record view for wide rows). The fixture is a synthetic, labelled
 * 14-column shop.customers (contact, address, timestamps, notes, JSON preferences, an avatar BLOB) loaded into the
 * production table editor; staged edits go through the real model. Record surfaces are platform parts painted in place.
 */
public final class TableRecordConcepts {
    private static final int WIDTH = 1100, HEIGHT = 470, SCALE = 2;
    private static final int OLIVIA = 4;
    private static final List<String> NAMES = List.of("id", "name", "email", "phone", "status", "balance", "country", "city",
            "postcode", "created_at", "updated_at", "notes", "preferences", "avatar");
    private static final List<String> TYPES = List.of("BIGINT", "VARCHAR", "VARCHAR", "VARCHAR", "VARCHAR", "DECIMAL", "CHAR",
            "VARCHAR", "VARCHAR", "TIMESTAMP", "TIMESTAMP", "TEXT", "JSON", "BLOB");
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
                    List<String> defaults = List.of("a-01-record", "b-02-compare", "c-01-expanded");
                    if (dark) { for (String name : defaults) frame(name, t); built("f-01-record", t); return; }
                    for (String name : List.of("00-baseline", "a-01-record", "a-02-filter", "a-03-edited", "a-04-new-row",
                            "b-01-one-row", "b-02-compare", "b-03-edited", "c-01-expanded", "c-02-json"))
                        frame(name, t);
                    for (String name : List.of("f-01-record", "f-02-filter", "f-03-edited", "f-04-new-row", "f-05-cell-tab")) built(name, t);
                    doubleFonts();
                    fontTwo = true;
                    for (String name : defaults) frame(name + "-font2", t);
                    built("f-01-record-font2", t);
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

    /** Synthetic demo data: 12 customers with every value kind the editor shows (NULL, long text, JSON, binary). */
    private static TableDataEditorPanel widePanel() throws Exception {
        TableMetadata meta = new TableMetadata("shop", null, "customers", "TABLE");
        int[] sqlTypes = {Types.BIGINT, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.DECIMAL, Types.CHAR, Types.VARCHAR,
                Types.VARCHAR, Types.TIMESTAMP, Types.TIMESTAMP, Types.LONGVARCHAR, Types.LONGVARCHAR, Types.BLOB};
        boolean[] nullable = {false, false, true, true, false, false, false, true, true, false, true, true, true, true};
        for (int i = 0; i < NAMES.size(); i++) {
            ColumnMetadata column = new ColumnMetadata(NAMES.get(i), TYPES.get(i), sqlTypes[i], i == 5 ? 10 : 255, i == 5 ? 2 : 0, nullable[i], i == 0, i == 0,
                    i == 4 ? "'active'" : i == 5 ? "0" : i == 9 ? "CURRENT_TIMESTAMP" : null);
            meta.addColumn(i == 4 ? column.withForeignKey(true) : column);
        }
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
                    i == 4 ? "Asked to pause the subscription while travelling; reopen in March. Prefers email over phone. Second account under olivia.r@example.org was merged into this one." : null,
                    "{\"newsletter\": " + (i % 2 == 0) + ", \"locale\": \"" + (i == 4 ? "es-MX" : "en-GB") + "\", \"theme\": \"" + (i % 3 == 0 ? "dark" : "light") + "\"}",
                    i % 3 == 0 ? new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D} : null)));
        }
        Object model = field(panel, "tableModel");
        Method load = model.getClass().getMethod("load", List.class, List.class, List.class);
        load.invoke(model, NAMES, TYPES, rows);
        Method ready = panel.getClass().getDeclaredMethod("setReadRunning", boolean.class); ready.setAccessible(true); ready.invoke(panel, false);
        JTable table = (JTable) field(panel, "dataTable");
        ((JScrollPane) table.getParent().getParent()).setColumnHeaderView(table.getTableHeader());
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] widths = {70, 150, 200, 150, 90, 90, 70, 110, 90, 160, 160, 220, 260, 140};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(JBUI.scale(widths[i]) * (fontTwo ? 2 : 1));
        ((JButton) field(panel, "nextPageBtn")).setEnabled(false);
        DatabaseUi.status((JLabel) field(panel, "statusLabel"), "12 rows · 21 ms · 14 columns", DatabaseUi.Tone.NORMAL);
        return panel;
    }

    private static void frame(String name, String theme) throws Exception {
        String step = name.replace("-font2", "");
        TableDataEditorPanel panel = widePanel();
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        JLabel status = (JLabel) field(panel, "statusLabel");
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        int recordRow = OLIVIA;
        if (step.contains("edited")) model.setValueAt("12.00", OLIVIA, 5);
        if (step.equals("a-04-new-row")) { model.addRow(); recordRow = model.getRowCount() - 1; }
        Method pending = panel.getClass().getDeclaredMethod("updatePendingChangesState"); pending.setAccessible(true); pending.invoke(panel);

        int selected = recordRow;
        Runnable select = () -> { table.changeSelection(selected, 1, false, false); table.scrollRectToVisible(table.getCellRect(selected, 0, true)); };
        Component overlay = null;
        String anchor = "right";
        switch (step) {
            case "a-01-record", "a-02-filter", "a-03-edited", "a-04-new-row" ->
                    overlay = recordPanel(model, recordRow, step.equals("a-02-filter") ? "at" : "", step.equals("a-03-edited"));
            case "b-01-one-row", "b-02-compare", "b-03-edited" -> {
                int[] rows = step.equals("b-02-compare") ? new int[]{3, 4, 5} : new int[]{OLIVIA};
                transpose(panel, model, rows, step.equals("b-03-edited"));
                DatabaseUi.status(status, (rows.length == 1 ? "Record 1005" : "3 records") + " · columns as rows · Tab returns to the grid", DatabaseUi.Tone.NORMAL);
                select = () -> { };
            }
            case "c-01-expanded", "c-02-json" -> { overlay = card(model, OLIVIA, step.equals("c-02-json")); anchor = "below"; }
            default -> { }
        }
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        table.setDefaultRenderer(Object.class, (t, value, isSelected, focus, row, column) ->
                production.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column));
        render(panel, table, select, overlay, anchor, name + "-" + theme);
    }

    /** The production build: the inspector's Record tab beside Cell, opened with the real code. */
    private static void built(String name, String theme) throws Exception {
        String step = name.replace("-font2", "");
        TableDataEditorPanel panel = widePanel();
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        int row = OLIVIA;
        if (step.equals("f-03-edited")) model.setValueAt("12.00", OLIVIA, 5);
        if (step.equals("f-04-new-row")) { model.addRow(); row = model.getRowCount() - 1; }
        Method pending = panel.getClass().getDeclaredMethod("updatePendingChangesState"); pending.setAccessible(true); pending.invoke(panel);
        panel.setSize(WIDTH, fontTwo ? HEIGHT + 200 : HEIGHT);
        table.changeSelection(row, 1, false, false);
        Method open = panel.getClass().getDeclaredMethod(step.equals("f-05-cell-tab") ? "toggleInspector" : "openRecord"); open.setAccessible(true); open.invoke(panel);
        if (step.equals("f-02-filter")) ((SearchTextField) field(field(panel, "recordPanel"), "filter")).setText("at");
        int selected = row;
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        table.setDefaultRenderer(Object.class, (t, value, isSelected, focus, r, column) ->
                production.getTableCellRendererComponent(t, value, t.isCellSelected(r, column), focus, r, column));
        render(panel, table, () -> table.scrollRectToVisible(table.getCellRect(selected, 0, true)), null, "right", name + "-" + theme);
    }

    private static String shown(Object value) {
        if (value == null) return "NULL";
        if (value instanceof byte[] bytes) return "0x" + java.util.HexFormat.of().formatHex(bytes, 0, Math.min(8, bytes.length)) + "… · " + bytes.length + " bytes";
        if (value == com.segfault03.ideadb.model.RowDefaults.Value.USE_DEFAULT) return "(Default)";
        return String.valueOf(value);
    }

    /** A: the record beside the grid, in the inspector's place: one field per line, editable, with a field filter. */
    private static JComponent recordPanel(GridTableModel model, int row, String filter, boolean edited) {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(UIManager.getColor("Panel.background"));
        shell.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLine(JBColor.border(), 0, 1, 0, 0), JBUI.Borders.empty(8, 10)));
        JPanel head = new JPanel(new BorderLayout(JBUI.scale(6), JBUI.scale(6)));
        head.setOpaque(false);
        JPanel title = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        title.setOpaque(false);
        boolean isNew = model.grid().isNew(row);
        JBLabel label = new JBLabel(isNew ? "New row" : "Record " + (row + 1) + " of " + model.getRowCount());
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        title.add(label);
        title.add(new JBLabel(AllIcons.Actions.PreviousOccurence));
        title.add(new JBLabel(AllIcons.Actions.NextOccurence));
        head.add(title, BorderLayout.WEST);
        head.add(new JBLabel(AllIcons.Actions.Close), BorderLayout.EAST);
        SearchTextField search = new SearchTextField(false);
        search.setText(filter);
        search.getTextEditor().putClientProperty("JTextField.placeholderText", "Filter fields");
        head.add(search, BorderLayout.SOUTH);
        shell.add(head, BorderLayout.NORTH);
        JPanel fields = new JPanel(new GridBagLayout());
        fields.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = JBUI.insets(3, 0, 3, 8);
        int line = 0;
        for (int column = 0; column < NAMES.size(); column++) {
            if (!filter.isEmpty() && !NAMES.get(column).contains(filter)) continue;
            Object value = model.getValueAt(row, column);
            c.gridy = line++;
            c.gridx = 0; c.weightx = 0; c.fill = GridBagConstraints.NONE;
            JPanel name = new JPanel(new GridLayout(2, 1));
            name.setOpaque(false);
            name.add(new JBLabel(NAMES.get(column)));
            JBLabel type = new JBLabel(TYPES.get(column).toLowerCase(Locale.ROOT) + (column == 0 ? " · key" : column == 4 ? " · → statuses" : ""));
            type.setForeground(UIManager.getColor("Label.disabledForeground"));
            type.setFont(type.getFont().deriveFont(type.getFont().getSize2D() - 1f));
            name.add(type);
            name.setPreferredSize(new Dimension(JBUI.scale(fontTwo ? 220 : 118), name.getPreferredSize().height));
            fields.add(name, c);
            c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
            JTextField field = new JTextField(isNew && column == 0 ? "(Auto)" : shown(value), 1);
            field.setEditable(column != 0);
            if (value == null || value == com.segfault03.ideadb.model.RowDefaults.Value.USE_DEFAULT) field.setFont(field.getFont().deriveFont(Font.ITALIC));
            boolean staged = (edited && column == 5) || (isNew && column != 0);
            if (staged) field.setBackground(isNew ? new JBColor(new Color(220, 245, 225), new Color(24, 70, 44)) : new JBColor(new Color(205, 232, 255), new Color(24, 72, 115)));
            if (column == 1 && isNew) field.setBackground(new JBColor(new Color(255, 225, 225), new Color(90, 25, 30)));
            fields.add(field, c);
        }
        c.gridy = line; c.weighty = 1; fields.add(Box.createGlue(), c);
        JScrollPane scroll = new JScrollPane(fields, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(JBUI.Borders.emptyTop(8));
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        shell.add(scroll, BorderLayout.CENTER);
        JBLabel hint = new JBLabel("Alt+Up / Alt+Down: previous / next record");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        hint.setBorder(JBUI.Borders.emptyTop(6));
        shell.add(hint, BorderLayout.SOUTH);
        return shell;
    }

    /** B: the grid itself turns: one row per column, one value column per selected record (DBeaver's record mode). */
    private static void transpose(TableDataEditorPanel panel, GridTableModel model, int[] rows, boolean edited) throws Exception {
        Object[] header = new Object[rows.length + 1];
        header[0] = "Column";
        for (int i = 0; i < rows.length; i++) header[i + 1] = String.valueOf(model.getValueAt(rows[i], 0));
        DefaultTableModel turned = new DefaultTableModel(header, 0);
        for (int column = 0; column < NAMES.size(); column++) {
            Object[] line = new Object[rows.length + 1];
            line[0] = NAMES.get(column);
            for (int i = 0; i < rows.length; i++) line[i + 1] = model.getValueAt(rows[i], column);
            turned.addRow(line);
        }
        JBTable table = new JBTable(turned);
        JTable grid = (JTable) field(panel, "dataTable");
        table.setRowHeight(grid.getRowHeight());
        table.getColumnModel().getColumn(0).setPreferredWidth(JBUI.scale(fontTwo ? 260 : 150));
        table.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) -> {
            JBLabel cell = new JBLabel(column == 0 ? String.valueOf(value) : shown(value));
            cell.setOpaque(true);
            cell.setBorder(JBUI.Borders.empty(0, 8));
            cell.setBackground(column == 0 ? grid.getTableHeader().getBackground() : t.getBackground());
            if (column == 0) cell.setFont(cell.getFont().deriveFont(Font.BOLD));
            if (value == null && column > 0) cell.setFont(cell.getFont().deriveFont(Font.ITALIC));
            if (edited && row == 5 && column == 1) cell.setBackground(new JBColor(new Color(205, 232, 255), new Color(24, 72, 115)));
            return cell;
        });
        JScrollPane scroll = (JScrollPane) field(panel, "dataScroll");
        scroll.setViewportView(table);
        scroll.setColumnHeaderView(table.getTableHeader());
        scroll.setRowHeaderView(null);
    }

    /** C: the row opens in place under itself as a card of fields in three columns; long values expand inside it. */
    private static JComponent card(GridTableModel model, int row, boolean json) {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(UIManager.getColor("EditorPane.background") != null ? UIManager.getColor("EditorPane.background") : UIManager.getColor("Panel.background"));
        shell.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border()), JBUI.Borders.empty(10, 16)));
        JPanel grid = new JPanel(new GridLayout(0, fontTwo ? 2 : 3, JBUI.scale(18), JBUI.scale(12)));
        grid.setOpaque(false);
        for (int column = 0; column < NAMES.size(); column++) {
            if (json && column == 12) continue;
            JPanel field = new JPanel(new BorderLayout());
            field.setOpaque(false);
            JBLabel name = new JBLabel(NAMES.get(column));
            name.setForeground(UIManager.getColor("Label.disabledForeground"));
            field.add(name, BorderLayout.NORTH);
            Object value = model.getValueAt(row, column);
            String text = shown(value);
            JBLabel content = new JBLabel(text.length() > 44 ? text.substring(0, 43) + "…" : text);
            if (value == null) content.setFont(content.getFont().deriveFont(Font.ITALIC));
            field.add(content, BorderLayout.CENTER);
            grid.add(field);
        }
        shell.add(grid, BorderLayout.CENTER);
        if (json) {
            JPanel pretty = new JPanel(new BorderLayout());
            pretty.setOpaque(false);
            pretty.setBorder(JBUI.Borders.emptyTop(10));
            JBLabel name = new JBLabel("preferences");
            name.setForeground(UIManager.getColor("Label.disabledForeground"));
            pretty.add(name, BorderLayout.NORTH);
            JTextArea code = new JTextArea("{\n  \"newsletter\": true,\n  \"locale\": \"es-MX\",\n  \"theme\": \"light\"\n}");
            code.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIManager.getFont("Label.font").getSize() - 1));
            code.setBorder(JBUI.Borders.empty(6, 8));
            code.setBackground(new JBColor(0xF7F8FA, 0x1E1F22));
            pretty.add(code, BorderLayout.CENTER);
            shell.add(pretty, BorderLayout.SOUTH);
        }
        return shell;
    }

    private static void render(TableDataEditorPanel panel, JTable table, Runnable select, Component overlay, String anchor, String name) throws Exception {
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
        if (overlay != null) {
            JScrollPane scroll = (JScrollPane) field(panel, "dataScroll");
            Point area = SwingUtilities.convertPoint(scroll, new Point(0, 0), panel);
            Rectangle rect;
            if (anchor.equals("right")) {
                int width = fontTwo ? 600 : 380;
                rect = new Rectangle(WIDTH - width, area.y, width, scroll.getHeight());
            } else {
                Rectangle cell = table.getCellRect(OLIVIA, 0, true);
                Point below = SwingUtilities.convertPoint(table, new Point(0, cell.y + cell.height), panel);
                overlay.setSize(scroll.getWidth(), 10);
                int height = Math.min(overlay.getPreferredSize().height, area.y + scroll.getHeight() - below.y);
                rect = new Rectangle(area.x, below.y, scroll.getWidth(), height);
            }
            overlay.setBounds(rect);
            for (int pass = 0; pass < 3; pass++) layoutTree(overlay);
            Graphics2D g = (Graphics2D) graphics.create(rect.x, rect.y, rect.width, rect.height);
            overlay.printAll(g);
            g.dispose();
        }
        graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name + ".png").toFile());
        System.out.println(name + ": " + image.getWidth() + " x " + image.getHeight());
    }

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
