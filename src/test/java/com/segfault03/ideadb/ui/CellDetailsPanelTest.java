package com.segfault03.ideadb.ui;

import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.RowDefaults;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.*;
import java.lang.reflect.Field;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CellDetailsPanelTest {
    @BeforeAll static void enableSvgIcons() {
        com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager());
        com.intellij.openapi.util.IconLoader.activate();
    }

    static final class RecordingActions implements CellDetailsPanel.Actions {
        final List<String> applied = new ArrayList<>();
        int closes, defaults, nulls;
        public void apply(CellDetailsPanel.Cell cell, String text) { applied.add(text); }
        public void setNull(CellDetailsPanel.Cell cell) { nulls++; }
        public void useDefault(CellDetailsPanel.Cell cell) { defaults++; }
        public void revert(CellDetailsPanel.Cell cell) {}
        public void editTable() {}
        public void close() { closes++; }
    }
    static CellDetailsPanel.Cell cell(Object value, int row) {
        return new CellDetailsPanel.Cell("customers", row, 0,
                new ColumnMetadata("email", "VARCHAR", Types.VARCHAR, 180, 0, true, false, false, "'active'"),
                value, false, false, true, false, null, "id = " + (1001 + row), "");
    }
    static <T> T field(Object target, String name, Class<T> type) {
        try { Field f = target.getClass().getDeclaredField(name); f.setAccessible(true); return type.cast(f.get(target)); }
        catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
    }
    static void click(CellDetailsPanel panel, String name) { field(panel, name, JButton.class).doClick(0); }

    @Test void recoveredTextSurvivesUnavailableMetadataAndCannotStageUntilEditable() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var actions = new RecordingActions();
            var panel = new CellDetailsPanel(actions);
            var known = cell("original", 0);
            var unavailable = new CellDetailsPanel.Cell(known.tableName(), 0, 0, null, "original",
                    false, false, false, false, null, "Row 1", "Loading columns");
            panel.restoreDraft(unavailable, "recovered text");
            assertTrue(panel.isEditing()); assertEquals("recovered text", panel.draftText());
            assertFalse(field(panel, "apply", JButton.class).isEnabled());
            panel.getActionMap().get("apply").actionPerformed(null);
            assertTrue(actions.applied.isEmpty(), "Keyboard staging must also require metadata");
            panel.setBusy(true); panel.showCell(known);
            assertEquals("recovered text", panel.draftText());
            assertFalse(field(panel, "apply", JButton.class).isEnabled());
            panel.setBusy(false); click(panel, "cancel");
            assertFalse(panel.isEditing()); assertFalse(panel.hasDraftChange());
            assertEquals("original", field(panel, "valueArea", javax.swing.text.JTextComponent.class).getText());
            panel.restoreDraft(known, "recovered text"); click(panel, "apply");
            assertEquals(List.of("recovered text"), actions.applied);
            assertFalse(panel.isEditing());
        });
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }

    @Test void bodyActionsAndValueKeepHeaderAlignmentAfterIdeScrollBorderCleanup() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
            panel.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, Color.GRAY));
            for (int width : new int[]{320, 388, 520}) {
                for (String value : new String[]{"2", "{\"quantity\":2}"}) {
                    panel.showCell(cell(value, 1));
                    SwingUtilities.updateComponentTreeUI(panel);
                    // The editor host normalizes scroll-pane borders when embedding the panel.
                    com.intellij.util.ui.UIUtil.removeScrollBorder(panel);
                    panel.setSize(width, 730);
                    for (int pass = 0; pass < 4; pass++) layout(panel);
                    int titleX = SwingUtilities.convertPoint(field(panel, "title", JTextArea.class), 0, 0, panel).x;
                    for (String name : new String[]{"valueHeading", "valueScroll", "edit", "tableNoteLabel"}) {
                        JComponent component = field(panel, name, JComponent.class);
                        assertEquals(titleX, SwingUtilities.convertPoint(component, 0, 0, panel).x,
                                name + " must align with the header after IDE border cleanup at width " + width);
                    }
                    JComponent valueScroll = field(panel, "valueScroll", JComponent.class);
                    int valueRight = SwingUtilities.convertPoint(valueScroll, valueScroll.getWidth(), 0, panel).x;
                    int gutter = titleX - panel.getInsets().left;
                    assertTrue(valueRight <= width - panel.getInsets().right - gutter,
                            "The value must retain its right gutter");
                }
            }
        });
    }

    @Test void untouchedNullDefaultAndOrdinaryValuesNeverBecomePendingChanges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (Object value : new Object[]{null, RowDefaults.Value.USE_DEFAULT, "existing", ""}) {
                RecordingActions actions = new RecordingActions();
                CellDetailsPanel panel = new CellDetailsPanel(actions); panel.showCell(cell(value, 0));
                click(panel, "edit");
                assertFalse(field(panel, "apply", JButton.class).isEnabled());
                assertTrue(field(panel, "summary", JLabel.class).getText().endsWith("Unchanged"));
                click(panel, "apply");
                assertTrue(actions.applied.isEmpty());
                assertTrue(panel.finishEditing());
                assertFalse(panel.isEditing());
            }
        });
    }

    @Test void navigationKeepsDraftOnItsSourceAndOnlyExplicitStagingAppliesIt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RecordingActions actions = new RecordingActions(); CellDetailsPanel panel = new CellDetailsPanel(actions);
            panel.showCell(cell("before", 0)); click(panel, "edit");
            field(panel, "valueArea", javax.swing.text.JTextComponent.class).setText("changed");
            assertFalse(panel.showCell(cell("another", 1)));
            assertEquals(0, panel.inspectedRow());
            assertEquals("changed", panel.draftText());
            assertFalse(panel.finishEditing(), "Commit/reload cannot implicitly stage this draft");
            assertTrue(actions.applied.isEmpty());
            click(panel, "apply");
            assertEquals(List.of("changed"), actions.applied);
            assertFalse(panel.isEditing());
        });
    }

    @Test void closeAndEscapeCancelDraftsWithoutApplyingThem() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (boolean escape : new boolean[]{false, true}) {
                RecordingActions actions = new RecordingActions(); CellDetailsPanel panel = new CellDetailsPanel(actions);
                panel.showCell(cell(null, 0)); click(panel, "edit");
                field(panel, "valueArea", javax.swing.text.JTextComponent.class).setText("discard me");
                if (escape) panel.handleEscape(); else click(panel, "close");
                assertTrue(actions.applied.isEmpty()); assertEquals(1, actions.closes);
                assertFalse(panel.isEditing());
            }
        });
    }

    @Test void inspectorHeaderOffersOnlyCloseAndHasNoPinAction() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
            panel.showCell(cell("value", 0));
            JPanel controls = field(panel, "controls", JPanel.class);
            assertEquals(1, controls.getComponentCount());
            assertSame(field(panel, "close", JButton.class), controls.getComponent(0));
            assertEquals("Close details panel", controls.getComponent(0).getAccessibleContext().getAccessibleName());
        });
    }

    @Test void recoveredDraftStaysUnstagedAndCountTracksTheDocument() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RecordingActions actions = new RecordingActions(); CellDetailsPanel panel = new CellDetailsPanel(actions);
            panel.restoreDraft(cell("before", 0), "A😀");
            assertEquals("2 characters", field(panel, "summary", JLabel.class).getText());
            assertTrue(actions.applied.isEmpty()); assertTrue(panel.hasDraftChange());
            click(panel, "cancel");
            assertEquals("before", field(panel, "valueArea", javax.swing.text.JTextComponent.class).getText());
            assertEquals("6 characters", field(panel, "summary", JLabel.class).getText());
        });
    }

    @Test void scalarControlsStayQuietAndStructuredModesExposeToggleSemantics() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
            panel.showCell(cell("amelia@example.com", 0));
            assertFalse(field(panel, "formattedTab", JToggleButton.class).isVisible());
            assertFalse(field(panel, "wrap", JToggleButton.class).isVisible());
            panel.showCell(cell("{\"x\":1}", 0));
            JToggleButton formatted = field(panel, "formattedTab", JToggleButton.class);
            JToggleButton raw = field(panel, "rawTab", JToggleButton.class);
            assertTrue(formatted.isVisible()); assertTrue(formatted.isSelected());
            assertTrue(formatted.isFocusPainted()); assertTrue(raw.isFocusPainted());
            raw.doClick(0); assertTrue(raw.isSelected()); assertFalse(formatted.isSelected());
            assertEquals("{\"x\":1}", field(panel, "valueArea", javax.swing.text.JTextComponent.class).getText());
        });
    }

    @Test void specialChoicesStayInDraftUntilStageAndThenOnlyRevertRemains() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RecordingActions actions = new RecordingActions();
            CellDetailsPanel panel = new CellDetailsPanel(actions);
            var original = cell("before", 0); panel.showCell(original);
            click(panel, "edit");
            var row = field(panel, "actionsRow", JPanel.class);
            var visible = java.util.Arrays.stream(row.getComponents()).filter(Component::isVisible)
                    .map(component -> ((JButton)component).getText()).toList();
            assertEquals(List.of("Stage change", "Set default", "Set NULL", "Cancel"), visible);
            assertFalse(field(panel, "apply", JButton.class).isEnabled());
            click(panel, "setNull");
            assertTrue(panel.hasDraftChange()); assertEquals(0, actions.nulls);
            assertEquals("NULL", panel.draftKind());
            click(panel, "cancel"); assertEquals(0, actions.nulls);
            assertEquals("before", field(panel, "valueArea", javax.swing.text.JTextComponent.class).getText());
            click(panel, "edit"); click(panel, "setNull"); click(panel, "apply");
            assertEquals(1, actions.nulls); assertFalse(panel.isEditing());
            panel.showCell(new CellDetailsPanel.Cell(original.tableName(), 0, 0, original.column(), null,
                    false, true, true, false, null, "Row 1", ""));
            visible = java.util.Arrays.stream(row.getComponents()).filter(Component::isVisible)
                    .map(component -> ((JButton)component).getText()).toList();
            assertEquals(List.of("Revert"), visible);
            assertNotNull(field(panel, "revert", JButton.class).getIcon());
        });
    }

    @Test void specialDraftRecoveryPreservesItsKindWithoutStaging() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (String kind : new String[]{"NULL", "DEFAULT"}) {
                RecordingActions actions = new RecordingActions();
                CellDetailsPanel panel = new CellDetailsPanel(actions);
                panel.restoreDraft(cell("before", 0), kind.equals("NULL") ? "NULL" : "(Default)", kind);
                assertTrue(panel.hasDraftChange()); assertEquals(kind, panel.draftKind());
                assertEquals(0, actions.nulls + actions.defaults);
                click(panel, "apply");
                assertEquals(1, actions.nulls + actions.defaults);
                assertTrue(actions.applied.isEmpty());
            }
        });
    }

    @Test void databaseDefaultIsExplicitAndUnavailableDefaultsCannotDispatch() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RecordingActions actions = new RecordingActions(); CellDetailsPanel panel = new CellDetailsPanel(actions);
            var persisted = cell(null, 0);
            panel.showCell(persisted);
            JButton defaults = field(panel, "useDefault", JButton.class);
            assertFalse(defaults.isVisible());
            click(panel, "edit"); field(panel, "valueArea", javax.swing.text.JTextComponent.class).setText("edited");
            assertTrue(defaults.isVisible()); assertTrue(defaults.isEnabled());
            defaults.doClick(0); assertEquals(0, actions.defaults);
            assertTrue(panel.isEditing()); assertTrue(field(panel, "apply", JButton.class).isEnabled());
            click(panel, "apply"); assertEquals(1, actions.defaults);
            panel.showCell(new CellDetailsPanel.Cell(persisted.tableName(), 0, 0, persisted.column(), null,
                    true, false, true, false, null, "New row", ""));
            assertFalse(defaults.isVisible());
            click(panel, "edit"); field(panel, "valueArea", javax.swing.text.JTextComponent.class).setText("edited");
            assertTrue(defaults.isVisible());
            assertTrue(defaults.isEnabled()); defaults.doClick(0);
            assertEquals(1, actions.defaults); click(panel, "apply");
            assertEquals(2, actions.defaults); assertTrue(actions.applied.isEmpty());
            var noDefault = new ColumnMetadata("value", "VARCHAR", Types.VARCHAR, 100, 0, true, false, false, null);
            panel.showCell(new CellDetailsPanel.Cell("customers", 0, 0, noDefault, null,
                    true, false, true, false, null, "New row", ""));
            click(panel, "edit"); field(panel, "valueArea", javax.swing.text.JTextComponent.class).setText("edited");
            assertTrue(defaults.isVisible());
            assertFalse(defaults.isEnabled()); defaults.doClick(0); assertEquals(2, actions.defaults);
            click(panel, "cancel"); assertFalse(defaults.isVisible());
        });
    }

    @Test void revertUsesTheMainRowAndItsMarginsAreBalanced() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
            var column = new ColumnMetadata("price", "INTEGER", Types.INTEGER, 10, 0, false, false, false, null);
            panel.showCell(new CellDetailsPanel.Cell("products", 0, 0, column, 13,
                    false, true, true, false, null, "Row 1", ""));
            panel.setSize(520, 730);
            for (int pass = 0; pass < 4; pass++) layout(panel);
            JButton edit = field(panel, "edit", JButton.class), revert = field(panel, "revert", JButton.class);
            assertSame(edit.getParent(), revert.getParent()); assertEquals(edit.getY(), revert.getY());
            JComponent value = field(panel, "valueScroll", JComponent.class),
                    row = field(panel, "actionsRow", JComponent.class), lower = field(panel, "lower", JComponent.class);
            Rectangle valueBounds = SwingUtilities.convertRectangle(value.getParent(), value.getBounds(), panel),
                    rowBounds = SwingUtilities.convertRectangle(row.getParent(), row.getBounds(), panel),
                    lowerBounds = SwingUtilities.convertRectangle(lower.getParent(), lower.getBounds(), panel);
            int above = rowBounds.y - valueBounds.y - valueBounds.height;
            int below = lowerBounds.y - rowBounds.y - rowBounds.height;
            assertEquals(com.intellij.util.ui.JBUI.scale(8), above); assertEquals(above, below);
            assertEquals(com.intellij.util.ui.JBUI.scale(144), value.getHeight());
        });
    }

    @Test void copyKeepsItsIconAndAutomaticallyDismissesItsHint() throws Exception {
        var closed = new java.util.concurrent.CountDownLatch(1);
        var reference = new java.util.concurrent.atomic.AtomicReference<CellDetailsPanel>();
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions()); reference.set(panel);
            panel.showCell(cell("{\"raw\":true}", 0));
            JButton copy = field(panel, "copy", JButton.class);
            assertEquals("", copy.getText(), "Copy must be icon-only before use");
            assertFalse(copy.isVisible(), "Copy stays hidden without hover");
            var area = field(panel, "valueArea", javax.swing.text.JTextComponent.class);
            var entered = new java.awt.event.MouseEvent(area, java.awt.event.MouseEvent.MOUSE_ENTERED, 0, 0, 4, 4, 0, false);
            for (var listener : area.getMouseListeners()) listener.mouseEntered(entered);
            assertTrue(copy.isVisible());
            var clipboard = new java.awt.datatransfer.Clipboard("inspector-copy-test");
            panel.copyToClipboard(clipboard);
            try { assertEquals("{\"raw\":true}", clipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor)); }
            catch (Exception error) { throw new AssertionError(error); }
            assertTrue(field(panel, "copiedHintVisible", Boolean.class));
            assertSame(field(panel, "COPIED_ICON", Icon.class), copy.getIcon()); assertEquals("", copy.getText());
            assertEquals("Copied!", copy.getAccessibleContext().getAccessibleDescription());
            var exited = new java.awt.event.MouseEvent(copy, java.awt.event.MouseEvent.MOUSE_EXITED, 0, 0, -1, -1, 0, false);
            for (var listener : copy.getMouseListeners()) listener.mouseExited(exited);
            var hoverTimer = field(panel, "copyHoverTimer", javax.swing.Timer.class);
            for (var listener : hoverTimer.getActionListeners()) listener.actionPerformed(null);
            hoverTimer.stop();
            assertFalse(copy.isVisible(), "A successful copy must hide as soon as hover ends");
            javax.swing.Timer timer = field(panel, "copiedTimer", javax.swing.Timer.class);
            assertFalse(timer.isRepeats()); assertTrue(timer.getInitialDelay() > 0 && timer.getInitialDelay() <= 2000);
            timer.addActionListener(event -> closed.countDown());
        });
        try {
            assertTrue(closed.await(3, java.util.concurrent.TimeUnit.SECONDS), "The copy hint must auto-dismiss");
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(field(reference.get(), "copiedHintVisible", Boolean.class));
                assertEquals("", field(reference.get(), "copy", JButton.class).getText());
                assertFalse(field(reference.get(), "copy", JButton.class).isVisible());
            });
        } finally { SwingUtilities.invokeAndWait(() -> reference.get().dismissCopiedHint()); }
    }

    @Test void valueResizeHandleChangesHeightAndPreservesItThroughEditing() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions()); panel.showCell(cell("value", 0));
            panel.setSize(388, 730); for (int pass = 0; pass < 4; pass++) layout(panel);
            JComponent handle = field(panel, "valueResizeHandle", JComponent.class);
            handle.getActionMap().get("DOWN").actionPerformed(null);
            for (int pass = 0; pass < 4; pass++) layout(panel);
            int resized = field(panel, "valueScroll", JScrollPane.class).getHeight();
            assertEquals(com.intellij.util.ui.JBUI.scale(160), resized);
            click(panel, "edit"); for (int pass = 0; pass < 4; pass++) layout(panel);
            assertEquals(resized, field(panel, "valueScroll", JScrollPane.class).getHeight());
            click(panel, "cancel"); for (int pass = 0; pass < 4; pass++) layout(panel);
            assertEquals(resized, field(panel, "valueScroll", JScrollPane.class).getHeight());
        });
    }

    @Test void formattedRawEditingAndCancelKeepTheSameValueViewportBounds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String json = "{\"items\":[" + java.util.stream.IntStream.range(0, 20)
                    .mapToObj(i -> "{\"id\":" + i + "}").collect(java.util.stream.Collectors.joining(",")) + "]}";
            for (Dimension size : new Dimension[]{new Dimension(320, 600), new Dimension(388, 730), new Dimension(520, 800)}) {
                CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
                panel.showCell(cell(json, 0)); panel.setSize(size);
                for (int pass = 0; pass < 4; pass++) layout(panel);
                JScrollPane value = field(panel, "valueScroll", JScrollPane.class);
                Rectangle original = SwingUtilities.convertRectangle(value.getParent(), value.getBounds(), panel);
                click(panel, "edit");
                for (int pass = 0; pass < 4; pass++) layout(panel);
                assertEquals(original, SwingUtilities.convertRectangle(value.getParent(), value.getBounds(), panel),
                        "Entering raw edit mode must preserve the formatted viewport at " + size);
                field(panel, "valueArea", javax.swing.text.JTextComponent.class).setText("changed\n".repeat(30));
                for (int pass = 0; pass < 4; pass++) layout(panel);
                assertEquals(original, SwingUtilities.convertRectangle(value.getParent(), value.getBounds(), panel));
                click(panel, "cancel");
                for (int pass = 0; pass < 4; pass++) layout(panel);
                assertEquals(original, SwingUtilities.convertRectangle(value.getParent(), value.getBounds(), panel));
            }
        });
    }

    @Test void mouseClicksHideFocusCuesAndKeyboardTraversalRestoresThem() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
            for (String name : new String[]{"edit", "copy", "apply", "cancel", "useDefault", "editTable",
                    "formattedTab", "rawTab", "wrap", "close"}) {
                AbstractButton button = field(panel, name, AbstractButton.class);
                var mouse = new java.awt.event.MouseEvent(button, java.awt.event.MouseEvent.MOUSE_PRESSED,
                        0, 0, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1);
                for (var listener : button.getMouseListeners()) listener.mousePressed(mouse);
                assertFalse(DatabaseUi.isFocusVisible(button), name + " must not retain a mouse focus ring");
                var traversal = new java.awt.event.FocusEvent(button, java.awt.event.FocusEvent.FOCUS_GAINED,
                        false, null, java.awt.event.FocusEvent.Cause.TRAVERSAL_FORWARD);
                for (var listener : button.getFocusListeners()) listener.focusGained(traversal);
                assertTrue(DatabaseUi.isFocusVisible(button), name + " must keep keyboard focus visible");
            }
        });
    }

    @Test void primaryActionsShareARowAndStagingRetainsReadableTextAndEqualHeight() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
            panel.showCell(cell("{\"x\":1}", 0)); panel.setSize(388, 730);
            for (int pass = 0; pass < 4; pass++) layout(panel);
            JButton edit = field(panel, "edit", JButton.class), defaults = field(panel, "useDefault", JButton.class),
                    copy = field(panel, "copy", JButton.class), apply = field(panel, "apply", JButton.class),
                    cancel = field(panel, "cancel", JButton.class);
            assertFalse(defaults.isVisible());
            assertSame(field(panel, "valueSurface", JPanel.class), copy.getParent());
            edit.doClick(0);
            for (int pass = 0; pass < 4; pass++) layout(panel);
            assertFalse(apply.isEnabled()); assertTrue(cancel.isVisible());
            assertEquals(apply.getHeight(), cancel.getHeight());
            { var area = field(panel, "valueArea", javax.swing.text.JTextComponent.class); area.setText(area.getText() + " "); }
            assertTrue(defaults.isVisible()); assertTrue(field(panel, "setNull", JButton.class).isVisible());
            assertTrue(apply.isEnabled(), "Typing into a JSON draft must enable staging");
            field(panel, "valueArea", javax.swing.text.JTextComponent.class).setText("changed");
            assertTrue(apply.isEnabled()); assertEquals(Color.WHITE, apply.getForeground());
            cancel.doClick(0); assertFalse(panel.isEditing());
        });
    }

    @Test void buttonAndTabTextHonorComponentAntialiasingAtDesktopScales() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
            for (String name : new String[]{"edit", "apply", "cancel", "useDefault", "formattedTab", "rawTab", "wrap"}) {
                AbstractButton button = field(panel, name, AbstractButton.class);
                button.putClientProperty(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                for (boolean enabled : new boolean[]{true, false}) {
                    button.setEnabled(enabled);
                    for (double scale : new double[]{1, 1.25, 1.5}) {
                        var image = new java.awt.image.BufferedImage((int)(180 * scale), (int)(36 * scale),
                                java.awt.image.BufferedImage.TYPE_INT_RGB);
                        Graphics2D graphics = image.createGraphics();
                        graphics.setColor(Color.MAGENTA); graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
                        graphics.scale(scale, scale); graphics.setFont(button.getFont());
                        // Native Swing can supply AA through the component rather than the incoming Graphics.
                        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
                        try {
                            var paint = button.getUI().getClass().getDeclaredMethod("paintText", Graphics.class,
                                    AbstractButton.class, Rectangle.class, String.class);
                            paint.setAccessible(true);
                            paint.invoke(button.getUI(), graphics, button, new Rectangle(4, 4, 170, 26), button.getText());
                        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                        finally { graphics.dispose(); }
                        int blended = 0;
                        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
                            int pixel = image.getRGB(x, y);
                            if (pixel != Color.MAGENTA.getRGB() && pixel != button.getForeground().getRGB()) blended++;
                        }
                        assertTrue(blended > 0, name + " must retain smooth text edges at scale " + scale + ", enabled=" + enabled);
                    }
                }
            }
        });
    }

    private static JLabel label(java.awt.Container parent, String text) {
        for (java.awt.Component component : parent.getComponents()) {
            if (component instanceof JLabel label && text.equals(label.getText())) return label;
            if (component instanceof java.awt.Container nested) {
                JLabel found = label(nested, text); if (found != null) return found;
            }
        }
        return null;
    }

    @Test void jsonColumnDraftsMustParseToStageWhileTextColumnsOnlyWarn() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (String type : new String[]{"JSON", "VARCHAR"}) {
                CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
                panel.showCell(new CellDetailsPanel.Cell("customers", 0, 0,
                        new ColumnMetadata("preferences", type, Types.VARCHAR, 0, 0, true, false, false, null),
                        "{\"theme\":\"light\",\"tags\":[]}", false, false, true, false, null, "id = 1001", ""));
                click(panel, "edit");
                var area = field(panel, "valueArea", javax.swing.text.JTextComponent.class);
                assertTrue(area.getText().contains("\n  \"theme\""), "Editing starts from the formatted JSON in view");
                area.setText(area.getText().replace("\"light\",", "\"light\""));
                JLabel validation = field(panel, "validation", JLabel.class);
                assertTrue(validation.isVisible() && validation.getText().startsWith("Not valid JSON · line 3"), validation.getText());
                assertEquals(type.equals("VARCHAR"), field(panel, "apply", JButton.class).isEnabled());
                assertFalse(field(panel, "format", JButton.class).isEnabled());
            }
        });
    }

    @Test void imagesPreviewAndTheChosenViewStaysWithItsColumn() throws Exception {
        java.awt.image.BufferedImage picture = new java.awt.image.BufferedImage(4, 3, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var png = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(picture, "png", png);
        SwingUtilities.invokeAndWait(() -> {
            CellDetailsPanel panel = new CellDetailsPanel(new RecordingActions());
            panel.showCell(cell(png.toByteArray(), 0));
            JScrollPane scroll = field(panel, "valueScroll", JScrollPane.class);
            assertSame(field(panel, "imageView", ValueImageView.class), scroll.getViewport().getView());
            assertTrue(field(panel, "summary", JLabel.class).getText().startsWith("PNG · 4 × 3 · "));
            JToggleButton hex = field(panel, "rawTab", JToggleButton.class);
            assertEquals("Hex", hex.getText());
            hex.doClick(0);
            assertTrue(field(panel, "valueArea", javax.swing.text.JTextComponent.class).getText().startsWith("0000 8950 4E47"));
            panel.showCell(cell(png.toByteArray(), 1));
            assertTrue(hex.isSelected(), "The column keeps the view chosen for it");
            panel.showCell(cell("{\"a\":1}", 2));
            assertEquals("JSON", field(panel, "formattedTab", JToggleButton.class).getText());
            assertTrue(field(panel, "formattedTab", JToggleButton.class).isSelected(), "A view that does not apply falls back to the first");
        });
    }
}
