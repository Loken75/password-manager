package com.passwordmanager.android.data

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchHostKeyException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.RemoteException.Kind
import com.passwordmanager.sync.RemoteFile
import com.passwordmanager.sync.RemoteSyncRepository
import com.passwordmanager.sync.RemoteVaultRepository
import com.passwordmanager.util.SecureCharsets
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.Vault
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Android SFTP implementation of the shared [RemoteSyncRepository] (JSch + pinned
 * host-key verification via [SftpHostKeyVerifier]). Centralises the connection and
 * transfer logic that was previously duplicated inline in VaultListViewModel and
 * SettingsViewModel, so host-key handling lives in one place.
 *
 * Not thread-safe: one repository instance drives a single connect/transfer/disconnect
 * cycle. [connect] may throw [UnknownHostKeyException]/[HostKeyChangedException], which
 * callers translate into a host-key confirmation prompt.
 *
 * The caller MUST call [disconnect] (e.g. in a finally block) to release the connection
 * and wipe the in-memory private key, even if [connect] threw.
 */
class AndroidSftpRepository(
    private val host: String,
    private val port: Int,
    private val user: String,
    private var keyBytes: ByteArray?,
    private val keyPath: String?,
    private val remotePath: String,
    private val hostKeyStore: SshHostKeyStore,
    private val connectTimeoutMs: Int = 15_000,
    private val channelTimeoutMs: Int = 10_000
) : RemoteSyncRepository, RemoteVaultRepository {

    private var jsch: JSch? = null
    private var session: Session? = null
    private var channel: ChannelSftp? = null

    override fun connect() {
        val j = SshCrypto.newJsch()
        val bytes = keyBytes
        when {
            bytes != null -> j.addIdentity("vault_key", bytes, null, null)
            !keyPath.isNullOrBlank() -> j.addIdentity(keyPath)
            else -> throw IllegalStateException("No SSH key configured")
        }
        // Throws UnknownHostKeyException / HostKeyChangedException on an untrusted key.
        val s = SftpHostKeyVerifier.connect(j, host, port, user, hostKeyStore, connectTimeoutMs)
        val ch = s.openChannel("sftp") as ChannelSftp
        ch.connect(channelTimeoutMs)
        jsch = j
        session = s
        channel = ch
    }

    override fun disconnect() {
        try { channel?.disconnect() } catch (_: Exception) {}
        try { session?.disconnect() } catch (_: Exception) {}
        try { jsch?.removeAllIdentity() } catch (_: Exception) {}
        channel = null
        session = null
        jsch = null
        keyBytes?.let { SecureWiper.wipe(it) }
        keyBytes = null
    }

    private fun remote(remoteFilename: String): String = "$remotePath/$remoteFilename"

    /**
     * Seule la réponse « fichier absent » du serveur vaut absence. Toute autre erreur remonte :
     * l'appelant écrase le serveur quand il croit le fichier absent.
     */
    override fun remoteFileExists(remoteFilename: String): Boolean =
        try {
            modifiedMillis(remoteFilename)
            true
        } catch (e: RemoteException) {
            if (e.kind != Kind.NOT_FOUND) throw e
            false
        }

    override fun getRemoteLastModified(remoteFilename: String): Long =
        try {
            (channel?.lstat(remote(remoteFilename))?.mTime?.toLong() ?: 0L) * 1000L
        } catch (_: Exception) {
            0L
        }

    override fun uploadFile(localPath: String, remoteFilename: String) {
        val ch = channel ?: throw IllegalStateException("Not connected")
        ch.put(localPath, remote(remoteFilename), ChannelSftp.OVERWRITE)
    }

    override fun downloadFile(remoteFilename: String, localPath: String) {
        val ch = channel ?: throw IllegalStateException("Not connected")
        ch.get(remote(remoteFilename), localPath)
    }

    /**
     * Connects and immediately disconnects, returning whether the session came up.
     * Host-key exceptions propagate (so the caller can prompt to pin the key).
     */
    override fun testConnection(): Boolean =
        try {
            connect()
            val ok = session?.isConnected == true
            disconnect()
            ok
        } catch (e: Exception) {
            disconnect()
            throw e
        }

    // --- RemoteVaultRepository (moteur SyncEngine) ---

    override fun classifyConnectError(error: Exception): Kind {
        // D'abord : le message d'une erreur réseau contient le nom d'hôte, qui peut tromper.
        if (generateSequence<Throwable>(error) { it.cause }.any {
                it is java.net.SocketException || it is java.net.SocketTimeoutException ||
                    it is java.net.UnknownHostException
            }
        ) return Kind.OFFLINE
        var t: Throwable? = error
        while (t != null) {
            val message = t.message.orEmpty().lowercase()
            when {
                t is UnknownHostKeyException || t is HostKeyChangedException ||
                    t is JSchHostKeyException || "hostkey" in message || "host key" in message ->
                    return Kind.HOST_KEY
                // Refus du serveur, clé illisible ou fichier de clé introuvable.
                t is FileNotFoundException || t is java.nio.file.NoSuchFileException ||
                    "auth" in message || "privatekey" in message ||
                    "private key" in message || "no ssh key" in message ->
                    return Kind.AUTHENTICATION
            }
            t = t.cause
        }
        return Kind.OFFLINE
    }

    override fun read(name: String, maxBytes: Long): ByteArray = sftp { ch ->
        val path = checked(name)
        val size = ch.lstat(path).size
        if (size > maxBytes) throw RemoteException(Kind.TOO_LARGE, "Remote file too large: $size")
        val out = ByteArrayOutputStream(size.coerceAtLeast(0).toInt())
        ch.get(path).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > maxBytes) throw RemoteException(Kind.TOO_LARGE, "Remote file too large")
            }
        }
        // Remplacé ou coupé pendant la lecture : à relire, pas à interpréter.
        if (out.size().toLong() != size) throw RemoteException(Kind.OFFLINE, "Incomplete remote read")
        out.toByteArray()
    }

    override fun write(name: String, data: ByteArray) = sftp { ch ->
        ch.put(ByteArrayInputStream(data), checked(name), ChannelSftp.OVERWRITE)
    }

    override fun modifiedMillis(name: String): Long = sftp { ch -> modified(ch.lstat(checked(name))) }

    override fun list(directory: String): List<RemoteFile> = sftp { ch ->
        ch.ls(if (directory.isEmpty()) remotePath else checked(directory))
            .filter { it.filename != "." && it.filename != ".." }
            .map { RemoteFile(it.filename, modified(it.attrs)) }
    }

    override fun createDirectory(name: String): Boolean =
        try {
            sftp { ch -> ch.mkdir(checked(name)) }
            true
        } catch (e: RemoteException) {
            // SFTP v3 n'a pas de code « existe déjà » : on vérifie avant de conclure.
            if (e.kind != Kind.OTHER || !remoteFileExists(name)) throw e
            false
        }

    override fun removeDirectory(name: String) = sftp { ch -> ch.rmdir(checked(name)) }

    override fun delete(name: String) = sftp { ch -> ch.rm(checked(name)) }

    override fun replace(from: String, to: String) = sftp { ch ->
        // JSch n'utilise posix-rename que si le serveur l'annonce ; sinon il envoie le
        // renommage SFTP simple, qui ne garantit pas le remplacement.
        if (ch.getExtension(POSIX_RENAME) == null) {
            throw RemoteException(Kind.UNSUPPORTED, "Server lacks $POSIX_RENAME")
        }
        ch.rename(checked(from), checked(to))
    }

    private fun checked(name: String): String {
        RemoteVaultRepository.validateName(name)
        return remote(name)
    }

    /** SFTP v3 transmet des secondes sur 32 bits non signés. */
    private fun modified(attrs: SftpATTRS): Long = (attrs.mTime.toLong() and 0xFFFFFFFFL) * 1000L

    private fun <T> sftp(call: (ChannelSftp) -> T): T {
        val ch = channel?.takeIf { it.isConnected }
            ?: throw RemoteException(Kind.OFFLINE, "Not connected")
        try {
            return call(ch)
        } catch (e: RemoteException) {
            throw e
        } catch (e: IOException) {
            throw RemoteException(Kind.OFFLINE, "SFTP transfer interrupted", e)
        } catch (e: SftpException) {
            throw RemoteException(kindOf(e, ch.isConnected), "SFTP error ${e.id}: ${e.message}", e)
        }
    }

    companion object {
        private const val POSIX_RENAME = "posix-rename@openssh.com"

        /** Nature d'une erreur SFTP ; [Kind.NOT_FOUND] seulement si le serveur l'a dit. */
        internal fun kindOf(e: SftpException, connected: Boolean): Kind = when (e.id) {
            ChannelSftp.SSH_FX_NO_SUCH_FILE -> Kind.NOT_FOUND
            ChannelSftp.SSH_FX_PERMISSION_DENIED -> Kind.ACCESS_DENIED
            ChannelSftp.SSH_FX_NO_CONNECTION, ChannelSftp.SSH_FX_CONNECTION_LOST -> Kind.OFFLINE
            else -> if (!connected || e.cause != null) Kind.OFFLINE else Kind.OTHER
        }

        /**
         * Builds a repository from the current config, resolving the SSH key from the
         * vault (preferred) or a file path. Returns null when host/user or key are missing.
         * The vault key's char[] is wiped after conversion.
         */
        fun fromConfig(
            configRepo: ConfigRepository,
            vault: Vault?,
            hostKeyStore: SshHostKeyStore,
            connectTimeoutMs: Int = 15_000
        ): AndroidSftpRepository? {
            val host = configRepo.getSftpHost()
            val user = configRepo.getSftpUser()
            if (host.isBlank() || user.isBlank()) return null

            val keyPath = configRepo.getSftpKeyPath()
            var keyBytes: ByteArray? = null
            if (vault != null) {
                // Appelé depuis un thread de travail : même moniteur que les modifications.
                val priv = synchronized(vault) {
                    vault.sshKeyEntries.find { it.id == configRepo.getSftpKeyId() }?.privateKey
                }
                if (priv != null) {
                    keyBytes = SecureCharsets.toUtf8Bytes(priv)
                    SecureWiper.wipe(priv)
                }
            }
            if (keyBytes == null && keyPath.isBlank()) return null

            return AndroidSftpRepository(
                host, configRepo.getSftpPort(), user, keyBytes, keyPath,
                configRepo.getSftpRemotePath(), hostKeyStore, connectTimeoutMs
            )
        }
    }
}
