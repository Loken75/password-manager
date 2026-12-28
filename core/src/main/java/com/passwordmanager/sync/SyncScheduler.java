package com.passwordmanager.sync;

import java.io.IOException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Décide quand synchroniser : au déverrouillage, peu après un enregistrement, à intervalle régulier
 * et sur demande. Une seule synchro à la fois. Ne fait lui-même ni réseau ni accès au coffre.
 *
 * <p>Après un refus d'authentification ou de clé d'hôte, plus aucun essai automatique : le serveur
 * bannit l'adresse au bout de quelques refus. Seuls {@link #syncNow()} et {@link #settingsChanged()}
 * relancent.
 *
 * <p>Toutes les méthodes sont rapides et appelables de n'importe quel thread, sauf en tenant le
 * moniteur du coffre.
 */
public final class SyncScheduler {
    static final long DEBOUNCE_MILLIS = 3_000;
    /** Une rafale d'enregistrements ne repousse pas la synchro au-delà. */
    static final long MAX_DEBOUNCE_MILLIS = 30_000;
    static final long PERIOD_MILLIS = 5 * 60_000;
    static final long FIRST_RETRY_MILLIS = 10_000;

    /** Minuterie sur un thread de travail unique ; remplaçable dans les tests. */
    public interface Timer {
        /** Planifie {@code task} et renvoie de quoi l'annuler. */
        Runnable schedule(Runnable task, long delayMillis);
    }

    private final SyncJob job;
    private final Timer timer;
    private final LongSupplier clock;
    private final Consumer<SyncStatus> listener;

    private final Object lock = new Object();
    private Runnable cancelTimer;
    private SyncTrigger scheduledTrigger;
    private SyncTrigger requestedDuringRun;
    private boolean running;
    private boolean savedDuringRun;
    private boolean blocked;
    private boolean stopped;
    private long firstSaveMillis = -1;
    private int failures;
    private SyncReport lastReport;
    private long lastSuccessMillis;
    private SyncStatus status = new SyncStatus(SyncState.PENDING, null, 0);

    /**
     * @param listener reçoit chaque changement d'état, dans l'ordre, sur un thread quelconque ;
     *                 il doit rendre la main aussitôt (poster vers l'écran sans attendre)
     */
    public SyncScheduler(SyncJob job, Timer timer, LongSupplier clock, Consumer<SyncStatus> listener) {
        this.job = job;
        this.timer = timer;
        this.clock = clock;
        this.listener = listener;
    }

    /** Minuterie de production. L'exécuteur doit avoir un seul thread ; l'appelant l'arrête. */
    public static Timer timerOf(ScheduledExecutorService executor) {
        return (task, delay) -> {
            ScheduledFuture<?> future = executor.schedule(task, delay, TimeUnit.MILLISECONDS);
            return () -> future.cancel(false);
        };
    }

    /** Coffre déverrouillé : première synchro tout de suite. */
    public void start() {
        request(SyncTrigger.AUTOMATIC);
    }

    /** Demande de l'utilisateur ; passe outre un blocage. */
    public void syncNow() {
        request(SyncTrigger.MANUAL);
    }

    /** L'utilisateur confirme que le coffre absent du serveur doit y être recréé. */
    public void recreateRemote() {
        request(SyncTrigger.RECREATE_REMOTE);
    }

    /** Réglages de connexion modifiés, ou clé d'hôte acceptée : lève le blocage et réessaie. */
    public void settingsChanged() throws IOException {
        job.clearBlock();
        synchronized (lock) {
            blocked = false;
            failures = 0;
        }
        request(SyncTrigger.AUTOMATIC);
    }

    /**
     * L'utilisateur vient d'enregistrer une modification. À n'appeler que depuis l'enregistrement
     * fait par l'écran : le moteur enregistre ses propres fusions sans passer par ici.
     */
    public void vaultSaved() {
        synchronized (lock) {
            if (stopped || blocked || status.getState() == SyncState.DISABLED) return;
            if (running) {
                savedDuringRun = true;
                return;
            }
            if (scheduledTrigger != null && scheduledTrigger != SyncTrigger.AUTOMATIC) return;
            scheduleAfterSave();
        }
    }

