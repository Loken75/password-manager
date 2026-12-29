package com.passwordmanager.sync;

import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.UserInfo;
import com.passwordmanager.util.FileSecurityUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Serveurs SSH reconnus par cet utilisateur : {@code ~/.ssh/known_hosts}, partagé avec OpenSSH. */
public final class KnownHosts {
    private static final Logger LOGGER = Logger.getLogger(KnownHosts.class.getName());

    private KnownHosts() {}

    /** Crée le fichier s'il manque : JSch refuserait sinon tout serveur sans dire lequel. */
    static Path ensureFile() {
        Path file = Path.of(System.getProperty("user.home"), ".ssh", "known_hosts");
        if (!Files.exists(file)) {
            try {
                Files.createDirectories(file.getParent());
                Files.createFile(file);
                FileSecurityUtils.setOwnerOnlyPermissions(file);
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Failed to create known_hosts file", e);
            }
        }
        return file;
    }

    /**
     * Enregistre la clé d'un serveur inconnu, une fois son empreinte confirmée par l'utilisateur.
     * Ajoute une ligne sans toucher aux autres.
     *
     * @throws IllegalArgumentException si une autre clé est déjà enregistrée pour ce serveur
     */
    public static synchronized void trust(HostKeyException unknown) throws IOException {
        String host = unknown.getHostPattern();
        if (unknown.isChanged()) throw new IllegalArgumentException("Host key changed: not trusted");
        // Le nom vient des réglages : il ne doit pouvoir ni former un motif ni ajouter une ligne.
        if (!host.matches("[A-Za-z0-9.:_%\\[\\]-]+")) {
            throw new IllegalArgumentException("Invalid host name");
        }
        Path file = ensureFile();
        byte[] existing = Files.readAllBytes(file);
        boolean needsNewline = existing.length > 0 && existing[existing.length - 1] != '\n';
        String line = (needsNewline ? "\n" : "")
            + host + " " + unknown.getKeyType() + " " + unknown.getEncodedKey() + "\n";
        Files.write(file, line.getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
    }

    /** Transmet à la liste de JSch et retient la dernière clé qu'elle n'a pas reconnue. */
    static final class Recorder implements HostKeyRepository {
        private final HostKeyRepository delegate;
        private String refusedHost;
        private byte[] refusedKey;
        private boolean changed;

        Recorder(HostKeyRepository delegate) {
            this.delegate = delegate;
        }

        @Override
        public int check(String host, byte[] publicKey) {
            int result = delegate.check(host, publicKey);
            refusedHost = result == OK ? null : host;
            refusedKey = result == OK ? null : publicKey.clone();
            // Une clé d'un autre type que celle connue vaut aussi un changement : sinon, un
            // imposteur n'aurait qu'à changer de type pour passer pour un nouveau serveur.
            changed = result == CHANGED || (result != OK && knowsAnyKeyOf(host));
            return result;
        }

        private boolean knowsAnyKeyOf(String host) {
            HostKey[] known = delegate.getHostKey(host, null);
            return known != null && known.length > 0;
        }

        /** L'exception à lever si la connexion a échoué sur la clé du serveur, sinon {@code null}. */
        HostKeyException refusal(JSchException cause) {
            if (refusedKey == null) return null;
            try {
                String type = new HostKey(refusedHost, refusedKey).getType();
                return new HostKeyException(refusedHost, type, refusedKey, changed, cause);
            } catch (JSchException | RuntimeException e) {
                return null; // clé illisible : le refus d'origine suffit
            }
        }

        @Override public void add(HostKey added, UserInfo ui) { delegate.add(added, ui); }
        @Override public void remove(String host, String type) { delegate.remove(host, type); }
        @Override public void remove(String host, String type, byte[] removed) { delegate.remove(host, type, removed); }
        @Override public String getKnownHostsRepositoryID() { return delegate.getKnownHostsRepositoryID(); }
        @Override public HostKey[] getHostKey() { return delegate.getHostKey(); }
        @Override public HostKey[] getHostKey(String host, String type) { return delegate.getHostKey(host, type); }
    }
}
