package com.passwordmanager.ui.components;

import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Scanner;

/**
 * Icônes au trait, dessinées dans une grille de 24 et peintes dans la couleur du composant : nettes à
 * toute échelle, sans police d'icônes ni bibliothèque SVG.
 *
 * <p>Tracé : {@code M L H V C Z} comme en SVG (minuscule : relatif), {@code O cx cy r} pour un cercle,
 * {@code R x y l h r} pour un rectangle arrondi, {@code K cx cy r début étendue} pour un arc en degrés.
 */
public final class LineIcon implements Icon {

    public enum Glyph {
        ALL("R 4 4 6.5 6.5 1.5 R 13.5 4 6.5 6.5 1.5 R 4 13.5 6.5 6.5 1.5 R 13.5 13.5 6.5 6.5 1.5"),
        STAR("M 12 3.8 l 2.5 5.2 l 5.7 .8 l -4.1 4 l 1 5.7 l -5.1 -2.7 l -5.1 2.7 l 1 -5.7 l -4.1 -4 l 5.7 -.8 Z"),
        KEY("O 8 15.5 4 M 11 12.5 l 8.5 -8.5 M 16 7.5 l 3 3"),
        DEVICE("R 6.5 3 11 18 2.5 M 11 18 h 2"),
        LOCK("R 5 11 14 9.5 2 M 8 11 V 7.5 c 0 -2.2 1.8 -4 4 -4 c 2.2 0 4 1.8 4 4 V 11"),
        TERMINAL("R 3.5 4.5 17 15 2 M 7 9.5 l 3 2.5 l -3 2.5 M 12.5 15 h 4.5"),
        SHIELD("M 12 3.5 L 19 6 v 5.5 c 0 4.5 -3 7.5 -7 9 c -4 -1.5 -7 -4.5 -7 -9 V 6 Z M 9 12 l 2.2 2.2 L 15.2 10"),
        SETTINGS("M 4 7 h 9 M 18 7 h 2 M 4 17 h 3 M 12 17 h 8 O 15.5 7 2.3 O 9.5 17 2.3"),
        SEARCH("O 11 11 6.5 M 16 16 l 4.5 4.5"),
        SORT("M 4 7 h 16 M 4 12 h 11 M 4 17 h 6"),
        FILTER("M 4 5.5 h 16 l -6 7.5 v 6 l -4 -2 v -4 Z"),
        PLUS("M 12 5 v 14 M 5 12 h 14"),
        COPY("R 8.5 8.5 11 12 2 M 15.5 8.5 V 5.5 c 0 -1.1 -.9 -2 -2 -2 h -7 c -1.1 0 -2 .9 -2 2 v 8 c 0 1.1 .9 2 2 2 h 2"),
        EYE("M 2.5 12 C 2.5 12 6 5.5 12 5.5 C 18 5.5 21.5 12 21.5 12 C 21.5 12 18 18.5 12 18.5 "
            + "C 6 18.5 2.5 12 2.5 12 Z O 12 12 2.8"),
        EYE_OFF("M 2.5 12 C 2.5 12 6 5.5 12 5.5 C 18 5.5 21.5 12 21.5 12 C 21.5 12 18 18.5 12 18.5 "
            + "C 6 18.5 2.5 12 2.5 12 Z M 4 20 L 20 4"),
        EDIT("M 4.5 19.5 L 5.5 15 L 16 4.5 l 3.5 3.5 L 9 18.5 Z"),
        TRASH("M 5 7 h 14 M 10 7 V 4.5 h 4 V 7 M 7 7 l .8 13 h 8.4 L 17 7"),
        DUPLICATE("R 4 4 12 12 2 M 19.5 9 v 10.5 H 9 M 10 7.5 v 5 M 7.5 10 h 5"),
        GLOBE("O 12 12 8.5 M 3.5 12 h 17 M 12 3.5 c 4.5 5 4.5 12 0 17 M 12 3.5 c -4.5 5 -4.5 12 0 17"),
        DICE("R 4.5 4.5 15 15 3 M 9 9 v .1 M 15 15 v .1 M 15 9 v .1 M 9 15 v .1"),
        SYNC("K 12 12 7.6 25 130 K 12 12 7.6 205 130 M 19 4 v 4.7 h -4.7 M 5 20 v -4.7 h 4.7"),
        FILE("M 7 3.5 h 7 l 4 4 v 13 h -11 Z M 14 3.5 v 4 h 4"),
        PASTE("R 5.5 5 13 15.5 2 M 9.5 3.5 h 5 v 3 h -5 Z M 9 12 h 6 M 9 16 h 4"),
        FOLDER("M 3.5 6 h 6 l 2 2.5 h 9 V 19 h -17 Z"),
        TAG("M 4 4 h 7.5 l 8.5 8.500 l -7.500 7.500 l -8.500 -8.500 Z O 8 8 1"),
        CLOSE("M 6 6 l 12 12 M 18 6 L 6 18"),
        CHEVRON_RIGHT("M 10 7 l 5 5 l -5 5"),
        CHEVRON_DOWN("M 7 10 l 5 5 l 5 -5"),
        ALERT("M 12 4 L 21 19.5 H 3 Z M 12 10 v 4.5 M 12 17 v .2");

