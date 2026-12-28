package com.passwordmanager.sync;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Identité du serveur : inconnue, confirmée, changée. */
class KnownHostsTest {
    @TempDir Path tmp;
    private String oldHome;
    private Path clientKey;
    private final AtomicInteger keyOffers = new AtomicInteger();

    @BeforeEach
    void setUp() throws Exception {
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", Files.createDirectories(tmp.resolve("home")).toString());
        Files.createDirectories(tmp.resolve("srv/coffres"));
        clientKey = tmp.resolve("client");
        SftpTestServer.writeClientKey(clientKey);
    }

    @AfterEach
    void tearDown() {
        System.setProperty("user.home", oldHome);
    }

    private SftpTestServer server(int port, String algorithm, int size) throws Exception {
        return SftpTestServer.start(tmp.resolve("srv"), (user, key, session) -> {
            keyOffers.incrementAndGet();
            return true;
        }, port, algorithm, size);
    }

    private SFTPRepository.ConnectionTest test(SftpTestServer server) {
        return new SFTPRepository("127.0.0.1", server.port(), "coffre", clientKey.toString(), "/coffres")
            .testConnection();
    }

    @Test
    void unknownServerIsShownThenTrustedByAddingOneLine() throws Exception {
        Path file = KnownHosts.ensureFile();
        Files.writeString(file, "autre.exemple ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl");
        try (SftpTestServer server = server(0, "RSA", 2048)) {
            SFTPRepository.ConnectionTest first = test(server);
            assertEquals(RemoteException.Kind.HOST_KEY, first.failure());
            HostKeyException unknown = assertInstanceOf(HostKeyException.class, first.error());
            assertFalse(unknown.isChanged());
            assertTrue(unknown.getFingerprint().matches("SHA256:[A-Za-z0-9+/]{43}"), unknown.getFingerprint());
            assertEquals("[127.0.0.1]:" + server.port(), unknown.getHostPattern());
            assertEquals(0, keyOffers.get());

            KnownHosts.trust(unknown);
            assertEquals(2, Files.readAllLines(file).size(), "la ligne existante, sans retour final, est intacte");
            assertTrue(Files.readString(file).startsWith("autre.exemple ssh-ed25519 "));
            assertTrue(test(server).ok());
            assertTrue(keyOffers.get() > 0);
        }
    }

    @Test
    void changedKeyIsRefusedEvenWithAnotherKeyType() throws Exception {
        int port;
        try (SftpTestServer genuine = server(0, "RSA", 2048)) {
            port = genuine.port();
            SftpTestServer.trust(genuine);
        }
        String before = Files.readString(KnownHosts.ensureFile());
        for (Object[] key : new Object[][] {{"RSA", 2048}, {"EC", 256}}) {
            try (SftpTestServer impostor = server(port, (String) key[0], (Integer) key[1])) {
                SFTPRepository.ConnectionTest result = test(impostor);
                assertFalse(result.ok());
                if (result.error() instanceof HostKeyException) {
                    HostKeyException changed = (HostKeyException) result.error();
                    assertTrue(changed.isChanged(), key[0] + " : " + changed);
                    assertThrows(IllegalArgumentException.class, () -> KnownHosts.trust(changed));
                } else {
                    // Un échec sans clé montrée est aussi un refus, mais jamais pour la même famille.
                    assertEquals("EC", key[0], String.valueOf(result.error()));
                }
            }
        }
        assertEquals(before, Files.readString(KnownHosts.ensureFile()));
        assertEquals(0, keyOffers.get());
    }

    @Test
    void hostNameCannotInjectALineOrAPattern() {
        for (String host : new String[] {"a\nb", "*", "a b", "@cert-authority", "a,b", "!a", ""}) {
            HostKeyException unknown = new HostKeyException(host, "ssh-rsa", new byte[] {1}, false, null);
            assertThrows(IllegalArgumentException.class, () -> KnownHosts.trust(unknown), host);
        }
    }
}
