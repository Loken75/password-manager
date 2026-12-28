package com.passwordmanager.sync;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Pièces de la synchro PC testables sans serveur ni écran. */
class DesktopSyncUnitTest {
    @TempDir Path tmp;

    private static SyncStatus status(SyncState state, SyncCause cause) {
        return new SyncStatus(state, SyncReport.of(state, cause, null), 0);
    }

    private static final SyncStatus RUNNING = new SyncStatus(SyncState.RUNNING, null, 0);

    @Test
    void vaultThreadRunsOnTheEdtAndKeepsTheOriginalException() throws Exception {
        SwingVaultThread thread = new SwingVaultThread();
        AtomicBoolean onEdt = new AtomicBoolean();
        thread.runAndWait(() -> onEdt.set(SwingUtilities.isEventDispatchThread()));
        assertTrue(onEdt.get());
        IllegalStateException locked = new IllegalStateException("verrouillé");
        assertSame(locked, assertThrows(IllegalStateException.class,
            () -> thread.runAndWait(() -> { throw locked; })));
        assertThrows(StackOverflowError.class,
            () -> thread.runAndWait(() -> { throw new StackOverflowError(); }));
    }

    @Test
    void trackerCountsOnlyWhatTheRunCouldSee() {
        SyncTracker tracker = new SyncTracker();
        assertFalse(tracker.hasPendingWork());
        tracker.saved();
        tracker.onStatus(RUNNING);
        tracker.saved(); // pendant la synchro : pas dans cet envoi
        tracker.onStatus(status(SyncState.UP_TO_DATE, SyncCause.NONE));
        assertTrue(tracker.hasPendingWork());
        tracker.onStatus(RUNNING);
        tracker.onStatus(status(SyncState.CONFLICTS, SyncCause.NONE));
        assertFalse(tracker.hasPendingWork(), "avec des conflits, le reste est bien parti");
    }

    @Test
    void trackerAnswersTheUserOnce() {
        SyncTracker tracker = new SyncTracker();
        tracker.onStatus(RUNNING);
        tracker.userAsked(); // pendant une synchro automatique : c'est la suivante qui répond
        assertFalse(tracker.onStatus(status(SyncState.UP_TO_DATE, SyncCause.NONE)));
        tracker.onStatus(RUNNING);
        assertTrue(tracker.onStatus(status(SyncState.OFFLINE, SyncCause.NETWORK)));
        tracker.onStatus(RUNNING);
        assertFalse(tracker.onStatus(status(SyncState.UP_TO_DATE, SyncCause.NONE)));
    }

    @Test
    void trackerStopsWaitingOnRefusalAndOnTimeout() throws Exception {
        SyncTracker tracker = new SyncTracker();
        tracker.saved();
        long start = System.nanoTime();
        tracker.awaitSent(tracker.nextRun(), 200);
        assertTrue(System.nanoTime() - start >= 150_000_000L, "attend jusqu'au délai");
        tracker.onStatus(RUNNING);
        tracker.onStatus(status(SyncState.ERROR, SyncCause.AUTHENTICATION));
        assertTrue(tracker.isRefused());
        start = System.nanoTime();
        tracker.awaitSent(tracker.nextRun(), 5_000);
        assertTrue(System.nanoTime() - start < 1_000_000_000L, "aucun essai ne viendra");
    }

    @Test
    void stateStaysInTheProfileWhateverTheWorkspace() throws Exception {
        String oldHome = System.getProperty("user.home");
        System.setProperty("user.home", tmp.resolve("home").toString());
        try {
            Path workspace = Files.createDirectories(tmp.resolve("partage/coffres"));
            SyncStateStore store = DeviceSyncState.open("alice", workspace.toString());
            assertNotNull(store);
            assertTrue(Files.isDirectory(tmp.resolve("home/.password-manager/sync")));
            try (var files = Files.list(workspace)) {
                assertEquals(0, files.count(), "rien dans le dossier partagé");
            }
            assertEquals(DeviceSyncState.canonical(workspace.toString()),
                DeviceSyncState.canonical(tmp.resolve("partage/autre/../coffres").toString()));
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }
}
