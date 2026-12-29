package com.passwordmanager.ui.components;

import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.JComponent;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Locale;

/** Pastille d'une entrée : son favicon s'il est connu, sinon l'initiale de son titre. */
public class Avatar extends JComponent {
    private static final int ARC = 14;

    private final int size;
    private String title = "";
    private Image image;

    public Avatar(int size) {
        this.size = size;
        Dimension d = new Dimension(size, size);
        setPreferredSize(d);
        setMinimumSize(d);
        setMaximumSize(d);
    }

    public Avatar set(String title, Image favicon) {
        this.title = title;
        this.image = favicon;
        repaint();
        return this;
    }

    @Override
    protected void paintComponent(Graphics g) { paint((Graphics2D) g, getFont(), 0, 0, size, title, image); }

    /** Dessin seul, pour une ligne de liste ou de tableau. */
    public static void paint(Graphics2D g, Font base, int x, int y, int size, String title, Image image) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (image != null) {
            g2.clip(new RoundRectangle2D.Float(x, y, size, size, ARC, ARC));
            g2.drawImage(image, x, y, size, size, null);
        } else {
            g2.setColor(DesignTokens.surfaceSubtle());
            g2.fillRoundRect(x, y, size, size, ARC, ARC);
            g2.setColor(DesignTokens.onSurfaceFaint());
            Font font = base.deriveFont(Font.BOLD, size * 0.42f);
            Rectangle2D bounds = font.getStringBounds(initial(title), g2.getFontRenderContext());
            g2.setFont(font);
            g2.drawString(initial(title), (float) (x + (size - bounds.getWidth()) / 2),
                (float) (y + (size - bounds.getHeight()) / 2 - bounds.getY()));
        }
        g2.dispose();
    }

    private static String initial(String title) {
        if (title == null || title.isBlank()) return "?";
        String text = title.trim();
        return text.substring(0, text.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
    }
}
