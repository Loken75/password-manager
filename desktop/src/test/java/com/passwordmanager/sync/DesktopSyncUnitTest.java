package com.passwordmanager.sync;

import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.PasswordService;
import com.passwordmanager.vault.Vault;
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

    @Test
    void editWithoutInterferenceReplacesTheEntry() {
        PasswordService service = serviceWithEntry();
        PasswordEntry opened = service.getActiveList().get(0);
        try (EntryEdit<PasswordEntry> edit = new EntryEdit<>(service, opened)) {
            edit.getDraft().setTitle("Saisie");
            assertEquals("Site", service.getActiveList().get(0).getTitle(), "le coffre ne bouge pas avant");
            assertEquals(EntryEdit.Change.NONE, edit.compare());
            edit.save();
        }
        assertEquals("Saisie", service.getActiveList().get(0).getTitle());
        assertArrayEquals("s".toCharArray(), service.getActiveList().get(0).getPassword());
    }

    @Test
    void editNoticesWhatASyncChanged() {
        PasswordService service = serviceWithEntry();
        PasswordEntry opened = service.getActiveList().get(0);
        try (EntryEdit<PasswordEntry> edit = new EntryEdit<>(service, opened)) {
            edit.getDraft().setTitle("Saisie");
            // Dans la même seconde, seul le contenu trahit le changement.
            opened.setPassword("recu".toCharArray());
            assertEquals(EntryEdit.Change.MODIFIED, edit.compare());
            edit.acknowledge();
            assertEquals(EntryEdit.Change.NONE, edit.compare());
            opened.setNotes("encore");
            assertEquals(EntryEdit.Change.MODIFIED, edit.compare(), "un second changement est signalé aussi");
            edit.saveAsNew();
        }
        assertEquals(2, service.getActiveList().size());
        assertArrayEquals("recu".toCharArray(), opened.getPassword());
    }

    @Test
    void editOfADeletedEntryCanBringItBack() {
        PasswordService service = serviceWithEntry();
        PasswordEntry opened = service.getActiveList().get(0);
        try (EntryEdit<PasswordEntry> edit = new EntryEdit<>(service, opened)) {
            service.deleteEntry(opened.getId());
            assertEquals(EntryEdit.Change.DELETED, edit.compare());
            edit.acknowledge();
            assertEquals(EntryEdit.Change.DELETED, edit.compare());
            edit.saveAsNew();
        }
        assertEquals(1, service.getActiveList().size());
        assertArrayEquals("s".toCharArray(), service.getActiveList().get(0).getPassword());
    }

    private static PasswordService serviceWithEntry() {
        PasswordService service = new PasswordService(new Vault("alice"));
        service.addEntry(new PasswordEntry("Site", "u", "s".toCharArray(), "", "", "", null));
        return service;
    }
}
