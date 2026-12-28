package com.passwordmanager.sync;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.*;

class SyncSchedulerTest {

    /** Minuterie manuelle : le temps n'avance que sur demande. */
    private static final class FakeTimer implements SyncScheduler.Timer {
        private final class Task {
            final Runnable body;
            final long due;
            Task(Runnable body, long due) { this.body = body; this.due = due; }
        }

        long now = 1000;
        final List<Task> tasks = new ArrayList<>();

        @Override public Runnable schedule(Runnable task, long delayMillis) {
            Task t = new Task(task, now + delayMillis);
            tasks.add(t);
            return () -> tasks.remove(t);
        }

        void advance(long millis) {
            long end = now + millis;
            while (true) {
                Task next = null;
                for (Task t : tasks) if (t.due <= end && (next == null || t.due < next.due)) next = t;
                if (next == null) break;
                tasks.remove(next);
                now = Math.max(now, next.due);
                next.body.run();
            }
            now = end;
        }
    }

    private static final class FakeJob implements SyncJob {
        final List<SyncTrigger> runs = new ArrayList<>();
        SyncReport next = report(SyncState.UP_TO_DATE, SyncCause.NONE);
        Runnable during = () -> {};
        boolean closed;
        int cleared;
        int depth;
        int conflicts;
        boolean blockedOnDisk;
        boolean diskFull;

        @Override public SyncReport synchronize(SyncTrigger trigger) {
            assertEquals(0, depth++, "deux synchros en même temps");
            runs.add(trigger);
            Runnable action = during;
            during = () -> {};
            action.run();
            depth--;
            return next;
        }
        @Override public void clearBlock() throws IOException {
            if (diskFull) throw new IOException("disk full");
            cleared++;
            blockedOnDisk = false;
        }
        @Override public void recordRefusal() { blockedOnDisk = true; }
        @Override public SyncReport refresh(SyncReport report) { return report.withPending(conflicts, false); }
        @Override public void close() { closed = true; }
    }

    private static SyncReport report(SyncState state, SyncCause cause) {
        return SyncReport.of(state, cause, null);
    }

