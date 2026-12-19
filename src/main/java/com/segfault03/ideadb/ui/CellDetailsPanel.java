package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.ui.JBColor;
import com.intellij.ui.scale.JBUIScale;
import com.intellij.util.ui.JBUI;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.RowDefaults;

import javax.swing.*;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.plaf.basic.BasicButtonUI;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.util.Objects;

/** Native Swing details and staging surface for the selected table cell. */
final class CellDetailsPanel extends JPanel {
    record Cell(String tableName, int modelRow, int modelColumn, ColumnMetadata column, Object value,
                boolean newRow, boolean modified, boolean editable, boolean view, String validationError,
                String rowLabel, String editabilityHint) {}
    record Column(String tableName, int modelColumn, ColumnMetadata column, boolean view) {}
    interface Actions {
        void apply(Cell cell, String text); void setNull(Cell cell); void useDefault(Cell cell);
        void revert(Cell cell); void editTable(); void close();
        default void draftChanged() {}
        /** Writes the value to a file the user picks; a truncated value is read again in full. */
        default void saveToFile(Cell cell) {}
        /** Stages a file's bytes as the cell's new binary value. */
        default void loadFromFile(Cell cell) {}
    }

    private final Actions actions;
    private final JTextArea title = selectableText();
    private final JLabel eyebrow = new JLabel();
    private final JTextArea identity = selectableText();
    private final JLabel summary = new JLabel() {
        { ToolTipManager.sharedInstance().registerComponent(this); }
        @Override public String getToolTipText(java.awt.event.MouseEvent event) { return getPreferredSize().width > getWidth() ? getText() : null; }
    };
    private final JLabel valueHeading = new JLabel("Value");
    private final ValueText valueArea = new ValueText();
    private final JScrollPane valueScroll = new JScrollPane(valueArea);
    private final ResizeHandle valueResizeHandle = new ResizeHandle("Resize value area vertically", false, 1,
            () -> valueScroll.getPreferredSize().height, this::resizeValueArea);
    private final SqlLineNumbers lineNumbers = new SqlLineNumbers(valueArea);
    private final JPanel header = new JPanel(new GridBagLayout()) {
        @Override public Dimension getPreferredSize() { prepareHeaderWidth(); return super.getPreferredSize(); }
        @Override public void doLayout() { prepareHeaderWidth(); super.doLayout(); }
    };
    private final Body content = new Body();
    private final JScrollPane bodyScroll = new JScrollPane(content);
    private final JPanel lower = new JPanel();
    private JPanel valueBlock;
    private JPanel tableNote;
    private final JPanel actionsRow = new JPanel(new ActionLayout());
    private int viewingActionsHeight;
    private final JPanel actionGroup = new JPanel(new ColumnLayout()) {
        @Override public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            // Preserve any wrapped action-row space when switching into edit mode.
            if (editing) size.height = Math.max(size.height, viewingActionsHeight);
            return size;
        }
    };
    private final JPanel tableNoteText = new JPanel(new BorderLayout());
    private final WrappingLabel tableNoteLabel = new WrappingLabel("Review or change table structure");
    private final JPanel metadata = new JPanel();
    private final JPanel footer = new JPanel(new BorderLayout());
    private final JPanel bottomDock = new JPanel(new BorderLayout());
    private final WrappingLabel footerLabel = new WrappingLabel("");
    private final HeaderIconButton close = new HeaderIconButton(AllIcons.Actions.CloseDarkGrey);
    private final JToggleButton formattedTab = new PresentationToggle("Formatted");
    private final JToggleButton rawTab = new PresentationToggle("Raw");
    private final JToggleButton wrap = new WrapToggle();
    /** The Wrap choice; kept apart from the pane, which never wraps the image or hex views. */
    private boolean wrapLines = true;
    private final JButton edit = new InspectorButton("Edit value", AllIcons.Actions.Edit, ButtonStyle.SECONDARY);
    private final JButton copy = new QuietButton("", AllIcons.Actions.Copy);
    private final JButton setNull = new InspectorButton("Set NULL", null, ButtonStyle.SECONDARY);
    private final JButton useDefault = new InspectorButton("Set default", null, ButtonStyle.SECONDARY);
    private final JButton revert = new InspectorButton("Revert", AllIcons.Actions.Rollback, ButtonStyle.SECONDARY);
    private final JButton format = new InspectorButton("Format", AllIcons.Actions.ReformatCode, ButtonStyle.SECONDARY);
    private final HeaderIconButton saveFile = new HeaderIconButton(AllIcons.Actions.MenuSaveall);
    private final HeaderIconButton loadFile = new HeaderIconButton(AllIcons.Actions.Upload);
    private final ValueImageView imageView = new ValueImageView();
    private CellValuePresentation.Views views;
    private java.awt.image.BufferedImage image;
    /** The view chosen per table column ("table#column"), kept while it still applies to the column's values. */
    private final java.util.Map<String, CellValuePresentation.View> chosenViews = new java.util.HashMap<>();
    private int hexRow = 8;
    private boolean colorPending;
    private Object jsonError;
    private boolean copiedHintVisible;
    private boolean copyHovered;
    private final javax.swing.Timer copiedTimer = new javax.swing.Timer(1800, event -> dismissCopiedHint());
    private final javax.swing.Timer copyHoverTimer = new javax.swing.Timer(120, event -> {
        copyHovered = false;
        copy.getModel().setRollover(false);
        refreshCopyIcon();
    });
    private final JPanel valueSurface = new JPanel(null) {
        @Override public Dimension getPreferredSize() { return valueScroll.getPreferredSize(); }
        @Override public Dimension getMinimumSize() { return valueScroll.getMinimumSize(); }
        @Override public void doLayout() {
            valueScroll.setBounds(0, 0, getWidth(), getHeight());
            int side = Math.max(JBUI.scale(28), copy.getPreferredSize().width);
            int height = Math.max(JBUI.scale(28), copy.getPreferredSize().height);
            copy.setBounds(Math.max(0, getWidth() - side - JBUI.scale(4)), JBUI.scale(4), side, height);
        }
    };
    private static final Icon COPIED_ICON = new Icon() {
        @Override public int getIconWidth() { return JBUI.scale(16); }
        @Override public int getIconHeight() { return JBUI.scale(16); }
        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D)graphics.create();
            double scale = getIconWidth() / 16.0;
            g.translate(x, y); g.scale(scale, scale);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new JBColor(0x238636, 0x56D364));
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawLine(3, 8, 6, 11);
            g.drawLine(6, 11, 13, 4);
            g.dispose();
        }
    };
    private final MouseAdapter copyHoverListener = new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent event) {
            copyHoverTimer.stop(); copyHovered = true; refreshCopyIcon();
        }
        @Override public void mouseExited(MouseEvent event) { copyHoverTimer.restart(); }
    };
    private final JButton apply = new InspectorButton("Stage change", null, ButtonStyle.PRIMARY);
    private final JButton cancel = new InspectorButton("Cancel", null, ButtonStyle.DANGER);
    private final JButton editTable = new InspectorButton("Edit table", null, ButtonStyle.SECONDARY);
    private Cell cell;
    private Column column;
    private boolean columnMode, editing, busy, rawMode;
    private String draft;
    private enum DraftKind { TEXT, NULL, DEFAULT }
    private DraftKind draftKind = DraftKind.TEXT;
    private boolean updatingDraftValue;
    private final WrappingLabel validation = new WrappingLabel("");
    // 6 px between the view tabs and icon buttons, so adjacent hover fills never touch.
    private final JPanel tabs = new JPanel(new ActionLayout(6));
    private final JPanel controls = new JPanel(new GridLayout(1, 1));
    private LookAndFeel lastLookAndFeel;
    private boolean structuredValue;

    /** The value text: a styled pane so JSON can be colored, with a text area's wrap switch. Keeps its selection across theme changes. */
    private static final class ValueText extends JTextPane {
        private boolean lineWrap = true;
        void setLineWrap(boolean wrap) { lineWrap = wrap; revalidate(); repaint(); }
        boolean getLineWrap() { return lineWrap; }
        @Override public boolean getScrollableTracksViewportWidth() {
            return lineWrap || getParent() == null || getUI().getPreferredSize(this).width <= getParent().getWidth();
        }
        @Override public void updateUI() {
            javax.swing.text.Caret previous = getCaret();
            int dot = previous == null ? 0 : previous.getDot();
            int mark = previous == null ? 0 : previous.getMark();
            super.updateUI();
            if (previous != null) SwingUtilities.invokeLater(() -> {
                javax.swing.text.Caret current = getCaret();
                if (current == null || getDocument() == null) return;
                int length = getDocument().getLength();
                current.setDot(Math.min(mark, length));
                current.moveDot(Math.min(dot, length));
            });
        }
    }

    /** A wavy underline in the error color under a JSON problem's position. */
    private static final javax.swing.text.Highlighter.HighlightPainter SQUIGGLE = (graphics, from, to, bounds, component) -> {
        try {
            Rectangle start = component.modelToView2D(from).getBounds(), end = component.modelToView2D(to).getBounds();
            Graphics2D g = (Graphics2D) graphics.create();
            g.setColor(JBColor.namedColor("Label.errorForeground", new JBColor(0xB83232, 0xFF8282)));
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int step = JBUI.scale(2), y = start.y + start.height - step, right = end.y == start.y ? Math.max(end.x, start.x + JBUI.scale(8)) : start.x + JBUI.scale(8);
            java.awt.geom.Path2D path = new java.awt.geom.Path2D.Float();
            path.moveTo(start.x, y);
            for (int x = start.x, i = 0; x < right; x += step, i++) path.lineTo(x + step, y + (i % 2 == 0 ? -step : 0));
            g.draw(path);
            g.dispose();
        } catch (javax.swing.text.BadLocationException ignored) { }
    };

    private static final class Body extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) { return JBUI.scale(16); }
        @Override public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) { return visibleRect.height - JBUI.scale(32); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** Width is supplied before measuring children, so wrapped text never uses stale heights. */
    private static final class ColumnLayout implements LayoutManager {
        public void addLayoutComponent(String name, Component component) {}
        public void removeLayoutComponent(Component component) {}
        public Dimension minimumLayoutSize(Container parent) { return new Dimension(0, 0); }
        public Dimension preferredLayoutSize(Container parent) {
            Insets in = parent.getInsets(); int width = Math.max(1, parent.getWidth() - in.left - in.right);
            int height = in.top + in.bottom;
            for (Component child : parent.getComponents()) if (child.isVisible()) {
                child.setSize(width, child.getHeight()); height += child.getPreferredSize().height;
            }
            return new Dimension(width + in.left + in.right, height);
        }
        public void layoutContainer(Container parent) {
            Insets in = parent.getInsets(); int y = in.top, width = Math.max(1, parent.getWidth() - in.left - in.right);
            for (Component child : parent.getComponents()) if (child.isVisible()) {
                child.setSize(width, child.getHeight()); int height = child.getPreferredSize().height;
                child.setBounds(in.left, y, width, height); y += height;
            }
        }
    }

    /** Wrapping controls with explicit inter-control gaps and no invisible outer padding. */
    private static final class ActionLayout implements LayoutManager {
        private final int gapSize;
        ActionLayout() { this(8); }
        ActionLayout(int gapSize) { this.gapSize = gapSize; }
        public void addLayoutComponent(String name, Component component) {}
        public void removeLayoutComponent(Component component) {}
        public Dimension minimumLayoutSize(Container parent) { return new Dimension(0, 0); }
        public Dimension preferredLayoutSize(Container parent) { return arrange(parent, false); }
        public void layoutContainer(Container parent) { arrange(parent, true); }
        private Dimension arrange(Container parent, boolean layout) {
            Insets in = parent.getInsets(); int gap = JBUI.scale(gapSize);
            int width = parent.getWidth() > 0 ? Math.max(1, parent.getWidth() - in.left - in.right) : Integer.MAX_VALUE;
            int x = 0, y = 0, rowHeight = 0, usedWidth = 0;
            for (Component child : parent.getComponents()) if (child.isVisible()) {
                Dimension size = child.getPreferredSize(); int childWidth = Math.min(width, size.width);
                if (x > 0 && x + gap + childWidth > width) { y += rowHeight + gap; x = 0; rowHeight = 0; }
                if (x > 0) x += gap;
                if (layout) child.setBounds(in.left + x, in.top + y, childWidth, size.height);
                x += childWidth; rowHeight = Math.max(rowHeight, size.height); usedWidth = Math.max(usedWidth, x);
            }
            return new Dimension(usedWidth + in.left + in.right, y + rowHeight + in.top + in.bottom);
        }
    }

    /** A stable header rail: controls never move when the column name wraps. */
    private void prepareHeaderWidth() {
        if (title == null || controls == null || header == null || header.getWidth() <= 0) return;
        Insets in = header.getInsets();
        int width = Math.max(1, header.getWidth() - in.left - in.right);
        title.setSize(width, title.getHeight());
        identity.setSize(width, identity.getHeight());
    }

    private static final class MetadataRow extends JPanel {
        private final JLabel key;
        private final JTextArea value = selectableText();
        MetadataRow(String name, String text) {
            super(null); setOpaque(false); setBorder(JBUI.Borders.empty(4, 24, 4, 0));
            key = new JLabel(name); key.putClientProperty("lattice.secondary", Boolean.TRUE);
            key.setForeground(new JBColor(0x657185, 0xABB3BE));
            value.setText(text); value.putClientProperty("lattice.secondary", "—".equals(text)); value.setToolTipText(text); value.getAccessibleContext().setAccessibleName(name);
            add(key); add(value);
        }
        private int valueWidth(int width) { return Math.max(1, width < JBUI.scale(220) || key.getText().isEmpty() ? width : width - JBUI.scale(120)); }
        @Override public Dimension getPreferredSize() {
            Insets in = getInsets(); int width = Math.max(1, getWidth() - in.left - in.right); value.setSize(valueWidth(width), value.getHeight());
            int h = value.getPreferredSize().height;
            if (!key.getText().isEmpty()) h = width < JBUI.scale(220) ? h + key.getPreferredSize().height + JBUI.scale(4)
                    : Math.max(h, key.getPreferredSize().height);
            return new Dimension(width, h + in.top + in.bottom);
        }
        @Override public void doLayout() {
            Insets in = getInsets(); int width = Math.max(1, getWidth() - in.left - in.right); boolean stacked = width < JBUI.scale(220);
            int keyHeight = key.getPreferredSize().height;
            key.setBounds(in.left, in.top, key.getText().isEmpty() ? 0 : stacked ? width : JBUI.scale(104), keyHeight);
            int x = stacked || key.getText().isEmpty() ? 0 : JBUI.scale(120);
            int y = in.top + (stacked && !key.getText().isEmpty() ? keyHeight + JBUI.scale(4) : 0);
            value.setBounds(in.left + x, y, valueWidth(width), Math.max(1, getHeight() - y - in.bottom));
        }
    }

    private static JTextArea selectableText() {
        JTextArea text = new JTextArea(); text.setEditable(false); text.setOpaque(false);
        text.setLineWrap(true); text.setWrapStyleWord(true); text.setBorder(BorderFactory.createEmptyBorder());
        text.setFont(UIManager.getFont("Label.font")); return text;
    }

    private enum ButtonStyle { PRIMARY, SECONDARY, DANGER, QUIET }

    private static final class InspectorButtonUI extends BasicButtonUI {
        @Override protected void paintText(Graphics graphics, AbstractButton button, Rectangle bounds, String text) {
            graphics.setColor(button.getForeground());
            // The component-aware overload preserves Swing's per-component desktop text hints.
            javax.swing.plaf.basic.BasicGraphicsUtils.drawStringUnderlineCharAt(button, (Graphics2D)graphics, text,
                    button.getDisplayedMnemonicIndex(), bounds.x + getTextShiftOffset(),
                    bounds.y + button.getFontMetrics(button.getFont()).getAscent() + getTextShiftOffset());
        }
    }

    private static final class PresentationToggle extends JToggleButton {
        PresentationToggle(String text) {
            super(text); setRolloverEnabled(true); DatabaseUi.installFocusVisibility(this);
        }
        @Override public void updateUI() {
            setUI(new javax.swing.plaf.basic.BasicToggleButtonUI() {
                @Override protected void paintFocus(Graphics graphics, AbstractButton button, Rectangle view,
                                                    Rectangle text, Rectangle icon) {
                    if (DatabaseUi.isFocusVisible(button)) super.paintFocus(graphics, button, view, text, icon);
                }
                @Override protected void paintText(Graphics graphics, AbstractButton button, Rectangle bounds, String text) {
                    graphics.setColor(button.getForeground());
                    javax.swing.plaf.basic.BasicGraphicsUtils.drawStringUnderlineCharAt(button, (Graphics2D)graphics, text,
                            button.getDisplayedMnemonicIndex(), bounds.x, bounds.y + button.getFontMetrics(button.getFont()).getAscent());
                }
            });
            setOpaque(false); setContentAreaFilled(false); setBorderPainted(false);
            setBorder(JBUI.Borders.empty(4, 6, 6, 6)); setMargin(new Insets(0, 0, 0, 0));
        }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (isSelected()) {
                Graphics2D g = (Graphics2D)graphics.create();
                g.setColor(isEnabled() ? new JBColor(0x275DCD, 0x78A9FF) : new JBColor(0x8795AA, 0x8F9DB3));
                g.fillRoundRect(JBUI.scale(6), getHeight() - JBUI.scale(2),
                        Math.max(0, getWidth() - JBUI.scale(12)), JBUI.scale(2), JBUI.scale(2), JBUI.scale(2));
                g.dispose();
            }
        }
    }

    /** Stable rounded surfaces across Windows/Linux LAFs, using native button semantics. */
    private static class InspectorButton extends JButton {
        private final ButtonStyle style;
        InspectorButton(String text, Icon icon, ButtonStyle style) {
            super(text, icon); this.style = style;
            DatabaseUi.configureActionSizing(this); setRolloverEnabled(true);
            DatabaseUi.installFocusVisibility(this);
            getModel().addChangeListener(e -> repaint());
            addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { repaint(); }
                @Override public void focusLost(FocusEvent e) { repaint(); }
            });
        }
        @Override public void updateUI() {
            setUI(new InspectorButtonUI()); setOpaque(false); setContentAreaFilled(false); setBorderPainted(false);
            DatabaseUi.configureActionSizing(this);
        }
        @Override public Color getForeground() {
            // A disabled primary uses the secondary disabled look, so it never reads as an available default action.
            if (style == ButtonStyle.PRIMARY && isEnabled()) return Color.WHITE;
            if (style == ButtonStyle.DANGER && !isEnabled()) return new JBColor(0x936D72, 0xCBA1A5);
            if (style == ButtonStyle.DANGER) return new JBColor(0xA32D36, 0xFFC0C5);
            return isEnabled() ? super.getForeground() : new JBColor(0x667185, 0xA8B2C1);
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean hover = isEnabled() && (getModel().isRollover() || getModel().isPressed());
            Color surface = style == ButtonStyle.PRIMARY && !isEnabled() ? new JBColor(0xFFFFFF, 0x2B2D30)
                    : style == ButtonStyle.PRIMARY
                    ? getModel().isPressed() ? new JBColor(0x124DCE, 0x2054CD)
                    : hover ? new JBColor(0x1B57DF, 0x326DFA) : new JBColor(0x1F62F2, 0x2864F6)
                    : style == ButtonStyle.DANGER ? !isEnabled() ? new JBColor(0xF0E3E4, 0x49383C)
                    : hover ? new JBColor(0xF6D3D6, 0x65353F) : new JBColor(0xFBE8E8, 0x522E35)
                    : hover ? new JBColor(0xE8ECF2, 0x35383F)
                    : style == ButtonStyle.SECONDARY ? new JBColor(0xFFFFFF, 0x2B2D30) : null;
            int arc = JBUI.scale(10);
            if (surface != null) {
                g.setColor(surface); g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
                if (style != ButtonStyle.QUIET) {
                    g.setColor(style == ButtonStyle.PRIMARY
                            ? isEnabled() ? new JBColor(0x1753D5, 0x3B73FC) : new JBColor(0xD4D9E1, 0x484C54)
                            : style == ButtonStyle.DANGER ? !isEnabled() ? new JBColor(0xD3BFC1, 0x755B60)
                            : new JBColor(0xD89EA4, 0x99505B)
                            : new JBColor(0xD4D9E1, 0x484C54));
                    g.draw(new java.awt.geom.RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, arc, arc));
                }
            }
            if (isFocusOwner() && DatabaseUi.isFocusVisible(this)) {
                g.setColor(new JBColor(0x356EDE, 0x8AAFFF)); g.setStroke(new BasicStroke(JBUIScale.scale(2f)));
                g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, arc, arc);
            }
            g.dispose(); super.paintComponent(graphics);
        }
        @Override public Dimension getPreferredSize() {
            return isPreferredSizeSet() ? super.getPreferredSize() : DatabaseUi.actionPreferredSize(this);
        }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
    }
    private static final class QuietButton extends InspectorButton {
        QuietButton(String text, Icon icon) { super(text, icon, ButtonStyle.QUIET); }
    }

    /** Paint only the neutral surface; the IDE supplies the standard action glyphs. */
    /**
     * Soft wrap as the IDE editor shows it: an icon toggle beside Save and Load, filled while on, so it never reads as
     * one of the view tabs.
     */
    private static final class WrapToggle extends JToggleButton {
        WrapToggle() {
            super(AllIcons.Actions.ToggleSoftWrap); setRolloverEnabled(true); setFocusable(true);
            DatabaseUi.installFocusVisibility(this);
            getAccessibleContext().setAccessibleName("Wrap long lines");
            getModel().addChangeListener(e -> repaint());
        }
        @Override public void updateUI() {
            setUI(new javax.swing.plaf.basic.BasicToggleButtonUI()); setOpaque(false); setContentAreaFilled(false); setBorderPainted(false);
            DatabaseUi.configureActionSizing(this);
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean hover = getModel().isRollover() || isFocusOwner() && DatabaseUi.isFocusVisible(this);
            if (isSelected() || getModel().isPressed() || hover) {
                // The header buttons' pressed and hover fills, so on reads like a held-down toolbar toggle.
                g.setColor(isSelected() || getModel().isPressed() ? new JBColor(0xD3D7DF, 0x42454C) : new JBColor(0xE9ECF1, 0x393B40));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), JBUI.scale(6), JBUI.scale(6));
            }
            g.dispose(); super.paintComponent(graphics);
        }
        @Override public Dimension getPreferredSize() { return DatabaseUi.actionPreferredSize(this); }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    }

    private static final class HeaderIconButton extends JButton {
        HeaderIconButton(Icon icon) {
            super(icon); setOpaque(false); setContentAreaFilled(false); setBorderPainted(false);
            setRolloverEnabled(true); setFocusable(true); DatabaseUi.configureActionSizing(this);
            DatabaseUi.installFocusVisibility(this);
            getModel().addChangeListener(e -> repaint());
        }
        @Override public void updateUI() {
            setUI(new BasicButtonUI()); setOpaque(false); setContentAreaFilled(false); setBorderPainted(false);
            DatabaseUi.configureActionSizing(this);
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (getModel().isRollover() || getModel().isPressed() || isFocusOwner() && DatabaseUi.isFocusVisible(this)) {
                g.setColor(getModel().isPressed() ? new JBColor(0xD3D7DF, 0x42454C)
                        : new JBColor(0xE9ECF1, 0x393B40));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), JBUI.scale(6), JBUI.scale(6));
            }
            g.dispose(); super.paintComponent(graphics);
        }
        @Override public Dimension getPreferredSize() { return DatabaseUi.actionPreferredSize(this); }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    }

    CellDetailsPanel(Actions actions) {
        this.actions = actions;
        setLayout(new BorderLayout());
        setPreferredSize(new Dimension(JBUI.scale(388), 400));
        setMinimumSize(new Dimension(JBUI.scale(320), 220));
        // Each region owns its padding. The header has a wider layout area so its
        // right-aligned hover targets stay inside every ancestor's paint bounds.
        eyebrow.setIcon(Icons.TABLE); eyebrow.setIconTextGap(JBUI.scale(6));
        title.getAccessibleContext().setAccessibleName("Inspected column");
        identity.getAccessibleContext().setAccessibleName("Inspected row and column");
        GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0; labelConstraints.weightx = 1;
        labelConstraints.fill = GridBagConstraints.HORIZONTAL;
        labelConstraints.anchor = GridBagConstraints.WEST;
        labelConstraints.gridy = 0; labelConstraints.gridwidth = 1; labelConstraints.insets = JBUI.emptyInsets();
        header.add(eyebrow, labelConstraints);
        labelConstraints.gridy = 1; labelConstraints.gridwidth = 2; labelConstraints.insets = JBUI.insetsTop(8);
        header.add(title, labelConstraints);
        labelConstraints.gridy = 2; labelConstraints.gridwidth = 2; labelConstraints.insets = JBUI.insetsTop(8);
        header.add(identity, labelConstraints);
        close.setToolTipText("Close details"); close.getAccessibleContext().setAccessibleName("Close details panel");
        close.addActionListener(e -> { cancelEdit(); actions.close(); });
        controls.setOpaque(false);
        controls.add(close);
        GridBagConstraints actionsConstraints = new GridBagConstraints();
        actionsConstraints.gridx = 1; actionsConstraints.gridy = 0;
        actionsConstraints.anchor = GridBagConstraints.NORTHEAST; actionsConstraints.insets = JBUI.insetsLeft(12);
        header.add(controls, actionsConstraints); add(header, BorderLayout.NORTH);

        content.setOpaque(true); content.setLayout(new ColumnLayout());
        // Editor hosts strip scroll-pane borders. Keep the body gutter on its content.
        content.setBorder(JBUI.Borders.empty(0, 24));
        bodyScroll.setBorder(JBUI.Borders.empty());
        bodyScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        bodyScroll.getVerticalScrollBar().setUnitIncrement(JBUI.scale(16));
        add(bodyScroll, BorderLayout.CENTER);
        identity.setForeground(DatabaseUi.SECONDARY_TEXT);
        summary.setForeground(DatabaseUi.SECONDARY_TEXT);
        tabs.setOpaque(false); tabs.setBorder(JBUI.Borders.emptyBottom(4)); // room between the fills and the value box
        styleTextToggle(formattedTab); styleTextToggle(rawTab);
        ButtonGroup presentation = new ButtonGroup(); presentation.add(formattedTab); presentation.add(rawTab);
        wrap.setToolTipText("Wrap long lines");
        formattedTab.addActionListener(e -> chooseView(false));
        rawTab.addActionListener(e -> chooseView(true));
        wrap.addActionListener(e -> { wrapLines = wrap.isSelected(); valueArea.setLineWrap(wrapLines); });
        saveFile.addActionListener(e -> { if (cell != null) actions.saveToFile(cell); });
        loadFile.setToolTipText("Load from File… · stages the file's bytes as this value");
        loadFile.getAccessibleContext().setAccessibleName("Load value from file");
        loadFile.addActionListener(e -> { if (cell != null && cell.editable() && !busy && !editing) actions.loadFromFile(cell); });
        tabs.add(formattedTab); tabs.add(rawTab); tabs.add(wrap); tabs.add(loadFile); tabs.add(saveFile);
        valueArea.setLineWrap(true); valueArea.setEditable(false);
        valueScroll.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { if (!editing && currentView() == CellValuePresentation.View.HEX && hexRowFor() != hexRow) renderValue(); }
        });
        valueArea.getAccessibleContext().setAccessibleName("Cell value");
        valueArea.setBorder(JBUI.Borders.empty(12));
        valueScroll.setRowHeaderView(lineNumbers);
        valueScroll.setPreferredSize(new Dimension(100, JBUI.scale(144)));
        valueScroll.setMinimumSize(new Dimension(50, JBUI.scale(64)));
        JPanel valueLabelRow = new JPanel(new BorderLayout()); valueLabelRow.setOpaque(false);
        valueHeading.putClientProperty("lattice.section", Boolean.TRUE);
        // The summary takes what the heading leaves and truncates there instead of drawing over it at large font sizes.
        summary.setHorizontalAlignment(SwingConstants.RIGHT); summary.setBorder(JBUI.Borders.emptyLeft(12));
        valueLabelRow.add(valueHeading, BorderLayout.WEST); valueLabelRow.add(summary, BorderLayout.CENTER);
        valueLabelRow.setBorder(JBUI.Borders.empty(16, 0, 8, 0));
        JPanel valuePresentation = new JPanel(new ColumnLayout()); valuePresentation.setOpaque(false);
        valuePresentation.add(valueLabelRow); valuePresentation.add(tabs);
        valueSurface.setOpaque(false);
        valueSurface.add(valueScroll);
        valueSurface.add(copy);
        valueSurface.setComponentZOrder(copy, 0);
        for (Component hoverTarget : new Component[]{valueArea, valueScroll.getViewport(), valueScroll, copy})
            hoverTarget.addMouseListener(copyHoverListener);
        JPanel valueCard = new JPanel(new WidthAwareBorderLayout()); valueCard.setOpaque(false);
        valueCard.add(valuePresentation, BorderLayout.NORTH); valueCard.add(valueSurface, BorderLayout.CENTER);
        valueCard.add(valueResizeHandle, BorderLayout.SOUTH);
        actionsRow.setOpaque(false);
        copy.setToolTipText("Copy the raw cell value");
        copyHoverTimer.setRepeats(false);
        copy.getAccessibleContext().setAccessibleName("Copy value");
        copy.addActionListener(e -> copyText());
        refreshCopyIcon();
        edit.setToolTipText("Edit selected cell value");
        edit.getAccessibleContext().setAccessibleName("Edit selected cell value");
        apply.setToolTipText("Stage this value; Commit saves it to the database");
        apply.getAccessibleContext().setAccessibleName("Stage this value; Commit saves it to the database");
        edit.addActionListener(e -> beginEdit());
        setNull.setToolTipText("Use SQL NULL in this draft"); setNull.addActionListener(e -> selectSpecialValue(DraftKind.NULL));
        useDefault.setToolTipText("Use database default"); useDefault.addActionListener(e -> selectSpecialValue(DraftKind.DEFAULT));
        revert.setToolTipText("Revert this pending value"); revert.addActionListener(e -> actions.revert(cell));
        apply.addActionListener(e -> applyDraft()); cancel.addActionListener(e -> cancelEdit());
        format.setToolTipText("Pretty-print the JSON in this draft");
        format.addActionListener(e -> formatDraft());
        actionsRow.add(apply); actionsRow.add(useDefault); actionsRow.add(setNull); actionsRow.add(cancel); actionsRow.add(format);
        actionsRow.add(edit); actionsRow.add(revert);
        actionGroup.setOpaque(false);
        actionGroup.add(actionsRow);
        valueBlock = new JPanel(new WidthAwareBorderLayout()); valueBlock.setOpaque(false);
        valueBlock.setAlignmentX(Component.LEFT_ALIGNMENT);
        valueBlock.setBorder(JBUI.Borders.emptyBottom(8));
        valueBlock.add(actionGroup, BorderLayout.SOUTH);
        validation.setVisible(false);
        validation.setBorder(JBUI.Borders.emptyBottom(8)); // keeps the notice off the action buttons
        JPanel valueAndFeedback = new JPanel(new WidthAwareBorderLayout(0, JBUI.scale(8)));
        valueAndFeedback.setOpaque(false);
        valueAndFeedback.add(valueCard, BorderLayout.CENTER);
        valueAndFeedback.add(validation, BorderLayout.SOUTH);
        valueBlock.add(valueAndFeedback, BorderLayout.CENTER);
        metadata.setLayout(new ColumnLayout());
        metadata.setOpaque(false);
        metadata.setAlignmentX(Component.LEFT_ALIGNMENT);
        lower.setOpaque(false); lower.setLayout(new ColumnLayout());
        lower.setAlignmentX(Component.LEFT_ALIGNMENT);
        lower.add(metadata);
        tableNote = new JPanel(new ColumnLayout()); tableNote.setOpaque(false);
        tableNote.setAlignmentX(Component.LEFT_ALIGNMENT);
        tableNoteLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        tableNoteText.setOpaque(false); tableNoteText.add(tableNoteLabel);
        editTable.setIcon(Icons.TABLE);
        editTable.setAlignmentX(Component.LEFT_ALIGNMENT);
        editTable.addActionListener(e -> actions.editTable());
        JPanel editTableRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        editTableRow.setOpaque(false); editTableRow.add(editTable);
        editTableRow.setBorder(JBUI.Borders.emptyTop(8));
        tableNote.add(tableNoteText); tableNote.add(editTableRow);
        tableNote.setBorder(JBUI.Borders.empty(24, 0, 16, 0));
        lower.add(tableNote);
        footer.add(footerLabel, BorderLayout.CENTER);
        bottomDock.add(footer, BorderLayout.SOUTH);
        bottomDock.setBorder(JBUI.Borders.empty(0, 24));
        add(bottomDock, BorderLayout.SOUTH);
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "escape");
        getActionMap().put("escape", new AbstractAction() { public void actionPerformed(ActionEvent e) { handleEscape(); } });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK), "apply");
        getActionMap().put("apply", new AbstractAction() { public void actionPerformed(ActionEvent e) { if (editing) applyDraft(); } });
        valueArea.addMouseListener(new MouseAdapter() { public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && cell != null && cell.editable()) beginEdit(); } });
        // Attribute changes (JSON coloring) fire changedUpdate; only inserted and removed text is an edit.
        Runnable typed = () -> { if (editing && !updatingDraftValue) { draftKind = DraftKind.TEXT; recolorLater(); updateValueTools(); updateEnabled(); actions.draftChanged(); } };
        valueArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { typed.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { typed.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { }
        });
        renderEmpty();
        lastLookAndFeel = UIManager.getLookAndFeel();
        refreshTheme();
    }

    @Override public void updateUI() {
        super.updateUI();
        if (valueArea != null) SwingUtilities.invokeLater(this::refreshTheme);
    }

    private void resizeValueArea(int height) {
        dismissCopiedHint();
        int bounded = Math.max(JBUI.scale(72), Math.min(JBUI.scale(640), height));
        valueScroll.setPreferredSize(new Dimension(100, bounded));
        content.revalidate(); revalidate(); repaint();
    }

    @Override public void removeNotify() {
        copyHoverTimer.stop(); copyHovered = false;
        dismissCopiedHint();
        super.removeNotify();
    }

    @Override public void doLayout() {
        header.setSize(getWidth(), header.getHeight());
        Insets insets = getInsets();
        int contentWidth = Math.max(1, getWidth() - insets.left - insets.right);
        if (bodyScroll.getVerticalScrollBar().isVisible())
            contentWidth = Math.max(1, contentWidth - bodyScroll.getVerticalScrollBar().getPreferredSize().width);
        content.setSize(contentWidth, content.getHeight());
        // Keep the value viewport stable across formatted/raw, editing and cancellation.
        // The surrounding body scrolls when the inspector is too short for its content.
        super.doLayout();
    }

    private static void styleTextToggle(AbstractButton button) {
        button.setOpaque(false); button.setFocusPainted(true);
        button.setMargin(new Insets(0, 0, 0, 0));
    }
    boolean showCell(Cell cell) {
        ensureCurrentTheme();
        boolean same = this.cell != null && cell != null && Objects.equals(this.cell.tableName(), cell.tableName())
                && this.cell.modelRow() == cell.modelRow() && this.cell.modelColumn() == cell.modelColumn();
        // Selection may change while typing; keep the draft attached to its original cell.
        if (!same && editing) return false;
        if (!same) dismissCopiedHint();
        if (!same) { editing = false; draft = null; draftKind = DraftKind.TEXT; }
        this.cell = cell; this.column = null; columnMode = false; rebuild();
        return true;
    }
    boolean showColumn(Column column) {
        ensureCurrentTheme();
        if (editing) return false;
        dismissCopiedHint();
        this.column = column; this.cell = null; columnMode = true; editing = false; draft = null; rebuild();
        return true;
    }
    private void ensureCurrentTheme() {
        if (lastLookAndFeel != UIManager.getLookAndFeel()) {
            lastLookAndFeel = UIManager.getLookAndFeel();
            SwingUtilities.updateComponentTreeUI(this);
            refreshTheme();
        }
    }
    boolean isColumnMode() { return columnMode; }
    boolean isEditing() { return editing; }
    boolean finishEditing() {
        if (!editing) return true;
        if (!hasDraftChange()) { cancelEdit(); return true; }
        updateFooter(); valueArea.requestFocusInWindow();
        return false;
    }
    boolean hasDraftChange() {
        return editing && switch (draftKind) {
            case TEXT -> !Objects.equals(draft, valueArea.getText());
            case NULL -> cell == null || cell.value() != null;
            case DEFAULT -> cell == null || cell.value() != RowDefaults.Value.USE_DEFAULT;
        };
    }
    String draftText() { return hasDraftChange() ? valueArea.getText() : null; }
    String draftKind() { return draftKind.name(); }
    void restoreDraft(Cell cell, String text) {
        restoreDraft(cell, text, "TEXT");
    }
    void restoreDraft(Cell cell, String text, String kind) {
        showCell(cell);
        // Recovery must not depend on metadata being available yet. Staging still
        // requires a fresh editable snapshot, so recovered text cannot bypass validation.
        draft = CellValuePresentation.editable(cell.value());
        viewingActionsHeight = actionGroup.getPreferredSize().height;
        editing = true; valueArea.setEditable(true); valueArea.setText(text);
        try { draftKind = DraftKind.valueOf(kind == null ? "TEXT" : kind); }
        catch (IllegalArgumentException ignored) { draftKind = DraftKind.TEXT; }
        recolor(); updateEnabled();
    }
    void cancelEditing() { cancelEdit(); }
    int inspectedRow() { return cell == null ? -1 : cell.modelRow(); }
    int inspectedColumn() { return cell != null ? cell.modelColumn() : column == null ? -1 : column.modelColumn(); }
    boolean handleEscape() { cancelEdit(); actions.close(); return true; }
    void setBusy(boolean busy) { this.busy = busy; updateEnabled(); }

    private void rebuild() {
        content.removeAll();
        if (!columnMode) content.add(valueBlock);
        content.add(lower);
        lower.setVisible(true);
        metadata.removeAll();
        if (columnMode && column != null) buildColumn();
        else if (cell != null) buildCell();
        else renderEmpty();
        refreshSectionBorder();
        refreshMetadataColors(metadata);
        metadata.revalidate(); lower.revalidate(); content.revalidate();
        resizeContentBlocks();
        content.repaint(); updateEnabled();
    }
    private void resizeContentBlocks() {
        if (content != null) content.revalidate();
    }
    private void updateFooter() {
        footerLabel.setText(editing ? "Editing this cell · Stage change or Cancel · Esc cancels and closes"
                : cell != null && cell.validationError() != null && !cell.validationError().isBlank() ? "Invalid value · Fix before committing"
                : cell != null && cell.modified() ? "Pending change · Commit to save to database"
                : columnMode ? "Inspecting column · Esc to close" : "Follows cell selection · Esc to close");
        footer.revalidate(); footer.repaint();
    }
    private void buildCell() {
        valueScroll.setVisible(true); edit.setVisible(true);
        valueBlock.setVisible(true); tableNote.setVisible(true);
        ColumnMetadata c = cell.column();
        prepareViews();
        eyebrow.setText(safe(cell.tableName()));
        eyebrow.setToolTipText(safe(cell.tableName()));
        title.setText(c == null ? "Cell value" : c.getName());
        title.setToolTipText(title.getText());
        identity.setText("Row " + (cell.modelRow() + 1) + " · Column " + (cell.modelColumn() + 1));
        identity.setToolTipText(identity.getText());
        summary.setText(valueSummary(editing ? valueArea.getText() : cell.value()));
        edit.setText("Edit value"); if (!editing) renderValue();
        if (c != null) {
            addSection("Column");
            addMetadata("SQL type", c.getFormattedType());
            addMetadata("Nullable", c.isNullable() ? "Yes" : "No");
            addMetadata("Default", c.getDefaultValue() == null ? "—" : c.getDefaultValue());
            if (c.isPrimaryKey()) addMetadata("Primary key", "Yes");
            if (c.isForeignKey()) addMetadata("Foreign key", "Yes");
            if (c.isGenerated() || c.isAutoIncrement()) addMetadata("Generated", c.isAutoIncrement() ? "Auto increment" : "Yes");
        }
        boolean invalid = cell.validationError() != null && !cell.validationError().isBlank();
        refreshValidation();
        valueScroll.putClientProperty("JComponent.outline", invalid ? "error" : null);
        refreshValueBorder();
        if (cell.editabilityHint() != null && !cell.editabilityHint().isBlank()) addMetadata("", cell.editabilityHint());
        editTable.setEnabled(!cell.view());
    }
    private void buildColumn() {
        ColumnMetadata c = column.column();
        eyebrow.setText(safe(column.tableName()));
        eyebrow.setToolTipText(safe(column.tableName()));
        title.setText(c == null ? "Column details" : c.getName());
        title.setToolTipText(title.getText());
        identity.setText("Column " + (column.modelColumn() + 1) + "  ·  Structure");
        identity.setToolTipText(null);
        summary.setText(c == null ? "" : c.getFormattedType());
        valueBlock.setVisible(false); tableNoteText.setVisible(true); tableNote.setVisible(true); editTable.setVisible(true);
        apply.setVisible(false); cancel.setVisible(false);
        if (c != null) {
            addSection("Definition");
            addMetadata("SQL type", c.getFormattedType());
            addMetadata("Position", Integer.toString(column.modelColumn() + 1));
            addMetadata("Default", c.getDefaultValue() == null ? "—" : c.getDefaultValue());
            if (c.isGenerated() || c.isAutoIncrement()) addMetadata("Generated", c.isAutoIncrement() ? "Auto increment" : "Yes");
            if (c.getColumnSize() > 0 && !c.getFormattedType().contains("(")) addMetadata("Size", Integer.toString(c.getColumnSize()));
            if (c.getDecimalDigits() > 0) addMetadata("Scale", Integer.toString(c.getDecimalDigits()));
            addSection("Constraints");
            addMetadata("Nullable", c.isNullable() ? "Yes" : "No");
            addMetadata("Primary key", c.isPrimaryKey() ? "Yes" : "No");
            addMetadata("Foreign key", c.isForeignKey() ? "Yes" : "No");
        }
        editTable.setEnabled(!column.view());
    }
    private void addSection(String name) {
        JLabel label = new JLabel(name);
        if ("Column".equals(name)) { label.setIcon(Icons.COLUMN); label.setIconTextGap(JBUI.scale(8)); }
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.putClientProperty("lattice.section", Boolean.TRUE);
        label.setFont(bodyFont().deriveFont(Font.BOLD));
        label.setBorder(JBUI.Borders.empty(12, 0, 8, 0));
        metadata.add(label);
    }
    private void renderEmpty() { eyebrow.setText(""); title.setText("Cell details"); identity.setText("Select a cell to inspect its value"); summary.setText(""); valueArea.setText(""); metadata.removeAll(); if (valueBlock != null) valueBlock.setVisible(true); if (tableNote != null) tableNote.setVisible(false); apply.setVisible(false); cancel.setVisible(false); }
    private void addMetadata(String name, String value) {
        metadata.add(new MetadataRow(name, safe(value)));
    }
    /** Chooses the views for the cell's value and the one to show: the column's last choice while it applies, else the first. */
    private void prepareViews() {
        image = null;
        views = CellValuePresentation.views(cell.value());
        if (views != null && views.first() == CellValuePresentation.View.IMAGE) {
            image = ValueImageView.decode((byte[]) cell.value());
            if (image == null) views = new CellValuePresentation.Views(CellValuePresentation.View.HEX, CellValuePresentation.View.TEXT);
        }
        structuredValue = views != null;
        CellValuePresentation.View chosen = chosenViews.get(viewKey());
        rawMode = views != null && chosen == views.second();
        if (views != null) {
            formattedTab.setText(views.first().label); rawTab.setText(views.second().label);
            formattedTab.setToolTipText(viewTip(views.first())); rawTab.setToolTipText(viewTip(views.second()));
            for (AbstractButton button : new AbstractButton[]{formattedTab, rawTab}) sizeControl(button);
        }
    }
    private String viewKey() { return cell == null ? "" : cell.tableName() + "#" + cell.modelColumn(); }
    private static String viewTip(CellValuePresentation.View view) {
        return switch (view) {
            case JSON -> "Formatted and colored JSON; the stored value is unchanged";
            case TEXT -> "The stored value as text";
            case IMAGE -> "Preview the image";
            case HEX -> "Offset, bytes in hex and their printable characters";
        };
    }
    private void chooseView(boolean second) {
        rawMode = second;
        if (views != null) chosenViews.put(viewKey(), second ? views.second() : views.first());
        if (!editing) { renderValue(); updateValueTools(); }
        updateTabs();
    }
    /** The view shown now, or null for plain text with no choice. */
    private CellValuePresentation.View currentView() {
        return cell == null || columnMode || views == null ? null : rawMode ? views.second() : views.first();
    }
    private static byte[] bytesOf(Object value) {
        return value instanceof byte[] bytes ? bytes : value instanceof com.segfault03.ideadb.model.TruncatedValue cut && cut.preview() instanceof byte[] bytes ? bytes : null;
    }
    /** Bytes a hex row: 16 when the value area fits them, else 8. */
    private int hexRowFor() {
        FontMetrics metrics = valueArea.getFontMetrics(valueArea.getFont());
        Insets insets = valueArea.getInsets();
        int wide = metrics.charWidth('0') * (6 + 40 + 16) + insets.left + insets.right + JBUI.scale(16);
        return valueScroll.getViewport().getWidth() >= wide ? 16 : 8;
    }
    /** True while the value is edited as JSON: a JSON-typed column, or a value that opened in the JSON view. */
    private boolean jsonDraft() {
        return editing && draftKind == DraftKind.TEXT && cell != null && (jsonColumn() || views != null && views.first() == CellValuePresentation.View.JSON);
    }
    private boolean jsonColumn() {
        String type = cell == null || cell.column() == null ? null : cell.column().getTypeName();
        if (type == null) return false;
        // A domain or user type named JSON comes schema-qualified from some drivers (HSQLDB reports PUBLIC.JSON).
        String name = type.substring(type.lastIndexOf('.') + 1).replace("\"", "");
        return name.equalsIgnoreCase("JSON") || name.equalsIgnoreCase("JSONB");
    }
    private void renderValue() {
        valueScroll.setVisible(!columnMode); valueArea.setEditable(editing);
        CellValuePresentation.View view = editing ? null : currentView();
        Object value = cell == null ? null : cell.value();
        if (view == CellValuePresentation.View.IMAGE && image != null) {
            imageView.setImage(image);
            imageView.setBackground(new JBColor(0xFFFFFF, 0x1E1F22));
            valueScroll.setViewportView(imageView);
        } else {
            if (valueScroll.getViewport().getView() != valueArea) valueScroll.setViewportView(valueArea);
            valueArea.setBorder(view == CellValuePresentation.View.HEX ? JBUI.Borders.empty(8, 10) : JBUI.Borders.empty(12));
            hexRow = hexRowFor();
            String text = editing ? draft
                    : view == CellValuePresentation.View.JSON ? CellValuePresentation.formatted(value)
                    : view == CellValuePresentation.View.HEX ? CellValuePresentation.hexDump(bytesOf(value), hexRow)
                    : view == CellValuePresentation.View.TEXT && bytesOf(value) != null ? CellValuePresentation.binaryText(bytesOf(value))
                    : CellValuePresentation.raw(value);
            valueArea.setText(text == null ? "" : text);
            recolor();
            valueArea.setCaretPosition(0);
        }
        summary.setText(valueSummary(value));
        valueArea.setBackground(new JBColor(0xFFFFFF, 0x1E1F22));
        valueArea.setForeground(JBColor.foreground());
        updateTabs();
    }
    /** Colors JSON (the JSON view and JSON drafts) and marks a draft's first problem; everything else stays plain. */
    private void recolor() {
        colorPending = false;
        boolean json = !editing ? currentView() == CellValuePresentation.View.JSON : jsonDraft();
        if (json) JsonSwingHighlighter.apply(valueArea); else JsonSwingHighlighter.clear(valueArea);
        if (jsonError != null) { valueArea.getHighlighter().removeHighlight(jsonError); jsonError = null; }
        CellValuePresentation.JsonProblem problem = jsonDraft() ? CellValuePresentation.jsonProblem(valueArea.getText()) : null;
        if (problem != null) {
            int length = valueArea.getDocument().getLength();
            int from = Math.min(problem.offset(), Math.max(0, length - 1));
            int to = Math.min(length, from + Math.max(1, tokenLength(valueArea.getText(), from)));
            try { jsonError = valueArea.getHighlighter().addHighlight(from, to, SQUIGGLE); }
            catch (javax.swing.text.BadLocationException ignored) { }
        }
        refreshValidation();
    }
    private static int tokenLength(String text, int from) {
        int end = from;
        if (end < text.length() && text.charAt(end) == '"') { end++; while (end < text.length() && text.charAt(end) != '"' && text.charAt(end) != '\n') end++; return end + 1 - from; }
        while (end < text.length() && !Character.isWhitespace(text.charAt(end)) && ",:{}[]".indexOf(text.charAt(end)) < 0) end++;
        return end - from;
    }
    /** Attribute changes are not allowed inside a document notification, so typing recolors once on the next event. */
    private void recolorLater() {
        if (colorPending) return;
        colorPending = true;
        SwingUtilities.invokeLater(() -> { if (colorPending) recolor(); });
    }
    /** One message under the value: a JSON draft's problem, else the grid's validation error, else the truncation note. */
    private void refreshValidation() {
        if (cell == null || columnMode) { validation.setVisible(false); return; }
        CellValuePresentation.JsonProblem problem = jsonDraft() ? CellValuePresentation.jsonProblem(valueArea.getText()) : null;
        String gridError = cell.validationError() != null && !cell.validationError().isBlank() ? cell.validationError() : null;
        String text; Icon icon; boolean error;
        if (problem != null) {
            text = problem.describe() + (jsonColumn() ? ". Fix it to stage." : ". The column stores text, so it can still be staged.");
            icon = jsonColumn() ? AllIcons.General.Error : AllIcons.General.Warning; error = jsonColumn();
        } else if (gridError != null && !editing) { text = gridError; icon = AllIcons.General.Error; error = true; }
        else if (!editing && cell.value() instanceof com.segfault03.ideadb.model.TruncatedValue cut) {
            text = "Showing the first " + (cut.binary() ? CellValuePresentation.size(bytesOf(cut).length) : "1 Mi chars") + " of " + cut.sizeLabel()
                    + ", read-only. Save to File writes the whole value.";
            icon = AllIcons.General.Information; error = false;
        } else { validation.setVisible(false); return; }
        validation.setText(text);
        validation.setIcon(icon);
        validation.putClientProperty("lattice.error", error);
        validation.setForeground(error ? JBColor.namedColor("Label.errorForeground", new JBColor(0xB83232, 0xFF8282)) : JBColor.foreground());
        validation.setVisible(true);
    }
    private boolean blockedByJson() {
        return jsonDraft() && jsonColumn() && CellValuePresentation.jsonProblem(valueArea.getText()) != null;
    }
    private void formatDraft() {
        if (!jsonDraft()) return;
        String text = valueArea.getText();
        String pretty = CellValuePresentation.formatted(text);
        if (!pretty.equals(text)) valueArea.setText(pretty);
    }
    private void updateTabs() {
        formattedTab.setSelected(!editing && !rawMode); rawTab.setSelected(editing || rawMode);
        wrap.setSelected(wrapLines);
        refreshTextToggle(formattedTab); refreshTextToggle(rawTab);
    }
    private void updateValueTools() {
        boolean structured = cell != null && structuredValue;
        CellValuePresentation.View view = editing ? null : currentView();
        boolean textual = view != CellValuePresentation.View.IMAGE && view != CellValuePresentation.View.HEX;
        String text = valueArea.getText();
        boolean multiline = text.contains("\n");
        formattedTab.setVisible(structured); rawTab.setVisible(structured);
        wrap.setVisible(textual && (structured || multiline || text.length() > 80));
        valueArea.setLineWrap(textual && wrapLines);
        boolean binaryValue = cell != null && !columnMode && (bytesOf(cell.value()) != null || binaryColumn());
        saveFile.setVisible(cell != null && !columnMode && cell.value() != null && cell.value() != RowDefaults.Value.USE_DEFAULT && !editing);
        saveFile.setToolTipText(cell != null && cell.value() instanceof com.segfault03.ideadb.model.TruncatedValue ? "Save the whole value to a file (reads it again from the database)" : "Save to File…");
        saveFile.getAccessibleContext().setAccessibleName("Save value to file");
        loadFile.setVisible(binaryValue && cell.editable() && !editing);
        loadFile.setEnabled(!busy);
        valueScroll.setRowHeaderView(multiline && textual ? lineNumbers : null);
        updateTabs();
        tabs.setVisible(structured || wrap.isVisible() || saveFile.isVisible() || loadFile.isVisible());
    }
    private boolean binaryColumn() {
        if (cell == null || cell.column() == null) return false;
        int type = cell.column().getDataType();
        return type == java.sql.Types.BINARY || type == java.sql.Types.VARBINARY || type == java.sql.Types.LONGVARBINARY || type == java.sql.Types.BLOB;
    }
    private void beginEdit() {
        if (cell == null || !cell.editable() || busy || editing) return;
        viewingActionsHeight = actionGroup.getPreferredSize().height;
        // Editing starts from the text in view: the JSON view's formatting, else the stored value (binary as 0x hex).
        draft = currentView() == CellValuePresentation.View.JSON ? CellValuePresentation.formatted(cell.value()) : CellValuePresentation.editable(cell.value());
        editing = true;
        if (valueScroll.getViewport().getView() != valueArea) valueScroll.setViewportView(valueArea);
        valueArea.setEditable(true); valueArea.setText(draft); recolor(); summary.setText(valueSummary(draft));
        valueArea.requestFocusInWindow(); valueArea.setCaretPosition(valueArea.getDocument().getLength()); updateEnabled();
    }
    private void applyDraft() { if (!editing || busy || cell == null || !cell.editable() || !hasDraftChange()) return; stageCurrentEdit(); }
    private void stageCurrentEdit() {
        String text = valueArea.getText(); Cell target = cell; DraftKind kind = draftKind;
        editing = false; draft = null; draftKind = DraftKind.TEXT; valueArea.setEditable(false); recolor(); updateEnabled();
        if (target != null) switch (kind) {
            case TEXT -> actions.apply(target, text);
            case NULL -> actions.setNull(target);
            case DEFAULT -> actions.useDefault(target);
        }
    }
    private void selectSpecialValue(DraftKind kind) {
        if (!editing || cell == null || busy || !cell.editable()) return;
        updatingDraftValue = true;
        try {
            valueArea.setText(kind == DraftKind.NULL ? "NULL" : "(Default)");
            draftKind = kind;
        } finally { updatingDraftValue = false; }
        recolor();
        updateEnabled(); actions.draftChanged();
    }
    private void cancelEdit() { if (!editing) return; editing = false; draft = null; draftKind = DraftKind.TEXT; renderValue(); updateEnabled(); actions.draftChanged(); }
    private void copyText() { copyToClipboard(Toolkit.getDefaultToolkit().getSystemClipboard()); }
    void copyToClipboard(java.awt.datatransfer.Clipboard clipboard) {
        String text = editing ? valueArea.getText() : CellValuePresentation.raw(cell == null ? null : cell.value());
        clipboard.setContents(new StringSelection(text), null);
        dismissCopiedHint();
        copiedHintVisible = true;
        copy.getAccessibleContext().setAccessibleDescription("Copied!");
        refreshCopyIcon();
        copiedTimer.setRepeats(false); copiedTimer.restart();
    }
    void dismissCopiedHint() {
        copiedTimer.stop(); copiedHintVisible = false;
        copy.getAccessibleContext().setAccessibleDescription(null);
        refreshCopyIcon();
    }
    private void refreshCopyIcon() {
        if (copy == null) return;
        copy.setVisible(copyHovered);
        copy.setIcon(copiedHintVisible ? COPIED_ICON : AllIcons.Actions.Copy);
        copy.setToolTipText(copiedHintVisible ? "Copied!" : "Copy the raw cell value");
        copy.repaint();
    }
    private void updateValueStates() {
        boolean editableCell = cell != null && !columnMode && cell.editable();
        boolean available = editableCell && !editing;
        boolean nullable = cell != null && cell.column() != null && cell.column().isNullable();
        setNull.setVisible(editing && !columnMode);
        boolean hasDefault = cell != null && cell.column() != null
                && (cell.column().getDefaultValue() != null || cell.column().isAutoIncrement());
        boolean defaultApplicable = cell != null && cell.column() != null
                && (cell.newRow() ? hasDefault : cell.column().getDefaultValue() != null);
        useDefault.setVisible(editing && !columnMode);
        useDefault.setEnabled(editableCell && defaultApplicable && !busy);
        useDefault.setToolTipText(!hasDefault ? "No database default is defined for this column"
                : !cell.newRow() && cell.column().getDefaultValue() == null
                ? "Generated defaults are available when inserting a new row"
                : !cell.newRow() ? "Use this column's default for the row; Commit applies it"
                : "Use the database default for this new-row cell; Commit saves it");
        revert.setVisible(available && cell.modified());
        setNull.setEnabled(editableCell && nullable && !busy);
        revert.setEnabled(!busy);
    }
    private void updateEnabled() {
        edit.setEnabled(cell != null && cell.editable() && !busy && !editing);
        edit.setVisible(cell != null && !columnMode && !editing && !cell.modified());
        apply.setEnabled(hasDraftChange() && !busy && cell != null && cell.editable() && !blockedByJson()); cancel.setEnabled(editing && !busy);
        apply.setToolTipText(blockedByJson() ? "Fix the JSON to stage it; the column only accepts valid JSON" : "Stage this value; Commit saves it to the database");
        format.setVisible(jsonDraft()); format.setEnabled(!busy && jsonDraft() && CellValuePresentation.jsonProblem(valueArea.getText()) == null);
        updateValueStates();
        formattedTab.setEnabled(!editing); rawTab.setEnabled(!editing);
        apply.setVisible(editing && !columnMode); cancel.setVisible(editing && !columnMode);
        editTable.setEnabled(!busy && (cell != null && !cell.view() || column != null && !column.view()));
        refreshTextToggle(formattedTab); refreshTextToggle(rawTab);
        updateValueTools();
        if (editing) summary.setText(hasDraftChange() ? switch (draftKind) {
            case TEXT -> valueSummary(valueArea.getText());
            case NULL -> "SQL NULL";
            case DEFAULT -> "Database default";
        } : valueSummary(cell.value()) + " · Unchanged");
        close.setToolTipText(editing ? "Cancel edit and close details" : "Close details");
        close.getAccessibleContext().setAccessibleDescription(close.getToolTipText());
        refreshValidation();
        updateFooter();
        resizeContentBlocks(); content.revalidate(); content.repaint();
    }
    private void refreshTheme() {
        if (valueArea == null) return;
        lastLookAndFeel = UIManager.getLookAndFeel();
        // The editor's own panel color, so the docked inspector reads as part of the editor chrome beside it.
        Color panelBackground = com.intellij.util.ui.UIUtil.getPanelBackground();
        setBackground(panelBackground);
        header.setBackground(panelBackground);
        footer.setBackground(panelBackground);
        bottomDock.setBackground(panelBackground);
        bodyScroll.setBackground(panelBackground);
        content.setBackground(panelBackground);
        valueArea.setBackground(new JBColor(0xFFFFFF, 0x1E1F22));
        valueArea.setForeground(JBColor.foreground());
        valueScroll.getViewport().setBackground(valueArea.getBackground());
        lineNumbers.setBackground(new JBColor(0xF4F6F9, 0x25262A));
        lineNumbers.setForeground(JBColor.namedColor("Label.infoForeground", new JBColor(0x657185, 0xABB3BE)));
        Color separator = new JBColor(0xD4D9E1, 0x41454D);
        header.setBorder(new javax.swing.border.AbstractBorder() {
            @Override public Insets getBorderInsets(Component component) { return JBUI.insets(12, 24, 17, 16); }
            @Override public Insets getBorderInsets(Component component, Insets insets) {
                insets.set(JBUI.scale(12), JBUI.scale(24), JBUI.scale(17), JBUI.scale(16));
                return insets;
            }
            @Override public void paintBorder(Component component, Graphics graphics, int x, int y, int width, int height) {
                graphics.setColor(separator);
                graphics.drawLine(x + JBUI.scale(24), y + height - 1, x + width - JBUI.scale(24) - 1, y + height - 1);
            }
        });
        refreshSectionBorder();
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, separator), JBUI.Borders.empty(12, 0)));
        refreshValueBorder();
        bodyScroll.getViewport().setBackground(content.getBackground());
        footerLabel.setForeground(new JBColor(0x657185, 0xABB3BE));
        refreshMetadataColors(content);
        Font labelFont = bodyFont();
        Font buttonFont = UIManager.getFont("Button.font");
        if (labelFont != null) {
            title.setFont(labelFont.deriveFont(Font.BOLD, labelFont.getSize2D() + JBUIScale.scale(6f)));
            eyebrow.setFont(labelFont); identity.setFont(labelFont); summary.setFont(labelFont);
            valueHeading.setFont(labelFont.deriveFont(Font.BOLD, labelFont.getSize2D() + JBUIScale.scale(1f)));
            tableNoteLabel.setFont(labelFont); footerLabel.setFont(labelFont); validation.setFont(labelFont);
            valueArea.setFont(DatabaseUi.codeFont(labelFont.getSize2D()));
        }
        if (buttonFont != null) for (AbstractButton button : new AbstractButton[]{formattedTab, rawTab, edit, copy, setNull, useDefault, revert, apply, cancel, format, editTable}) {
            button.setOpaque(false); button.setForeground(JBColor.foreground());
            button.setFont(buttonFont);
            if (!(button instanceof InspectorButton) && !(button instanceof PresentationToggle)) {
                button.setIconTextGap(JBUI.scale(4)); button.setMargin(JBUI.insets(2, 6));
            }
            sizeControl(button);
        }
        int actionHeight = JBUI.scale(28);
        for (JButton button : new JButton[]{edit, useDefault, setNull, apply, cancel, format, copy}) actionHeight = Math.max(actionHeight, button.getPreferredSize().height);
        for (JButton button : new JButton[]{edit, useDefault, setNull, apply, cancel, format, copy})
            button.setPreferredSize(new Dimension(button.getPreferredSize().width, actionHeight));
        title.setForeground(JBColor.foreground());
        summary.setForeground(new JBColor(0x667185, 0xAAB3C1));
        eyebrow.setForeground(new JBColor(0x667185, 0xAAB3C1));
        identity.setForeground(new JBColor(0x667185, 0xAAB3C1));
        tableNoteLabel.setForeground(new JBColor(0x667185, 0xAAB3C1));
        copy.setForeground(JBColor.foreground());
        cancel.setForeground(JBColor.foreground());
        refreshTextToggle(formattedTab); refreshTextToggle(rawTab);
        resizeContentBlocks();
        revalidate(); repaint();
    }
    private static void sizeControl(AbstractButton button) {
        button.setPreferredSize(null);
        Dimension nativeSize = button.getPreferredSize();
        button.setPreferredSize(new Dimension(nativeSize.width, Math.max(JBUI.scale(28), nativeSize.height)));
    }
    private void refreshValueBorder() {
        Color color = cell != null && cell.validationError() != null && !cell.validationError().isBlank()
                ? JBColor.namedColor("Label.errorForeground", new JBColor(0xB83232, 0xFF8282))
                : new JBColor(0xD4D9E1, 0x41454D);
        valueScroll.setBorder(new RoundedValueBorder(color));
    }

    private static final class RoundedValueBorder extends javax.swing.border.AbstractBorder {
        private final Color color;
        private RoundedValueBorder(Color color) { this.color = color; }
        @Override public Insets getBorderInsets(Component component) { return JBUI.insets(1); }
        @Override public Insets getBorderInsets(Component component, Insets insets) {
            insets.set(JBUI.scale(1), JBUI.scale(1), JBUI.scale(1), JBUI.scale(1));
            return insets;
        }
        @Override public void paintBorder(Component component, Graphics graphics, int x, int y, int width, int height) {
            Graphics2D g = (Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(color);
            int arc = JBUI.scale(12);
            g.drawRoundRect(x, y, width - 1, height - 1, arc, arc);
            g.dispose();
        }
    }
    private void refreshSectionBorder() {
        Color separator = new JBColor(0xD4D9E1, 0x41454D);
        lower.setBorder(columnMode ? JBUI.Borders.empty()
                : BorderFactory.createMatteBorder(1, 0, 0, 0, separator));
    }
    private static void refreshTextToggle(AbstractButton button) {
        button.setContentAreaFilled(false); button.setBorderPainted(false); button.setOpaque(false);
        button.setForeground(!button.isEnabled() ? new JBColor(0x79869A, 0x98A5B8)
                : button.isSelected() ? new JBColor(0x275DCD, 0x78A9FF) : new JBColor(0x657185, 0xABB3BE));
    }
    private static Font bodyFont() {
        return UIManager.getFont("Label.font");
    }
    private static void refreshMetadataColors(Component component) {
        Font font = bodyFont();
        if (component instanceof JTextArea text && font != null) {
            text.setFont(font); text.setForeground(Boolean.TRUE.equals(text.getClientProperty("lattice.secondary"))
                    ? new JBColor(0x657185, 0xABB3BE) : JBColor.foreground());
        }
        if (component instanceof JLabel label) {
            if (font != null) label.setFont(Boolean.TRUE.equals(label.getClientProperty("lattice.section")) ? font.deriveFont(Font.BOLD) : font);
            label.setForeground(Boolean.TRUE.equals(label.getClientProperty("lattice.error"))
                    ? JBColor.namedColor("Label.errorForeground", new JBColor(0xB83232, 0xFF8282))
                    : Boolean.TRUE.equals(label.getClientProperty("lattice.accent"))
                    ? new JBColor(0x2F65BE, 0xA6C7FF)
                    : Boolean.TRUE.equals(label.getClientProperty("lattice.secondary"))
                    ? new JBColor(0x657185, 0xABB3BE)
                    : JBColor.foreground());
            if (label.getText() != null && label.getText().startsWith("<html>"))
                BasicHTML.updateRenderer(label, label.getText());
        }
        if (component instanceof Container container)
            for (Component child : container.getComponents()) refreshMetadataColors(child);
    }
    private String valueSummary(Object value) {
        if (value == RowDefaults.Value.USE_DEFAULT) return "Database default";
        if (value == null) return "SQL NULL";
        if (value instanceof String text && text.isEmpty()) return "Empty string · 0 characters";
        if (value instanceof com.segfault03.ideadb.model.TruncatedValue cut) return cut.sizeLabel() + " · " + (cut.binary() ? CellValuePresentation.size(bytesOf(cut).length) : "1 Mi") + " loaded";
        if (value instanceof byte[] bytes) {
            String format = CellValuePresentation.binaryFormat(bytes);
            java.awt.image.BufferedImage picture = cell != null && value == cell.value() ? image : null;
            String size = String.format(java.util.Locale.ROOT, "%,d %s", bytes.length, bytes.length == 1 ? "byte" : "bytes");
            return picture != null ? format + " · " + picture.getWidth() + " × " + picture.getHeight() + " · " + CellValuePresentation.size(bytes.length)
                    : format != null ? format + " · " + size : size;
        }
        String s = CellValuePresentation.raw(value);
        int characters = s.codePointCount(0, s.length());
        long lines = s.chars().filter(c -> c == '\n').count() + 1;
        return (CellValuePresentation.isStructured(value) ? "JSON · " : "")
                + String.format(java.util.Locale.ROOT, "%,d", characters) + (characters == 1 ? " character" : " characters")
                + (lines > 1 ? String.format(java.util.Locale.ROOT, " · %,d lines", lines) : "");
    }
    private static String safe(String s) { return s == null ? "" : s; }
}
