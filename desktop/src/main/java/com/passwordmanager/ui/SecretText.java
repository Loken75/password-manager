package com.passwordmanager.ui;

import javax.swing.JPasswordField;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;

/** Contenu d'un champ de secret. */
final class SecretText {

    private SecretText() {}

    /**
     * Affiche un secret tel quel. Un champ d'une ligne remplace d'ordinaire les retours à la ligne
     * par des espaces : une clé SSH relue du champ serait inutilisable.
     */
    static void set(JPasswordField field, char[] value) {
        Document document = field.getDocument();
        document.putProperty("filterNewlines", Boolean.FALSE);
        clear(field);
        try {
            document.insertString(0, new String(value), null);
        } catch (BadLocationException ignored) {
            // position 0 toujours valide
        }
    }

    /** Vide le champ. Swing ne permet pas de garantir que l'ancien contenu est écrasé en mémoire. */
    static void clear(JPasswordField field) {
        Document document = field.getDocument();
        try {
            document.remove(0, document.getLength());
        } catch (BadLocationException ignored) {
            // bornes toujours valides
        }
    }
}
