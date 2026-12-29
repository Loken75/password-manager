package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.EntryEdit;
import com.passwordmanager.vault.BaseVaultService;
import com.passwordmanager.vault.VaultItem;

import javax.swing.JOptionPane;
import java.awt.Component;

/** Enregistre un formulaire, en demandant quoi faire si une synchro a changé l'entrée entre-temps. */
final class EntrySaver {

    private EntrySaver() {}

    /** @return l'entrée enregistrée, ou {@code null} si l'utilisateur garde la version reçue */
    static <T extends VaultItem> T save(Component parent, BaseVaultService<T> service, EntryEdit<T> edit) {
        LanguageManager lang = LanguageManager.getInstance();
        while (true) {
            EntryEdit.Change change = edit.saveIfUnchanged();
            if (change == EntryEdit.Change.NONE) return edit.getSaved();
            edit.acknowledge();
            boolean deleted = change == EntryEdit.Change.DELETED;
            Object[] options = deleted
                ? new Object[] {lang.getString("edit.changed.restore"), lang.getString("edit.changed.leave_deleted")}
                : new Object[] {lang.getString("edit.changed.mine"), lang.getString("edit.changed.theirs"),
                    lang.getString("edit.changed.both")};
            int answer = JOptionPane.showOptionDialog(parent,
                lang.getString(deleted ? "edit.changed.deleted" : "edit.changed.modified"),
                lang.getString("edit.changed.title"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, options, null);
            if (service.getVault().isWiped()) return null; // verrouillé pendant la question
            if (answer == 1) return null;
            // Fenêtre fermée sans répondre : garder les deux, rien n'est perdu.
            if (deleted || answer != 0) {
                edit.saveAsNew();
                return edit.getSaved();
            }
            // Garder la saisie : on revérifie, une autre synchro a pu passer pendant la question.
        }
    }
}