        private final String path;
        private Shape shape;

        Glyph(String path) { this.path = path; }

        /** Construit au premier dessin ; l'interface n'a qu'un fil. */
        private Shape shape() {
            if (shape == null) shape = parse(path);
            return shape;
        }
    }

    private static final float GRID = 24f;
    private static final BasicStroke STROKE =
        new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private final Glyph glyph;
    private final int size;
    private final boolean filled;
    private Color fixed;

    public LineIcon(Glyph glyph) { this(glyph, 18); }
    public LineIcon(Glyph glyph, int size) { this(glyph, size, false); }

    private LineIcon(Glyph glyph, int size, boolean filled) {
        this.glyph = glyph;
        this.size = size;
        this.filled = filled;
    }

    /** L'étoile d'un favori : pleine et dorée, ou au trait dans la couleur du texte. */
    public static LineIcon star(int size, boolean favorite) { return new LineIcon(Glyph.STAR, size, favorite); }

    /** Toujours dans cette couleur, au lieu de celle du texte du composant. */
    public LineIcon colored(Color color) {
        this.fixed = color;
        return this;
    }

    @Override public int getIconWidth() { return size; }
    @Override public int getIconHeight() { return size; }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        Color color = fixed != null ? fixed : filled ? DesignTokens.favorite()
            : c.isEnabled() ? c.getForeground() : mix(c.getForeground(), DesignTokens.surface());
        paint(g, x, y, color);
    }

    public void paint(Graphics g, int x, int y, Color color) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.translate(x, y);
        g2.scale(size / GRID, size / GRID);
        g2.setColor(color);
        g2.setStroke(STROKE);
        g2.draw(glyph.shape());
        if (filled) g2.fill(glyph.shape());
        g2.dispose();
    }

    private static Color mix(Color a, Color b) {
        return new Color((a.getRed() + b.getRed()) / 2, (a.getGreen() + b.getGreen()) / 2,
            (a.getBlue() + b.getBlue()) / 2);
    }

    private static Shape parse(String text) {
        Path2D.Double path = new Path2D.Double();
        double x = 0;
        double y = 0;
        try (Scanner in = new Scanner(text)) {
            while (in.hasNext()) {
                char command = in.next().charAt(0);
                boolean relative = Character.isLowerCase(command);
                double dx = relative ? x : 0;
                double dy = relative ? y : 0;
                switch (Character.toUpperCase(command)) {
                    case 'M': x = dx + next(in); y = dy + next(in); path.moveTo(x, y); break;
                    case 'L': x = dx + next(in); y = dy + next(in); path.lineTo(x, y); break;
                    case 'H': x = dx + next(in); path.lineTo(x, y); break;
                    case 'V': y = dy + next(in); path.lineTo(x, y); break;
                    case 'C': {
                        double x1 = dx + next(in), y1 = dy + next(in), x2 = dx + next(in), y2 = dy + next(in);
                        x = dx + next(in);
                        y = dy + next(in);
                        path.curveTo(x1, y1, x2, y2, x, y);
                        break;
                    }
                    case 'Z': path.closePath(); break;
                    case 'O': {
                        double cx = next(in), cy = next(in), r = next(in);
                        path.append(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r), false);
                        break;
                    }
                    case 'R': {
                        double left = next(in), top = next(in), w = next(in), h = next(in), r = next(in);
                        path.append(new RoundRectangle2D.Double(left, top, w, h, 2 * r, 2 * r), false);
                        break;
                    }
                    case 'K': {
                        double cx = next(in), cy = next(in), r = next(in), start = next(in), extent = next(in);
                        path.append(new Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, start, extent, Arc2D.OPEN), false);
                        break;
                    }
                    default: throw new IllegalArgumentException("unknown command: " + command);
                }
            }
        }
        return path;
    }

    private static double next(Scanner in) { return Double.parseDouble(in.next()); }
}
