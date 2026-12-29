package com.passwordmanager.sync;

import com.jcraft.jsch.*;

import com.passwordmanager.sync.RemoteException.Kind;
import com.passwordmanager.util.SecureWiper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Client SFTP (JSch) du moteur {@link SyncEngine}. Authentification par clé SSH seulement ;
 * l'identité du serveur est vérifiée avec {@code ~/.ssh/known_hosts}.
 *
 * <p>Une instance sert à une seule connexion : {@link #disconnect()} efface la clé.
 */
public class SFTPRepository implements RemoteVaultRepository {
    private static final int KEEP_ALIVE_MILLIS = 15_000;
    private static final int CONNECT_TIMEOUT_MILLIS = 30_000;
    private static final String POSIX_RENAME = "posix-rename@openssh.com";
    private final AbortableSocket socket = new AbortableSocket();
    /** Garde sa propre copie de la clé : à vider avec la connexion. Visible des tests. */
    JSch jsch;
    private Session session;
    private ChannelSftp sftpChannel;
    private final String host;
    private final int port;
    private final String user;
    private final String privateKeyPath;
    private final byte[] privateKeyBytes;
    private final boolean keyFromVault;
    private final String remotePath;

    public SFTPRepository(String host, int port, String user, String privateKeyPath, String remotePath) {
        this(host, port, user, privateKeyPath, null, false, remotePath);
    }

    /**
     * @param privateKeyBytes clé gardée dans le coffre ; cette instance en devient propriétaire et
     *                        l'efface. {@code null} si elle n'y est plus : la connexion échouera
     */
    public SFTPRepository(String host, int port, String user, byte[] privateKeyBytes, String remotePath) {
        this(host, port, user, null, privateKeyBytes, true, remotePath);
    }

    private SFTPRepository(String host, int port, String user, String privateKeyPath,
                           byte[] privateKeyBytes, boolean keyFromVault, String remotePath) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.privateKeyPath = privateKeyPath;
        this.privateKeyBytes = privateKeyBytes;
        this.keyFromVault = keyFromVault;
        this.remotePath = remotePath;
    }

    /**
     * @throws HostKeyException si l'identité du serveur est inconnue ou a changé
     * @throws RemoteException  si la clé choisie n'est plus dans le coffre ; le serveur n'est pas joint
     */
    @Override
    public void connect() throws JSchException, RemoteException {
        if (keyFromVault && privateKeyBytes == null) {
            throw new RemoteException(Kind.KEY_MISSING, "Selected key is no longer in the vault");
        }
        jsch = new JSch();
        if (privateKeyBytes != null) {
            jsch.addIdentity("vault-key", privateKeyBytes, null, null);
        } else if (privateKeyPath != null && !privateKeyPath.isBlank()) {
            jsch.addIdentity(privateKeyPath);
        } else {
            throw new JSchException("No private key configured");
        }
        jsch.setKnownHosts(KnownHosts.ensureFile().toString());
        KnownHosts.Recorder hostKeys = new KnownHosts.Recorder(jsch.getHostKeyRepository());

        session = jsch.getSession(user, host, port);
        session.setSocketFactory(abortable());
        session.setHostKeyRepository(hostKeys);
        session.setConfig("StrictHostKeyChecking", "yes");
        limitAuthenticationAttempts(session);
        // Sans cela, une liaison morte laisserait une lecture attendre indéfiniment.
        session.setServerAliveInterval(KEEP_ALIVE_MILLIS);
        session.setServerAliveCountMax(2);
        try {
            session.connect(CONNECT_TIMEOUT_MILLIS);
        } catch (JSchException e) {
            HostKeyException refused = hostKeys.refusal(e);
            if (refused != null) throw refused;
            throw e;
        }

        try {
            Channel channel = session.openChannel("sftp");
            channel.connect(10000);
            sftpChannel = (ChannelSftp) channel;
        } catch (JSchException e) {
            // Cleanup session if channel connection fails
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
            session = null;
            throw e;
        }
    }

    /**
     * Une connexion ne doit compter que pour un échec côté serveur (fail2ban bannit après
     * quelques-uns). Par défaut, JSch présente une clé RSA refusée une fois par algorithme de
     * signature, puis essaie d'autres méthodes que la clé.
     */
    private static void limitAuthenticationAttempts(Session session) {
        session.setConfig("PreferredAuthentications", "publickey");
        session.setConfig("MaxAuthTries", "1");
        // Un seul algorithme RSA, le plus fort (OpenSSH 7.2 ou plus récent).
        List<String> algorithms = new ArrayList<>(
            List.of(JSch.getConfig("PubkeyAcceptedAlgorithms").split(",")));
        algorithms.removeAll(List.of("rsa-sha2-256", "ssh-rsa"));
        session.setConfig("PubkeyAcceptedAlgorithms", String.join(",", algorithms));
    }

    /** Le délai de {@link Session#connect(int)} ne vaut pas pour une socket ouverte par nos soins. */
    private SocketFactory abortable() {
        return new SocketFactory() {
            @Override public Socket createSocket(String host, int port) throws IOException {
                return socket.open(host, port, CONNECT_TIMEOUT_MILLIS);
            }
            @Override public InputStream getInputStream(Socket opened) throws IOException {
                return opened.getInputStream();
            }
            @Override public OutputStream getOutputStream(Socket opened) throws IOException {
                return opened.getOutputStream();
            }
        };
    }

    @Override
    public void abort() {
        socket.abort();
    }

    private boolean isConnected() {
        return session != null && session.isConnected()
            && sftpChannel != null && sftpChannel.isConnected();
    }

    @Override
    public void disconnect() {
        if (sftpChannel != null && sftpChannel.isConnected()) sftpChannel.disconnect();
        if (session != null && session.isConnected()) session.disconnect();
        // Même si connect() a échoué. Sans course avec abort(), qui ne fait que fermer la socket : la
        // clé ne sert qu'à l'authentification, faite sur le thread qui appelle aussi disconnect().
        try {
            if (jsch != null) jsch.removeAllIdentity();
        } catch (JSchException e) {
            // Déjà vidé.
        }
        SecureWiper.wipe(privateKeyBytes);
    }

    // ------------------------------------------------------------------
    // RemoteVaultRepository (moteur SyncEngine)
    // ------------------------------------------------------------------

    @Override
    public Kind classifyConnectError(Exception error) {
        if (error instanceof RemoteException) return ((RemoteException) error).getKind();
        for (Throwable t = error; t != null; t = t.getCause()) {
            // D'abord : le message d'une erreur réseau contient le nom d'hôte, qui peut tromper.
            if (t instanceof java.net.SocketException || t instanceof java.net.SocketTimeoutException
                    || t instanceof java.net.UnknownHostException) {
                return Kind.OFFLINE;
            }
        }
        for (Throwable t = error; t != null; t = t.getCause()) {
            String message = t.getMessage() == null ? "" : t.getMessage().toLowerCase(Locale.ROOT);
            if (t instanceof JSchHostKeyException || message.contains("hostkey")
                    || message.contains("host key")) {
                return Kind.HOST_KEY;
            }
            if (message.contains("auth") || message.contains("privatekey")
                    || message.contains("private key")) {
                return Kind.AUTHENTICATION;
            }
            if (t instanceof java.io.FileNotFoundException || t instanceof java.nio.file.NoSuchFileException) {
                return Kind.AUTHENTICATION; // fichier de clé introuvable
            }
        }
        return Kind.OFFLINE;
    }

    @Override
    public byte[] read(String name, long maxBytes) throws IOException {
        String path = remote(name);
        return sftp(() -> {
            long size = sftpChannel.lstat(path).getSize();
            if (size > maxBytes) throw new RemoteException(Kind.TOO_LARGE, "Remote file too large: " + size);
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(0, size));
            try (InputStream in = sftpChannel.get(path)) {
                byte[] buffer = new byte[32 * 1024];
                for (int n; (n = in.read(buffer)) >= 0; ) {
                    out.write(buffer, 0, n);
                    if (out.size() > maxBytes) throw new RemoteException(Kind.TOO_LARGE, "Remote file too large");
                }
            }
            // Remplacé ou coupé pendant la lecture : à relire, pas à interpréter.
            if (out.size() != size) throw new RemoteException(Kind.OFFLINE, "Incomplete remote read");
            return out.toByteArray();
        });
    }

    @Override
    public void write(String name, byte[] data) throws IOException {
        String path = remote(name);
        sftp(() -> {
            sftpChannel.put(new ByteArrayInputStream(data), path, ChannelSftp.OVERWRITE);
            return null;
        });
    }

    @Override
    public long modifiedMillis(String name) throws IOException {
        String path = remote(name);
        return sftp(() -> modified(sftpChannel.lstat(path)));
    }

    /** SFTP v3 transmet des secondes sur 32 bits non signés. */
    private static long modified(SftpATTRS attrs) {
        return Integer.toUnsignedLong(attrs.getMTime()) * 1000L;
    }

    @Override
    public List<RemoteFile> list(String directory) throws IOException {
        String path = directory.isEmpty() ? remotePath : remote(directory);
        return sftp(() -> {
            List<RemoteFile> files = new ArrayList<>();
            for (ChannelSftp.LsEntry entry : sftpChannel.ls(path)) {
                String name = entry.getFilename();
                if (!name.equals(".") && !name.equals("..")) {
                    files.add(new RemoteFile(name, modified(entry.getAttrs())));
                }
            }
            return files;
        });
    }

    @Override
    public boolean createDirectory(String name) throws IOException {
        String path = remote(name);
        try {
            return sftp(() -> {
                sftpChannel.mkdir(path);
                return true;
            });
        } catch (RemoteException e) {
            if (e.getKind() != Kind.OTHER) throw e;
            // SFTP v3 n'a pas de code « existe déjà » : on vérifie avant de conclure.
            try {
                modifiedMillis(name);
                return false;
            } catch (RemoteException check) {
                if (check.getKind() == Kind.NOT_FOUND) throw e;
                throw check;
            }
        }
    }

    @Override
    public void removeDirectory(String name) throws IOException {
        String path = remote(name);
        sftp(() -> {
            sftpChannel.rmdir(path);
            return null;
        });
    }

    @Override
    public void delete(String name) throws IOException {
        String path = remote(name);
        sftp(() -> {
            sftpChannel.rm(path);
            return null;
        });
    }

    @Override
    public void replace(String from, String to) throws IOException {
        String source = remote(from);
        String target = remote(to);
        sftp(() -> {
            checkAtomicReplace();
            sftpChannel.rename(source, target);
            return null;
        });
    }

    @Override
    public void requireAtomicReplace() throws IOException {
        sftp(() -> {
            checkAtomicReplace();
            return null;
        });
    }

    /**
     * JSch n'utilise posix-rename que si le serveur l'annonce ; sinon il envoie le renommage SFTP
     * simple, qui ne garantit pas le remplacement.
     */
    private void checkAtomicReplace() throws RemoteException {
        if (sftpChannel.getExtension(POSIX_RENAME) == null) {
            throw new RemoteException(Kind.UNSUPPORTED, "Server lacks " + POSIX_RENAME);
        }
    }

    private String remote(String name) {
        RemoteVaultRepository.validateName(name);
        return remotePath + "/" + name;
    }

    private interface SftpCall<T> {
        T run() throws SftpException, IOException;
    }

    private <T> T sftp(SftpCall<T> call) throws RemoteException {
        if (!isConnected()) throw new RemoteException(Kind.OFFLINE, "Not connected");
        try {
            return call.run();
        } catch (RemoteException e) {
            throw e;
        } catch (IOException e) {
            throw new RemoteException(Kind.OFFLINE, "SFTP transfer interrupted", e);
        } catch (SftpException e) {
            throw new RemoteException(kindOf(e), "SFTP error " + e.id + ": " + e.getMessage(), e);
        }
    }

    private Kind kindOf(SftpException e) {
        switch (e.id) {
            case ChannelSftp.SSH_FX_NO_SUCH_FILE:      return Kind.NOT_FOUND;
            case ChannelSftp.SSH_FX_PERMISSION_DENIED: return Kind.ACCESS_DENIED;
            case ChannelSftp.SSH_FX_NO_CONNECTION:
            case ChannelSftp.SSH_FX_CONNECTION_LOST:   return Kind.OFFLINE;
            default:
                return !isConnected() || e.getCause() != null ? Kind.OFFLINE : Kind.OTHER;
        }
    }
}
