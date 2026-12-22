package com.segfault03.ideadb.ui;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.ImageUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.model.DatabaseType;

import javax.swing.*;
import java.awt.*;
import java.util.Objects;
import java.util.function.Consumer;
import java.beans.PropertyChangeListener;
import java.awt.event.ActionEvent;

/** Shared spacing and quiet native action styling for database editor controls. */
public final class DatabaseUi {
    public static final Color POSITIVE_ACTION_COLOR = new JBColor(new Color(0x2E7D32), new Color(0x238636));
    /** The platform's default-button blue, for the one action a dialog or editor is for. */
    public static final Color PRIMARY_ACTION_COLOR = JBColor.namedColor("Button.default.startBackground", new JBColor(0x3574F0, 0x3574F0));
    /** Environment tag text; each pair keeps 4.5:1 on the light and dark panel backgrounds. */
    public static Color environmentColor(com.segfault03.ideadb.model.Environment environment) {
        return switch (environment) {
            case PRODUCTION -> new JBColor(0xAD241D, 0xF2B8B5);
            case STAGING -> new JBColor(0x855000, 0xF0BE6E);
            case DEVELOPMENT -> new JBColor(0x2A56A3, 0xB4CEFB);
            case LOCAL, NONE -> new JBColor(0x3D6829, 0xB4D9A3);
        };
    }
    public static final Color DESTRUCTIVE_ACTION_COLOR = new JBColor(new Color(0xC62828), new Color(0xC43D3D));
    // The new UI's toggled tool button fill; a theme's pressed color can be its light default under a dark theme.
    /**
     * Secondary text derived from the theme's own label and panel colors. The themes' Label.infoForeground measures about
     * 2.9:1 in dark and 3.5:1 in light; this mix stays above the 4.5:1 WCAG minimum for body text in both.
     */
    public static final Color SECONDARY_TEXT = JBColor.lazy(() -> secondaryText(
            com.intellij.util.ui.UIUtil.getPanelBackground(), com.intellij.util.ui.UIUtil.getLabelForeground()));

    /** The softest mix of {@code foreground} into {@code background} that keeps 4.5:1, or {@code foreground} itself. */
    static Color secondaryText(Color background, Color foreground) {
        for (int step = 6; step < 10; step++) {
            Color candidate = com.intellij.ui.ColorUtil.mix(background, foreground, step / 10.0);
            if (contrast(background, candidate) >= 4.5) return candidate;
        }
        return foreground;
    }

    static double contrast(Color a, Color b) {
        double first = luminance(a), second = luminance(b);
        return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
    }

