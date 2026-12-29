package com.passwordmanager.ui;

import javax.swing.KeyStroke;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

/** Raccourcis de la fenêtre principale. Un champ de texte garde pour lui Ctrl+C et Suppr. */
final class Shortcuts {
    static final KeyStroke NEW = ctrl(KeyEvent.VK_N);
    static final KeyStroke EDIT = ctrl(KeyEvent.VK_E);
    static final KeyStroke COPY_IDENTIFIER = ctrl(KeyEvent.VK_C);
    static final KeyStroke COPY_SECRET =
        KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
    static final KeyStroke DELETE = KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0);
    static final KeyStroke SEARCH = ctrl(KeyEvent.VK_F);
    static final KeyStroke REFRESH = KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0);
    static final KeyStroke LOCK = ctrl(KeyEvent.VK_L);

    private Shortcuts() {}

    private static KeyStroke ctrl(int key) { return KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK); }

    /** Bulle d'un bouton : son nom, puis son raccourci comme dans les menus. */
    static String tooltip(String text, KeyStroke shortcut) {
        String modifiers = InputEvent.getModifiersExText(shortcut.getModifiers());
        return text + " (" + (modifiers.isEmpty() ? "" : modifiers + "+")
            + KeyEvent.getKeyText(shortcut.getKeyCode()) + ")";
    }
}
