package com.passwordmanager.sync;

import com.passwordmanager.util.DateUtils;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultItem;

import java.util.Iterator;
import java.util.UUID;

/** Import des entrées d'un autre fichier de coffre, commun aux deux clients. */
public final class EntryImporter {

    private EntryImporter() {}

    /**
     * Verse dans {@code target} les entrées de {@code source}, sans jamais remplacer une entrée
     * présente. Déjà là à l'identique : ignorée. Même identifiant mais contenu différent : ajoutée
     * à côté. Supprimée ici : restaurée. Les dates sont renouvelées, pour que la synchro y voie une
     * modification d'aujourd'hui et la propage. Les marques de suppression ne sont pas importées.
     *
     * <p>Les entrées retenues passent de {@code source} à {@code target}. {@code source} ne garde
     * que le reste : l'appelant l'efface dans tous les cas.
     *
     * @return nombre d'entrées ajoutées ou restaurées
     */
    public static int importInto(Vault target, Vault source) {
        synchronized (target) {
            if (target.isWiped()) throw new IllegalStateException("Vault locked during import");
            int count = 0;
            for (EntryType type : EntryType.values()) {
                for (Iterator<VaultItem> items = type.list(source).iterator(); items.hasNext(); ) {
                    VaultItem item = items.next();
                    if (item.isDeleted() || !importItem(type, target, item)) continue;
                    items.remove();
                    count++;
                }
            }
            if (count > 0) target.setUpdatedAt(DateUtils.getCurrentTimestamp());
            return count;
        }
    }

    private static boolean importItem(EntryType type, Vault target, VaultItem item) {
        VaultItem present = type.find(target, item.getId());
        if (present != null && !present.isDeleted()) {
            if (type.sameContent(present, item)) {
                item.wipe();
                return false;
            }
            item.setId(UUID.randomUUID().toString());
        }
        String previous = present == null ? null : EntryType.stamp(present);
        item.setUpdatedAt(DateUtils.nextTimestamp(DateUtils.laterOf(item.getUpdatedAt(), previous)));
        type.put(target, item);
        return true;
    }
}