    private static double luminance(Color color) {
        double[] channels = {color.getRed() / 255.0, color.getGreen() / 255.0, color.getBlue() / 255.0};
        for (int i = 0; i < 3; i++)
            channels[i] = channels[i] <= 0.03928 ? channels[i] / 12.92 : Math.pow((channels[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
    }
    private static final Color TOGGLED_ACTION_BACKGROUND = new JBColor(new Color(0xDFE1E5), new Color(0x43454A));

    private DatabaseUi() {}

    /**
     * The editor's code font at {@code size}, for SQL, URLs and values shown outside an editor. The logical
     * monospaced font is a fallback only (it is Courier on Windows) for runs without an application.
     */
    public static Font codeFont(float size) {
        Font font = null;
        if (com.intellij.openapi.application.ApplicationManager.getApplication() != null) {
            try {
                font = com.intellij.openapi.editor.colors.EditorColorsManager.getInstance().getGlobalScheme()
                        .getFont(com.intellij.openapi.editor.colors.EditorFontType.PLAIN);
            } catch (RuntimeException unavailable) {
                font = null;
            }
        }
        return (font == null ? new Font(Font.MONOSPACED, Font.PLAIN, 1) : font).deriveFont(Font.PLAIN, size);
    }

    /** Native IDEA popup painting, palette, borders and window handling in every theme. */
    public static JPopupMenu popupMenu() { return configurePopup(new com.intellij.openapi.ui.JBPopupMenu()); }

    private static JPopupMenu configurePopup(JPopupMenu popup) {
        paintSurface(popup);
        popup.setLightWeightPopupEnabled(false);
        if (!Boolean.TRUE.equals(popup.getClientProperty("lattice.popupThemeRefresh"))) {
            popup.putClientProperty("lattice.popupThemeRefresh", Boolean.TRUE);
            java.util.concurrent.atomic.AtomicReference<java.util.List<Integer>> applied =
                    new java.util.concurrent.atomic.AtomicReference<>(popupPalette());
            popup.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
                @Override public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent event) {
                    paintSurface(popup);
                    // Cached popup menus live outside the editor's component tree, so IDE
                    // theme switches do not necessarily update their UI or child items.
                    // Refreshing only on a palette change keeps a fresh menu's first paint
                    // single: a mid-show UI reinstall leaves stale pixels in the translucent
                    // popup window that the hover repaint then draws over.
                    java.util.List<Integer> palette = popupPalette();
                    if (palette.equals(applied.getAndSet(palette))) return;
                    SwingUtilities.updateComponentTreeUI(popup);
                    paintSurface(popup); popup.setLightWeightPopupEnabled(false);
                }
                @Override public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent event) {}
                @Override public void popupMenuCanceled(javax.swing.event.PopupMenuEvent event) {}
            });
        }
        return popup;
    }

    /**
     * The popup is the opaque surface and its items are transparent. Outside macOS nothing else in IDEA's heavyweight
     * popup window is opaque, so a hover repaint starts at the first opaque component and draws over whatever Swing's
     * back buffer holds there. An opaque item would be that start, but Swing's menu item UI fills a hovered item with
     * the selection color alone, and a translucent one (Armada Light's is 20% blue) leaves another row's pixels showing.
     * Starting at the popup, its UI fills the theme background first and the selection is drawn over it.
     */
    private static void paintSurface(JPopupMenu popup) {
        popup.setOpaque(true);
        for (Component child : popup.getComponents())
            if (child instanceof JMenuItem item) item.setOpaque(false);
    }

    /** Look-and-feel identity and the resolved colors a popup menu paints with, for detecting a theme change. */
    private static java.util.List<Integer> popupPalette() {
        java.util.List<Integer> palette = new java.util.ArrayList<>();
        palette.add(System.identityHashCode(UIManager.getLookAndFeel()));
        for (String key : new String[]{"PopupMenu.background", "MenuItem.background", "MenuItem.foreground",
                "MenuItem.selectionBackground", "MenuItem.selectionForeground"}) {
            Color color = UIManager.getColor(key);
            palette.add(color == null ? null : color.getRGB());
        }
        return palette;
    }

    /** Match JBPopupMenu's surface/window settings for Swing's internally owned submenus. */
    public static JMenu submenu(String text) {
        return new JMenu(text) {
            @Override public JPopupMenu getPopupMenu() {
                JPopupMenu popup = super.getPopupMenu();
                // Swing creates this popup itself; give it the same surface and window settings.
                return configurePopup(popup);
            }
        };
    }

    /**
     * Shows {@code item} at {@code index}, or takes it out of the menu. IDEA's popup layout logs an error for every
     * item that is hidden with {@code setVisible(false)}.
     */
    static void showItem(JPopupMenu menu, JMenuItem item, int index, boolean shown) {
        boolean present = menu.getComponentIndex(item) >= 0;
        if (present == shown) return;
        if (!shown) { menu.remove(item); return; }
        SwingUtilities.updateComponentTreeUI(item); // the theme may have changed while the item was out
        menu.insert(item, index);
    }

    /** Every connection entry point offers the same database choice. */
    public static JPopupMenu connectionMenu(Consumer<DatabaseType> choose) {
        JPopupMenu menu = popupMenu();
        for (DatabaseType type : DatabaseType.values()) {
            JMenuItem item = new JMenuItem(type.getDisplayName() + "…", Icons.dataSource(type, 16));
            item.addActionListener(event -> choose.accept(type));
            menu.add(item);
        }
        return menu;
    }

    public enum Tone { NORMAL, BUSY, SUCCESS, WARNING, ERROR }

    /** Text and native glyphs keep status meaning clear without relying on color. */
    public static void status(JLabel label, String text, Tone tone) {
        label.setText(text);
        label.setToolTipText(text);
        label.getAccessibleContext().setAccessibleDescription(text);
        label.setIcon(switch (tone) {
            case NORMAL -> null;
            case BUSY -> com.intellij.ui.AnimatedIcon.Default.INSTANCE;
            case SUCCESS -> com.intellij.icons.AllIcons.General.GreenCheckmark;
            case WARNING -> com.intellij.icons.AllIcons.General.Warning;
            case ERROR -> com.intellij.icons.AllIcons.General.Error;
        });
        label.setForeground(switch (tone) {
            case ERROR -> JBColor.namedColor("Label.errorForeground", new JBColor(0xB83232, 0xFF8282));
            case WARNING -> JBColor.namedColor("Label.warningForeground", new JBColor(0x88600C, 0xE5BA6A));
            default -> javax.swing.UIManager.getColor("Label.foreground");
        });
    }

    public static boolean confirmDestructive(com.intellij.openapi.project.Project project,
                                             String title, String message, String action) {
        // Cancel is the default button, so Enter never drops, truncates or deletes.
        return com.intellij.openapi.ui.Messages.showDialog(project, message, title, new String[]{action, "Cancel"}, 1,
                com.intellij.openapi.ui.Messages.getWarningIcon()) == 0;
    }

    public static JButton action(String text, Icon icon, String tooltip) {
        JButton button = new ActionButton(text, icon);
        button.setToolTipText(tooltip);
        button.getAccessibleContext().setAccessibleName(tooltip);
        configureActionSizing(button);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setDefaultCapable(false);
        button.setFocusPainted(false); // The focus cue is painted with the native theme color.
        button.setRolloverEnabled(true);
        installFocusVisibility(button);
        return button;
    }

    /** Shared geometry for table toolbar and inspector actions, independent of their paint. */
    static void configureActionSizing(AbstractButton button) {
        button.setBorder(JBUI.Borders.empty(4, 6));
        // Darcula subtracts both border insets and the Swing button margin.
        // The border supplies our explicit padding; do not count that margin twice.
        button.setMargin(new Insets(0, 0, 0, 0));
        // IDEA reapplies its native four-pixel gap on every theme change.
        button.setIconTextGap(JBUI.scale(4));
    }

    static Dimension actionPreferredSize(AbstractButton button) {
        Dimension content = javax.swing.plaf.basic.BasicGraphicsUtils.getPreferredButtonSize(button, button.getIconTextGap());
        return new Dimension(Math.max(JBUI.scale(28), content.width), Math.max(JBUI.scale(28), content.height));
    }

    /** Dialog actions include all padding required by the active native button UI. */
    public static JButton dialogAction(String text, Icon icon, String tooltip) {
        JButton button = new DialogButton(text, icon);
        button.setToolTipText(tooltip);
        button.getAccessibleContext().setAccessibleName(tooltip);
        button.setIconTextGap(JBUI.scale(5));
        return button;
    }

    /** Quiet inspector actions still reserve the text area required by the native painter. */
    public static JButton inspectorAction(String text, Icon icon, String tooltip) {
        ActionButton button = (ActionButton) action(text, icon, tooltip);
        button.nativeTextSizing = true;
        return button;
    }

    /** Mouse interaction stays quiet; Tab/Shift+Tab and keyboard interaction show focus. */
    static void installFocusVisibility(JComponent component) {
        installMouseFocus(component, component);
        for (Component child : component.getComponents())
            if (child instanceof JButton button) installMouseFocus(button, component);
        if (Boolean.TRUE.equals(component.getClientProperty("lattice.focusVisibilityInstalled"))) return;
        component.putClientProperty("lattice.focusVisibilityInstalled", Boolean.TRUE);
        component.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusGained(java.awt.event.FocusEvent event) {
                if (event.getCause() == java.awt.event.FocusEvent.Cause.TRAVERSAL_FORWARD
                        || event.getCause() == java.awt.event.FocusEvent.Cause.TRAVERSAL_BACKWARD
                        || event.getCause() == java.awt.event.FocusEvent.Cause.TRAVERSAL_UP
                        || event.getCause() == java.awt.event.FocusEvent.Cause.TRAVERSAL_DOWN)
                    component.putClientProperty("lattice.mouseFocus", Boolean.FALSE);
                component.repaint();
            }
            @Override public void focusLost(java.awt.event.FocusEvent event) { component.repaint(); }
        });
        component.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override public void keyPressed(java.awt.event.KeyEvent event) {
                component.putClientProperty("lattice.mouseFocus", Boolean.FALSE);
                component.repaint();
            }
        });
    }

    private static void installMouseFocus(JComponent target, JComponent component) {
        if (target.getClientProperty("lattice.mouseFocusOwner") == component) return;
        target.putClientProperty("lattice.mouseFocusOwner", component);
        target.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent event) {
                component.putClientProperty("lattice.mouseFocus", Boolean.TRUE);
                component.repaint();
            }
        });
    }

    static boolean isFocusVisible(JComponent component) {
        return !Boolean.TRUE.equals(component.getClientProperty("lattice.mouseFocus"));
    }

    static void onTextChange(javax.swing.text.JTextComponent input, Runnable update) {
        input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { update.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { update.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { update.run(); }
        });
    }

    /** Highlights an enabled toolbar action while leaving disabled actions in the native quiet style. */
    public static void setActionEmphasis(JButton button, Color color) {
        if (button instanceof ActionButton actionButton) actionButton.setEmphasisColor(color);
        if (button instanceof DialogButton dialogButton) dialogButton.setEmphasisColor(color);
    }

    /** The icon in one opaque color, keeping its alpha, scale and antialiasing. */
    static Icon solidColorIcon(Icon icon, Color color) {
        Color opaque = new Color(color.getRGB() & 0x00FFFFFF);
        return new Icon() {
            @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
                int width = getIconWidth(), height = getIconHeight();
                if (width <= 0 || height <= 0) return;
                var image = ImageUtil.createImage(graphics, width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                Graphics2D painter = image.createGraphics();
                try {
                    icon.paintIcon(component, painter, 0, 0);
                    painter.setComposite(AlphaComposite.SrcIn);
                    painter.setColor(opaque);
                    painter.fillRect(0, 0, width, height);
                } finally { painter.dispose(); }
                UIUtil.drawImage(graphics, image, x, y, null);
            }
            @Override public int getIconWidth() { return icon.getIconWidth(); }
            @Override public int getIconHeight() { return icon.getIconHeight(); }
        };
    }

    /** Native sizing, focus ring, border and surface geometry shared with Cancel/Close. */
    private static final class DialogButton extends JButton {
        private Icon plainIcon, emphasizedIcon;
        private Color emphasisColor;

        DialogButton(String text, Icon icon) { super(text, icon); plainIcon = icon; setOpaque(false); }

        private void setEmphasisColor(Color color) {
            if (Objects.equals(emphasisColor, color)) return;
            emphasisColor = color;
            emphasizedIcon = color == null || plainIcon == null ? plainIcon : solidColorIcon(plainIcon, Color.WHITE);
            putClientProperty("lattice.action.emphasis", color);
            refreshAppearance();
        }

        @Override public void setEnabled(boolean enabled) { super.setEnabled(enabled); refreshAppearance(); }
        @Override public void updateUI() { super.updateUI(); refreshAppearance(); }
        @Override public Color getForeground() {
            return isEnabled() && emphasisColor != null ? Color.WHITE : super.getForeground();
        }

        private void refreshAppearance() {
            setOpaque(false); // The native UI paints the rounded surface inside its focus-ring bounds.
            boolean emphasized = isEnabled() && emphasisColor != null;
            // Supported native theme properties preserve the same painted bounds as Cancel.
            putClientProperty("JButton.backgroundColor", emphasized ? emphasisColor : null);
            putClientProperty("JButton.borderColor", emphasized ? emphasisColor.darker() : null);
            setBackground(emphasized ? emphasisColor : UIManager.getColor("Button.background"));
            if (plainIcon != null) setIcon(emphasized ? emphasizedIcon : plainIcon);
            repaint();
        }
    }

    /** A popup view of an existing action; state and callbacks still belong to that action. */
    static JButton mirrorAction(JButton source) {
        Icon icon = source instanceof ActionButton action ? action.defaultIcon : source.getIcon();
        ActionButton copy = (ActionButton) action(source.getText(), icon, source.getToolTipText());
        copy.source = source;
        copy.iconOnly = source.getIcon() != null && source.getText() != null && !source.getText().isEmpty();
        copy.copySourceState();
        copy.addActionListener(event -> {
            if (!source.isEnabled()) return;
            ActionEvent forwarded = new ActionEvent(copy, event.getID(), event.getActionCommand(), event.getWhen(), event.getModifiers());
            for (var listener : source.getActionListeners()) listener.actionPerformed(forwarded);
        });
        return copy;
    }

    private static final class ActionButton extends JButton {
        private final Icon defaultIcon;
        private Color emphasisColor;
        private JButton source;
        private boolean iconOnly;
        private boolean nativeTextSizing;
        private Icon disabledGlyph;
        private Icon disabledSource;
        private Color disabledColor;
        private final PropertyChangeListener sourceChanges = event -> copySourceState();
        // Kept off the button model: look-and-feels paint a selected JButton with their own,
        // sometimes light, toggle fill that hides the text in dark themes.
        private boolean toggled;

        private ActionButton(String text, Icon icon) {
            super(text, icon);
            defaultIcon = icon;
        }

        @Override public boolean isSelected() { return toggled; }

        @Override public void setSelected(boolean selected) {
            if (toggled == selected) return;
            toggled = selected;
            firePropertyChange("lattice.action.toggled", !selected, selected);
            repaint();
        }

        @Override public Icon getDisabledIcon() {
            Icon icon = defaultIcon == null ? getIcon() : defaultIcon;
            if (icon == null) return null;
            Color color = UIManager.getColor("Button.disabledText");
            if (color == null) color = JBColor.namedColor("Label.disabledForeground", JBColor.GRAY);
            if (disabledGlyph == null || disabledSource != icon || !Objects.equals(disabledColor, color)) {
                disabledGlyph = solidColorIcon(icon, color);
                disabledSource = icon;
                disabledColor = color;
            }
            return disabledGlyph;
        }

        @Override public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            if (!enabled && getModel() != null) clearInteractionState();
        }

        private void clearInteractionState() {
            getModel().setArmed(false);
            getModel().setPressed(false);
            getModel().setRollover(false);
        }

        private void copySourceState() {
            if (source == null) return;
            setText(iconOnly ? "" : source.getText());
            setEnabled(source.isEnabled());
            setSelected(source.isSelected());
            setBorder(iconOnly ? JBUI.Borders.empty(4, 6) : source.getBorder());
            setIconTextGap(source.getIconTextGap());
            setToolTipText(source.getToolTipText());
            getAccessibleContext().setAccessibleName(source.getAccessibleContext().getAccessibleName());
            setEmphasisColor(source instanceof ActionButton action ? action.emphasisColor : null);
        }

        @Override public void addNotify() {
            super.addNotify();
            if (source != null) {
                source.addPropertyChangeListener(sourceChanges);
                copySourceState();
            }
        }

        @Override public void removeNotify() {
            if (source != null) source.removePropertyChangeListener(sourceChanges);
            clearInteractionState();
            super.removeNotify();
        }

        private void setEmphasisColor(Color color) {
            if (Objects.equals(emphasisColor, color)) return;
            emphasisColor = color;
            setBackground(color);
            setForeground(color == null ? null : Color.WHITE);
            // Colorize preserves source brightness: gray glyphs would stay gray on white.
            setIcon(color == null || defaultIcon == null ? defaultIcon : solidColorIcon(defaultIcon, Color.WHITE));
            putClientProperty("lattice.action.emphasis", color);
            repaint();
        }

        @Override public Dimension getPreferredSize() {
            // Toolbar actions use compact content sizes; dialog actions are native JButtons.
            Dimension content = actionPreferredSize(this);
            if (nativeTextSizing) {
                Dimension nativeSize = super.getPreferredSize();
                content.width = Math.max(content.width, nativeSize.width);
                content.height = Math.max(content.height, nativeSize.height);
            }
            return content;
        }

        @Override public Dimension getMinimumSize() { return getPreferredSize(); }

        @Override protected void paintComponent(Graphics graphics) {
            ButtonModel model = getModel();
            boolean emphasized = isEnabled() && emphasisColor != null;
            boolean interactive = isEnabled() && (toggled || model.isRollover() || model.isPressed() && model.isArmed());
            boolean focusVisible = hasFocus() && isFocusVisible(this);
            if (emphasized || interactive || isEnabled() && focusVisible) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    if (emphasized || interactive) {
                        g.setColor(emphasized
                                ? emphasisColor
                                : model.isPressed() && model.isArmed()
                                        ? JBUI.CurrentTheme.ActionButton.pressedBackground()
                                        : toggled ? TOGGLED_ACTION_BACKGROUND
                                        : JBUI.CurrentTheme.ActionButton.hoverBackground());
                        g.fillRoundRect(0, 0, getWidth(), getHeight(), JBUI.scale(10), JBUI.scale(10));
                    }
                    if (emphasized) {
                        g.setColor(emphasisColor.darker());
                        g.setStroke(new BasicStroke(com.intellij.ui.scale.JBUIScale.scale(1f)));
                        g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, JBUI.scale(10), JBUI.scale(10));
                    }
                    if (focusVisible) {
                        g.setColor(JBColor.namedColor("Component.focusColor", new JBColor(0x3574F0, 0x548AF7)));
                        g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, JBUI.scale(6), JBUI.scale(6));
                    }
                } finally { g.dispose(); }
            }
            super.paintComponent(graphics);
        }
    }

    /** An indivisible group so wrapping never separates a field from its label. */
    public static JPanel group(Component... controls) {
        return group(4, controls);
    }

    /** An indivisible group with a caller-selected horizontal gap for compact toolbars. */
    public static JPanel group(int horizontalGap, Component... controls) {
        FlowLayout layout = new FlowLayout(FlowLayout.LEFT, JBUI.scale(horizontalGap), 0);
        layout.setAlignOnBaseline(true);
        JPanel group = new JPanel(layout);
        group.setOpaque(false);
        for (Component control : controls) group.add(control);
        return group;
    }

    /** Keeps the label visible while allowing the field to shrink in a narrow editor. */
    public static JPanel labeledInput(JLabel label, JComponent input) {
        JPanel group = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        group.setOpaque(false);
        label.setLabelFor(input);
        group.add(label, BorderLayout.WEST);
        group.add(input, BorderLayout.CENTER);
        return group;
    }

    public static JComponent separator() {
        JSeparator separator = new JSeparator(SwingConstants.VERTICAL) {
            @Override protected void paintComponent(Graphics graphics) {
                graphics.setColor(getForeground());
                graphics.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        separator.setPreferredSize(JBUI.size(1, 20));
        separator.setForeground(JBUI.CurrentTheme.ActionButton.SEPARATOR_COLOR);
        return separator;
    }

    public static JPanel section(String text) {
        JPanel section = new JPanel(new BorderLayout(JBUI.scale(10), 0));
        section.setOpaque(false);
        section.setBorder(JBUI.Borders.empty(8, 0, 6, 0));
        JLabel title = new JLabel(text);
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        section.add(title, BorderLayout.WEST);
        JPanel rule = new JPanel(new GridBagLayout());
        rule.setOpaque(false);
        JSeparator line = new JSeparator();
        GridBagConstraints fill = new GridBagConstraints();
        fill.fill = GridBagConstraints.HORIZONTAL;
        fill.weightx = 1;
        rule.add(line, fill);
        section.add(rule, BorderLayout.CENTER);
        return section;
    }
}
