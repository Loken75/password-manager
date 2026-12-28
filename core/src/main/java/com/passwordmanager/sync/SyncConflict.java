package com.passwordmanager.sync;

import com.passwordmanager.vault.VaultItem;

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

    public void wipe() {
        local.wipe();
        remote.wipe();
    }
}
