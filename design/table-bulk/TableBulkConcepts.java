import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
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
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Presentation-only concepts for roadmap T1.3 (multi-row selection; bulk delete, set NULL, set DEFAULT). Each frame is
 * the production table editor with the preview fixture (shop.customers, 12 rows); selections and staged NULLs go
 * through the real model, and each concept's delete presentation is painted over it. No listeners, SQL or connections.
 * Confirmation dialogs are painted from platform parts (icon, labels, buttons), not a live DialogWrapper.
 */
public final class TableBulkConcepts {
    enum Concept { BASELINE, NOW, STAGED, GUTTER }

    private static final int WIDTH = 1100, HEIGHT = 470, SCALE = 2;
    private static final int FIRST = 2, LAST = 4, EMAIL = 2;
    private static final String IDS = "1003, 1004, 1005";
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
            if (!(boolean) invokeStatic(preview, "installIslandsTheme", dark)) {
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
                    frame(Concept.BASELINE, Step.SELECTED, "00-baseline-" + t);
                    for (Concept concept : List.of(Concept.NOW, Concept.STAGED, Concept.GUTTER)) {
                        String p = switch (concept) { case NOW -> "a"; case STAGED -> "b"; default -> "c"; };
                        if (dark) { frame(concept, Step.DELETE, p + "-03-delete-" + t); continue; }
                        frame(concept, Step.SELECTED, p + "-01-selected-" + t);
                        frame(concept, Step.NULLED, p + "-02-null-" + t);
                        frame(concept, Step.DELETE, p + "-03-delete-" + t);
                        frame(concept, Step.COMMIT, p + "-04-commit-" + t);
                        if (concept == Concept.GUTTER) frame(concept, Step.COMMIT_LOCAL, p + "-05-commit-local-" + t);
                    }
                } catch (Exception failure) { throw new RuntimeException(failure); }
            });
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    enum Step { SELECTED, NULLED, DELETE, COMMIT, COMMIT_LOCAL }

    private static void frame(Concept concept, Step step, String name) throws Exception {
        TableDataEditorPanel panel = (TableDataEditorPanel) invokeStatic(Class.forName("UiPreview"), "table", false);
        GridTableModel model = (GridTableModel) field(panel, "tableModel");
        JTable table = (JTable) field(panel, "dataTable");
        int[] widths = {148, 190, 280, 150, 150};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        JLabel status = (JLabel) field(panel, "statusLabel");
        // Painted as the focused grid looks; headless tables have no focus and paint the faint inactive selection.
        ((JComponent) table).putClientProperty(com.intellij.ui.render.RenderingUtil.ALWAYS_PAINT_SELECTION_AS_FOCUSED, true);
        table.setSelectionBackground(JBUI.CurrentTheme.Table.Selection.background(true));
        table.setSelectionForeground(JBUI.CurrentTheme.Table.Selection.foreground(true));
        boolean staged = concept == Concept.STAGED || concept == Concept.GUTTER;
        boolean nulled = step != Step.SELECTED && concept != Concept.BASELINE;
        if (nulled) for (int row = FIRST; row <= LAST; row++) model.setValueAt(null, row, EMAIL);
        boolean marked = staged && (step == Step.DELETE || step == Step.COMMIT || step == Step.COMMIT_LOCAL);
        if (concept == Concept.NOW && (step == Step.COMMIT)) {
            // Applied: the three saved rows are gone and the page reloaded.
            model.revert();
            model.removeRows(List.of(FIRST, FIRST + 1, LAST));
            DatabaseUi.status(status, "Deleted 3 saved rows", DatabaseUi.Tone.SUCCESS);
        }
        boolean allColumns = concept == Concept.GUTTER || step == Step.SELECTED || step == Step.DELETE;
        Runnable select = concept == Concept.BASELINE ? () -> table.changeSelection(FIRST, 1, false, false)
                : (concept == Concept.NOW && step == Step.COMMIT) || step == Step.COMMIT_LOCAL ? () -> table.clearSelection() : () -> {
            table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
            table.getColumnModel().getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
            table.setRowSelectionInterval(FIRST, LAST);
            table.setColumnSelectionInterval(allColumns ? 0 : EMAIL, allColumns ? table.getColumnCount() - 1 : EMAIL);
        };
        // Frames are painted with printAll, and JTable paints no selection while printing; hand the renderer the real state.
        TableCellRenderer production = table.getDefaultRenderer(Object.class);
        table.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) ->
                production.getTableCellRendererComponent(t, value, t.isCellSelected(row, column), focus, row, column));
        if (marked) {
            TableCellRenderer base = table.getDefaultRenderer(Object.class);
            table.setDefaultRenderer(Object.class, new Deleted(base, Set.of(FIRST, FIRST + 1, LAST)));
            JButton commit = (JButton) field(panel, "saveBtn");
            commit.setEnabled(step == Step.DELETE);
            DatabaseUi.setActionEmphasis(commit, step == Step.DELETE ? DatabaseUi.PRIMARY_ACTION_COLOR : null);
            DatabaseUi.status(status, step == Step.COMMIT_LOCAL ? "Committed · 2 edits, 3 rows deleted" : "2 edits, 3 rows to delete · Commit to save",
                    step == Step.COMMIT_LOCAL ? DatabaseUi.Tone.SUCCESS : DatabaseUi.Tone.WARNING);
        } else if (step == Step.SELECTED && concept != Concept.BASELINE) {
            DatabaseUi.status(status, "3 rows selected", DatabaseUi.Tone.NORMAL);
        }
        if (concept == Concept.GUTTER) gutter(panel, table, marked, step);
        Component overlay = null;
        if (concept == Concept.NOW && step == Step.DELETE)
            overlay = dialog("Delete rows", "Delete 3 saved rows from 'customers'?",
                    "Rows with id " + IDS + ".\nThis applies immediately and cannot be reverted in this editor.", null, "Delete 3 rows");
        if (concept == Concept.STAGED && step == Step.COMMIT)
            overlay = dialog("Commit changes", "Commit 2 edits and delete 3 rows in 'customers'?",
                    "Deleted rows: id " + IDS + ".\nEdits: email set to NULL on 1003 and 1005.", null, "Commit");
        if (concept == Concept.GUTTER && step == Step.COMMIT)
            overlay = dialog("Commit to production", "Commit to Analytics (production)?",
                    "3 statements will run in one transaction:", "UPDATE customers SET email = NULL WHERE id = 1003;\nUPDATE customers SET email = NULL WHERE id = 1005;\n"
                            + "DELETE FROM customers WHERE id IN (1003, 1004, 1005);", "Commit to production");
        render(panel, select, overlay, name);
    }

    /** Concept B/C: rows marked for deletion stay visible, tinted and struck through, until Commit. */
    private static final class Deleted implements TableCellRenderer {
        private final TableCellRenderer base;
        private final Set<Integer> rows;
        private final Color tint = new JBColor(0xFCE8E8, 0x4A2B2D), ink = new JBColor(0x9B2C2C, 0xF2B8B5);

        Deleted(TableCellRenderer base, Set<Integer> rows) { this.base = base; this.rows = rows; }

        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            Component cell = base.getTableCellRendererComponent(table, value, selected, focus, row, column);
            if (!rows.contains(row)) return cell;
            cell.setBackground(selected ? new JBColor(0xF6CFCF, 0x5C3336) : tint);
            cell.setForeground(ink);
            cell.setFont(cell.getFont().deriveFont(Map.of(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON)));
            if (cell instanceof JComponent swing) swing.setBorder(JBUI.Borders.empty(0, 8));
            return cell;
        }
    }

    /** Concept C: a row-number gutter selects whole rows; deleted rows show it too. */
    private static void gutter(TableDataEditorPanel panel, JTable table, boolean marked, Step step) throws Exception {
        JScrollPane scroll = (JScrollPane) field(panel, "dataScroll");
        DefaultTableModel numbers = new DefaultTableModel(table.getRowCount(), 1);
        for (int row = 0; row < table.getRowCount(); row++) numbers.setValueAt(String.valueOf(row + 1), row, 0);
        JBTable rows = new JBTable(numbers);
        rows.setRowHeight(table.getRowHeight());
        rows.setShowGrid(false);
        rows.setBackground(table.getTableHeader().getBackground());
        rows.setDefaultRenderer(Object.class, (t, value, selected, focus, row, column) -> {
            boolean inSelection = step != Step.COMMIT_LOCAL && row >= FIRST && row <= LAST;
            JBLabel label = new JBLabel(String.valueOf(value), SwingConstants.RIGHT);
            label.setOpaque(true);
            label.setBorder(JBUI.Borders.empty(0, 6, 0, 10));
            label.setForeground(UIManager.getColor("Label.disabledForeground"));
            label.setBackground(inSelection ? table.getSelectionBackground() : table.getTableHeader().getBackground());
            if (inSelection) label.setForeground(table.getForeground());
            if (marked && inSelection) label.setFont(label.getFont().deriveFont(Map.of(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON)));
            return label;
        });
        rows.setPreferredScrollableViewportSize(new Dimension(JBUI.scale(40), 0));
        scroll.setRowHeaderView(rows);
        JBLabel corner = new JBLabel("", SwingConstants.CENTER);
        corner.setOpaque(true);
        corner.setBackground(table.getTableHeader().getBackground());
        scroll.setCorner(ScrollPaneConstants.UPPER_LEFT_CORNER, corner);
    }

    /** A confirmation painted from platform parts: warning icon, title, message, optional SQL, action and Cancel (default). */
    private static JComponent dialog(String title, String heading, String message, String sql, String action) {
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBorder(BorderFactory.createLineBorder(new JBColor(0xC9CCD6, 0x5A5D63)));
        JBLabel bar = new JBLabel(title, SwingConstants.CENTER);
        bar.setBorder(JBUI.Borders.empty(8));
        bar.setOpaque(true);
        bar.setBackground(UIManager.getColor("Panel.background"));
        shell.add(bar, BorderLayout.NORTH);
        JPanel body = new JPanel(new BorderLayout(JBUI.scale(16), 0));
        body.setBorder(JBUI.Borders.empty(12, 16, 16, 16));
        body.add(new JBLabel(AllIcons.General.WarningDialog), BorderLayout.WEST);
        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        JBLabel head = new JBLabel(heading);
        head.setFont(head.getFont().deriveFont(Font.BOLD));
        text.add(head);
        text.add(Box.createVerticalStrut(JBUI.scale(6)));
        JBTextArea lines = new JBTextArea(message);
        lines.setOpaque(false); lines.setEditable(false);
        lines.setFont(head.getFont().deriveFont(Font.PLAIN));
        text.add(lines);
        if (sql != null) {
            text.add(Box.createVerticalStrut(JBUI.scale(8)));
            JBTextArea code = new JBTextArea(sql);
            code.setEditable(false);
            code.setFont(new Font(Font.MONOSPACED, Font.PLAIN, head.getFont().getSize() - 1));
            code.setBorder(JBUI.Borders.empty(6, 8));
            code.setBackground(new JBColor(0xF2F3F5, 0x2B2D30));
            text.add(code);
        }
        for (Component part : text.getComponents()) ((JComponent) part).setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(text, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
        buttons.setBorder(JBUI.Borders.empty(0, 16, 14, 16));
        JButton confirm = new JButton(action);
        JButton cancel = new JButton("Cancel");
        cancel.putClientProperty("JButton.buttonType", "default");
        buttons.add(confirm);
        buttons.add(cancel);
        shell.add(body, BorderLayout.CENTER);
        shell.add(buttons, BorderLayout.SOUTH);
        shell.setSize(shell.getPreferredSize().width + JBUI.scale(24), shell.getPreferredSize().height);
        return shell;
    }

    private static void render(TableDataEditorPanel panel, Runnable select, Component overlay, String name) throws Exception {
        Class<?> preview = Class.forName("UiPreview");
        panel.setSize(WIDTH, HEIGHT);
        invokeStatic(preview, "updateToolbars", (Container) panel);
        for (int pass = 0; pass < 4; pass++) invokeStatic(preview, "layout", (Container) panel);
        select.run();
        BufferedImage image = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(SCALE, SCALE);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        panel.printAll(graphics);
        if (overlay != null) {
            // The IDE dims nothing behind a modal; it sits over the editor's centre.
            for (int pass = 0; pass < 3; pass++) invokeStatic(preview, "layout", (Container) overlay);
            int x = (WIDTH - overlay.getWidth()) / 2, y = (HEIGHT - overlay.getHeight()) / 2;
            Graphics2D dialog = (Graphics2D) graphics.create(x, y, overlay.getWidth(), overlay.getHeight());
            overlay.printAll(dialog);
            dialog.dispose();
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
