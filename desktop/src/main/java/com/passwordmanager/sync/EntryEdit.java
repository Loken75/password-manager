package com.passwordmanager.sync;

import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.BaseVaultService;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.VaultItem;

import java.util.UUID;

/**
 * Modification d'une entrée dans un formulaire. Le formulaire travaille sur une copie
 * ({@link #getDraft()}) ; à l'enregistrement, {@link #compare()} dit si une synchro a changé
 * l'entrée entre-temps. Tout se passe sur le thread du coffre.
 */
public final class EntryEdit<T extends VaultItem> implements AutoCloseable {

    /** Ce qu'est devenue l'entrée du coffre depuis l'ouverture du formulaire. */
    public enum Change { NONE, MODIFIED, DELETED }

    private final BaseVaultService<T> service;
    private final EntryType type;
    private VaultItem known;
    private final T draft;
    private boolean saved;

    public EntryEdit(BaseVaultService<T> service, T entry) {
        this.service = service;
        this.type = typeOf(entry);
        this.known = type.copy(entry);
        this.draft = copyOf(entry);
    }

    private static EntryType typeOf(VaultItem entry) {
        if (entry instanceof PasswordEntry) return EntryType.PASSWORD;
        return entry instanceof AppEntry ? EntryType.APP : EntryType.SSH_KEY;
    }

    @SuppressWarnings("unchecked")
    private T copyOf(T entry) {
        return (T) type.copy(entry);
    }

    /** Copie à modifier, de même identifiant. */
    public T getDraft() { return draft; }

    public Change compare() {
        synchronized (service.getVault()) {
            VaultItem current = type.find(service.getVault(), known.getId());
            if (current == null || current.isDeleted()) return Change.DELETED;
            return type.identical(current, known) ? Change.NONE : Change.MODIFIED;
        }
    }

    /**
     * L'utilisateur est prévenu du changement : les prochaines comparaisons partent de l'état
     * actuel, pour ne signaler que ce qui changerait encore pendant qu'il répond.
     */
    public void acknowledge() {
        synchronized (service.getVault()) {
            VaultItem current = type.find(service.getVault(), known.getId());
            if (current == null) return;
            known.wipe();
            known = type.copy(current);
        }
    }

    /** Remplace l'entrée du coffre par la saisie. */
    public T save() {
        saved = service.updateEntry(draft);
        return draft;
    }

    /** Ajoute la saisie comme nouvelle entrée et laisse celle du coffre telle quelle. */
    public T saveAsNew() {
        draft.setId(UUID.randomUUID().toString());
        service.addEntry(draft);
        saved = true;
        return draft;
    }

    @Override
    public void close() {
        known.wipe();
        if (!saved) draft.wipe();
    }
}
