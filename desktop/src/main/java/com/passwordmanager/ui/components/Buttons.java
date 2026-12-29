package com.passwordmanager.ui.components;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.Timer;
import java.awt.Dimension;

/**
 * Les boutons de l'appli. Arrondi, marges, survol et anneau de focus viennent du thème FlatLaf : ne pas
 * leur donner de bordure, sinon ils les perdent.
 */
public final class Buttons {
    private static final int DONE_MILLIS = 1400;

    private Buttons() {}

    /** Action principale d'un écran : pleine, une seule par écran. */
    public static JButton primary(String text) {
        JButton button = new JButton(text);
        button.putClientProperty(FlatClientProperties.STYLE_CLASS, "primary");
        return button;
    }

    /** Action secondaire sans cadre, au texte coloré. */
    public static JButton link(String text, Icon icon) {
        JButton button = flat(new JButton(text, icon));
        button.putClientProperty(FlatClientProperties.STYLE_CLASS, "link");
        return button;
    }

    /** Icône seule ; {@code tooltip} est aussi son nom pour les lecteurs d'écran. */
    public static JButton icon(Icon icon, String tooltip) {
        JButton button = flat(new JButton(icon));
        name(button, tooltip);
        return button;
    }

    public static JButton tonal(String text) { return new JButton(text); }

    public static javax.swing.JToggleButton iconToggle(Icon icon, String tooltip) {
        javax.swing.JToggleButton button = flat(new javax.swing.JToggleButton(icon));
        name(button, tooltip);
        return button;
    }

    public static JButton copyButton(String label, String doneLabel, Runnable onCopy) {
        return copyButton(label, doneLabel, label, onCopy);
    }

    static void name(AbstractButton button, String tooltip) {
        button.setToolTipText(tooltip);
        button.getAccessibleContext().setAccessibleName(tooltip);
    }

    static <T extends AbstractButton> T flat(T button) {
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        return button;
    }

    /** « Copier », qui dit « Copié » un instant. Sa largeur ne bouge pas. */
    public static JButton copyButton(String label, String doneLabel, String accessibleName, Runnable onCopy) {
        JButton button = link(doneLabel, new LineIcon(LineIcon.Glyph.COPY));
        int done = button.getPreferredSize().width;
        button.setText(label);
        Dimension size = button.getPreferredSize();
        button.setPreferredSize(new Dimension(Math.max(done, size.width), size.height));
        button.getAccessibleContext().setAccessibleName(accessibleName);
        Timer back = new Timer(DONE_MILLIS, e -> button.setText(label));
        back.setRepeats(false);
        button.addActionListener(e -> {
            onCopy.run();
            button.setText(doneLabel);
            back.restart();
        });
        return button;
    }
}
