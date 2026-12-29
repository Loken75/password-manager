package com.passwordmanager.sync;

import com.passwordmanager.vault.VaultItem;

/** États et conflits pour les tests d'écran : leurs constructeurs sont réservés au moteur. */
public final class SyncSamples {
    private SyncSamples() {}

    public static SyncStatus status(SyncState state, SyncReport last, long lastSuccessMillis) {
        return new SyncStatus(state, last, lastSuccessMillis, false);
    }

    public static SyncReport report(SyncState state, SyncCause cause, int conflicts, boolean passwordPending) {
        return new SyncReport(state, cause, conflicts, passwordPending, null);
    }

    public static SyncConflict conflict(EntryType type, VaultItem local, VaultItem remote) {
        return new SyncConflict(type, local, remote);
    }
}