    private final FakeTimer timer = new FakeTimer();
    private final FakeJob job = new FakeJob();
    private final List<SyncState> states = new ArrayList<>();
    private String connection = "ancienne";
    private int answers;
    private SyncScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new SyncScheduler(job, timer, () -> timer.now, () -> connection, s -> {
            states.add(s.getState());
            if (s.answersUser()) answers++;
        });
    }

    private void startAndSettle() {
        scheduler.start();
        timer.advance(0);
        job.runs.clear();
        states.clear();
    }

    @Test
    void syncsAtUnlockThenPeriodically() {
        scheduler.start();
        timer.advance(0);
        assertEquals(List.of(SyncTrigger.AUTOMATIC), job.runs);
        assertEquals(List.of(SyncState.RUNNING, SyncState.UP_TO_DATE), states);
        assertEquals(1000, scheduler.getStatus().getLastSuccessMillis());
        timer.advance(SyncScheduler.PERIOD_MILLIS - 1);
        assertEquals(1, job.runs.size());
        timer.advance(1 + SyncScheduler.PERIOD_MILLIS);
        assertEquals(3, job.runs.size());
        assertEquals(1, timer.tasks.size(), "une seule minuterie");
    }

    @Test
    void savesAreGrouped() {
        startAndSettle();
        for (int i = 0; i < 3; i++) {
            scheduler.vaultSaved();
            timer.advance(SyncScheduler.DEBOUNCE_MILLIS - 1);
        }
        assertEquals(0, job.runs.size());
        assertEquals(SyncState.PENDING, scheduler.getStatus().getState());
        timer.advance(1);
        assertEquals(1, job.runs.size());
        timer.advance(SyncScheduler.PERIOD_MILLIS - 1);
        assertEquals(1, job.runs.size(), "la synchro n'en déclenche pas une autre");
    }

    @Test
    void continuousSavingDoesNotPostponeForever() {
        startAndSettle();
        for (long t = 0; t < SyncScheduler.MAX_DEBOUNCE_MILLIS; t += 1000) {
            scheduler.vaultSaved();
            timer.advance(1000);
        }
        assertEquals(1, job.runs.size());
    }

    @Test
    void requestsDuringARunFollowIt() {
        startAndSettle();
        job.during = () -> {
            scheduler.vaultSaved();
            scheduler.syncNow();
            scheduler.start();
        };
        scheduler.syncNow();
        timer.advance(0);
        assertEquals(List.of(SyncTrigger.MANUAL, SyncTrigger.MANUAL), job.runs);
    }

    @Test
    void saveDuringARunIsSentAfterwards() {
        startAndSettle();
        job.during = scheduler::vaultSaved;
        scheduler.syncNow();
        timer.advance(0);
        assertEquals(SyncState.PENDING, scheduler.getStatus().getState());
        timer.advance(SyncScheduler.DEBOUNCE_MILLIS);
        assertEquals(2, job.runs.size());
        assertEquals(SyncState.UP_TO_DATE, scheduler.getStatus().getState());
    }

    @Test
    void offlineRetriesWithGrowingDelayUpToThePeriod() {
        job.next = report(SyncState.OFFLINE, SyncCause.NETWORK);
        scheduler.start();
        timer.advance(0);
        long delay = SyncScheduler.FIRST_RETRY_MILLIS;
        for (int i = 1; i <= 8; i++) {
            timer.advance(delay - 1);
            assertEquals(i, job.runs.size());
            timer.advance(1);
            assertEquals(i + 1, job.runs.size());
            delay = Math.min(delay * 2, SyncScheduler.PERIOD_MILLIS);
        }
        job.next = report(SyncState.UP_TO_DATE, SyncCause.NONE);
        scheduler.syncNow();
        timer.advance(0);
        job.next = report(SyncState.OFFLINE, SyncCause.NETWORK);
        scheduler.syncNow();
        timer.advance(0);
        int runs = job.runs.size();
        timer.advance(SyncScheduler.FIRST_RETRY_MILLIS);
        assertEquals(runs + 1, job.runs.size(), "un succès remet le délai à zéro");
    }

    @Test
    void refusedKeyStopsEveryAutomaticTrigger() {
        for (SyncCause cause : new SyncCause[] {SyncCause.AUTHENTICATION, SyncCause.HOST_KEY}) {
            job.runs.clear();
            job.next = report(SyncState.ERROR, cause);
            job.during = scheduler::vaultSaved;
            scheduler.syncNow();
            timer.advance(0);
            assertEquals(1, job.runs.size());

            scheduler.vaultSaved();
            scheduler.start();
            timer.advance(24 * 3_600_000L);
            assertEquals(1, job.runs.size(), cause.name());
            assertEquals(SyncState.ERROR, scheduler.getStatus().getState());
            assertEquals(cause, scheduler.getStatus().getLastReport().getCause());

            scheduler.syncNow();
            timer.advance(24 * 3_600_000L);
            assertEquals(2, job.runs.size(), "un essai manuel n'en entraîne pas d'autre");

            job.next = report(SyncState.UP_TO_DATE, SyncCause.NONE);
            scheduler.settingsChanged();
            timer.advance(0);
            assertEquals(3, job.runs.size());
            timer.advance(SyncScheduler.PERIOD_MILLIS);
            assertEquals(4, job.runs.size(), "le rythme normal reprend");
        }
        assertEquals(2, job.cleared);
    }

    @Test
    void failureWithTheOldSettingsDoesNotBlockTheNewOnes() {
        startAndSettle();
        job.next = report(SyncState.ERROR, SyncCause.AUTHENTICATION);
        job.during = () -> {
            scheduler.settingsChanged();
            job.next = report(SyncState.ERROR, SyncCause.AUTHENTICATION);
            job.during = () -> job.next = report(SyncState.UP_TO_DATE, SyncCause.NONE);
        };
        scheduler.syncNow();
        timer.advance(0);
        assertEquals(List.of(SyncTrigger.MANUAL, SyncTrigger.AUTOMATIC), job.runs);
        assertEquals(SyncState.UP_TO_DATE, scheduler.getStatus().getState());
    }

    @Test
    void otherErrorsAndConflictsKeepThePeriod() {
        for (SyncState state : new SyncState[] {SyncState.ERROR, SyncState.CONFLICTS,
                SyncState.REMOTE_SUSPECT, SyncState.KEY_MISMATCH}) {
            job.next = report(state, SyncCause.NONE);
            scheduler.syncNow();
            timer.advance(0);
            int runs = job.runs.size();
            timer.advance(SyncScheduler.PERIOD_MILLIS - 1);
            assertEquals(runs, job.runs.size());
            timer.advance(1);
            assertEquals(runs + 1, job.runs.size());
        }
    }

    @Test
    void withoutServerNothingIsScheduled() {
        job.next = report(SyncState.DISABLED, SyncCause.NONE);
        scheduler.start();
        timer.advance(0);
        scheduler.vaultSaved();
        timer.advance(24 * 3_600_000L);
        assertEquals(1, job.runs.size());
    }

    @Test
    void recreateRemoteIsNotDowngradedByOtherTriggers() {
        startAndSettle();
        scheduler.recreateRemote();
        scheduler.syncNow();
        scheduler.vaultSaved();
        timer.advance(0);
        assertEquals(List.of(SyncTrigger.RECREATE_REMOTE), job.runs);
    }

    @Test
    void stopIsImmediateAndFinal() {
        startAndSettle();
        scheduler.vaultSaved();
        scheduler.stop();
        assertTrue(job.closed);
        scheduler.syncNow();
        scheduler.vaultSaved();
        timer.advance(24 * 3_600_000L);
        assertEquals(0, job.runs.size());
    }

    @Test
    void stopDuringARunPublishesNothingMore() {
        startAndSettle();
        job.during = scheduler::stop;
        scheduler.syncNow();
        timer.advance(24 * 3_600_000L);
        assertEquals(List.of(SyncState.RUNNING), states);
        assertEquals(1, job.runs.size());
    }

    @Test
    void crashingJobIsReportedAndRetried() {
        job.during = () -> { throw new IllegalStateException("bug"); };
        scheduler.start();
        timer.advance(0);
        assertEquals(SyncCause.INTERNAL, scheduler.getStatus().getLastReport().getCause());
        job.depth = 0;
        timer.advance(SyncScheduler.PERIOD_MILLIS);
        assertEquals(SyncState.UP_TO_DATE, scheduler.getStatus().getState());
    }

    // --- Connexion refusée ou changée ---

    @Test
    void refusalSeenElsewhereStopsAutomaticSyncUntilTheConnectionChanges() {
        startAndSettle();
        for (int i = 0; i < 2; i++) { // la seconde fois, déjà bloqué
            scheduler.connectionRefused();
            timer.advance(24 * 3_600_000L);
        }
        assertTrue(job.blockedOnDisk);
        assertTrue(job.runs.isEmpty());
        assertEquals(SyncState.ERROR, scheduler.getStatus().getState());
        assertEquals(SyncCause.AUTHENTICATION, scheduler.getStatus().getLastReport().getCause());

        scheduler.settingsApplied(); // les mêmes
        timer.advance(0);
        assertTrue(job.runs.isEmpty());
        connection = "nouvelle";
        scheduler.settingsApplied();
        timer.advance(0);
        assertEquals(1, job.runs.size());
        assertFalse(job.blockedOnDisk);
        assertEquals(SyncState.UP_TO_DATE, scheduler.getStatus().getState());
    }

    @Test
    void refusalSeenDuringARunWinsOverItsResult() {
        startAndSettle();
        job.during = () -> {
            scheduler.start();
            scheduler.connectionRefused();
        };
        scheduler.syncNow();
        timer.advance(24 * 3_600_000L);
        assertEquals(1, job.runs.size());
        assertTrue(job.blockedOnDisk);
        assertEquals(SyncState.ERROR, scheduler.getStatus().getState());
    }

    @Test
    void successfulTestResumesOnlyWhatWasBlocked() {
        startAndSettle();
        scheduler.connectionVerified();
        timer.advance(0);
        assertTrue(job.runs.isEmpty());
        scheduler.connectionRefused();
        scheduler.connectionVerified();
        timer.advance(0);
        assertEquals(1, job.runs.size());
        assertFalse(job.blockedOnDisk);
    }

    @Test
    void keyReplacedInTheVaultCountsAsANewConnection() {
        startAndSettle();
        scheduler.connectionRefused();
        connection = "nouvelle clé";
        scheduler.vaultSaved();
        timer.advance(0);
        assertEquals(1, job.runs.size());
    }

    @Test
    void changeOfConnectionIsRememberedWhenStoppingAndWhenTheDiskFails() {
        startAndSettle();
        scheduler.connectionRefused();
        timer.advance(0);
        job.diskFull = true;
        scheduler.settingsChanged();
        timer.advance(0);
        assertEquals(List.of(SyncTrigger.MANUAL), job.runs, "passe outre le blocage resté sur le disque");
        job.diskFull = false;
        scheduler.connectionRefused();
        timer.advance(0);
        scheduler.settingsChanged();
        scheduler.stop();
        timer.advance(0);
        assertFalse(job.blockedOnDisk);
        assertEquals(1, job.runs.size());
    }

    // --- Ce que l'utilisateur attend ---

    @Test
    void onlyTheRunAskedForAnswersTheUser() {
        scheduler.start();
        job.during = scheduler::syncNow; // pendant une synchro automatique : c'est la suivante qui répond
        timer.advance(0);
        assertEquals(2, job.runs.size());
        assertEquals(1, answers);
        assertTrue(scheduler.getStatus().answersUser());
        timer.advance(SyncScheduler.PERIOD_MILLIS);
        assertEquals(3, job.runs.size());
        assertEquals(1, answers);
        assertFalse(scheduler.getStatus().answersUser());
        scheduler.hostKeyTrusted();
        timer.advance(0);
        assertEquals(2, answers, "l'utilisateur vient de faire confiance au serveur");
    }

    @Test
    void decisionsAreShownAtOnceAndSentByOneRun() {
        job.conflicts = 2;
        job.next = report(SyncState.CONFLICTS, SyncCause.NONE).withPending(2, false);
        startAndSettle();
        job.conflicts = 0;
        scheduler.decisionTaken();
        assertEquals(SyncState.PENDING, scheduler.getStatus().getState());
        assertEquals(0, scheduler.getStatus().getLastReport().getConflictCount());
        timer.advance(0);
        assertEquals(List.of(SyncTrigger.AUTOMATIC), job.runs);
    }

    // --- Premier plan, arrière-plan, fermeture ---

    @Test
    void returningSoonAfterASuccessDoesNotSync() {
        startAndSettle();
        timer.advance(SyncScheduler.FRESH_MILLIS - 1);
        scheduler.resumed();
        timer.advance(0);
        assertTrue(job.runs.isEmpty());
        scheduler.vaultSaved();
        scheduler.resumed();
        timer.advance(0);
        assertEquals(1, job.runs.size(), "quelque chose reste à envoyer");
        timer.advance(SyncScheduler.FRESH_MILLIS);
        scheduler.resumed();
        timer.advance(0);
        assertEquals(2, job.runs.size());
        job.next = report(SyncState.OFFLINE, SyncCause.NETWORK);
        scheduler.syncNow();
        timer.advance(0);
        scheduler.resumed();
        timer.advance(0);
        assertEquals(4, job.runs.size(), "le dernier essai a échoué");
    }

    @Test
    void leavingSendsOnlyWhatIsNotSent() {
        startAndSettle();
        scheduler.flush();
        timer.advance(0);
        assertTrue(job.runs.isEmpty());
        scheduler.vaultSaved();
        job.during = scheduler::flush; // déjà emporté par cette synchro
        scheduler.flush();
        timer.advance(0);
        assertEquals(1, job.runs.size());
        job.next = report(SyncState.CONFLICTS, SyncCause.NONE);
        job.during = scheduler::vaultSaved; // pendant la synchro : pas dans cet envoi
        scheduler.syncNow();
        timer.advance(0);
        scheduler.flush();
        timer.advance(0);
        assertEquals(3, job.runs.size());
        scheduler.flush();
        timer.advance(0);
        assertEquals(3, job.runs.size(), "avec des conflits, le reste est bien parti");
    }

    @Test
    void closingWaitsForTheLastSaveWithinItsDelay() throws Exception {
        ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
        try {
            SyncScheduler real = realScheduler(worker);
            real.vaultSaved();
            real.finishThenStop(5_000);
            assertEquals(1, job.runs.size());
            assertTrue(job.closed);

            // Serveur qui ne répond pas : on part quand même.
            CountDownLatch release = new CountDownLatch(1);
            SyncScheduler stuck = realScheduler(worker);
            job.during = () -> {
                try { release.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            };
            stuck.vaultSaved();
            long start = System.nanoTime();
            stuck.finishThenStop(200);
            long waited = (System.nanoTime() - start) / 1_000_000;
            release.countDown();
            assertTrue(waited >= 150 && waited < 4_000, waited + " ms");
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void closingDoesNotWaitForAnAttemptThatWillNotCome() throws Exception {
        ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
        try {
            SyncScheduler refused = realScheduler(worker);
            refused.vaultSaved();
            refused.connectionRefused();
            long start = System.nanoTime();
            refused.finishThenStop(5_000);
            realScheduler(worker).finishThenStop(5_000); // rien à envoyer
            assertTrue(System.nanoTime() - start < 1_000_000_000L);
            assertTrue(job.runs.isEmpty());
        } finally {
            worker.shutdownNow();
        }
    }

    private SyncScheduler realScheduler(ScheduledExecutorService worker) {
        return new SyncScheduler(job, SyncScheduler.timerOf(worker), System::currentTimeMillis,
            () -> connection, status -> {});
    }
}
