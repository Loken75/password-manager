package com.passwordmanager.ui.components;

import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.text.DefaultCaret;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.event.MouseEvent;

/** Textes affichés. Aucun n'interprète le contenu du coffre comme du HTML. */
public final class Texts {
    private static final String ELLIPSIS = "…";

    private Texts() {}

    /** Une ligne, coupée par des points de suspension si la place manque. */
    public static JLabel plain(String text) {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(text);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    /**
     * Liste déroulante dont les choix viennent du coffre. Le texte est dessiné par le renderer : la
     * propriété posée sur la liste elle-même ne protège de rien.
     */
    public static JComboBox<String> choices() {
        return new JComboBox<>() {
            @Override public void updateUI() {
                super.updateUI();
                ((JComponent) getRenderer()).putClientProperty("html.disable", Boolean.TRUE);
            }
        };
    }

    /** Titre d'un écran ou d'un groupe. */
    public static JLabel heading(String text, float size) {
        JLabel label = plain(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, size));
        return label;
    }

    /** Nom d'un champ. */
    public static JLabel caption(String text) {
        JLabel label = plain(text);
        label.setFont(label.getFont().deriveFont(12.5f));
        label.setForeground(DesignTokens.onSurfaceFaint());
        return label;
    }

    /** Texte sur autant de lignes qu'il faut, sans sélection : une copie doit passer par SecureClipboard. */
    public static JTextArea wrapping(String text, Font font, Color color) {
        JTextArea area = new JTextArea();
        area.setCaret(new DefaultCaret() {
            @Override public void mousePressed(MouseEvent e) { }
            @Override public void mouseDragged(MouseEvent e) { }
            @Override public void mouseClicked(MouseEvent e) { }
        });
        ((DefaultCaret) area.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        area.setText(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setHighlighter(null);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setBorder(null);
        area.setMargin(null);
        area.setFont(font);
        area.setForeground(color);
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        return area;
    }

    public static JTextArea wrapping(String text) {
        return wrapping(text, UIManager.getFont("Label.font"), DesignTokens.onSurface());
    }

    /** Explication sous un titre ou un réglage. */
    public static JTextArea help(String text) {
        Font font = UIManager.getFont("Label.font");
        return wrapping(text, font.deriveFont(font.getSize2D() - 1f), DesignTokens.onSurfaceFaint());
    }

    /** Coupe {@code text} pour qu'il tienne dans {@code width}, sans casser un caractère. */
    public static String clip(String text, FontMetrics metrics, int width) {
        if (metrics.stringWidth(text) <= width) return text;
        int available = width - metrics.stringWidth(ELLIPSIS);
        int end = 0;
        while (end < text.length()) {
            int next = text.offsetByCodePoints(end, 1);
            if (metrics.stringWidth(text.substring(0, next)) > available) break;
            end = next;
        }
        return text.substring(0, end) + ELLIPSIS;
    }
}
