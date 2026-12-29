package com.passwordmanager.ui;

import com.passwordmanager.ui.components.Texts;

import javax.swing.JTextArea;
import java.awt.Dimension;

/** Message d'une boîte de dialogue qui cite le coffre : JOptionPane prendrait un titre pour du HTML. */
final class SafeMessage {
    private static final int WIDTH = 380;

    private SafeMessage() {}

    static JTextArea of(String message) {
        JTextArea area = Texts.wrapping(message);
        area.setSize(WIDTH, 1000); // fixe le nombre de lignes
        area.setPreferredSize(new Dimension(WIDTH, area.getPreferredSize().height));
        return area;
    }
}
