package com.passwordmanager.sync;

/**
 * Enumerates conflict resolution strategies, for one entry ({@link SyncEngine#resolve}) or,
 * in the legacy {@link SyncService}, for the whole file.
 */
public enum ConflictStrategy {
    KEEP_LOCAL,
    KEEP_REMOTE,
    KEEP_BOTH
}
