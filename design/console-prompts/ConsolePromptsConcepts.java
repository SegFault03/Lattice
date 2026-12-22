import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.sql.run.*;
import com.segfault03.ideadb.sql.view.SqlSwingHighlighter;
import com.segfault03.ideadb.ui.*;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Concepts for roadmap T2.14 (warn before UPDATE or DELETE without WHERE) and the parameter card of T2.15, on the
 * preview harness's console. A and the parameter card are painted by production code; B and C are inert Swing parts.
 */
public final class ConsolePromptsConcepts {
    private static final int SCALE = 2;
    private static final String ONE = "-- Close last year's accounts\nUPDATE customers\nSET status = 'closed'";
    private static final String SCRIPT = "SELECT id, name FROM customers WHERE status = 'closed';\n\nUPDATE customers SET status = 'closed';\n\nDELETE FROM customers;";
    private static Path output;
    private static boolean dark, fontTwo;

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
                    for (String name : List.of("a-one", "b-one", "c-one", "p-one")) frame(name);
                    if (dark) return;
                    for (String name : List.of("a-script", "a-narrow", "b-script", "b-narrow", "c-script", "c-narrow", "p-script", "p-mixed")) frame(name);
                    Font base = UIManager.getFont("Label.font");
                    fonts(new javax.swing.plaf.FontUIResource(base.getFamily(), Font.PLAIN, base.getSize() * 2));
                    fontTwo = true;
                    for (String name : List.of("a-one", "b-one", "c-one", "p-one")) frame(name);
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    private static void fonts(Font font) {
        UIManager.put("defaultFont", font);
        for (String key : List.of("Label.font", "Button.font", "CheckBox.font", "ComboBox.font", "TextField.font", "TextArea.font", "TextPane.font",
                "Table.font", "TableHeader.font", "List.font", "Menu.font", "MenuItem.font", "ToggleButton.font", "TabbedPane.font", "Tree.font"))
            UIManager.put(key, font);
    }

    private static void frame(String name) throws Exception {
        char concept = name.charAt(0);
        String state = name.substring(2);
        int width = fontTwo ? 1400 : state.equals("narrow") ? 520 : 900, height = fontTwo ? 900 : 560;
        String sql = concept == 'p' ? switch (state) {
            case "script" -> "UPDATE customers SET status = :status WHERE id = :id;\n\nSELECT id, name FROM customers;\n\nSELECT * FROM customers WHERE status = :status AND balance > :minimum;";
            case "mixed" -> "SELECT id, name FROM customers\nWHERE status = :status AND balance > ?";
            default -> "SELECT id, name, balance\nFROM customers\nWHERE status = :status AND balance > :minimum";
        } : state.equals("script") ? SCRIPT : ONE;
        SqlQueryConsolePanel panel = UiPreview.console();
        panel.setSqlText(sql);
        UiPreview.withSchemaColors(panel);
        panel.setSize(width, height);
        if (concept == 'a' || state.equals("mixed")) call(panel, "executeCurrentSql"); // production: it stops at the banner
        prepare(panel);
        ConnectionConfig config = (ConnectionConfig) UiPreview.field(panel, "config");
        JComponent area = (JComponent) UiPreview.field(panel, "editorArea");
        Point text = SwingUtilities.convertPoint(area, new Point(0, 0), panel);
        JComponent over = null;
        Point at = null;
        if (concept == 'b') {
            over = dialog(sql, state.equals("script"));
            at = null;
        } else if (concept == 'c') {
            over = card(sql, config);
            at = new Point(text.x + 4, text.y + 6);
        } else if (concept == 'p' && !state.equals("mixed")) {
            SqlParameterForm form = SqlConsoleParameters.of(sql, config).form(Map.of(":status", new SqlParameterValue(SqlParameterValue.Type.RAW, "'active'"),
                    ":id", new SqlParameterValue(SqlParameterValue.Type.RAW, "1004")));
            // The preview application has only the light editor scheme.
            if (dark) form.setBackground(JBColor.PanelBackground);
            over = shell(form);
            at = new Point(text.x + 4, Math.max(8, text.y - 26));
        }
        paint(panel, width, height, over, at, name + (fontTwo ? "-font2" : ""));
    }

    private static String message(String sql) {
        var profile = com.segfault03.ideadb.sql.dialect.SqlDialects.MYSQL;
        return SqlMissingWhere.message(SqlMissingWhere.find(sql, profile), sql, 1, sql.equals(SCRIPT));
    }

