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
