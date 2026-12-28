package com.passwordmanager.sync;

/** Résultat d'une synchro. Ne contient aucun secret. */
public final class SyncReport {
    private final SyncState state;
    private final SyncCause cause;
    private final int conflictCount;
    private final boolean passwordChangePending;
    private final Throwable error;

    SyncReport(SyncState state, SyncCause cause, int conflictCount, boolean passwordChangePending,
               Throwable error) {
        this.state = state;
        this.cause = cause;
        this.conflictCount = conflictCount;
        this.passwordChangePending = passwordChangePending;
        this.error = error;
    }

    static SyncReport of(SyncState state, SyncCause cause, Throwable error) {
        return new SyncReport(state, cause, 0, false, error);
    }

    /** Le même résultat, avec ce qui attend l'utilisateur. */
    SyncReport withPending(int conflicts, boolean passwordChange) {
        return conflicts == conflictCount && passwordChange == passwordChangePending ? this
            : new SyncReport(state, cause, conflicts, passwordChange, error);
    }

    public SyncState getState() { return state; }
    public SyncCause getCause() { return cause; }

    /** Conflits à trancher, connus aussi hors ligne et après un redémarrage. */
    public int getConflictCount() { return conflictCount; }

    /**
     * Vrai si le mot de passe maître a été changé sur un autre appareil. Celui-ci garde l'ancien
     * jusqu'à {@link SyncEngine#confirmRemotePassword} ou {@link SyncEngine#keepLocalPassword}.
     */
    public boolean isPasswordChangePending() { return passwordChangePending; }

    /** Exception d'origine, ou {@code null}. Porte par exemple la clé d'hôte à confirmer. */
    public Throwable getError() { return error; }

    /** Vrai si le coffre local et le distant ont été rapprochés (conflits en attente compris). */
    public boolean isSynchronized() {
        return state == SyncState.UP_TO_DATE || state == SyncState.CONFLICTS;
    }

    @Override
    public String toString() {
        return "SyncReport{" + state + "/" + cause + ", conflicts=" + conflictCount
            + ", passwordChangePending=" + passwordChangePending + ", error=" + error + "}";
    }
}
