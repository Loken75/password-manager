package com.passwordmanager.sync;

import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.sync.RemoteException.Kind;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.PasswordService;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultLoadResult;
import com.passwordmanager.vault.VaultManager;
import com.passwordmanager.vault.store.FileVaultStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Le moteur et le client JSch réel contre un serveur SFTP embarqué. */
class SyncEngineSftpTest {
    private static final String FILE = "vault_alice.enc";
    private static final long MAX = 1024 * 1024;

    @TempDir Path tmp;
    private SftpTestServer server;
    private Path remoteDir;
    private Path clientKey;
    private String oldHome;
    private final AtomicInteger keyOffers = new AtomicInteger();
    private volatile boolean acceptKey = true;

    @BeforeEach
    void setUp() throws Exception {
        remoteDir = Files.createDirectories(tmp.resolve("srv/coffres"));
        server = SftpTestServer.start(tmp.resolve("srv"), (user, key, session) -> {
            keyOffers.incrementAndGet();
            return acceptKey;
        });
        Path home = tmp.resolve("home");
        Files.createDirectories(home.resolve(".ssh"));
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Files.writeString(home.resolve(".ssh/known_hosts"),
            "[127.0.0.1]:" + server.port() + " " + server.knownHostsEntry() + "\n");
        clientKey = home.resolve("id_rsa");
        SftpTestServer.writeClientKey(clientKey);
    }

    @AfterEach
    void tearDown() throws Exception {
        System.setProperty("user.home", oldHome);
        server.close();
    }

    private SFTPRepository repo(String remotePath) {
        return new SFTPRepository("127.0.0.1", server.port(), "coffre", clientKey.toString(), remotePath);
    }

    private List<String> remoteNames() throws IOException {
        try (Stream<Path> files = Files.list(remoteDir)) {
            return files.map(f -> f.getFileName().toString()).collect(Collectors.toList());
        }
    }

    private static Kind kindOf(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(RemoteException.class, call).getKind();
    }

    @Test
    void primitivesBehaveAsTheEngineExpects() throws Exception {
        SFTPRepository repo = repo("/coffres");
        assertEquals(Kind.OFFLINE, kindOf(() -> repo.read(FILE, MAX)), "non connecté n'est pas absent");
        repo.connect();
        try {
            assertEquals(Kind.NOT_FOUND, kindOf(() -> repo.read(FILE, MAX)));
            byte[] first = "un".getBytes(StandardCharsets.UTF_8);
            byte[] second = "deux, plus long".getBytes(StandardCharsets.UTF_8);
            repo.write(FILE, first);
            repo.write(FILE + ".tmp-1", second);
            repo.replace(FILE + ".tmp-1", FILE);
            assertArrayEquals(second, repo.read(FILE, MAX), "le renommage remplace");
            assertEquals(Kind.TOO_LARGE, kindOf(() -> repo.read(FILE, 3)));

            assertTrue(repo.createDirectory(FILE + ".lock"));
            assertFalse(repo.createDirectory(FILE + ".lock"));
            repo.write(FILE + ".lock/jeton", new byte[] {1});
            assertEquals(List.of("jeton"),
                repo.list(FILE + ".lock").stream().map(RemoteFile::getName).collect(Collectors.toList()));
            assertThrows(RemoteException.class, () -> repo.removeDirectory(FILE + ".lock"), "non vide");
            assertTrue(Math.abs(repo.modifiedMillis(FILE + ".lock/jeton") - System.currentTimeMillis()) < 60_000);
            repo.delete(FILE + ".lock/jeton");
            repo.removeDirectory(FILE + ".lock");
            assertEquals(1, repo.list("").size());
        } finally {
            repo.disconnect();
        }
    }

    @Test
    void namesCannotEscapeTheRemoteFolder() {
        SFTPRepository repo = repo("/coffres");
        for (String name : new String[] {"../x", "a/../b", "/etc/passwd", "a/b/c", "~x", "a*", "a\\b", ""}) {
            assertThrows(IllegalArgumentException.class, () -> repo.read(name, MAX), name);
        }
    }

    private final class Device {
        final VaultManager manager;
        final SyncEngine engine;
        final Vault vault;
        final VaultSession session;

        Device(String name, byte[] vaultFile, String remotePath) throws Exception {
            FileVaultStore folder = new FileVaultStore(tmp.resolve(name + "/coffre").toString());
            folder.writeAtomic(FILE, vaultFile);
            manager = new VaultManager(folder);
            VaultLoadResult opened = manager.loadVault("alice", "Factice!123".toCharArray());
            vault = opened.getVault();
            session = opened.getSession();
            SyncStateStore state = new SyncStateStore(
                new FileVaultStore(tmp.resolve(name + "/etat").toString()), "alice", folder.describe());
            engine = new SyncEngine(vault, "alice", session, manager, state, () -> repo(remotePath),
                VaultThread.DIRECT, () -> {}, System::currentTimeMillis);
        }

