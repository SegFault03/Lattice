import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.model.TableMetadata;
import com.segfault03.ideadb.model.TruncatedValue;
import com.segfault03.ideadb.ui.DatabaseUi;
import com.segfault03.ideadb.ui.TableDataEditorPanel;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.table.TableCellRenderer;
import javax.swing.text.*;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Types;
import java.util.*;
import java.util.List;
import java.util.zip.GZIPOutputStream;

/**
 * Presentation-only concepts for roadmap T1.11 (value editors: JSON, binary as hex or image, long text). The fixture is a
 * synthetic, labelled shop.customers page loaded into the production table editor. Concept A modifies the production
 * Cell tab in place; B paints a stand-in for an IDE editor tab; C paints a popup over the production grid.
 */
public final class TableValuesConcepts {
    private static final int WIDTH = 1100, HEIGHT = 600, SCALE = 2, OLIVIA = 4;
    private static final List<String> NAMES = List.of("id", "name", "email", "status", "preferences", "avatar", "attachment", "notes", "history");
    private static final List<String> TYPES = List.of("BIGINT", "VARCHAR", "VARCHAR", "VARCHAR", "JSON", "BLOB", "BLOB", "TEXT", "LONGTEXT");
    private static final int PREFS = 4, AVATAR = 5, ATTACHMENT = 6, NOTES = 7, HISTORY = 8;
    private static Path output;
    private static boolean dark, fontTwo;
    private static byte[] avatar, attachment;
    private static String json, notes, history;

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
            fixtures();
            String t = args[1];
            SwingUtilities.invokeAndWait(() -> {
                try {
                    List<String> states = List.of("01-json", "02-json-edit", "03-image", "04-hex", "05-text", "06-truncated");
                    List<String> defaults = List.of("01-json", "03-image");
                    if (args.length > 2 && args[2].equals("built")) {
                        for (String state : dark ? defaults : states) built("f-" + state, t);
                        if (!dark) { doubleFonts(); fontTwo = true; built("f-01-json-font2", t); }
                        return;
                    }
                    if (dark) {
                        for (String concept : List.of("a", "b", "c")) for (String state : defaults) frame(concept + "-" + state, t);
                        baseline("00-baseline-json", t);
                        return;
                    }
                    baseline("00-baseline-json", t); baseline("00-baseline-binary", t);
                    for (String concept : List.of("a", "b", "c")) for (String state : states) frame(concept + "-" + state, t);
                    doubleFonts();
                    fontTwo = true;
                    for (String concept : List.of("a", "b", "c")) frame(concept + "-01-json-font2", t);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static List<String> fontKeys() {
        return List.of("Label.font", "Button.font", "CheckBox.font", "ComboBox.font", "TextField.font", "TextArea.font", "TextPane.font",
                "Table.font", "TableHeader.font", "List.font", "Menu.font", "MenuItem.font", "ToggleButton.font", "TabbedPane.font", "Tree.font");
    }

    private static void doubleFonts() {
        Font base = UIManager.getFont("Label.font");
        Font doubled = new javax.swing.plaf.FontUIResource(base.getFamily(), Font.PLAIN, base.getSize() * 2);
        UIManager.put("defaultFont", doubled);
        for (String key : fontKeys()) UIManager.put(key, doubled);
    }

    /** Synthetic demo values (labelled on the sheet): a real PNG, real gzip bytes, JSON, a support log and a 3.1 Mi-char history. */
    private static void fixtures() throws Exception {
        json = "{\"newsletter\":true,\"locale\":\"es-MX\",\"theme\":\"light\",\"notifications\":{\"email\":true,\"sms\":false,"
                + "\"push\":{\"orders\":true,\"marketing\":false}},\"shipping\":{\"default_address_id\":3307,"
                + "\"instructions\":\"Leave with the concierge\"},\"tags\":[\"vip\",\"wholesale\",\"travel-paused\"],"
                + "\"last_seen_app\":\"ios-4.18.2\",\"consent_at\":\"2026-03-14T10:22:09Z\",\"discount_rate\":0.15}";
        BufferedImage image = new BufferedImage(160, 160, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(0xF2994A), 160, 160, new Color(0xB83280)));
        g.fill(new Ellipse2D.Float(0, 0, 160, 160));
        g.setColor(Color.WHITE);
        g.setFont(new Font("DejaVu Sans", Font.BOLD, 60));
        FontMetrics metrics = g.getFontMetrics();
        g.drawString("OR", (160 - metrics.stringWidth("OR")) / 2, 80 + metrics.getAscent() / 2 - 6);
        g.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        avatar = png.toByteArray();
        StringBuilder csv = new StringBuilder("order_id,placed_at,total,currency\n");
        for (int i = 0; i < 60; i++) csv.append(5000 + i * 7).append(",2026-0").append(1 + i % 9).append("-1").append(i % 9).append(",").append(20 + i * 3).append(".50,MXN\n");
        ByteArrayOutputStream zipped = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(zipped)) { gz.write(csv.toString().getBytes(StandardCharsets.UTF_8)); }
        attachment = zipped.toByteArray();
        String[] lines = {
                "2026-03-14 10:22  Signed up from the iOS app; newsletter opted in.",
                "2026-03-21 16:05  Asked whether wholesale pricing applies to mixed carts. Sent the wholesale guide.",
                "2026-04-02 09:41  First wholesale order (5012). Delivery note: leave with the concierge.",
                "2026-05-19 12:10  Reported a damaged parcel (5049). Refund issued for two items; photos on file.",
                "2026-06-30 18:47  Changed locale to es-MX. Prefers email over phone for anything about orders.",
                "2026-08-11 08:15  Asked to pause the subscription while travelling; reopen in March.",
                "2026-09-03 14:02  Second account olivia.r@example.org merged into this one; order history moved.",
                "2026-11-27 11:30  Black Friday: discount rate raised to 15% for the wholesale tier.",
        };
        StringBuilder log = new StringBuilder();
        for (int round = 0; round < 6; round++) for (String line : lines) log.append(line).append('\n').append(round % 2 == 0 ? "" : "  Follow-up: none needed.\n");
        notes = log.toString().strip();
        StringBuilder events = new StringBuilder();
        for (int i = 0; i < 80; i++) events.append("{\"event\": \"page_view\", \"at\": \"2026-11-").append(10 + i % 18).append("T0").append(i % 10).append(":1").append(i % 6)
                .append(":00Z\", \"path\": \"/catalog/").append(i % 2 == 0 ? "coffee" : "tea").append("/").append(300 + i).append("\"}\n");
        history = events.toString();
    }

    private static TableDataEditorPanel panel() throws Exception {
        TableMetadata meta = new TableMetadata("shop", null, "customers", "TABLE");
        int[] sqlTypes = {Types.BIGINT, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.LONGVARCHAR, Types.BLOB, Types.BLOB, Types.LONGVARCHAR, Types.LONGVARCHAR};
        for (int i = 0; i < NAMES.size(); i++)
            meta.addColumn(new ColumnMetadata(NAMES.get(i), TYPES.get(i), sqlTypes[i], 255, 0, i != 0 && i != 1, i == 0, i == 0, i == 3 ? "'active'" : null));
        ConnectionConfig config = (ConnectionConfig) invokeStatic(Class.forName("UiPreview"), "config", DatabaseType.MYSQL);
        TableDataEditorPanel panel = new TableDataEditorPanel(null, config, "shop", meta);
        String[] names = {"Amelia Brooks", "Liam Chen", "Sofia Patel", "Noah Williams", "Olivia Reyes", "Ethan Kim", "Isabella Rossi", "Lucas Martin",
                "Mia Thompson", "Aiden Davis", "Charlotte Wilson", "Leo Garcia"};
        List<List<Object>> rows = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            String first = names[i].split(" ")[0].toLowerCase(Locale.ROOT);
            boolean olivia = i == OLIVIA;
            rows.add(new ArrayList<>(Arrays.asList(1001L + i, names[i], first + "@example.com", olivia ? "paused" : "active",
                    olivia ? json : "{\"newsletter\":" + (i % 2 == 0) + ",\"locale\":\"en-GB\",\"theme\":\"" + (i % 3 == 0 ? "dark" : "light") + "\"}",
                    olivia || i % 3 == 0 ? avatar : null, olivia || i == 7 ? attachment : null,
                    olivia ? notes : i % 4 == 0 ? "Prefers email." : null,
                    olivia ? new TruncatedValue(history, 3_250_000L) : null)));
        }
        Object model = field(panel, "tableModel");
        Method load = model.getClass().getMethod("load", List.class, List.class, List.class);
        load.invoke(model, NAMES, TYPES, rows);
        Method ready = panel.getClass().getDeclaredMethod("setReadRunning", boolean.class); ready.setAccessible(true); ready.invoke(panel, false);
        JTable table = (JTable) field(panel, "dataTable");
        ((JScrollPane) table.getParent().getParent()).setColumnHeaderView(table.getTableHeader());
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] widths = {64, 130, 190, 80, 260, 170, 170, 220, 220};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(JBUI.scale(widths[i]) * (fontTwo ? 2 : 1));
        if (fontTwo) table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + JBUI.scale(8));
        ((JButton) field(panel, "nextPageBtn")).setEnabled(false);
        DatabaseUi.status((JLabel) field(panel, "statusLabel"), "12 rows · 18 ms · 9 columns", DatabaseUi.Tone.NORMAL);
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        table.setDefaultRenderer(Object.class, (t, value, isSelected, focus, r, column) ->
                production.getTableCellRendererComponent(t, value, t.isCellSelected(r, column), focus, r, column));
        return panel;
    }

    private static int column(String step) {
        if (step.contains("json")) return PREFS;
        if (step.contains("image")) return AVATAR;
        if (step.contains("hex")) return ATTACHMENT;
        if (step.contains("truncated")) return HISTORY;
        return NOTES;
    }

    /** The production Cell tab as built today, for the same cell. */
    private static void baseline(String name, String theme) throws Exception {
        TableDataEditorPanel panel = panel();
        JTable table = (JTable) field(panel, "dataTable");
        int col = name.contains("binary") ? AVATAR : PREFS;
        openInspector(panel, table, col);
        render(panel, table, col, null, null, name + "-" + theme);
    }

    /** The production Cell tab after T1.11, same cell and state as the concept frames. */
    private static void built(String name, String theme) throws Exception {
        String step = name.substring(2).replace("-font2", "");
        int col = column(step);
        TableDataEditorPanel panel = panel();
        JTable table = (JTable) field(panel, "dataTable");
        openInspector(panel, table, col);
        Object cell = field(panel, "cellDetails");
        ((JComponent) field(cell, "valueScroll")).setPreferredSize(new Dimension(100, JBUI.scale(step.equals("02-json-edit") || step.equals("06-truncated") ? 200 : step.equals("03-image") ? 250 : 300)));
        if (step.equals("02-json-edit")) {
            invoke(cell, "beginEdit");
            javax.swing.text.JTextComponent area = (javax.swing.text.JTextComponent) field(cell, "valueArea");
            area.setText(area.getText().replace("\"theme\": \"light\",", "\"theme\": \"light\""));
            invokeAny(cell, "recolor");
        }
        // Hover Save beside the filled Wrap toggle, to check that the two fills keep apart.
        if (step.equals("01-json")) ((AbstractButton) field(cell, "saveFile")).getModel().setRollover(true);
        render(panel, table, col, null, null, name + "-" + theme);
    }

    private static void openInspector(TableDataEditorPanel panel, JTable table, int col) throws Exception {
        panel.setSize(WIDTH, height());
        table.changeSelection(OLIVIA, col, false, false);
        invoke(panel, "toggleInspector");
        Component side = (Component) field(panel, "sidePanel");
        if (fontTwo) side.setPreferredSize(new Dimension(JBUI.scale(640), side.getPreferredSize().height));
    }

    private static int height() { return fontTwo ? HEIGHT + 260 : HEIGHT; }

    private static void frame(String name, String theme) throws Exception {
        String step = name.substring(2).replace("-font2", "");
        int col = column(step);
        TableDataEditorPanel panel = panel();
        JTable table = (JTable) field(panel, "dataTable");
        switch (name.charAt(0)) {
            case 'a' -> {
                openInspector(panel, table, col);
                conceptA(panel, step);
                render(panel, table, col, null, null, name + "-" + theme);
            }
            case 'b' -> {
                panel.setSize(WIDTH, height());
                table.changeSelection(OLIVIA, col, false, false);
                render(panel, table, col, conceptB(step), "full", name + "-" + theme);
            }
            default -> {
                panel.setSize(WIDTH, height());
                table.changeSelection(OLIVIA, col, false, false);
                render(panel, table, col, conceptC(step), "below", name + "-" + theme);
            }
        }
    }

    // ---------------------------------------------------------------- shared viewers

    private static Font mono() {
        int size = UIManager.getFont("Label.font").getSize() - 1;
        return new Font("JetBrains Mono", Font.PLAIN, size).getFamily().equals("JetBrains Mono") ? new Font("JetBrains Mono", Font.PLAIN, size)
                : new Font("DejaVu Sans Mono", Font.PLAIN, size);
    }

    private static final Color KEY = new JBColor(0x871094, 0xC77DBB), STRING = new JBColor(0x067D17, 0x6AAB73),
            NUMBER = new JBColor(0x1750EB, 0x2AACB8), KEYWORD = new JBColor(0x0033B3, 0xCF8E6D), MUTED = new JBColor(0x8C8C8C, 0x7A7E85),
            EDITOR_BG = new JBColor(0xFFFFFF, 0x1E1F22), GUTTER_FG = new JBColor(0xAEB3C2, 0x4B5059), ERROR = new JBColor(0xE55757, 0xF75464);

    static String pretty(String text) {
        StringBuilder out = new StringBuilder(); int indent = 0; boolean string = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (string) { out.append(c); if (c == '\\') out.append(text.charAt(++i)); else if (c == '"') string = false; continue; }
            switch (c) {
                case '"' -> { string = true; out.append(c); }
                case '{', '[' -> { out.append(c).append('\n'); indent++; out.append("  ".repeat(indent)); }
                case '}', ']' -> { out.append('\n'); indent--; out.append("  ".repeat(indent)).append(c); }
                case ',' -> out.append(",\n").append("  ".repeat(indent));
                case ':' -> out.append(": ");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /** Colours JSON tokens: keys, strings, numbers, true/false/null. */
    private static JTextPane jsonPane(String text, boolean editable) {
        JTextPane pane = codePane(editable);
        StyledDocument doc = pane.getStyledDocument();
        try { doc.insertString(0, text, null); } catch (BadLocationException e) { throw new IllegalStateException(e); }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                int end = i + 1;
                while (end < text.length() && text.charAt(end) != '"') { if (text.charAt(end) == '\\') end++; end++; }
                int after = end + 1; while (after < text.length() && text.charAt(after) == ' ') after++;
                boolean key = after < text.length() && text.charAt(after) == ':';
                color(doc, i, end + 1 - i, key ? KEY : STRING);
                i = end;
            } else if (Character.isDigit(c) || c == '-') {
                int end = i; while (end < text.length() && "0123456789.-eE+".indexOf(text.charAt(end)) >= 0) end++;
                color(doc, i, end - i, NUMBER); i = end - 1;
            } else if (text.startsWith("true", i) || text.startsWith("null", i)) { color(doc, i, 4, KEYWORD); i += 3; }
            else if (text.startsWith("false", i)) { color(doc, i, 5, KEYWORD); i += 4; }
        }
        return pane;
    }

    private static void color(StyledDocument doc, int start, int length, Color color) {
        SimpleAttributeSet set = new SimpleAttributeSet(); StyleConstants.setForeground(set, color);
        doc.setCharacterAttributes(start, length, set, false);
    }

    private static JTextPane codePane(boolean editable) { return codePane(editable, false); }

    private static JTextPane codePane(boolean editable, boolean wrap) {
        JTextPane pane = new JTextPane() {
            @Override public boolean getScrollableTracksViewportWidth() { return wrap || getUI().getPreferredSize(this).width <= getParent().getWidth(); }
        };
        pane.setFont(mono()); pane.setEditable(editable); pane.setBackground(EDITOR_BG); pane.setForeground(JBColor.foreground());
        pane.setBorder(JBUI.Borders.empty(8, 10)); pane.setCaretPosition(0);
        return pane;
    }

    private static JTextPane textPane(String text) {
        JTextPane pane = codePane(false, true);
        pane.setText(text);
        return pane;
    }

    /** Offset | bytes | text, {@code perRow} bytes a line, with offsets and the text column muted. */
    private static JTextPane hexPane(byte[] bytes, int perRow, int rows) {
        JTextPane pane = codePane(false);
        StyledDocument doc = pane.getStyledDocument();
        try {
            for (int row = 0; row < rows && row * perRow < bytes.length; row++) {
                int start = row * perRow;
                int offsetAt = doc.getLength();
                String offset = perRow <= 8 ? String.format("%04X ", start) : String.format("%08X  ", start);
                doc.insertString(doc.getLength(), offset, null);
                color(doc, offsetAt, offset.length(), MUTED);
                StringBuilder hex = new StringBuilder(), text = new StringBuilder();
                for (int i = 0; i < perRow; i++) {
                    if (i == perRow / 2 && perRow > 8) hex.append(' ');
                    if (start + i < bytes.length) {
                        int b = bytes[start + i] & 0xFF;
                        hex.append(String.format(perRow <= 8 ? "%02X" : "%02X ", b));
                        if (perRow <= 8 && i % 2 == 1) hex.append(' ');
                        text.append(b >= 0x20 && b < 0x7F ? (char) b : '·');
                    } else hex.append(perRow <= 8 ? (i % 2 == 1 ? "   " : "  ") : "   ");
                }
                doc.insertString(doc.getLength(), perRow <= 8 ? hex.toString() : hex + " ", null);
                int textAt = doc.getLength();
                doc.insertString(doc.getLength(), text + "\n", null);
                color(doc, textAt, text.length(), MUTED);
            }
            if (rows * perRow < bytes.length) {
                int at = doc.getLength();
                doc.insertString(at, String.format("… %,d more bytes", bytes.length - rows * perRow), null);
                color(doc, at, doc.getLength() - at, MUTED);
            }
        } catch (BadLocationException e) { throw new IllegalStateException(e); }
        return pane;
    }

    /** Line numbers painted at each logical line's first visual line of the pane, in the editor's gutter colours. */
    private static JComponent gutter(JTextPane pane, int lines) {
        return new JComponent() {
            { setFont(pane.getFont()); setOpaque(true); }
            @Override public Dimension getPreferredSize() {
                return new Dimension(getFontMetrics(getFont()).stringWidth(String.valueOf(lines)) + JBUI.scale(16), pane.getPreferredSize().height);
            }
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setColor(EDITOR_BG); g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(GUTTER_FG); g.setFont(getFont());
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                FontMetrics metrics = g.getFontMetrics();
                Element root = pane.getDocument().getDefaultRootElement();
                for (int i = 0; i < root.getElementCount(); i++) {
                    try {
                        Rectangle r = pane.modelToView2D(root.getElement(i).getStartOffset()).getBounds();
                        String number = String.valueOf(i + 1);
                        g.drawString(number, getWidth() - JBUI.scale(8) - metrics.stringWidth(number), r.y + metrics.getAscent() + (r.height - metrics.getHeight()) / 2);
                    } catch (BadLocationException ignored) { }
                }
                g.dispose();
            }
        };
    }

    /** The image on a checkerboard, fit inside the area at most 2x, with no upscaling past that. */
    private static JComponent imageView(byte[] png, int maxScale) {
        BufferedImage image;
        try { image = ImageIO.read(new java.io.ByteArrayInputStream(png)); } catch (Exception e) { throw new IllegalStateException(e); }
        return new JComponent() {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setColor(EDITOR_BG); g.fillRect(0, 0, getWidth(), getHeight());
                int pad = JBUI.scale(12);
                double scale = Math.min(maxScale, Math.min((getWidth() - 2.0 * pad) / image.getWidth(), (getHeight() - 2.0 * pad) / image.getHeight()));
                int w = (int) (image.getWidth() * scale), h = (int) (image.getHeight() * scale);
                int x = (getWidth() - w) / 2, y = (getHeight() - h) / 2, cell = JBUI.scale(8);
                Color a = new JBColor(0xFFFFFF, 0x2B2D30), b = new JBColor(0xE9EBEE, 0x393B40);
                for (int cy = 0; cy < h; cy += cell) for (int cx = 0; cx < w; cx += cell) {
                    g.setColor(((cx / cell + cy / cell) % 2 == 0) ? a : b);
                    g.fillRect(x + cx, y + cy, Math.min(cell, w - cx), Math.min(cell, h - cy));
                }
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(image, x, y, w, h, null);
                g.setColor(JBColor.border()); g.drawRect(x - 1, y - 1, w + 1, h + 1);
                g.dispose();
            }
        };
    }

    private static JBLabel muted(String text) {
        JBLabel label = new JBLabel(text);
        label.setForeground(UIManager.getColor("Label.disabledForeground") != null ? new JBColor(0x6C707E, 0x9DA0A8) : Color.GRAY);
        return label;
    }

    private static JBLabel bold(String text) {
        JBLabel label = new JBLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        return label;
    }

    private static JComponent link(String text) {
        JBLabel label = new JBLabel(text);
        label.setForeground(JBUI.CurrentTheme.Link.Foreground.ENABLED);
        return label;
    }

    private static JComponent row(int gap, Component... parts) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(gap), 0));
        row.setOpaque(false);
        for (Component part : parts) row.add(part);
        return row;
    }

    /** A wavy error underline under [from, to) of a pane, painted as a highlight. */
    private static void squiggle(JTextPane pane, int from, int to) {
        try {
            pane.getHighlighter().addHighlight(from, to, (g, p0, p1, bounds, c) -> {
                try {
                    Rectangle a = c.modelToView2D(p0).getBounds(), b = c.modelToView2D(p1).getBounds();
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setColor(ERROR); g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int y = a.y + a.height - JBUI.scale(2), step = JBUI.scale(2);
                    Path2D path = new Path2D.Float(); path.moveTo(a.x, y);
                    for (int x = a.x, i = 0; x < Math.max(b.x, a.x + JBUI.scale(8)); x += step, i++) path.lineTo(x + step, y + (i % 2 == 0 ? -step : 0));
                    g2.draw(path); g2.dispose();
                } catch (BadLocationException ignored) { }
            });
        } catch (BadLocationException e) { throw new IllegalStateException(e); }
    }

    /** The JSON with a dropped comma after "theme", as a user would mistype it; returns the error offset. */
    private static String brokenJson() { return pretty(json).replace("\"theme\": \"light\",", "\"theme\": \"light\""); }
    private static int brokenAt(String text) { return text.indexOf("\"notifications\""); }
    private static int lineOf(String text, int offset) { return (int) text.substring(0, offset).chars().filter(c -> c == '\n').count() + 1; }

    private static String size(long bytes) {
        return bytes < 1024 ? bytes + " bytes" : String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
    }

    // ---------------------------------------------------------------- A: views in the Cell tab

    /** A: the production Cell tab, with its Formatted/Raw/Wrap row replaced by views chosen from the value's content. */
    private static void conceptA(TableDataEditorPanel panel, String step) throws Exception {
        Object cell = field(panel, "cellDetails");
        JScrollPane scroll = (JScrollPane) field(cell, "valueScroll");
        JPanel tabs = (JPanel) field(cell, "tabs");
        JLabel summary = (JLabel) field(cell, "summary");
        Class<?> toggleType = Class.forName("com.segfault03.ideadb.ui.CellDetailsPanel$PresentationToggle");
        Constructor<?> make = toggleType.getDeclaredConstructor(String.class); make.setAccessible(true);
        List<String> views; String selected; JComponent view; JComponent rowHeader = null; String sum; int areaHeight = 300;
        List<Icon> tools = new ArrayList<>(List.of(AllIcons.Actions.MenuSaveall));
        switch (step) {
            case "01-json", "02-json-edit" -> {
                boolean edit = step.equals("02-json-edit");
                String text = edit ? brokenJson() : pretty(json);
                JTextPane pane = jsonPane(text, edit);
                if (edit) { int at = brokenAt(text); squiggle(pane, at, at + 15); pane.setCaretPosition(at - 1); }
                view = pane; rowHeader = gutter(pane, (int) text.lines().count());
                views = List.of("JSON", "Text"); selected = "JSON";
                sum = edit ? "JSON · editing" : "JSON · " + json.length() + " chars";
                tools = new ArrayList<>(List.of(AllIcons.Actions.ReformatCode, AllIcons.Actions.MenuSaveall));
                if (edit) { invoke(cell, "beginEdit"); areaHeight = 200; }
            }
            case "03-image" -> {
                view = imageView(avatar, 2); views = List.of("Image", "Hex"); selected = "Image"; areaHeight = 250;
                sum = "PNG · 160 × 160 · " + size(avatar.length);
                tools = new ArrayList<>(List.of(AllIcons.Actions.Upload, AllIcons.Actions.MenuSaveall));
            }
            case "04-hex" -> {
                JTextPane pane = hexPane(attachment, 8, 22);
                pane.setBorder(JBUI.Borders.empty(8, 6));
                view = pane; views = List.of("Hex", "Text"); selected = "Hex";
                sum = "gzip data · " + String.format("%,d", attachment.length) + " bytes";
                tools = new ArrayList<>(List.of(AllIcons.Actions.Upload, AllIcons.Actions.MenuSaveall));
            }
            case "05-text" -> {
                view = textPane(notes);
                views = List.of(); selected = "";
                sum = String.format("%,d chars · %d lines", notes.length(), notes.lines().count());
            }
            default -> {
                view = textPane(history.substring(0, 2400)); views = List.of(); selected = ""; areaHeight = 220;
                sum = "3.1 Mi chars · first 1 Mi loaded";
            }
        }
        tabs.removeAll();
        for (String name : views) {
            JToggleButton toggle = (JToggleButton) make.newInstance(name);
            toggle.setSelected(name.equals(selected));
            invokeAny(cell, "styleTextToggle", toggle); invokeAny(cell, "refreshTextToggle", toggle); pad(toggle);
            tabs.add(toggle);
        }
        JToggleButton wrap = (JToggleButton) make.newInstance("Wrap");
        wrap.setSelected(step.equals("05-text") || step.equals("06-truncated"));
        invokeAny(cell, "styleTextToggle", wrap); invokeAny(cell, "refreshTextToggle", wrap); pad(wrap);
        if (!step.equals("03-image") && !step.equals("04-hex")) tabs.add(wrap);
        for (Icon icon : tools) { JBLabel tool = new JBLabel(icon); tool.setBorder(JBUI.Borders.empty(4)); tabs.add(tool); }
        tabs.setVisible(true);
        summary.setText(fontTwo ? sum : sum + "   ");
        scroll.setViewportView(view);
        scroll.setRowHeaderView(rowHeader);
        scroll.setPreferredSize(new Dimension(100, JBUI.scale(areaHeight) * (fontTwo ? 2 : 1) / (fontTwo ? 1 : 1)));
        if (step.equals("02-json-edit")) {
            String text = brokenJson();
            JComponent validation = (JComponent) field(cell, "validation");
            invokeAny(validation, "setText", "Not valid JSON · line " + lineOf(text, brokenAt(text)) + ": expected , or } before \"notifications\". Fix it to stage.");
            invokeAny(validation, "setIcon", AllIcons.General.Error);
            validation.setForeground(ERROR);
            validation.setVisible(true);
            ((JButton) field(cell, "apply")).setEnabled(false);
            JButton format = (JButton) field(cell, "edit");
            format.setText("Format"); format.setIcon(AllIcons.Actions.ReformatCode); format.setVisible(true); format.setEnabled(false);
        }
        if (step.equals("06-truncated")) {
            JComponent validation = (JComponent) field(cell, "validation");
            invokeAny(validation, "setText", "Showing the first 1 Mi of 3.1 Mi chars, read-only. Save Full Value to File… writes all of it.");
            invokeAny(validation, "setIcon", AllIcons.General.Information);
            validation.setForeground(JBColor.foreground());
            validation.setVisible(true);
        }
    }

    /** Headless 2x text paints wider than it measures (DESIGN.md known gap); pad concept-only labels so they do not clip. */
    private static void pad(JComponent component) {
        Dimension size = component.getPreferredSize();
        component.setPreferredSize(new Dimension(size.width + JBUI.scale(fontTwo ? 28 : 14), size.height));
    }

    // ---------------------------------------------------------------- B: value in an IDE editor tab

    /** B: the value opens as an editor tab next to the table (stand-in painting of the IDE editor, tab strip and banner). */
    private static JComponent conceptB(String step) {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(EDITOR_BG);
        String col = NAMES.get(column(step));
        String ext = step.contains("json") ? ".json" : step.contains("image") ? ".png" : step.contains("hex") ? ".bin" : ".txt";
        Icon fileIcon = step.contains("json") ? AllIcons.FileTypes.Json : step.contains("image") ? AllIcons.FileTypes.Image
                : step.contains("hex") ? AllIcons.FileTypes.Archive : AllIcons.FileTypes.Text;
        JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        strip.setBackground(UIManager.getColor("Panel.background"));
        strip.setBorder(JBUI.Borders.customLineBottom(JBColor.border()));
        strip.add(tab(com.segfault03.ideadb.ui.Icons.TABLE, "customers", false));
        strip.add(tab(fileIcon, "customers." + col + " · 1005" + ext, true));
        JPanel top = new JPanel(new BorderLayout());
        top.add(strip, BorderLayout.NORTH);
        JPanel banner = new JPanel(new BorderLayout());
        banner.setBackground(new JBColor(0xEDF3FF, 0x25324D));
        banner.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(7, 12)));
        boolean edit = step.equals("02-json-edit"), truncated = step.equals("06-truncated");
        String message = truncated ? "customers.history, id = 1005 · first 1 Mi of 3.1 Mi chars · read-only"
                : edit ? "customers.preferences, id = 1005 · 1 JSON error · fix it to stage"
                : "customers." + col + ", id = 1005 · staged in the table; Commit saves";
        JBLabel text = new JBLabel(message, truncated ? AllIcons.General.Information : edit ? AllIcons.General.Error : AllIcons.General.Information, SwingConstants.LEFT);
        pad(text);
        banner.add(text, BorderLayout.WEST);
        JComponent actions = truncated ? row(14, link("Save Full Value to File…"), link("Back to Table"))
                : step.contains("image") || step.contains("hex") ? row(14, link("Replace from File…"), link("Save to File…"), link("Back to Table"))
                : row(14, edit ? muted("Stage Change") : link("Stage Change"), link("Discard"), link("Back to Table"));
        banner.add(actions, BorderLayout.EAST);
        top.add(banner, BorderLayout.SOUTH);
        shell.add(top, BorderLayout.NORTH);
        JComponent body; JComponent header = null; String status;
        switch (step) {
            case "01-json", "02-json-edit" -> {
                String content = edit ? brokenJson() : pretty(json);
                JTextPane pane = jsonPane(content, edit);
                if (edit) { int at = brokenAt(content); squiggle(pane, at, at + 15); }
                body = pane; header = gutter(pane, (int) content.lines().count());
                status = edit ? "JSON · 1 error · " + lineOf(content, brokenAt(content)) + ":3" : "JSON · UTF-8 · Ctrl+Alt+L reformats";
            }
            case "03-image" -> { body = imageView(avatar, 2); status = "160×160 PNG (32-bit color) " + size(avatar.length); }
            case "04-hex" -> { body = hexPane(attachment, 16, 26); status = "gzip data · " + String.format("%,d", attachment.length) + " bytes · offset 00000000"; }
            case "05-text" -> { JTextPane pane = textPane(notes); body = pane; header = gutter(pane, (int) notes.lines().count()); status = "Plain text · soft-wrap on · " + String.format("%,d", notes.length()) + " chars"; }
            default -> { JTextPane pane = textPane(history.substring(0, 3600)); body = pane; header = gutter(pane, 40); status = "Plain text · read-only · 3.1 Mi chars"; }
        }
        JScrollPane scroll = new JScrollPane(body);
        scroll.setBorder(JBUI.Borders.empty());
        if (header != null) scroll.setRowHeaderView(header);
        shell.add(scroll, BorderLayout.CENTER);
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(UIManager.getColor("Panel.background"));
        bar.setBorder(BorderFactory.createCompoundBorder(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(4, 12)));
        JBLabel standIn = muted("Stand-in painting of an IDE editor tab"), state = muted(status);
        pad(standIn); pad(state);
        bar.add(standIn, BorderLayout.WEST);
        bar.add(state, BorderLayout.EAST);
        shell.add(bar, BorderLayout.SOUTH);
        return shell;
    }

    private static JComponent tab(Icon icon, String text, boolean selected) {
        JBLabel label = new JBLabel(text, icon, SwingConstants.LEFT);
        label.setIconTextGap(JBUI.scale(6));
        label.setBorder(BorderFactory.createCompoundBorder(
                selected ? JBUI.Borders.customLineBottom(JBUI.CurrentTheme.Focus.focusColor()) : JBUI.Borders.empty(0, 0, 1, 0),
                JBUI.Borders.empty(7, 12, 6, 12)));
        if (selected) { label.setOpaque(true); label.setBackground(EDITOR_BG); }
        return label;
    }

    // ---------------------------------------------------------------- C: quick look popup

    /** C: a large popup under the cell (Space-free: Ctrl+Shift+Enter or a click on the cell's type glyph); Esc closes. */
    private static JComponent conceptC(String step) {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(UIManager.getColor("Panel.background"));
        shell.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new JBColor(0xC9CCD6, 0x43454A)), JBUI.Borders.empty(10, 12)));
        String col = NAMES.get(column(step));
        boolean edit = step.equals("02-json-edit");
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        String meta = switch (step) {
            case "01-json", "02-json-edit" -> "JSON · " + json.length() + " chars";
            case "03-image" -> "PNG · 160 × 160 · " + size(avatar.length);
            case "04-hex" -> "gzip data · " + String.format("%,d", attachment.length) + " bytes";
            case "05-text" -> String.format("%,d chars · %d lines", notes.length(), notes.lines().count());
            default -> "3.1 Mi chars · first 1 Mi loaded · read-only";
        };
        JBLabel metaLabel = muted("Olivia Reyes · id 1005 · " + meta); pad(metaLabel);
        head.add(row(8, bold(col), metaLabel), BorderLayout.WEST);
        List<String> views = step.contains("json") ? List.of(edit ? "Text" : "Tree", edit ? "Tree" : "Text")
                : step.contains("image") ? List.of("Image", "Hex") : step.contains("hex") ? List.of("Hex", "Text") : List.of("Text");
        JPanel seg = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0));
        seg.setOpaque(false);
        List<String> order = step.contains("json") ? List.of("Tree", "Text") : views;
        for (String view : order) {
            JBLabel label = new JBLabel(view);
            label.setBorder(JBUI.Borders.empty(3, 10));
            if (view.equals(views.get(0))) { label.setOpaque(true); label.setBackground(new JBColor(0xDFE1E5, 0x43454A)); }
            seg.add(label);
        }
        JBLabel close = new JBLabel(AllIcons.Actions.Close); close.setBorder(JBUI.Borders.emptyLeft(10)); seg.add(close);
        head.add(seg, BorderLayout.EAST);
        head.setBorder(JBUI.Borders.emptyBottom(8));
        shell.add(head, BorderLayout.NORTH);
        JComponent body; JComponent gutterView = null;
        switch (step) {
            case "01-json" -> body = jsonTree();
            case "02-json-edit" -> {
                String content = brokenJson(); JTextPane pane = jsonPane(content, true);
                int at = brokenAt(content); squiggle(pane, at, at + 15);
                body = pane; gutterView = gutter(pane, (int) content.lines().count());
            }
            case "03-image" -> body = imageView(avatar, 2);
            case "04-hex" -> body = hexPane(attachment, 16, 18);
            case "05-text" -> body = textPane(notes);
            default -> body = textPane(history.substring(0, 2400));
        }
        JScrollPane scroll = new JScrollPane(body);
        scroll.getViewport().setBackground(EDITOR_BG);
        scroll.setBorder(BorderFactory.createLineBorder(JBColor.border()));
        if (gutterView != null) scroll.setRowHeaderView(gutterView);
        shell.add(scroll, BorderLayout.CENTER);
        JPanel foot = new JPanel(new BorderLayout());
        foot.setOpaque(false);
        foot.setBorder(JBUI.Borders.emptyTop(8));
        JComponent left = edit ? row(6, new JBLabel(AllIcons.General.Error), new JBLabel("Line " + lineOf(brokenJson(), brokenAt(brokenJson())) + ": expected , or }"))
                : step.equals("06-truncated") ? row(6, new JBLabel(AllIcons.General.Information), muted("Read-only preview of a value past the 1 Mi-char load limit"))
                : step.contains("json") ? muted("Esc closes · Ctrl+Enter stages") : muted("Esc closes");
        foot.add(left, BorderLayout.WEST);
        JComponent right = step.contains("json") ? row(8, button("Pretty", false), button("Minify", false), button("Stage", edit ? null : Boolean.TRUE))
                : step.contains("image") || step.contains("hex") ? row(8, button("Replace from File…", false), button("Save to File…", false))
                : step.equals("06-truncated") ? row(8, button("Save Full Value to File…", false)) : row(8, button("Edit", false));
        foot.add(right, BorderLayout.EAST);
        shell.add(foot, BorderLayout.SOUTH);
        return shell;
    }

    /** primary: TRUE = default button, null = disabled. */
    private static JButton button(String text, Boolean primary) {
        JButton button = new JButton(text);
        if (primary == null) button.setEnabled(false);
        else if (primary) button.putClientProperty("JButton.buttonType", "default");
        if (Boolean.TRUE.equals(primary)) button.setDefaultCapable(true);
        return button;
    }

    private static JComponent jsonTree() {
        javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("{ } object · 10 keys");
        String[][] flat = {{"newsletter", "true"}, {"locale", "\"es-MX\""}, {"theme", "\"light\""}};
        for (String[] kv : flat) root.add(new javax.swing.tree.DefaultMutableTreeNode(kv[0] + " : " + kv[1]));
        javax.swing.tree.DefaultMutableTreeNode notif = new javax.swing.tree.DefaultMutableTreeNode("notifications : { } 3 keys");
        notif.add(new javax.swing.tree.DefaultMutableTreeNode("email : true"));
        notif.add(new javax.swing.tree.DefaultMutableTreeNode("sms : false"));
        javax.swing.tree.DefaultMutableTreeNode push = new javax.swing.tree.DefaultMutableTreeNode("push : { } 2 keys");
        push.add(new javax.swing.tree.DefaultMutableTreeNode("orders : true"));
        push.add(new javax.swing.tree.DefaultMutableTreeNode("marketing : false"));
        notif.add(push); root.add(notif);
        javax.swing.tree.DefaultMutableTreeNode ship = new javax.swing.tree.DefaultMutableTreeNode("shipping : { } 2 keys");
        ship.add(new javax.swing.tree.DefaultMutableTreeNode("default_address_id : 3307"));
        ship.add(new javax.swing.tree.DefaultMutableTreeNode("instructions : \"Leave with the concierge\""));
        root.add(ship);
        javax.swing.tree.DefaultMutableTreeNode tags = new javax.swing.tree.DefaultMutableTreeNode("tags : [ ] 3 items");
        for (String tag : List.of("0 : \"vip\"", "1 : \"wholesale\"", "2 : \"travel-paused\"")) tags.add(new javax.swing.tree.DefaultMutableTreeNode(tag));
        root.add(tags);
        root.add(new javax.swing.tree.DefaultMutableTreeNode("last_seen_app : \"ios-4.18.2\""));
        root.add(new javax.swing.tree.DefaultMutableTreeNode("consent_at : \"2026-03-14T10:22:09Z\""));
        root.add(new javax.swing.tree.DefaultMutableTreeNode("discount_rate : 0.15"));
        com.intellij.ui.treeStructure.Tree tree = new com.intellij.ui.treeStructure.Tree(root);
        tree.setBackground(EDITOR_BG);
        tree.setCellRenderer(new com.intellij.ui.ColoredTreeCellRenderer() {
            @Override public void customizeCellRenderer(JTree t, Object value, boolean sel, boolean expanded, boolean leaf, int row, boolean focus) {
                String text = String.valueOf(value);
                int split = text.indexOf(" : ");
                if (split < 0) { append(text, com.intellij.ui.SimpleTextAttributes.GRAYED_ATTRIBUTES); return; }
                append(text.substring(0, split), new com.intellij.ui.SimpleTextAttributes(com.intellij.ui.SimpleTextAttributes.STYLE_PLAIN, KEY));
                append("  ");
                String v = text.substring(split + 3);
                Color c = v.startsWith("\"") ? STRING : v.startsWith("{") || v.startsWith("[") ? MUTED : Character.isDigit(v.charAt(0)) ? NUMBER : KEYWORD;
                append(v, new com.intellij.ui.SimpleTextAttributes(com.intellij.ui.SimpleTextAttributes.STYLE_PLAIN, c));
                setFont(mono()); setOpaque(false);
            }
        });
        for (int i = 0; i < tree.getRowCount(); i++) tree.expandRow(i);
        tree.setBorder(JBUI.Borders.empty(6));
        return tree;
    }

    // ---------------------------------------------------------------- render

    private static void render(TableDataEditorPanel panel, JTable table, int col, JComponent overlay, String anchor, String name) throws Exception {
        Class<?> preview = Class.forName("UiPreview");
        panel.setSize(WIDTH, height());
        invokeStatic(preview, "updateToolbars", (Container) panel);
        for (int pass = 0; pass < 4; pass++) invokeStatic(preview, "layout", (Container) panel);
        table.scrollRectToVisible(table.getCellRect(OLIVIA, col, true));
        for (int pass = 0; pass < 2; pass++) invokeStatic(preview, "layout", (Container) panel);
        BufferedImage image = new BufferedImage(WIDTH * SCALE, panel.getHeight() * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        panel.printAll(graphics);
        if (overlay != null) {
            Rectangle rect;
            if (anchor.equals("full")) rect = new Rectangle(0, 0, WIDTH, panel.getHeight());
            else {
                Rectangle cell = table.getCellRect(OLIVIA, col, true);
                Point below = SwingUtilities.convertPoint(table, new Point(cell.x, cell.y + cell.height), panel);
                int width = fontTwo ? 1000 : 700, height = fontTwo ? 560 : 380;
                int x = Math.max(12, Math.min(below.x, WIDTH - width - 12));
                rect = new Rectangle(x, below.y + 2, width, Math.min(height, panel.getHeight() - below.y - 40));
                Graphics2D shadow = (Graphics2D) graphics.create();
                shadow.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                for (int i = 8; i > 0; i--) {
                    shadow.setColor(new Color(0, 0, 0, dark ? 14 : 7));
                    shadow.fillRoundRect(rect.x - i, rect.y - i + 4, rect.width + 2 * i, rect.height + 2 * i, 12 + i, 12 + i);
                }
                shadow.dispose();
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

    private static void invoke(Object target, String name) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name); method.setAccessible(true); method.invoke(target);
    }

    private static Object invokeAny(Object target, String name, Object... args) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass())
            for (Method method : type.getDeclaredMethods())
                if (method.getName().equals(name) && method.getParameterCount() == args.length
                        && (args.length == 0 || method.getParameterTypes()[0].isInstance(args[0]))) {
                    method.setAccessible(true); return method.invoke(Modifier.isStatic(method.getModifiers()) ? null : target, args);
                }
        throw new NoSuchMethodException(name);
    }

    private static Object invokeStatic(Class<?> type, String name, Object... args) throws Exception {
        for (Method method : type.getDeclaredMethods())
            if (method.getName().equals(name) && method.getParameterCount() == args.length) { method.setAccessible(true); return method.invoke(null, args); }
        throw new NoSuchMethodException(name);
    }
}
