import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.ui.JBColor;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.view.SqlSwingHighlighter;
import com.segfault03.ideadb.ui.DatabaseUi;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Concept frames for roadmap T2.10 (SQL formatting). The formatted text is the output of the prototype {@link SqlLayout};
 * the panes are colored by the plugin's own SQL highlighter. The settings page is assembled from Swing parts.
 */
public final class SqlFormattingConcepts {
    private static final int SCALE = 2;
    private static final String CODE_SAMPLE = "class OrderRepository {\n    ResultSet open(Connection c) throws SQLException {\n        String sql = \"\"\"\n%s\n            \"\"\";\n"
            + "        c.prepareStatement(\"%s\");\n        return c.prepareStatement(sql).executeQuery();\n    }\n}\n";
    private static final String BLOCK = "select o.id,o.total,c.name from orders o join customers c on c.id=o.customer_id\nwhere o.status=? and o.placed_at>? order by o.placed_at desc";
    private static final String ONE_LINE = "select id,name from customers where id=?";
    private static Path output, here;
    private static boolean dark;
    private static float zoom = 1;

    public static void main(String[] args) throws Exception {
        try {
            output = Path.of(args[0]);
            Files.createDirectories(output);
            dark = args[1].equals("dark");
            here = Path.of(args[2]);
            Method init = UiPreview.class.getDeclaredMethod("initializePreviewApplication");
            init.setAccessible(true);
            init.invoke(null);
            UIManager.setLookAndFeel(dark ? new FlatDarculaLaf() : new FlatIntelliJLaf());
            JBColor.setDark(dark);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    String sample = Files.readString(here.resolve("sample.sql")), mixed = Files.readString(here.resolve("mixed.sql"));
                    paint(code(sample, true), "before-file");
                    if (!dark) { paint(java(BLOCK, ONE_LINE), "before-strings"); paint(code(mixed, true), "before-mixed"); }
                    for (SqlLayout.Style style : SqlLayout.Style.values()) {
                        String id = switch (style) { case CLAUSES -> "a"; case RIVER -> "b"; case KEEP -> "c"; };
                        paint(code(format(sample, style), true), id + "-file");
                        paint(settings(style), id + "-settings");
                        if (dark) continue;
                        paint(java(format(BLOCK, style), format(ONE_LINE, style)), id + "-strings");
                        paint(code(format(mixed, style), true), id + "-mixed");
                    }
                    if (dark) return;
                    zoom = 2;
                    Font base = UIManager.getFont("Label.font");
                    for (String key : List.of("Label.font", "ComboBox.font", "Spinner.font", "TextField.font", "CheckBox.font", "defaultFont")) UIManager.put(key, new javax.swing.plaf.FontUIResource(base.deriveFont(base.getSize2D() * 2)));
                    for (SqlLayout.Style style : SqlLayout.Style.values()) paint(settings(style), "abc".charAt(style.ordinal()) + "-settings-font2");
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static String format(String sql, SqlLayout.Style style) {
        return SqlLayout.format(sql, SqlDialects.POSTGRESQL, style, style == SqlLayout.Style.KEEP ? SqlLayout.Case.AS_WRITTEN : SqlLayout.Case.UPPER, 4, 80);
    }

    private static Color paper() { return new JBColor(0xFFFFFF, 0x1E1F22); }
    private static Font mono() { return new Font("JetBrains Mono", Font.PLAIN, Math.round(13 * zoom)); }

    private static JTextPane pane(String text) {
        JTextPane pane = new JTextPane();
        pane.setText(text);
        pane.setFont(mono());
        pane.setBackground(paper());
        pane.setForeground(new JBColor(0x080808, 0xBCBEC4));
        pane.setBorder(new EmptyBorder(8, 10, 10, 14));
        return pane;
    }

    /** SQL with a line-number gutter. */
    private static JComponent code(String sql, boolean numbers) {
        JTextPane pane = pane(sql.stripTrailing());
        SqlSwingHighlighter.apply(pane, SqlDialects.POSTGRESQL);
        return numbered(pane);
    }

    private static JComponent numbered(JTextPane pane) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(paper());
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i <= pane.getText().lines().count(); i++) lines.append(i == 1 ? "" : "\n").append(String.format("%3d", i));
        JTextPane gutter = pane(lines.toString());
        gutter.setForeground(new JBColor(0xAEB3C2, 0x4B5059));
        SqlSwingHighlighter.clear(gutter);
        panel.add(gutter, BorderLayout.WEST);
        panel.add(pane);
        return panel;
    }

