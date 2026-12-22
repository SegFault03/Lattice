package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.ui.AnimatedIcon;
import com.intellij.ui.CollectionListModel;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;

/** What came of a run: a line for each statement when there are several, and the message there is to read, if any. */
final class RunSummary extends JPanel {
    private final CollectionListModel<ConsoleStatement> model = new CollectionListModel<>();
    private final JBList<ConsoleStatement> list = new JBList<>(model) {
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
    };
    private final JBScrollPane listScroll = new JBScrollPane(list);
    private final JBTextArea messages = new JBTextArea();
    private final JBScrollPane messagesScroll = new JBScrollPane(messages);

    /** @param open called with the statement that was clicked, or chosen with Enter */
    RunSummary(Consumer<ConsoleStatement> open) {
        super(null);
        list.getAccessibleContext().setAccessibleName("Statements of the run");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new Line());
        list.putClientProperty(AnimatedIcon.ANIMATION_IN_RENDERER_ALLOWED, true);
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                int row = list.locationToIndex(event.getPoint());
                if (SwingUtilities.isLeftMouseButton(event) && row >= 0 && list.getCellBounds(row, row).contains(event.getPoint())) open.accept(model.getElementAt(row));
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "lattice.open");
        list.getActionMap().put("lattice.open", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { if (list.getSelectedValue() != null) open.accept(list.getSelectedValue()); }
        });
        listScroll.setBorder(JBUI.Borders.empty());
        listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        messages.getAccessibleContext().setAccessibleName("SQL query messages");
        messages.setEditable(false);
        messages.setLineWrap(true);
        messages.setWrapStyleWord(true);
        messages.setFont(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN));
        messages.setBackground(UIUtil.getTableBackground());
        messages.setForeground(UIUtil.getLabelForeground());
        messages.setMargin(JBUI.insets(10, 12));
        add(listScroll);
        add(messagesScroll);
        show(List.of());
        setMessages("");
    }

    void show(List<ConsoleStatement> statements) {
        model.replaceAll(statements);
        list.clearSelection();
        listScroll.setVisible(!statements.isEmpty());
        messagesScroll.setBorder(statements.isEmpty() ? JBUI.Borders.empty() : JBUI.Borders.customLineTop(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR));
        revalidate();
    }

    boolean hasStatements() { return !model.isEmpty(); }

    void refresh() { list.repaint(); }

    void setMessages(String text) {
        messages.setText(text);
        messages.setCaretPosition(0);
        messagesScroll.setVisible(!text.isEmpty());
        revalidate();
        repaint();
    }

    void select(ConsoleStatement statement) {
        list.setSelectedValue(statement, true);
        // The lines may not be laid out yet, and then there is nothing to scroll to.
        SwingUtilities.invokeLater(() -> { if (list.getSelectedIndex() >= 0) list.ensureIndexIsVisible(list.getSelectedIndex()); });
    }

    /** The statements take the height they need, and up to three fifths while there is a message under them. */
    @Override public void doLayout() {
        int width = getWidth(), height = getHeight(), top = 0;
        if (listScroll.isVisible()) {
            top = messagesScroll.isVisible() ? Math.min(list.getPreferredSize().height, height * 3 / 5) : height;
            listScroll.setBounds(0, 0, width, top);
        }
        messagesScroll.setBounds(0, top, width, height - top);
    }

    @Override public Dimension getPreferredSize() { return new Dimension(JBUI.scale(300), JBUI.scale(120)); }
    @Override public Dimension getMinimumSize() { return new Dimension(); }

    /** Text from the user or the server is never read as HTML. */
    static JBLabel plainLabel() {
        JBLabel label = new JBLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        return label;
    }

    /** Icon, name, SQL or error, and how it went. */
    private static final class Line extends JPanel implements ListCellRenderer<ConsoleStatement> {
        private final JBLabel icon = new JBLabel(), name = plainLabel(), detail = plainLabel(), outcome = new JBLabel();

        Line() {
            super(new BorderLayout(JBUI.scale(8), 0));
            setBorder(JBUI.Borders.empty(5, 10));
            JPanel middle = new JPanel(new BorderLayout(JBUI.scale(12), 0));
            middle.setOpaque(false);
            middle.add(name, BorderLayout.WEST);
            middle.add(detail, BorderLayout.CENTER);
            add(icon, BorderLayout.WEST);
            add(middle, BorderLayout.CENTER);
            add(outcome, BorderLayout.EAST);
        }

        @Override public Component getListCellRendererComponent(JList<? extends ConsoleStatement> list, ConsoleStatement one, int index, boolean selected, boolean focus) {
            boolean active = selected && list.hasFocus();
            Color ink = selected ? UIUtil.getListSelectionForeground(active) : UIUtil.getListForeground();
            Color quiet = selected ? ink : one.failed() ? ConsoleStatement.FAILED_INK : DatabaseUi.SECONDARY_TEXT;
            boolean notRun = one.state == ConsoleStatement.State.WAITING || one.state == ConsoleStatement.State.SKIPPED;
            setBackground(selected ? UIUtil.getListSelectionBackground(active) : UIUtil.getListBackground());
            Font font = list.getFont();
            for (JBLabel label : new JBLabel[]{name, detail, outcome}) label.setFont(font);
            icon.setIcon(one.state == ConsoleStatement.State.RUNNING ? AnimatedIcon.Default.INSTANCE : notRun || one.result.isCancelled() ? EmptyIcon.ICON_16
                    : one.failed() ? AllIcons.General.Error : one.hasRows() ? AllIcons.Nodes.DataTables : AllIcons.General.InspectionsOK);
            name.setText(one.name);
            name.setForeground(notRun && !selected ? DatabaseUi.SECONDARY_TEXT : ink);
            name.setPreferredSize(null);
            name.setPreferredSize(new Dimension(Math.round(JBUI.scale(170) * font.getSize2D() / JBUI.scaleFontSize(13f)), name.getPreferredSize().height));
            detail.setText(one.failed() ? firstLine(one.result.getError()) : one.oneLine());
            detail.setForeground(quiet);
            outcome.setText("Line " + one.line + " · " + one.outcome());
            outcome.setForeground(quiet);
            getAccessibleContext().setAccessibleName(one.name + ", " + outcome.getText());
            return this;
        }

        /** H2 ends that line by announcing the statement, which the message under the list shows. */
        private static String firstLine(String error) { return error.strip().lines().findFirst().orElse("").replaceFirst("; SQL statement:$", ""); }
    }
}
