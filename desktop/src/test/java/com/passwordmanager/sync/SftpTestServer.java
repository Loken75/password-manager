package com.passwordmanager.sync;

import com.jcraft.jsch.JSch;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.auth.pubkey.AcceptAllPublickeyAuthenticator;
import org.apache.sshd.server.auth.pubkey.PublickeyAuthenticator;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;

import java.nio.file.Path;
import java.security.KeyPair;
import java.util.Collections;

/**
 * Embedded in-process SFTP server (Apache MINA SSHD) for real SFTP integration
 * tests. No external daemon or container required, so tests run in CI.
 *
 * <p>Authentication accepts any public key (tests control the client); the host
 * key is exposed via {@link #knownHostsEntry()} so a test can seed a trusted
 * {@code known_hosts} and exercise the production {@code StrictHostKeyChecking=yes} path.
 */
final class SftpTestServer implements AutoCloseable {

    private final SshServer sshd;
    private final int port;
    private final String knownHostsEntry;

    private SftpTestServer(SshServer sshd, int port, String knownHostsEntry) {
        this.sshd = sshd;
        this.port = port;
        this.knownHostsEntry = knownHostsEntry;
    }

    static SftpTestServer start(Path rootDir) throws Exception {
        return start(rootDir, AcceptAllPublickeyAuthenticator.INSTANCE);
    }

    /** Variante qui laisse le test décider des clés acceptées, et compter les tentatives. */
    static SftpTestServer start(Path rootDir, PublickeyAuthenticator authenticator) throws Exception {
        return start(rootDir, authenticator, 0, "RSA", 2048);
    }

    /** Variante à port et clé d'hôte choisis : redémarrage après une coupure, imposteur. */
    static SftpTestServer start(Path rootDir, PublickeyAuthenticator authenticator, int port,
                                String hostKeyAlgorithm, int hostKeySize) throws Exception {
        SshServer sshd = SshServer.setUpDefaultServer();
        sshd.setHost("127.0.0.1");
        sshd.setPort(port); // 0 : port libre
        SimpleGeneratorHostKeyProvider hostKeys = new SimpleGeneratorHostKeyProvider();
        hostKeys.setAlgorithm(hostKeyAlgorithm);
        hostKeys.setKeySize(hostKeySize);
        sshd.setKeyPairProvider(hostKeys);
        sshd.setPublickeyAuthenticator(authenticator);
        sshd.setSubsystemFactories(Collections.singletonList(new SftpSubsystemFactory()));
        sshd.setFileSystemFactory(new VirtualFileSystemFactory(rootDir));
        sshd.start();

        KeyPair hostKey = hostKeys.loadKeys(null).iterator().next();
        StringBuilder sb = new StringBuilder();
        PublicKeyEntry.appendPublicKeyEntry(sb, hostKey.getPublic());
        return new SftpTestServer(sshd, sshd.getPort(), sb.toString());
    }

    /** Port the ephemeral server is listening on. */
    int port() { return port; }

    /** The host public key in OpenSSH form ("ssh-rsa AAAA..."), for a known_hosts line. */
    String knownHostsEntry() { return knownHostsEntry; }

    /** Enregistre la clé de ce serveur dans le known_hosts du profil courant ({@code user.home}). */
    static void trust(SftpTestServer server) throws Exception {
        java.nio.file.Files.writeString(KnownHosts.ensureFile(),
            "[127.0.0.1]:" + server.port() + " " + server.knownHostsEntry() + "\n");
    }

    /** Writes a fresh client SSH private key (JSch/PEM format) to the given path. */
    static void writeClientKey(Path privateKeyPath) throws Exception {
        com.jcraft.jsch.KeyPair kp =
            com.jcraft.jsch.KeyPair.genKeyPair(new JSch(), com.jcraft.jsch.KeyPair.RSA, 2048);
        kp.writePrivateKey(privateKeyPath.toString());
        kp.dispose();
    }

    @Override
    public void close() throws Exception {
        sshd.stop(true);
    }
}