    public SyncStatus getStatus() {
        synchronized (lock) {
            return status;
        }
    }

    /**
     * Verrouillage ou fermeture : à appeler <b>avant</b> d'effacer le coffre et la session. Rend la
     * main sans attendre la synchro en cours, qui s'arrête d'elle-même sans plus y toucher.
     */
    public void stop() {
        synchronized (lock) {
            stopped = true;
            cancel();
        }
        job.close();
    }

    private void request(SyncTrigger trigger) {
        synchronized (lock) {
            if (stopped || (blocked && trigger == SyncTrigger.AUTOMATIC)) return;
            if (running) {
                requestedDuringRun = stronger(requestedDuringRun, trigger);
            } else {
                schedule(stronger(scheduledTrigger, trigger), 0);
            }
        }
    }

    private static SyncTrigger stronger(SyncTrigger a, SyncTrigger b) {
        return a != null && a.ordinal() > b.ordinal() ? a : b;
    }

    private void scheduleAfterSave() {
        long now = clock.getAsLong();
        if (firstSaveMillis < 0) firstSaveMillis = now;
        long latest = firstSaveMillis + MAX_DEBOUNCE_MILLIS - now;
        // Borné des deux côtés : l'horloge de l'appareil peut sauter.
        schedule(SyncTrigger.AUTOMATIC, Math.max(0, Math.min(DEBOUNCE_MILLIS, latest)));
        publish(SyncState.PENDING);
    }

    private void schedule(SyncTrigger trigger, long delayMillis) {
        cancel();
        scheduledTrigger = trigger;
        cancelTimer = timer.schedule(this::run, delayMillis);
    }

    private void cancel() {
        if (cancelTimer != null) cancelTimer.run();
        cancelTimer = null;
        scheduledTrigger = null;
    }

    private void run() {
        SyncTrigger trigger;
        synchronized (lock) {
            // Une minuterie annulée trop tard ne trouve plus de déclencheur.
            if (stopped || running || scheduledTrigger == null) return;
            trigger = scheduledTrigger;
            scheduledTrigger = null;
            cancelTimer = null;
            running = true;
            savedDuringRun = false;
            firstSaveMillis = -1;
            publish(SyncState.RUNNING);
        }
        SyncReport report;
        try {
            report = job.synchronize(trigger);
        } catch (RuntimeException | Error e) {
            report = SyncReport.of(SyncState.ERROR, SyncCause.INTERNAL, e);
        }
        synchronized (lock) {
            running = false;
            if (!stopped) finish(report);
        }
    }

    private void finish(SyncReport report) {
        lastReport = report;
        blocked = report.getCause().blocksAutomaticSync();
        if (report.isSynchronized()) lastSuccessMillis = clock.getAsLong();
        boolean retry = report.getState() == SyncState.OFFLINE || report.getState() == SyncState.PENDING;
        failures = retry ? failures + 1 : 0;
        publish(report.getState());

        SyncTrigger requested = requestedDuringRun;
        requestedDuringRun = null;
        if (requested != null && !(blocked && requested == SyncTrigger.AUTOMATIC)) {
            schedule(requested, 0);
        } else if (blocked || report.getState() == SyncState.DISABLED) {
            return;
        } else if (savedDuringRun && !retry) {
            scheduleAfterSave();
        } else {
            schedule(SyncTrigger.AUTOMATIC, retry ? retryDelay() : PERIOD_MILLIS);
        }
    }

    private long retryDelay() {
        return Math.min(PERIOD_MILLIS, FIRST_RETRY_MILLIS << Math.min(failures - 1, 10));
    }

    private void publish(SyncState state) {
        status = new SyncStatus(state, lastReport, lastSuccessMillis);
        listener.accept(status);
    }
}
