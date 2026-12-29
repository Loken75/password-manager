package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.VaultItem;
import com.passwordmanager.vault.VaultService;

import java.awt.Component;
import java.util.List;

/** Ouvre la fenêtre de saisie qui convient à chaque type d'entrée. */
final class EntryDialogs {

    private EntryDialogs() {}

    /** Saisit une entrée et l'ajoute au coffre ; {@code null} si l'utilisateur renonce. */
    static VaultItem create(Component parent, EntryType type, VaultService service, String category) {
        if (type == EntryType.SSH_KEY) return createKey(parent, service, SshKeyForm.Source.CREATE);
        if (type == EntryType.APP) {
            AppForm form = new AppForm(null);
            if (!show(parent, "app.new", form) || service.getVault().isWiped()) return null;
            service.getAppService().addEntry(form.getEntry());
            return form.getEntry();
        }
        PasswordForm form = new PasswordForm(null, categories(service), category);
        if (!show(parent, "password.new", form) || service.getVault().isWiped()) return null;
        service.getPasswordService().addEntry(form.getEntry());
        return form.getEntry();
    }

    static SshKeyEntry createKey(Component parent, VaultService service, SshKeyForm.Source source) {
        SshKeyForm form = new SshKeyForm(source);
        if (!show(parent, "ssh.new_key", form) || service.getVault().isWiped()) return null;
        service.getSshKeyService().addEntry(form.getEntry());
        return form.getEntry();
    }

    /** @return vrai si {@code draft} a été modifié et doit être enregistré */
    static boolean edit(Component parent, VaultItem draft, VaultService service) {
        FormDialog.Form form = draft instanceof PasswordEntry
            ? new PasswordForm((PasswordEntry) draft, categories(service), "")
            : draft instanceof AppEntry ? new AppForm((AppEntry) draft) : new SshKeyDetailsForm((SshKeyEntry) draft);
        String title = draft instanceof PasswordEntry ? "password.edit" : draft instanceof AppEntry ? "app.edit" : "ssh.edit";
        return show(parent, title, form) && !service.getVault().isWiped();
    }

    private static List<String> categories(VaultService service) {
        return List.copyOf(service.getVault().getCategories());
    }

    private static boolean show(Component parent, String titleKey, FormDialog.Form form) {
        return FormDialog.show(parent, LanguageManager.getInstance().getString(titleKey), form);
    }
}
