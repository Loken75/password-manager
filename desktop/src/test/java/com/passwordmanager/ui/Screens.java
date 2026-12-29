package com.passwordmanager.ui;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.text.JTextComponent;

/** Pour les tests : retrouve ce qu'un écran montre, sans l'ouvrir dans une fenêtre. */
final class Screens {
    private Screens() {}

    static <T> List<T> all(Container root, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) found.add(type.cast(child));
            if (child instanceof Container) found.addAll(all((Container) child, type));
        }
        return found;
    }

    /** Textes des étiquettes, valeurs et boutons. */
    static List<String> texts(Container root) {
        List<String> texts = all(root, JLabel.class).stream().map(JLabel::getText).collect(Collectors.toList());
        all(root, JTextComponent.class).forEach(text -> texts.add(text.getText()));
        all(root, AbstractButton.class).forEach(button -> texts.add(button.getText()));
        return texts;
    }

    /** Le bouton que nommerait un lecteur d'écran. */
    static AbstractButton button(Container root, String name) {
        return all(root, AbstractButton.class).stream()
            .filter(button -> name.equals(button.getAccessibleContext().getAccessibleName()))
            .findFirst().orElseThrow(() -> new AssertionError("no button named " + name));
    }
}
