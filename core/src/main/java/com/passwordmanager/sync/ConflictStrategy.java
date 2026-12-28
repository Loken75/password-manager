package com.passwordmanager.sync;

/**
 * What the user can decide for one entry in conflict ({@link SyncEngine#resolveAll}).
 */
public enum ConflictStrategy {
    KEEP_LOCAL,
    KEEP_REMOTE,
    KEEP_BOTH
}
