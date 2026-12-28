package com.passwordmanager.sync;

/** Ce que l'écran affiche : l'état courant et le dernier résultat. */
public final class SyncStatus {
    private final SyncState state;
    private final SyncReport lastReport;
    private final long lastSuccessMillis;

    SyncStatus(SyncState state, SyncReport lastReport, long lastSuccessMillis) {
        this.state = state;
        this.lastReport = lastReport;
        this.lastSuccessMillis = lastSuccessMillis;
    }

    public SyncState getState() { return state; }

    /** Résultat de la dernière synchro terminée, ou {@code null} avant la première. */
    public SyncReport getLastReport() { return lastReport; }

    /** Heure de la dernière synchro réussie, ou 0. */
    public long getLastSuccessMillis() { return lastSuccessMillis; }
}
