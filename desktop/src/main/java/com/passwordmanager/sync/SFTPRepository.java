package com.passwordmanager.sync;

import com.jcraft.jsch.*;

import com.passwordmanager.sync.RemoteException.Kind;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Manages remote file operations via SFTP using JSch.
 * Connects using SSH private key only (no password auth).
 * Host key verification uses ~/.ssh/known_hosts.
 */
public class SFTPRepository implements RemoteSyncRepository, RemoteVaultRepository {
    private static final Logger LOGGER = Logger.getLogger(SFTPRepository.class.getName());
    private Session session;
    private static final int KEEP_ALIVE_MILLIS = 15_000;
    private static final String POSIX_RENAME = "posix-rename@openssh.com";
    private ChannelSftp sftpChannel;
    private final String host;
    private final int port;
    private final String user;
    private final String privateKeyPath;
    private final byte[] privateKeyBytes;
    private final String remotePath;
    /** Directory the local vault file must reside in (anti-traversal guard). Null = legacy default. */
    private volatile String allowedLocalDir;

    public SFTPRepository(String host, int port, String user, String privateKeyPath, String remotePath) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.privateKeyPath = privateKeyPath;
        this.privateKeyBytes = null;
        this.remotePath = remotePath;
    }

    public SFTPRepository(String host, int port, String user, byte[] privateKeyBytes, String remotePath) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.privateKeyPath = null;
        this.privateKeyBytes = privateKeyBytes;
        this.remotePath = remotePath;
    }

    public void connect() throws JSchException {
        JSch jsch = new JSch();
        if (privateKeyBytes != null) {
            jsch.addIdentity("vault-key", privateKeyBytes, null, null);
        } else {
            jsch.addIdentity(privateKeyPath);
        }
        LOGGER.fine("Using SSH key authentication");

        // SEC-01: Ensure known_hosts exists so StrictHostKeyChecking can work.
        // Without this file, all connections are rejected with no guidance.
        String knownHostsPath = System.getProperty("user.home") + File.separator + ".ssh" + File.separator + "known_hosts";
        File knownHostsFile = new File(knownHostsPath);
        if (!knownHostsFile.exists()) {
            try {
                knownHostsFile.getParentFile().mkdirs();
                if (!knownHostsFile.createNewFile()) {
                    LOGGER.warning("Could not create known_hosts file");
                } else {
                    // SEC-01: restrict the freshly created file to the owner so it is
                    // never left world-readable under a permissive umask.
                    com.passwordmanager.util.FileSecurityUtils.setOwnerOnlyPermissions(knownHostsFile.toPath());
                }
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Failed to create known_hosts file", e);
            }
        }
        jsch.setKnownHosts(knownHostsPath);

        session = jsch.getSession(user, host, port);
        session.setConfig("StrictHostKeyChecking", "yes");
        limitAuthenticationAttempts(session);
        // Sans cela, une liaison morte laisserait une lecture attendre indéfiniment.
        session.setServerAliveInterval(KEEP_ALIVE_MILLIS);
        session.setServerAliveCountMax(2);
        try {
            session.connect(30000);
        } catch (JSchException e) {
            if (e.getMessage() != null && e.getMessage().contains("reject HostKey")) {
                throw new JSchException(
                    "Host key rejected for " + host + ". Add it with: ssh-keyscan -p " + port
                    + " " + host + " >> ~/.ssh/known_hosts", e);
            }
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

    public boolean isConnected() {
        return session != null && session.isConnected()
            && sftpChannel != null && sftpChannel.isConnected();
    }

    public void disconnect() {
        if (sftpChannel != null && sftpChannel.isConnected()) sftpChannel.disconnect();
        if (session != null && session.isConnected()) session.disconnect();
    }

    public void uploadFile(String localPath, String remoteFilename) throws SftpException {
        validateFilename(remoteFilename);
        validateLocalPath(localPath);
        sftpChannel.put(localPath, remotePath + "/" + remoteFilename, ChannelSftp.OVERWRITE);
    }

    private static final long MAX_DOWNLOAD_SIZE = 50 * 1024 * 1024; // 50 MB

    public void downloadFile(String remoteFilename, String localPath) throws SftpException {
        validateFilename(remoteFilename);
        // Check remote file size before downloading
        SftpATTRS attrs = sftpChannel.lstat(remotePath + "/" + remoteFilename);
        if (attrs.getSize() > MAX_DOWNLOAD_SIZE) {
            throw new SftpException(0, "Remote file exceeds maximum size (" + MAX_DOWNLOAD_SIZE / (1024 * 1024) + " MB)");
        }
        sftpChannel.get(remotePath + "/" + remoteFilename, localPath);
    }

    public boolean remoteFileExists(String remoteFilename) {
        validateFilename(remoteFilename);
        try {
            sftpChannel.lstat(remotePath + "/" + remoteFilename);
            return true;
        } catch (SftpException e) {
            if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) {
                return false;
            }
            // SYNC-06: Propagate permission denied and other errors instead of
            // silently treating them as "file absent" (which could cause overwrites).
            throw new RuntimeException("SFTP error checking " + remoteFilename + ": " + e.getMessage(), e);
        }
    }

    public long getRemoteLastModified(String remoteFilename) {
        validateFilename(remoteFilename);
        try {
            SftpATTRS attrs = sftpChannel.lstat(remotePath + "/" + remoteFilename);
            return (long) attrs.getMTime() * 1000L;
        } catch (SftpException e) {
            return 0;
        }
    }

    public boolean testConnection() {
        try {
            connect();
            boolean ok = isConnected();
            disconnect();
            return ok;
        } catch (Exception e) {
            LOGGER.log(Level.FINE, "Connection test failed", e);
            return false;
        }
    }

    // ------------------------------------------------------------------
    // RemoteVaultRepository (moteur SyncEngine)
    // ------------------------------------------------------------------

    @Override
    public Kind classifyConnectError(Exception error) {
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
            // JSch n'utilise posix-rename que si le serveur l'annonce ; sinon il envoie le
            // renommage SFTP simple, qui ne garantit pas le remplacement.
            if (sftpChannel.getExtension(POSIX_RENAME) == null) {
                throw new RemoteException(Kind.UNSUPPORTED, "Server lacks " + POSIX_RENAME);
            }
            sftpChannel.rename(source, target);
            return null;
        });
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

    /**
     * Restricts which local directory the vault file may be uploaded from.
     * When set, the upload anti-traversal guard validates against this directory
     * (the configured workspace) instead of the legacy {@code ~/.passwordmanager} default.
     */
    public void setAllowedLocalDir(String dir) {
        this.allowedLocalDir = dir;
    }

    private void validateLocalPath(String localPath) {
        if (localPath == null || localPath.isEmpty()) {
            throw new IllegalArgumentException("Local path must not be empty");
        }
        try {
            File localFile = new File(localPath).getCanonicalFile();
            File baseDir = (allowedLocalDir != null && !allowedLocalDir.isEmpty())
                    ? new File(allowedLocalDir)
                    : new File(System.getProperty("user.home"), ".passwordmanager");
            String vaultDir = baseDir.getCanonicalPath();
            if (!localFile.getPath().startsWith(vaultDir + File.separator) &&
                    !localFile.getPath().equals(vaultDir)) {
                throw new IllegalArgumentException("Local path escapes vault directory: " + localPath);
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot resolve local path: " + localPath, e);
        }
    }

    private static void validateFilename(String filename) {
        if (filename == null || filename.isEmpty()) {
            throw new IllegalArgumentException("Remote filename must not be empty");
        }
        if (filename.contains("..") || filename.contains("/") || filename.contains("\\")
                || filename.startsWith("~")) {
            throw new IllegalArgumentException("Invalid remote filename: path traversal detected");
        }
    }

    public String getHost() { return host; }
    public int getPort() { return port; }
    public String getUser() { return user; }
    public String getRemotePath() { return remotePath; }
}
