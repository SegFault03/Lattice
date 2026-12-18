package com.segfault03.ideadb.ui;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/** An image value on a checkerboard, fit inside the value area at no more than twice its size, framed by a 1 px border. */
final class ValueImageView extends JPanel implements Scrollable {
    private static final Color LIGHT_CELL = new JBColor(0xFFFFFF, 0x2B2D30), DARK_CELL = new JBColor(0xE9EBEE, 0x393B40);
    private BufferedImage image;

    ValueImageView() {
        super(null);
        setOpaque(true);
        getAccessibleContext().setAccessibleName("Image preview");
    }

    /** Decodes PNG, JPEG, GIF or BMP bytes; null when they do not decode. */
    static BufferedImage decode(byte[] bytes) {
        try { return ImageIO.read(new java.io.ByteArrayInputStream(bytes)); }
        catch (java.io.IOException | RuntimeException unreadable) { return null; }
    }

    void setImage(BufferedImage image) { this.image = image; revalidate(); repaint(); }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        if (image != null) {
            int pad = JBUI.scale(12);
            double scale = Math.min(2.0, Math.min((getWidth() - 2.0 * pad) / image.getWidth(), (getHeight() - 2.0 * pad) / image.getHeight()));
            int w = Math.max(1, (int) (image.getWidth() * scale)), h = Math.max(1, (int) (image.getHeight() * scale));
            int x = (getWidth() - w) / 2, y = (getHeight() - h) / 2, cell = JBUI.scale(8);
            for (int cy = 0; cy < h; cy += cell)
                for (int cx = 0; cx < w; cx += cell) {
                    g.setColor((cx / cell + cy / cell) % 2 == 0 ? LIGHT_CELL : DARK_CELL);
                    g.fillRect(x + cx, y + cy, Math.min(cell, w - cx), Math.min(cell, h - cy));
                }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image, x, y, w, h, null);
            g.setColor(JBColor.border());
            g.drawRect(x - 1, y - 1, w + 1, h + 1);
        }
        g.dispose();
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return JBUI.scale(16); }
    @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return visible.height; }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return true; }
}
