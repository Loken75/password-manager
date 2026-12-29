package com.passwordmanager.sync;

import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.VaultItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Entrée changée des deux côtés, en attente du choix de l'utilisateur. Contient des copies en
 * clair : appeler {@link #wipe()} une fois l'écran fermé. Une version supprimée se reconnaît à
 * {@link VaultItem#isDeleted()} et n'a plus de contenu à montrer.
 */
public final class SyncConflict {
    private final EntryType type;
    private final VaultItem local;
    private final VaultItem remote;

    SyncConflict(EntryType type, VaultItem local, VaultItem remote) {
        this.type = type;
        this.local = local;
        this.remote = remote;
    }

    public EntryType getType() { return type; }
    public String getEntryId() { return remote.getId(); }
    public VaultItem getLocal() { return local; }
    public VaultItem getRemote() { return remote; }

    /** Champs à montrer : ceux qui diffèrent ; face à une suppression, ceux que l'autre version a remplis. */
    public List<EntryField> getDifferingFields() {
        List<EntryField> fields = new ArrayList<>();
        VaultItem alive = local.isDeleted() ? remote : local;
        boolean oneDeleted = local.isDeleted() || remote.isDeleted();
        for (EntryField field : type.getFields()) {
            if (oneDeleted ? isFilled(alive, field) : !type.sameField(local, remote, field)) fields.add(field);
        }
        return fields;
    }

    private boolean isFilled(VaultItem item, EntryField field) {
        if (!field.isSecret()) return !type.text(item, field).isEmpty();
        char[] secret = type.copySecret(item);
        SecureWiper.wipe(secret);
        return secret != null && secret.length > 0;
    }

    /** Vrai si ce choix ferait disparaître l'entrée : la version gardée est une suppression. */
    public boolean isDeletedBy(ConflictStrategy choice) {
        return choice == ConflictStrategy.KEEP_LOCAL ? local.isDeleted()
            : choice == ConflictStrategy.KEEP_REMOTE && remote.isDeleted();
    }

    /** Le même choix pour tous. Rien n'est appliqué : l'utilisateur peut encore modifier chacun. */
    public static Map<SyncConflict, ConflictStrategy> chooseAll(List<SyncConflict> conflicts, ConflictStrategy choice) {
        Map<SyncConflict, ConflictStrategy> choices = new LinkedHashMap<>();
        for (SyncConflict conflict : conflicts) choices.put(conflict, choice);
        return choices;
    }

    /** Nombre d'entrées que ces choix supprimeraient, à annoncer avant de les appliquer. */
    public static int countDeletions(Map<SyncConflict, ConflictStrategy> choices) {
        int count = 0;
        for (Map.Entry<SyncConflict, ConflictStrategy> choice : choices.entrySet()) {
            if (choice.getKey().isDeletedBy(choice.getValue())) count++;
        }
        return count;
    }

    public void wipe() {
        local.wipe();
        remote.wipe();
    }
}
