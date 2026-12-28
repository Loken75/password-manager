package com.passwordmanager.sync;

/** Ce que l'écran affiche : l'état courant et le dernier résultat. */
public final class SyncStatus {
    private final SyncState state;
    private final SyncReport lastReport;
    private final long lastSuccessMillis;
    private final boolean answersUser;

    SyncStatus(SyncState state, SyncReport lastReport, long lastSuccessMillis, boolean answersUser) {
        this.state = state;
        this.lastReport = lastReport;
        this.lastSuccessMillis = lastSuccessMillis;
        this.answersUser = answersUser;
    }

    public SyncState getState() { return state; }

    /** Résultat de la dernière synchro terminée, ou {@code null} avant la première. */
    public SyncReport getLastReport() { return lastReport; }

    /** Heure de la dernière synchro réussie, ou 0. */
    public long getLastSuccessMillis() { return lastSuccessMillis; }

    /** Vrai si cet état termine une synchro que l'utilisateur a demandée : lui seul peut ouvrir une fenêtre. */
    public boolean answersUser() { return answersUser; }
}
