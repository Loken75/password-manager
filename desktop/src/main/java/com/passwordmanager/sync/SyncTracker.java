package com.passwordmanager.sync;

/**
 * Suit, à partir des états de {@link SyncScheduler}, ce qui a été envoyé et ce que l'utilisateur
 * attend. Sert à la fermeture (reste-t-il une modification à envoyer ?) et à n'ouvrir une fenêtre
 * qu'en réponse à une demande.
 */
final class SyncTracker {
    private long saves;
    private long savesInRun;
    private long savesSent;
    private long runsStarted;
    private boolean running;
    private boolean refused;
    private long awaitedRun = Long.MAX_VALUE;

    /** L'utilisateur vient d'enregistrer ; à appeler avant de prévenir l'ordonnanceur. */
    synchronized void saved() {
        saves++;
    }

    /** La prochaine synchro répondra à l'utilisateur. */
    synchronized void userAsked() {
        awaitedRun = runsStarted + 1;
    }

    /** @return vrai si cet état termine une synchro demandée par l'utilisateur */
    synchronized boolean onStatus(SyncStatus status) {
        if (status.getState() == SyncState.RUNNING) {
            running = true;
            runsStarted++;
            savesInRun = saves;
            return false;
        }
        if (!running) return false; // simple attente après un enregistrement
        running = false;
        refused = status.getLastReport().getCause().blocksAutomaticSync();
        if (status.getLastReport().isSynchronized()) savesSent = savesInRun;
        notifyAll();
        boolean answers = runsStarted >= awaitedRun;
        if (answers) awaitedRun = Long.MAX_VALUE;
        return answers;
    }

    /** Vrai si une modification n'est pas arrivée sur le serveur, ou si un envoi est peut-être en cours. */
    synchronized boolean hasPendingWork() {
        return running || saves > savesSent;
    }

    /** Vrai si le serveur a refusé la dernière connexion : plus d'essai automatique. */
    synchronized boolean isRefused() {
        return refused;
    }

    synchronized long nextRun() {
        return runsStarted + 1;
    }

    /** Attend que tout soit envoyé, ou que la synchro {@code run} se soit terminée sans y parvenir. */
    synchronized void awaitSent(long run, long timeoutMillis) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000;
        while (hasPendingWork() && (running || (runsStarted < run && !refused))) {
            long left = (deadline - System.nanoTime()) / 1_000_000;
            if (left <= 0) return;
            wait(left);
        }
    }
}
