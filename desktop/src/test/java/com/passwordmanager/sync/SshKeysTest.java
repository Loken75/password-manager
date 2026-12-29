package com.passwordmanager.sync;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.KeyPair;
import com.jcraft.jsch.Signature;
import com.passwordmanager.util.SecureCharsets;
import com.passwordmanager.vault.SshKeyEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/** Une clé créée par l'application doit servir telle quelle à se connecter. */
class SshKeysTest {
    @TempDir Path tmp;

    /** Le serveur embarqué ne connaît pas Ed25519 sans dépendance de plus : on vérifie la signature. */
    @ParameterizedTest
    @ValueSource(strings = {"ED25519", "RSA"})
    void generatedKeySignsOnceReadBackFromTheVault(String type) throws Exception {
        SshKeyEntry entry = SshKeys.generate("PC de test", type);
        assertEquals(type, entry.getKeyType());
        assertEquals("RSA".equals(type) ? "ssh-rsa" : "ssh-ed25519", entry.getPublicKey().split(" ")[0]);
        assertTrue(entry.getPublicKey().trim().endsWith("PC de test"), "une ligne pour authorized_keys");
        assertEquals(1, entry.getPublicKey().trim().lines().count());

        KeyPair pair = KeyPair.load(new JSch(), SecureCharsets.toUtf8Bytes(entry.getPrivateKey()), null);
        byte[] data = {1, 2, 3};
        Signature verifier = pair.getVerifier();
        verifier.update(data);
        assertTrue(verifier.verify(pair.getSignature(data)));
        assertEquals(Base64.getEncoder().encodeToString(pair.getPublicKeyBlob()), entry.getPublicKey().split(" ")[1]);
    }

    @Test
    void generatedKeyOpensAConnection() throws Exception {
        SshKeyEntry entry = SshKeys.generate("PC de test", "RSA");
        Files.createDirectories(tmp.resolve("srv/coffres"));
        String expected = entry.getPublicKey().split(" ")[1];
        String home = System.getProperty("user.home");
        System.setProperty("user.home", tmp.resolve("home").toString());
        try (SftpTestServer server = SftpTestServer.start(tmp.resolve("srv"), (user, offered, session) ->
                expected.equals(org.apache.sshd.common.config.keys.PublicKeyEntry.toString(offered).split(" ")[1]))) {
            SftpTestServer.trust(server);
            SFTPRepository repo = new SFTPRepository("127.0.0.1", server.port(), "coffre",
                SecureCharsets.toUtf8Bytes(entry.getPrivateKey()), "/coffres");
            ConnectionTest result = ConnectionTest.run(repo);
            assertTrue(result.ok(), String.valueOf(result.error()));
        } finally {
            System.setProperty("user.home", home);
        }
    }

    @Test
    void readKeepsTheKeyAndWipesTheSource() throws Exception {
        SshKeyEntry generated = SshKeys.generate("a", "ED25519");
        byte[] pem = SecureCharsets.toUtf8Bytes(generated.getPrivateKey());
        SshKeyEntry read = SshKeys.read("b", pem);
        assertArrayEquals(generated.getPrivateKey(), read.getPrivateKey());
        assertEquals(generated.getFingerprint(), read.getFingerprint());
        assertArrayEquals(new byte[pem.length], pem);
        assertTrue(new String(SecureCharsets.toUtf8Bytes(read.getPrivateKey())).startsWith("-----BEGIN OPENSSH"));
    }
}