    /** The two SQL strings of a Java method; the SQL keeps the plugin's colors, the Java around it gets the IDE defaults. */
    private static JComponent java(String block, String line) throws Exception {
        String text = String.format(CODE_SAMPLE.replace("%s", "%s"), block.indent(12).stripTrailing(), line);
        JTextPane pane = pane(text.stripTrailing());
        SqlSwingHighlighter.clear(pane);
        StyledDocument document = pane.getStyledDocument();
        SimpleAttributeSet keyword = new SimpleAttributeSet(), string = new SimpleAttributeSet();
        StyleConstants.setForeground(keyword, new JBColor(0x0033B3, 0xCF8E6D));
        StyleConstants.setForeground(string, new JBColor(0x067D17, 0x6AAB73));
        Matcher words = Pattern.compile("\\b(class|throws|return)\\b").matcher(text);
        while (words.find()) document.setCharacterAttributes(words.start(), words.end() - words.start(), keyword, false);
        for (String sql : List.of(block.indent(12).stripTrailing(), line)) {
            int at = text.indexOf(sql);
            JTextPane colored = pane(sql);
            SqlSwingHighlighter.apply(colored, SqlDialects.POSTGRESQL);
            document.setCharacterAttributes(at - (sql.equals(line) ? 1 : 0), sql.length() + (sql.equals(line) ? 2 : 0), string, false);
            for (int i = 0; i < sql.length(); i++) document.setCharacterAttributes(at + i, 1, colored.getStyledDocument().getCharacterElement(i).getAttributes(), true);
        }
        for (int at = text.indexOf("\"\"\""); at >= 0; at = text.indexOf("\"\"\"", at + 3)) document.setCharacterAttributes(at, 3, string, false);
        return numbered(pane);
    }

    /** Settings | Editor | Code Style | Lattice SQL: the options at the left, the live preview at the right. */
    private static JComponent settings(SqlLayout.Style style) {
        JPanel page = new JPanel(new BorderLayout(0, 12));
        page.setBorder(new EmptyBorder(14, 16, 16, 16));
        JLabel path = new JLabel("Editor  ›  Code Style  ›  Lattice SQL");
        path.setFont(path.getFont().deriveFont(Font.BOLD));
        page.add(path, BorderLayout.NORTH);
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0; c.insets = new Insets(0, 0, 10, 10); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
        row(form, c, "Keyword case:", combo(style == SqlLayout.Style.KEEP ? "As written" : "UPPER CASE", "lower case"));
        row(form, c, "Indent:", spinner(4));
        if (style != SqlLayout.Style.KEEP) {
            row(form, c, "Line width:", spinner(80));
            c.gridwidth = 2; c.gridx = 0;
            JCheckBox keep = new JCheckBox("Keep one-line statements that fit", true);
            form.add(keep, c); c.gridy++;
        }
        c.gridwidth = 2; c.gridx = 0; c.weighty = 1; c.fill = GridBagConstraints.BOTH;
        JLabel note = new JLabel(style == SqlLayout.Style.KEEP ? "<html>Line breaks stay where you put them.</html>" : "<html>Applies to .sql files, the console and SQL strings.</html>");
        note.setForeground(DatabaseUi.SECONDARY_TEXT);
        note.setVerticalAlignment(SwingConstants.TOP);
        form.add(note, c);
        page.add(form, BorderLayout.WEST);
        String sql = "select o.id,o.placed_at,c.name,c.email,sum(i.price) as total from orders o\njoin customers c on c.id=o.customer_id join order_items i on i.order_id=o.id\nwhere o.status='open' and c.country in ('DE','AT')\ngroup by o.id,o.placed_at,c.name,c.email order by total desc;";
        JComponent preview = code(format(sql, style), false);
        preview.setBorder(BorderFactory.createLineBorder(new JBColor(0xC9CCD6, 0x43454A)));
        page.add(preview);
        ((BorderLayout) page.getLayout()).setHgap(20);
        return page;
    }

    private static void row(JPanel form, GridBagConstraints c, String label, JComponent field) {
        c.gridx = 0; form.add(new JLabel(label), c);
        c.gridx = 1; form.add(field, c);
        c.gridy++;
    }
    private static JComponent combo(String... values) { return new JComboBox<>(values); }
    private static JComponent spinner(int value) { return new JSpinner(new SpinnerNumberModel(value, 1, 200, 1)); }

    private static void paint(JComponent component, String name) throws Exception {
        Dimension size = component.getPreferredSize();
        size.width = Math.max(size.width + 12, Math.round(860 * Math.min(zoom, 1.5f)));
        component.setSize(size);
        lay(component);
        BufferedImage image = new BufferedImage(size.width * SCALE, size.height * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        component.printAll(graphics);
        graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name + (dark ? "-dark" : "") + ".png").toFile());
    }

    private static void lay(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container inner) lay(inner);
    }
}
