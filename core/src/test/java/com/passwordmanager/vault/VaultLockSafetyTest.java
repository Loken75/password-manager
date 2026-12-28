package com.passwordmanager.vault;

import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.vault.store.FileVaultStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Un verrouillage concurrent ne doit ni enregistrer un coffre vidé, ni chiffrer avec une clé effacée. */
class VaultLockSafetyTest {

    @TempDir Path dir;

    @Test
    void wipedVaultIsNeverSaved() throws Exception {
        VaultManager manager = new VaultManager(dir.toString());
        VaultLoadResult created = manager.createVault("alice", "Factice!123".toCharArray());
        byte[] before = manager.readVaultBytes("alice");
        created.getVault().wipe();
        assertThrows(IllegalStateException.class,
            () -> manager.saveVault(created.getVault(), "alice", created.getSession()));
        assertArrayEquals(before, manager.readVaultBytes("alice"));
    }

    @Test
    void destroyedSessionGivesNoKeyNorEnvelope() throws Exception {
        VaultSession session = new VaultManager(dir.toString())
            .createVault("alice", "Factice!123".toCharArray()).getSession();
        session.destroy();
        assertThrows(IllegalStateException.class, session::getDataKey);
        assertThrows(IllegalStateException.class, session::getEnvelope);
    }

    /** L'écran et la synchro enregistrent chacun de leur côté : une écriture à la fois. */
    @Test
    void concurrentSavesDoNotOverlap() throws Exception {
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger overlaps = new AtomicInteger();
        CountDownLatch firstInside = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        VaultManager manager = new VaultManager(new FileVaultStore(dir.toString()) {
            @Override public void writeAtomic(String name, byte[] data) throws java.io.IOException {
                if (inside.incrementAndGet() > 1) overlaps.incrementAndGet();
                if (Thread.currentThread().getName().equals("premier")) {
                    firstInside.countDown();
                    try {
                        secondStarted.await(5, TimeUnit.SECONDS);
                        Thread.sleep(50); // laisse au second le temps d'entrer s'il le pouvait
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                super.writeAtomic(name, data);
                inside.decrementAndGet();
            }
        });
        VaultLoadResult opened = manager.createVault("alice", "Factice!123".toCharArray());
        Runnable save = () -> {
            try {
                manager.saveVault(opened.getVault(), "alice", opened.getSession());
            } catch (Exception e) {
                overlaps.incrementAndGet();
            }
        };
        Thread first = new Thread(save, "premier");
        first.start();
        assertTrue(firstInside.await(5, TimeUnit.SECONDS));
        Thread second = new Thread(() -> {
            secondStarted.countDown();
            save.run();
        }, "second");
        second.start();
        first.join(5000);
        second.join(5000);
        assertEquals(0, overlaps.get());
    }
}
