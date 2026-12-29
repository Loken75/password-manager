package com.passwordmanager.sync;

import com.passwordmanager.config.AppConfig;
import com.passwordmanager.config.StorageMode;
import com.passwordmanager.crypto.VaultDecryptionException;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.PasswordService;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.SshKeyService;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultLoadResult;
import com.passwordmanager.vault.VaultManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Deux PC factices, avec le vrai ordonnanceur, l'EDT et un serveur SFTP embarqué. */
@Timeout(90)
class DesktopSyncSftpTest {
    private static final String USER = "alice";
    private static final String PASSWORD = "Factice!123";

    @TempDir Path tmp;
    private String oldHome;
    private SftpTestServer server;
    private Path clientKey;
    private byte[] initialVault;
    private final AtomicInteger keyOffers = new AtomicInteger();
    private volatile boolean acceptKey = true;
    private final List<Device> devices = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", Files.createDirectories(tmp.resolve("home")).toString());
        Files.createDirectories(tmp.resolve("srv/coffres"));
        server = startServer(0);
        SftpTestServer.trust(server);
        clientKey = tmp.resolve("client");
        SftpTestServer.writeClientKey(clientKey);
        VaultManager manager = new VaultManager(tmp.resolve("origine").toString());
        manager.createVault(USER, PASSWORD.toCharArray()).getSession().destroy();
        initialVault = manager.readVaultBytes(USER);
    }

    @AfterEach
    void tearDown() throws Exception {
        for (Device device : devices) device.sync.stop();
        server.close();
        System.setProperty("user.home", oldHome);
    }

    private SftpTestServer startServer(int port) throws Exception {
        return SftpTestServer.start(tmp.resolve("srv"), (user, key, session) -> {
            keyOffers.incrementAndGet();
            return acceptKey;
        }, port, "RSA", 2048);
    }

    private static <T> T onEdt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void waitFor(String what, BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + 30_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) fail("Attendu en vain : " + what);
            Thread.sleep(20);
        }
    }

    private final class Device implements DesktopSync.Screen {
        final VaultManager manager;
        final Vault vault;
        final VaultSession session;
        final PasswordService passwords;
        final AppConfig config = new AppConfig();
        final DesktopSync sync;
        final AtomicInteger answers = new AtomicInteger();
        final AtomicInteger changes = new AtomicInteger();
        final List<SyncState> states = new CopyOnWriteArrayList<>();

        Device(String name) throws Exception {
            this(name, new VaultManager(tmp.resolve(name).toString()), null);
        }

        private Device(String name, VaultManager manager, VaultLoadResult opened) throws Exception {
            this.manager = manager;
            Path file = Path.of(manager.getVaultPath(USER));
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.write(file, initialVault);
            }
            VaultLoadResult result = opened != null ? opened : manager.loadVault(USER, PASSWORD.toCharArray());
            vault = result.getVault();
            session = result.getSession();
            passwords = new PasswordService(vault);
            config.setStorageMode(StorageMode.REMOTE);
            config.setSftpHost("127.0.0.1");
            config.setSftpPort(server.port());
            config.setSftpUser("coffre");
            config.setSftpKeyPath(clientKey.toString());
            config.setSftpRemotePath("/coffres");
            sync = new DesktopSync(vault, USER, session, manager, config, new SwingVaultThread(),
                SwingUtilities::invokeLater);
            sync.setScreen(this);
            devices.add(this);
        }

        @Override public void vaultChanged() {
            assertTrue(SwingUtilities.isEventDispatchThread());
            changes.incrementAndGet();
        }

        @Override public void statusChanged(SyncStatus status) {
            states.add(status.getState());
            if (status.answersUser()) answers.incrementAndGet();
        }

        SyncReport syncAndWait() throws Exception {
            int before = answers.get();
            onEdt(() -> { sync.syncNow(); return null; });
            waitFor("fin de la synchro", () -> answers.get() > before);
            return sync.getStatus().getLastReport();
        }

        void edit(Callable<?> change) throws Exception {
            onEdt(() -> {
                change.call();
                manager.saveVault(vault, USER, session);
                sync.userSaved();
                return null;
            });
        }

        PasswordEntry only() { return passwords.getActiveList().get(0); }
    }

    private static PasswordEntry entry(String title, String secret) {
        return new PasswordEntry(title, "u", secret.toCharArray(), "", "", "", null);
    }

    /** Deux PC à jour, avec la même entrée. */
    private Device[] twoDevicesWithOneEntry() throws Exception {
        Device a = new Device("a");
        Device b = new Device("b");
        a.edit(() -> { a.passwords.addEntry(entry("Site", "depart")); return null; });
        assertEquals(SyncState.UP_TO_DATE, a.syncAndWait().getState());
        assertEquals(SyncState.UP_TO_DATE, b.syncAndWait().getState());
        assertEquals("Site", b.only().getTitle());
        assertEquals(1, b.changes.get());
        assertEquals(0, a.changes.get(), "rien reçu, rien à rafraîchir");
        return new Device[] {a, b};
    }

    private static Callable<?> setPassword(Device device, String secret) {
        return () -> {
            PasswordEntry changed = device.only();
            changed.setPassword(secret.toCharArray());
            return device.passwords.updateEntry(changed);
        };
    }

    @Test
    void savingSynchronizesWithoutAskingAndWithoutInterrupting() throws Exception {
        Device a = new Device("a");
        a.sync.start();
        waitFor("synchro du déverrouillage", () -> a.sync.getStatus().getState() == SyncState.UP_TO_DATE);
        a.edit(() -> { a.passwords.addEntry(entry("Site", "x")); return null; });
        assertEquals(SyncState.PENDING, a.sync.getStatus().getState());
        waitFor("envoi après enregistrement", () -> a.sync.getStatus().getState() == SyncState.UP_TO_DATE);
        onEdt(() -> null);
        assertEquals(0, a.answers.get(), "une synchro automatique ne répond à personne");

        Device b = new Device("b");
        b.syncAndWait();
        assertEquals("Site", b.only().getTitle());
    }

    @Test
    void conflictKeepsBothVersionsUntilTheUserChooses() throws Exception {
        Device[] pc = twoDevicesWithOneEntry();
        pc[0].edit(setPassword(pc[0], "ici"));
        pc[1].edit(setPassword(pc[1], "ailleurs"));
        pc[0].syncAndWait();
        assertEquals(SyncState.CONFLICTS, pc[1].syncAndWait().getState());
        assertArrayEquals("ailleurs".toCharArray(), pc[1].only().getPassword(), "rien n'est décidé sans l'utilisateur");

        List<SyncConflict> conflicts = pc[1].sync.getEngine().getConflicts();
        assertEquals(1, conflicts.size());
        assertTrue(pc[1].sync.getEngine().resolveAll(Map.of(conflicts.get(0), ConflictStrategy.KEEP_REMOTE)).isEmpty());
        conflicts.get(0).wipe();
        assertEquals(SyncState.UP_TO_DATE, pc[1].syncAndWait().getState());
        assertArrayEquals("ici".toCharArray(), pc[1].only().getPassword());
    }

    @Test
    void deletionAgainstEditIsAConflictToo() throws Exception {
        Device[] pc = twoDevicesWithOneEntry();
        pc[0].edit(() -> { pc[0].passwords.deleteEntry(pc[0].only().getId()); return null; });
        pc[1].edit(setPassword(pc[1], "modifie"));
        pc[0].syncAndWait();
        assertEquals(SyncState.CONFLICTS, pc[1].syncAndWait().getState());
        List<SyncConflict> conflicts = pc[1].sync.getEngine().getConflicts();
        assertTrue(conflicts.get(0).getRemote().isDeleted());
        assertTrue(pc[1].sync.getEngine().resolveAll(Map.of(conflicts.get(0), ConflictStrategy.KEEP_LOCAL)).isEmpty());
        pc[1].syncAndWait();
        pc[0].syncAndWait();
        assertArrayEquals("modifie".toCharArray(), pc[0].only().getPassword(), "l'entrée revient sur l'autre PC");
    }

    @Test
    void masterPasswordChangedElsewhere() throws Exception {
        Device[] pc = twoDevicesWithOneEntry();
        pc[0].edit(() -> pc[0].manager.changeMasterPassword(USER, pc[0].vault, pc[0].session,
            "Nouveau!456".toCharArray()));
        pc[0].syncAndWait();
        assertTrue(pc[1].syncAndWait().isPasswordChangePending());
        pc[1].sync.stop();

        // Écran de connexion du second PC : le nouveau mot de passe ouvre aussi.
        SyncStateStore state = DeviceSyncState.open(USER, pc[1].manager.getVaultDirectory());
        assertThrows(VaultDecryptionException.class, () -> SyncEngine.unlockWithRemotePassword(
            pc[1].manager, state, USER, "Mauvais!789".toCharArray()));
        VaultLoadResult opened = SyncEngine.unlockWithRemotePassword(
            pc[1].manager, state, USER, "Nouveau!456".toCharArray());
        Device again = new Device("b", pc[1].manager, opened);
        SyncReport report = again.syncAndWait();
        assertEquals(SyncState.UP_TO_DATE, report.getState());
        assertFalse(report.isPasswordChangePending());
        again.manager.loadVault(USER, "Nouveau!456".toCharArray()).getSession().destroy();
    }

    @Test
    void outageIsQuietAndRecovers() throws Exception {
        Device[] pc = twoDevicesWithOneEntry();
        int port = server.port();
        server.close();
        pc[0].edit(setPassword(pc[0], "hors ligne"));
        assertEquals(SyncState.OFFLINE, pc[0].syncAndWait().getState());
        server = startServer(port);
        SftpTestServer.trust(server);
        assertEquals(SyncState.UP_TO_DATE, pc[0].syncAndWait().getState());
        pc[1].syncAndWait();
        assertArrayEquals("hors ligne".toCharArray(), pc[1].only().getPassword());
    }

    @Test
    void refusedKeyIsOfferedOncePerRequest() throws Exception {
        acceptKey = false;
        Device a = new Device("a");
        a.sync.start();
        waitFor("refus", () -> a.sync.getStatus().getState() == SyncState.ERROR);
        a.edit(() -> { a.passwords.addEntry(entry("Site", "x")); return null; });
        onEdt(() -> { a.sync.settingsApplied(a.config); return null; }); // mêmes réglages
        a.sync.start();
        a.sync.finishThenStop(5_000);
        assertEquals(1, keyOffers.get(), "ni l'enregistrement, ni « Appliquer », ni la fermeture ne réessaient");

        Device reopened = new Device("a");
        reopened.sync.start();
        waitFor("blocage retrouvé", () -> reopened.sync.getStatus().getState() == SyncState.ERROR);
        assertEquals(1, keyOffers.get(), "le blocage survit au redémarrage");

        acceptKey = true;
        Path other = tmp.resolve("autre");
        SftpTestServer.writeClientKey(other);
        reopened.config.setSftpKeyPath(other.toString());
        onEdt(() -> { reopened.sync.settingsApplied(reopened.config); return null; });
        waitFor("reprise avec la nouvelle clé", () -> reopened.sync.getStatus().getState() == SyncState.UP_TO_DATE);
    }

    @Test
    void successfulTestLiftsTheBlockOnlyForTheSettingsInUse() throws Exception {
        acceptKey = false;
        Device a = new Device("a");
        a.syncAndWait();
        assertEquals(1, keyOffers.get());
        acceptKey = true;
        SyncSettings current = SyncSettings.of(a.config);
        SyncSettings elsewhere = new SyncSettings(true, current.host(), current.port(), current.user(),
            current.keyPath(), "", "/");
        assertTrue(a.sync.testConnection(elsewhere).ok());
        int offers = keyOffers.get();
        Thread.sleep(300);
        assertEquals(offers, keyOffers.get());
        assertEquals(SyncState.ERROR, a.sync.getStatus().getState());
        assertTrue(a.sync.testConnection(current).ok());
        waitFor("reprise", () -> a.sync.getStatus().getState() == SyncState.UP_TO_DATE);
    }

    @Test
    void refusedTestSuspendsAutomaticSyncOnlyForTheSettingsInUse() throws Exception {
        Device a = new Device("a");
        a.syncAndWait();
        acceptKey = false;
        SyncSettings current = SyncSettings.of(a.config);
        a.sync.testConnection(new SyncSettings(true, current.host(), current.port(), "autre",
            current.keyPath(), "", current.remotePath()));
        assertEquals(SyncState.UP_TO_DATE, a.sync.getStatus().getState());

        assertEquals(RemoteException.Kind.AUTHENTICATION, a.sync.testConnection(current).failure());
        assertEquals(SyncState.ERROR, a.sync.getStatus().getState());
        int offers = keyOffers.get();
        a.edit(() -> { a.passwords.addEntry(entry("Site", "x")); return null; });
        a.sync.finishThenStop(5_000);
        assertEquals(offers, keyOffers.get());
        Device reopened = new Device("a");
        reopened.sync.start();
        waitFor("blocage retrouvé", () -> reopened.sync.getStatus().getState() == SyncState.ERROR);
        assertEquals(offers, keyOffers.get(), "le refus survit au redémarrage");
    }

    /** Pas de repli sur le fichier de clé, même s'il est bon. */
    @Test
    void missingVaultKeyPresentsNothing() throws Exception {
        Device a = new Device("a");
        a.config.setSftpVaultKeyId(SyncSettings.NO_VAULT_KEY);
        onEdt(() -> { a.sync.settingsApplied(a.config); return null; });
        SyncReport report = a.syncAndWait();
        assertEquals(SyncCause.KEY_MISSING, report.getCause());
        assertEquals(RemoteException.Kind.KEY_MISSING,
            a.sync.testConnection(SyncSettings.of(a.config)).failure());
        assertEquals(0, keyOffers.get());
    }

    /** Ce n'est pas un refus du serveur : rien ne lui est envoyé, et rien n'est suspendu. */
    @Test
    void deletedVaultKeyIsNamedAndItsReplacementResumes() throws Exception {
        Device a = new Device("a");
        SshKeyService keys = new SshKeyService(a.vault);
        SshKeyEntry key = SshKeys.generate("PC", "RSA");
        a.edit(() -> { keys.addEntry(key); return null; });
        a.config.setSftpVaultKeyId(key.getId());
        onEdt(() -> { a.sync.settingsApplied(a.config); return null; });
        assertEquals(SyncState.UP_TO_DATE, a.syncAndWait().getState());
        int offers = keyOffers.get();

        a.edit(() -> keys.deleteEntry(key.getId()));
        assertEquals(SyncCause.KEY_MISSING, a.syncAndWait().getCause());
        assertEquals(offers, keyOffers.get());

        a.config.setSftpVaultKeyId("");
        onEdt(() -> { a.sync.settingsApplied(a.config); return null; });
        waitFor("reprise", () -> a.sync.getStatus().getState() == SyncState.UP_TO_DATE);
    }

    /** JSch garde sa propre copie de la clé : elle doit partir aussi, que la connexion ait abouti ou non. */
    @Test
    void theKeyLeavesMemoryHoweverTheConnectionEnds() throws Exception {
        char[] pem = SshKeys.generate("PC", "RSA").getPrivateKey();
        int closedPort;
        try (java.net.ServerSocket free = new java.net.ServerSocket(0)) { closedPort = free.getLocalPort(); }
        for (int port : new int[] {server.port(), closedPort}) {
            byte[] key = new String(pem).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            SFTPRepository repository = new SFTPRepository("127.0.0.1", port, "coffre", key, "/coffres");
            if (port == closedPort) {
                assertThrows(com.jcraft.jsch.JSchException.class, repository::connect);
            } else {
                repository.connect();
            }
            assertEquals(1, repository.jsch.getIdentityNames().size());
            repository.disconnect();
            assertTrue(repository.jsch.getIdentityNames().isEmpty());
            assertArrayEquals(new byte[key.length], key);
        }
    }

    @Test
    void theKeyLeavesMemoryWhenTheConnectionIsCut() throws Exception {
        byte[] key = new String(SshKeys.generate("PC", "RSA").getPrivateKey())
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (java.net.ServerSocket silent = new java.net.ServerSocket(0)) {
            SFTPRepository repository =
                new SFTPRepository("127.0.0.1", silent.getLocalPort(), "coffre", key, "/coffres");
            Thread cutter = new Thread(() -> {
                try {
                    silent.accept();
                } catch (java.io.IOException ignored) {
                    // le test échouera de lui-même
                }
                repository.abort();
            });
            cutter.start();
            assertThrows(com.jcraft.jsch.JSchException.class, repository::connect);
            repository.disconnect();
            cutter.join();
            assertTrue(repository.jsch.getIdentityNames().isEmpty());
        }
    }

    /** Un serveur qui accepte la connexion et se tait : verrouiller ne doit pas l'attendre. */
    @Test
    void lockingCutsAConnectionThatHangs() throws Exception {
        try (java.net.ServerSocket silent = new java.net.ServerSocket(0)) {
            Device a = new Device("a");
            a.config.setSftpPort(silent.getLocalPort());
            a.sync.settingsApplied(a.config);
            silent.accept();
            long start = System.nanoTime();
            onEdt(() -> { a.sync.stop(); return null; });
            Device again = new Device("a");
            again.sync.start();
            waitFor("déverrouillage suivant", () -> again.sync.getStatus().getState() == SyncState.UP_TO_DATE);
            assertTrue(System.nanoTime() - start < 8_000_000_000L);
        }
    }

    @Test
    void unknownServerThenTrusted() throws Exception {
        Files.writeString(KnownHosts.ensureFile(), "");
        Device a = new Device("a");
        SyncReport report = a.syncAndWait();
        HostKeyException unknown = assertInstanceOf(HostKeyException.class, report.getError());
        assertFalse(unknown.isChanged());
        assertEquals(0, keyOffers.get(), "clé jamais présentée à un inconnu");
        KnownHosts.trust(unknown);
        onEdt(() -> { a.sync.hostKeyTrusted(); return null; });
        waitFor("reprise", () -> a.sync.getStatus().getState() == SyncState.UP_TO_DATE);
    }

    @Test
    void keyKeptInTheVaultIsUsedAndItsReplacementIsNoticed() throws Exception {
        Device a = new Device("a");
        SshKeyService keys = new SshKeyService(a.vault);
        SshKeyEntry key = SshKeys.generate("PC", "RSA");
        a.edit(() -> { keys.addEntry(key); return null; });
        a.config.setSftpKeyPath("");
        a.config.setSftpVaultKeyId(key.getId());
        acceptKey = false;
        onEdt(() -> { a.sync.settingsApplied(a.config); return null; });
        waitFor("refus", () -> a.sync.getStatus().getState() == SyncState.ERROR);
        assertEquals(1, keyOffers.get());

        acceptKey = true;
        char[] replacement = SshKeys.generate("PC", "RSA").getPrivateKey();
        a.edit(() -> { key.setPrivateKey(replacement); return keys.updateEntry(key); });
        waitFor("reprise", () -> a.sync.getStatus().getState() == SyncState.UP_TO_DATE);
    }

    @Test
    void quittingSendsTheLastEdit() throws Exception {
        Device[] pc = twoDevicesWithOneEntry();
        pc[0].edit(setPassword(pc[0], "dernier"));
        long start = System.nanoTime();
        pc[0].sync.finishThenStop(10_000);
        assertTrue(System.nanoTime() - start < 10_000_000_000L);
        assertTrue(pc[0].sync.isStopped());
        pc[1].syncAndWait();
        assertArrayEquals("dernier".toCharArray(), pc[1].only().getPassword());
    }

    @Test
    void quittingWithNothingToSendIsImmediate() throws Exception {
        Device[] pc = twoDevicesWithOneEntry();
        int offers = keyOffers.get();
        pc[0].sync.finishThenStop(10_000);
        assertEquals(offers, keyOffers.get());
        assertTrue(pc[0].sync.isStopped());
    }

    @Test
    void quittingOfflineGivesUp() throws Exception {
        Device[] pc = twoDevicesWithOneEntry();
        server.close();
        pc[0].edit(setPassword(pc[0], "dernier"));
        long start = System.nanoTime();
        pc[0].sync.finishThenStop(10_000);
        assertTrue(System.nanoTime() - start < 12_000_000_000L);
        assertTrue(pc[0].sync.isStopped());
        assertArrayEquals("dernier".toCharArray(), new Device("a").only().getPassword(), "gardé sur ce PC");
    }

    @Test
    void lockingDuringASyncNeverDamagesTheVault() throws Exception {
        Device[] pc = twoDevicesWithOneEntry();
        for (int i = 0; i < 8; i++) {
            Device a = i == 0 ? pc[0] : new Device("a");
            String secret = "tour" + i;
            a.edit(setPassword(a, secret));
            int delay = i * 25;
            onEdt(() -> { a.sync.syncNow(); return null; });
            Thread.sleep(delay);
            onEdt(() -> {
                a.sync.stop();
                a.vault.wipe();
                a.session.destroy();
                return null;
            });
            Device reopened = new Device("a");
            assertArrayEquals(secret.toCharArray(), reopened.only().getPassword());
            reopened.sync.stop();
        }
        Thread.sleep(500);
        assertEquals(1, new Device("a").passwords.getActiveList().size());
    }
}
