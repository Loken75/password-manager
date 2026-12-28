package com.passwordmanager.sync;

import com.passwordmanager.util.DateUtils;
import com.passwordmanager.vault.BaseVaultService;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultItem;

import java.util.UUID;

/**
 * Modification d'une entrée dans un formulaire. Le formulaire travaille sur une copie
 * ({@link #getDraft()}) ; à l'enregistrement, {@link #saveIfUnchanged()} dit si une synchro a changé
 * l'entrée entre-temps, et n'écrit rien dans ce cas : c'est à l'utilisateur de choisir.
 *
 * <p>Seul le contenu compte : une date plus récente sur la même entrée n'appelle pas de question.
 */
public final class EntryEdit<T extends VaultItem> implements AutoCloseable {

    /** Ce qu'est devenue l'entrée du coffre depuis l'ouverture du formulaire. */
    public enum Change { NONE, MODIFIED, DELETED }

    private final BaseVaultService<T> service;
    private final Vault vault;
    private final EntryType type;
    /** Version que la saisie remplacera : celle de l'ouverture, ou celle acceptée depuis. */
    private T known;
    /** Version trouvée par la dernière comparaison, ou {@code null} si l'entrée est supprimée. */
    private T seen;
    private T draft;
    private T saved;

    public EntryEdit(BaseVaultService<T> service, T entry) {
        this.service = service;
        this.vault = service.getVault();
        this.type = EntryType.of(entry);
        synchronized (vault) {
            this.known = copyOf(entry);
            this.draft = copyOf(entry);
        }
    }

    /** Ouvre l'entrée {@code id}, ou renvoie {@code null} si elle est absente ou supprimée. */
    public static <T extends VaultItem> EntryEdit<T> open(BaseVaultService<T> service, String id) {
        synchronized (service.getVault()) {
            for (T entry : service.getActiveList()) {
                if (entry.getId().equals(id)) return new EntryEdit<>(service, entry);
            }
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private T copyOf(VaultItem entry) {
        return (T) type.copy(entry);
    }

    /** Copie à modifier, de même identifiant. Change après un enregistrement ou {@link #reload()}. */
    public T getDraft() { return draft; }

    /** L'entrée du coffre issue du dernier enregistrement, ou {@code null} avant le premier. */
    public T getSaved() { return saved; }

    public Change compare() {
        synchronized (vault) {
            VaultItem current = type.find(vault, known.getId());
            if (seen != null) seen.wipe();
            seen = current == null || current.isDeleted() ? null : copyOf(current);
            if (seen == null) return Change.DELETED;
            return type.sameContent(seen, known) ? Change.NONE : Change.MODIFIED;
        }
    }

    /**
     * L'utilisateur est prévenu de la version vue par la dernière comparaison : la saisie peut la
     * remplacer. Si l'entrée change encore pendant qu'il répond, la suite le signalera.
     */
    public void acknowledge() {
        if (seen == null) return;
        known.wipe();
        known = copyOf(seen);
    }

    /**
     * Abandonne la saisie pour la version vue par la dernière comparaison.
     *
     * @return {@code false} si l'entrée est supprimée : il n'y a rien à reprendre
     */
    public boolean reload() {
        if (seen == null) return false;
        acknowledge();
        draft.wipe();
        draft = copyOf(seen);
        return true;
    }

    /** Remplace l'entrée du coffre par la saisie, sauf si elle a changé : rien n'est alors écrit. */
    public Change saveIfUnchanged() {
        synchronized (vault) {
            Change change = compare();
            if (change == Change.NONE) save();
            return change;
        }
    }

    private void save() {
        saved = copyOf(draft);
        saved.setUpdatedAt(DateUtils.nextTimestamp(seen.getUpdatedAt()));
        type.put(vault, saved);
        vault.setUpdatedAt(DateUtils.getCurrentTimestamp());
        rebase();
    }

    /** Ajoute la saisie comme nouvelle entrée et laisse celle du coffre telle quelle. */
    public void saveAsNew() {
        synchronized (vault) {
            draft.setId(UUID.randomUUID().toString());
            saved = copyOf(draft);
            service.addEntry(saved);
            rebase();
        }
    }

    private void rebase() {
        known.wipe();
        known = copyOf(saved);
    }

    /** Efface les copies ; ce qui est enregistré reste dans le coffre. */
    @Override
    public void close() {
        known.wipe();
        draft.wipe();
        if (seen != null) seen.wipe();
    }
}
