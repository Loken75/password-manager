package com.passwordmanager.sync;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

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

        @Override public SyncReport synchronize(SyncTrigger trigger) {
            assertEquals(0, depth++, "deux synchros en même temps");
            runs.add(trigger);
            Runnable action = during;
            during = () -> {};
            action.run();
            depth--;
            return next;
        }
        @Override public void clearBlock() { cleared++; }
        @Override public void close() { closed = true; }
    }

    private static SyncReport report(SyncState state, SyncCause cause) {
        return SyncReport.of(state, cause, null);
    }

    private final FakeTimer timer = new FakeTimer();
    private final FakeJob job = new FakeJob();
    private final List<SyncState> states = new ArrayList<>();
    private SyncScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new SyncScheduler(job, timer, () -> timer.now, s -> states.add(s.getState()));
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
    void refusedKeyStopsEveryAutomaticTrigger() throws Exception {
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
}
