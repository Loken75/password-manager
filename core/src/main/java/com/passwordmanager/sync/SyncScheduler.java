package com.passwordmanager.sync;

import java.io.IOException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Décide quand synchroniser : au déverrouillage, peu après un enregistrement, à intervalle régulier
 * et sur demande. Une seule synchro à la fois. Ne fait lui-même ni réseau ni accès au coffre.
 * Tient aussi le compte de ce qui reste à envoyer et de ce que l'utilisateur attend.
 *
 * <p>Après un refus d'authentification ou de clé d'hôte, plus aucun essai automatique : le serveur
 * bannit l'adresse au bout de quelques refus. Seuls une demande de l'utilisateur, un changement de
 * connexion ou un essai de connexion réussi relancent.
 *
 * <p>Sauf {@link #finishThenStop}, les méthodes sont rapides et appelables de n'importe quel thread,
 * mais pas en tenant le moniteur du coffre.
 */
public final class SyncScheduler {
    private static final Logger LOGGER = Logger.getLogger(SyncScheduler.class.getName());
    static final long DEBOUNCE_MILLIS = 3_000;
    /** Une rafale d'enregistrements ne repousse pas la synchro au-delà. */
    static final long MAX_DEBOUNCE_MILLIS = 30_000;
    static final long PERIOD_MILLIS = 5 * 60_000;
    static final long FIRST_RETRY_MILLIS = 10_000;
    /** Au retour au premier plan, une réussite plus récente suffit. */
    static final long FRESH_MILLIS = 60_000;

    /** Minuterie sur un thread de travail unique ; remplaçable dans les tests. */
    public interface Timer {
        /** Planifie {@code task} et renvoie de quoi l'annuler. */
        Runnable schedule(Runnable task, long delayMillis);
    }

    /** Changement du blocage retenu sur le disque, à faire sur le thread de synchro. */
    private enum BlockChange { LIFT, SET }

    private final SyncJob job;
    private final Timer timer;
    private final LongSupplier clock;
    private final Supplier<String> connection;
    private final Consumer<SyncStatus> listener;

    private final Object lock = new Object();
    private Runnable cancelTimer;
    private SyncTrigger scheduledTrigger;
    private SyncTrigger requestedDuringRun;
    private boolean running;
    private boolean blocked;
    private BlockChange blockChange;
    private boolean stopped;
    private String knownConnection;

    /** Enregistrements de l'utilisateur : tous, ceux que la synchro en cours emporte, ceux envoyés. */
    private long saves;
    private long savesInRun;
    private long savesSent;
    private long runsStarted;
    /** L'utilisateur attend le résultat de la prochaine synchro ; de celle en cours. */
    private boolean asked;
    private boolean answering;

    private long firstSaveMillis = -1;
    private int failures;
    private SyncReport lastReport;
    private long lastSuccessMillis;
    private SyncStatus status = new SyncStatus(SyncState.PENDING, null, 0, false);

    /**
     * @param connection identifie la connexion configurée, contenu de la clé SSH compris (par une
     *                   empreinte) : deux valeurs égales, même connexion. Rapide ; peut prendre le
     *                   moniteur du coffre
     * @param listener   reçoit chaque changement d'état, dans l'ordre, sur un thread quelconque ;
     *                   il doit rendre la main aussitôt (poster vers l'écran sans attendre)
     */
    public SyncScheduler(SyncJob job, Timer timer, LongSupplier clock, Supplier<String> connection,
                         Consumer<SyncStatus> listener) {
        this.job = job;
        this.timer = timer;
        this.clock = clock;
        this.connection = connection;
        this.listener = listener;
        this.knownConnection = connection.get();
    }

    /** Minuterie de production. L'exécuteur doit avoir un seul thread ; l'appelant l'arrête. */
    public static Timer timerOf(ScheduledExecutorService executor) {
        return (task, delay) -> {
            ScheduledFuture<?> future = executor.schedule(task, delay, TimeUnit.MILLISECONDS);
            return () -> future.cancel(false);
        };
    }

    // ------------------------------------------------------------------
    // Événements de l'appli
    // ------------------------------------------------------------------

    /** Coffre déverrouillé : première synchro tout de suite. */
    public void start() {
        request(SyncTrigger.AUTOMATIC);
    }

    /**
     * L'utilisateur vient d'enregistrer une modification. À n'appeler que depuis l'enregistrement
     * fait par l'écran : le moteur enregistre ses propres fusions sans passer par ici.
     */
    public void vaultSaved() {
        String current = connection.get();
        synchronized (lock) {
            saves++;
            if (stopped) return;
            // La clé SSH de la connexion vit dans le coffre : elle a pu être modifiée.
            if (!current.equals(knownConnection)) {
                adopt(current);
                return;
            }
            if (blocked || running || status.getState() == SyncState.DISABLED) return;
            if (scheduledTrigger != null && scheduledTrigger != SyncTrigger.AUTOMATIC) return;
            scheduleAfterSave();
        }
    }

    /** L'appli passe en arrière-plan : envoyer sans attendre ce qui ne l'est pas. */
    public void flush() {
        synchronized (lock) {
            if (hasUnsentSaves()) request(SyncTrigger.AUTOMATIC);
        }
    }

    /** L'appli revient au premier plan : regarder le serveur, sauf si c'est tout frais. */
    public void resumed() {
        synchronized (lock) {
            long age = clock.getAsLong() - lastSuccessMillis;
            boolean fresh = lastReport != null && lastReport.isSynchronized() && age >= 0 && age < FRESH_MILLIS;
            if (!fresh || hasUnsentSaves()) request(SyncTrigger.AUTOMATIC);
        }
    }

    /**
     * L'utilisateur a tranché des conflits ou un changement de mot de passe : c'est enregistré ici,
     * reste à l'envoyer.
     */
    public void decisionTaken() {
        synchronized (lock) {
            if (stopped) return;
            saves++;
            if (lastReport != null) lastReport = job.refresh(lastReport);
            SyncState state = status.getState();
            publish(running || blocked || state == SyncState.DISABLED ? state : SyncState.PENDING);
            request(SyncTrigger.AUTOMATIC);
        }
    }

    // ------------------------------------------------------------------
    // Demandes de l'utilisateur
    // ------------------------------------------------------------------

    /** Passe outre un blocage. */
    public void syncNow() {
        ask(SyncTrigger.MANUAL);
    }

    /** L'utilisateur confirme que le coffre absent du serveur doit y être recréé. */
    public void recreateRemote() {
        ask(SyncTrigger.RECREATE_REMOTE);
    }

    private void ask(SyncTrigger trigger) {
        synchronized (lock) {
            asked = true;
            request(trigger);
        }
    }

    // ------------------------------------------------------------------
    // Connexion
    // ------------------------------------------------------------------

    /**
     * La connexion a changé : lève le blocage et réessaie. Une synchro en cours finit avec l'ancienne
     * connexion ; son refus ne bloque pas la nouvelle.
     */
    public void settingsChanged() {
        String current = connection.get();
        synchronized (lock) {
            if (!stopped) adopt(current);
        }
    }

    /** Réglages appliqués ; sans effet si la connexion est la même (un blocage reste alors en place). */
    public void settingsApplied() {
        String current = connection.get();
        synchronized (lock) {
            if (!stopped && !current.equals(knownConnection)) adopt(current);
        }
    }

    /** L'utilisateur a confirmé la clé du serveur ; il attend la suite. */
    public void hostKeyTrusted() {
        synchronized (lock) {
            asked = true;
        }
        settingsChanged();
    }

    /** Un essai fait hors du moteur, avec la connexion en service, vient de réussir. */
    public void connectionVerified() {
        String current = connection.get();
        synchronized (lock) {
            if (!stopped && (blocked || !current.equals(knownConnection))) adopt(current);
        }
    }

    /**
     * Un essai fait hors du moteur, avec la connexion en service, vient d'être refusé : ne pas
     * représenter la même clé de soi-même.
     */
    public void connectionRefused() {
        String current = connection.get();
        synchronized (lock) {
            if (stopped) return;
            knownConnection = current;
            blocked = true;
            blockChange = BlockChange.SET;
            if (scheduledTrigger == SyncTrigger.AUTOMATIC) {
                cancel();
                asked = false;
            }
            timer.schedule(this::applyBlockChange, 0);
            if (!running) {
                lastReport = refusal(lastReport);
                publish(SyncState.ERROR);
            }
            lock.notifyAll();
        }
    }

    private void adopt(String current) {
        knownConnection = current;
        blocked = false;
        blockChange = BlockChange.LIFT;
        failures = 0;
        request(SyncTrigger.AUTOMATIC);
    }

    private static SyncReport refusal(SyncReport before) {
        return new SyncReport(SyncState.ERROR, SyncCause.AUTHENTICATION,
            before == null ? 0 : before.getConflictCount(),
            before != null && before.isPasswordChangePending(), null);
    }

    /** @return faux si un blocage n'a pas pu être levé sur le disque */
    private boolean applyBlockChange() {
        BlockChange change;
        synchronized (lock) {
            change = blockChange;
            blockChange = null;
        }
        if (change == null) return true;
        try {
            if (change == BlockChange.LIFT) {
                job.clearBlock();
            } else {
                job.recordRefusal();
            }
            return true;
        } catch (IOException e) {
            // Un refus non noté reste retenu en mémoire ; seul un redémarrage l'oublierait.
            LOGGER.log(Level.WARNING, "Cannot record sync block change", e);
            return change != BlockChange.LIFT;
        }
    }

    // ------------------------------------------------------------------
    // État et arrêt
    // ------------------------------------------------------------------

    public SyncStatus getStatus() {
        synchronized (lock) {
            return status;
        }
    }

    /** Vrai si un enregistrement n'est ni arrivé sur le serveur, ni emporté par la synchro en cours. */
    private boolean hasUnsentSaves() {
        return saves > (running ? savesInRun : savesSent);
    }

    /**
     * Verrouillage ou fermeture : à appeler <b>avant</b> d'effacer le coffre et la session. Rend la
     * main sans attendre la synchro en cours, qui s'arrête d'elle-même sans plus y toucher.
     */
    public void stop() {
        synchronized (lock) {
            // La synchro qui devait le faire n'aura pas lieu.
            if (!stopped && blockChange != null) timer.schedule(this::applyBlockChange, 0);
            stopped = true;
            cancel();
            lock.notifyAll();
        }
        job.close();
    }

    /**
     * Fermeture : laisse au plus {@code timeoutMillis} à l'envoi de ce qui ne l'est pas encore, puis
     * {@link #stop()}. Bloquant ; jamais sur le thread de {@link VaultThread}, dont la synchro a
     * besoin. Un blocage est respecté.
     */
    public void finishThenStop(long timeoutMillis) {
        try {
            awaitSent(System.nanoTime() + timeoutMillis * 1_000_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            stop();
        }
    }

    private void awaitSent(long deadlineNanos) throws InterruptedException {
        synchronized (lock) {
            if (status.getState() == SyncState.DISABLED && scheduledTrigger == null) return;
            long lastRun = runsStarted;
            if (hasUnsentSaves()) {
                lastRun++;
                request(SyncTrigger.AUTOMATIC);
            }
            // Finie sans y parvenir (hors ligne, par exemple) : inutile d'insister.
            while (!stopped && (running || (saves > savesSent && !blocked && runsStarted < lastRun))) {
                long left = (deadlineNanos - System.nanoTime()) / 1_000_000;
                if (left <= 0) return;
                lock.wait(left);
            }
        }
    }

    // ------------------------------------------------------------------
    // Déroulement
    // ------------------------------------------------------------------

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
            runsStarted++;
            savesInRun = saves;
            answering = asked;
            asked = false;
            firstSaveMillis = -1;
            publish(SyncState.RUNNING);
        }
        SyncReport report;
        try {
            // Blocage impossible à lever sur le disque : un essai manuel passe outre.
            report = job.synchronize(applyBlockChange() ? trigger : stronger(trigger, SyncTrigger.MANUAL));
        } catch (RuntimeException | Error e) {
            report = SyncReport.of(SyncState.ERROR, SyncCause.INTERNAL, e);
        }
        synchronized (lock) {
            running = false;
            if (!stopped) finish(report);
            lock.notifyAll();
        }
    }

    private void finish(SyncReport result) {
        SyncReport report = result;
        if (report.isSynchronized()) {
            lastSuccessMillis = clock.getAsLong();
            savesSent = savesInRun;
        }
        // Refusée pendant ce temps par un essai de connexion : c'est l'état le plus récent.
        if (blockChange == BlockChange.SET) report = refusal(report);
        // Réglages changés pendant ce temps : ce refus portait sur les anciens.
        blocked = report.getCause().blocksAutomaticSync() && blockChange != BlockChange.LIFT;
        lastReport = report;
        boolean retry = report.getState() == SyncState.OFFLINE || report.getState() == SyncState.PENDING;
        failures = retry ? failures + 1 : 0;
        publish(report.getState(), answering);

        SyncTrigger requested = requestedDuringRun;
        requestedDuringRun = null;
        if (requested != null && !(blocked && requested == SyncTrigger.AUTOMATIC)) {
            schedule(requested, 0);
        } else if (blocked || report.getState() == SyncState.DISABLED) {
            asked = false;
        } else if (saves > savesInRun && !retry) {
            scheduleAfterSave();
        } else {
            schedule(SyncTrigger.AUTOMATIC, retry ? retryDelay() : PERIOD_MILLIS);
        }
    }

    private long retryDelay() {
        return Math.min(PERIOD_MILLIS, FIRST_RETRY_MILLIS << Math.min(failures - 1, 10));
    }

    private void publish(SyncState state) {
        publish(state, false);
    }

    private void publish(SyncState state, boolean answersUser) {
        status = new SyncStatus(state, lastReport, lastSuccessMillis, answersUser);
        listener.accept(status);
    }
}