    /** B: the confirmation dialog other clients show. */
    private static JComponent dialog(String sql, boolean script) {
        JPanel body = new JPanel(new BorderLayout(JBUI.scale(12), JBUI.scale(12)));
        body.setBorder(JBUI.Borders.empty(16));
        JLabel icon = new JBLabel(AllIcons.General.WarningDialog);
        icon.setVerticalAlignment(SwingConstants.TOP);
        body.add(icon, BorderLayout.WEST);
        JPanel lines = new JPanel();
        lines.setOpaque(false);
        lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
        JLabel title = new JBLabel(script ? "Run 2 statements without WHERE?" : "Run UPDATE without WHERE?");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        JLabel detail = new JBLabel("<html><div style='width:" + (fontTwo ? 520 : 280) + "px'>" + message(sql) + ".</div></html>");
        JBCheckBox again = new JBCheckBox("Don't ask again for this project  ");
        again.setOpaque(false);
        for (JComponent line : List.of(title, detail, again)) { line.setAlignmentX(0); lines.add(line); lines.add(Box.createVerticalStrut(JBUI.scale(8))); }
        body.add(lines, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
        buttons.setOpaque(false);
        buttons.add(new JButton("Run Anyway"));
        buttons.add(primary("Cancel"));
        body.add(buttons, BorderLayout.SOUTH);
        return shell(body);
    }

    /** C: the statement lifts into the same card that asks for parameter values, and offers a trial run. */
    private static JComponent card(String sql, ConnectionConfig config) {
        JPanel body = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        body.setBorder(JBUI.Borders.empty(8));
        body.setBackground(JBColor.PanelBackground);
        JBLabel title = new JBLabel((sql.equals(SCRIPT) ? "2 statements reach" : "Reaches") + " every row in customers on " + config.getName(), AllIcons.General.Warning, SwingConstants.LEFT);
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        body.add(title, BorderLayout.NORTH);
        JTextPane pane = new JTextPane();
        pane.setOpaque(false);
        pane.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIManager.getFont("Label.font").getSize()));
        pane.setText(sql.equals(SCRIPT) ? "UPDATE customers SET status = 'closed';\nDELETE FROM customers;" : "UPDATE customers\nSET status = 'closed'");
        SqlSwingHighlighter.apply(pane, com.segfault03.ideadb.sql.dialect.SqlDialects.MYSQL);
        body.add(pane, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        buttons.setOpaque(false);
        // Run and Roll Back takes one statement at a time.
        if (!sql.equals(SCRIPT)) buttons.add(primary("Run and Roll Back"));
        buttons.add(new JButton("Run Anyway"));
        buttons.add(sql.equals(SCRIPT) ? primary("Cancel") : new JButton("Cancel"));
        body.add(buttons, BorderLayout.SOUTH);
        return shell(body);
    }

    private static JButton primary(String text) {
        // Offscreen there is no root pane to give a default button its color.
        JButton button = new JButton(text) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setColor(new JBColor(0x3574F0, 0x3574F0));
                g.fillRoundRect(2, 2, getWidth() - 4, getHeight() - 4, 8, 8);
                g.setColor(Color.WHITE);
                g.setFont(getFont());
                FontMetrics metrics = g.getFontMetrics();
                g.drawString(getText(), (getWidth() - metrics.stringWidth(getText())) / 2, (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
                g.dispose();
            }
        };
        button.setBorderPainted(false);
        return button;
    }

    private static JComponent shell(JComponent content) {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBorder(BorderFactory.createLineBorder(new JBColor(0xC9CCD6, 0x4E5157)));
        shell.add(content);
        return shell;
    }

    private static void prepare(JComponent component) throws Exception {
        UiPreview.updateToolbars(component);
        for (int pass = 0; pass < 5; pass++) UiPreview.layout(component);
    }

    private static void paint(JComponent component, int width, int height, JComponent over, Point at, String name) throws Exception {
        BufferedImage image = new BufferedImage(width * SCALE, height * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        widen(component);
        component.printAll(graphics);
        if (over != null) {
            over.setSize(over.getPreferredSize());
            prepare(over);
            Dimension size = over.getPreferredSize();
            size.width += 12;
            over.setSize(size);
            prepare(over);
            int x = at == null ? (width - size.width) / 2 : at.x, y = at == null ? (height - size.height) / 3 : at.y;
            x = Math.max(4, Math.min(x, width - size.width - 4));
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (int i = 8; i > 0; i--) {
                g.setColor(new Color(0, 0, 0, dark ? 14 : 6));
                g.fillRoundRect(x - i, y - i + 3, size.width + 2 * i, size.height + 2 * i, 12 + i, 12 + i);
            }
            g.translate(x, y);
            widen(over);
            // A text pane places its embedded fields while it paints, so the first pass only lays them out.
            over.printAll(new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB).createGraphics());
            prepare(over);
            over.printAll(g);
            printEmbedded(g, over, over);
            g.dispose();
        }
        graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name + (dark ? "-dark" : "") + ".png").toFile());
        System.out.println(name);
    }

    /** A text pane holds its fields in a plain container, whose paint does nothing unless it is showing. */
    private static void printEmbedded(Graphics2D g, Component root, Container parent) throws Exception {
        for (Component child : parent.getComponents()) {
            if (parent instanceof javax.swing.text.JTextComponent && !(child instanceof JComponent) && child instanceof Container holder && holder.getComponentCount() > 0) {
                Rectangle at = SwingUtilities.convertRectangle(parent, child.getBounds(), root);
                JComponent embedded = (JComponent) holder.getComponent(0);
                embedded.setSize(at.width, at.height);
                prepare(embedded);
                Graphics2D area = (Graphics2D) g.create(at.x, at.y, at.width, at.height);
                embedded.printAll(area);
                area.dispose();
            } else if (child instanceof Container nested) printEmbedded(g, root, nested);
        }
    }

    private static void widen(Component component) throws Exception {
        preview("widenLabels", component, new java.awt.font.FontRenderContext(java.awt.geom.AffineTransform.getScaleInstance(SCALE, SCALE), true, true));
    }

    private static void call(Object target, String name) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    private static Object preview(String name, Object... args) throws Exception {
        for (Method method : UiPreview.class.getDeclaredMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
            method.setAccessible(true);
            return method.invoke(null, args);
        }
        throw new NoSuchMethodException(name);
    }
}