        SyncReport sync() { return engine.synchronize(SyncTrigger.AUTOMATIC); }
    }

    private byte[] newVault() throws Exception {
        VaultManager manager = new VaultManager(tmp.resolve("origine").toString());
        manager.createVault("alice", "Factice!123".toCharArray()).getSession().destroy();
        return manager.readVaultBytes("alice");
    }

    @Test
    void twoDevicesShareAVaultThroughRealSftp() throws Exception {
        byte[] file = newVault();
        Device a = new Device("a", file, "/coffres");
        Device b = new Device("b", file, "/coffres");
        new PasswordService(a.vault).addEntry(
            new PasswordEntry("Site", "u", "secret".toCharArray(), "", "", "", null));
        a.manager.saveVault(a.vault, "alice", a.session);

        assertEquals(SyncState.UP_TO_DATE, a.sync().getState());
        assertEquals(SyncState.UP_TO_DATE, b.sync().getState());
        assertArrayEquals("secret".toCharArray(), b.vault.getEntries().get(0).getPassword());

        // Remplacement d'un fichier existant, puis réception.
        new PasswordService(b.vault).toggleFavorite(b.vault.getEntries().get(0).getId());
        assertEquals(SyncState.UP_TO_DATE, b.sync().getState());
        assertEquals(SyncState.UP_TO_DATE, a.sync().getState());
        assertTrue(a.vault.getEntries().get(0).isFavorite());
        assertEquals(List.of(FILE), remoteNames());
    }

    @Test
    void wrongRemoteFolderIsReported() throws Exception {
        Device a = new Device("a", newVault(), "/inexistant");
        SyncReport report = a.sync();
        assertEquals(SyncCause.REMOTE_PATH_MISSING, report.getCause(), report.toString());
    }

    /** fail2ban compte chaque clé refusée : une connexion, une seule présentation. */
    @Test
    void refusedKeyIsOfferedOnceThenNoMoreUntilManual() throws Exception {
        acceptKey = false;
        Device a = new Device("a", newVault(), "/coffres");
        SyncReport report = a.sync();
        assertEquals(SyncCause.AUTHENTICATION, report.getCause(), report.toString());
        assertEquals(1, keyOffers.get());
        a.sync();
        a.sync();
        assertEquals(1, keyOffers.get());
        a.engine.synchronize(SyncTrigger.MANUAL);
        assertEquals(2, keyOffers.get());
    }

    @Test
    void unknownHostKeyIsDistinctAndNeverOffersTheKey() throws Exception {
        Files.writeString(Path.of(System.getProperty("user.home"), ".ssh", "known_hosts"), "");
        SyncReport report = new Device("a", newVault(), "/coffres").sync();
        assertEquals(SyncCause.HOST_KEY, report.getCause(), report.toString());
        assertEquals(0, keyOffers.get());
    }

    @Test
    void changedHostKeyIsDistinctToo() throws Exception {
        Path other = tmp.resolve("autre");
        SftpTestServer.writeClientKey(other);
        com.jcraft.jsch.KeyPair pair = com.jcraft.jsch.KeyPair.load(new com.jcraft.jsch.JSch(), other.toString());
        java.io.ByteArrayOutputStream pub = new java.io.ByteArrayOutputStream();
        pair.writePublicKey(pub, "");
        Files.writeString(Path.of(System.getProperty("user.home"), ".ssh", "known_hosts"),
            "[127.0.0.1]:" + server.port() + " " + pub);
        SyncReport report = new Device("a", newVault(), "/coffres").sync();
        assertEquals(SyncCause.HOST_KEY, report.getCause(), report.toString());
    }

    @Test
    void unreachableServerIsOffline() throws Exception {
        int freePort;
        try (ServerSocket socket = new ServerSocket(0)) {
            freePort = socket.getLocalPort();
        }
        SFTPRepository repo = new SFTPRepository("127.0.0.1", freePort, "coffre", clientKey.toString(), "/coffres");
        Exception error = assertThrows(Exception.class, repo::connect);
        assertEquals(Kind.OFFLINE, repo.classifyConnectError(error));
        SFTPRepository unknown =
            new SFTPRepository("auth.invalid", 22, "coffre", clientKey.toString(), "/coffres");
        assertEquals(Kind.OFFLINE, unknown.classifyConnectError(new com.jcraft.jsch.JSchException(
            "java.net.UnknownHostException: auth.invalid", new java.net.UnknownHostException("auth.invalid"))));
    }

    @Test
    void missingKeyFileNeedsTheUser() {
        SFTPRepository repo = new SFTPRepository("127.0.0.1", server.port(), "coffre",
            tmp.resolve("absente").toString(), "/coffres");
        Exception error = assertThrows(Exception.class, repo::connect);
        assertEquals(Kind.AUTHENTICATION, repo.classifyConnectError(error), error.toString());
        assertEquals(0, keyOffers.get());
    }
}
