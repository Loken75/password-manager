package com.passwordmanager.android.data

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchHostKeyException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.SocketFactory
import com.passwordmanager.sync.AbortableSocket
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.RemoteException.Kind
import com.passwordmanager.sync.RemoteFile
import com.passwordmanager.sync.RemoteVaultRepository
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.SshKeyService
import com.passwordmanager.vault.Vault
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket

/**
 * Client SFTP d'Android pour le moteur commun (JSch + pinned host-key verification via
 * [SftpHostKeyVerifier]).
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
    private val channelTimeoutMs: Int = 10_000,
    /** Remplaçable dans les tests. */
    private val newSession: (JSch) -> Session = { it.getSession(user, host, port) }
) : RemoteVaultRepository {

    private val socket = AbortableSocket()
    private var jsch: JSch? = null
    private var session: Session? = null
    private var channel: ChannelSftp? = null

    override fun connect() {
        // Retenus avant d'ouvrir : si la suite échoue, disconnect() doit pouvoir tout refermer.
        val j = SshCrypto.newJsch().also { jsch = it }
        val bytes = keyBytes
        when {
            bytes != null -> j.addIdentity("vault_key", bytes, null, null)
            !keyPath.isNullOrBlank() -> j.addIdentity(keyPath)
            // Choisie dans le coffre, qui ne l'a plus : rien n'est présenté au serveur.
            else -> throw RemoteException(Kind.KEY_MISSING, "Selected key is no longer in the vault")
        }
        val s = newSession(j).also { session = it }
        s.setSocketFactory(AbortableSocketFactory(socket, connectTimeoutMs))
        // Throws UnknownHostKeyException / HostKeyChangedException on an untrusted key.
        SftpHostKeyVerifier.connect(s, host, port, hostKeyStore, connectTimeoutMs)
        val ch = (s.openChannel("sftp") as ChannelSftp).also { channel = it }
        ch.connect(channelTimeoutMs)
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

    /** Seule la réponse « fichier absent » du serveur vaut absence. Toute autre erreur remonte. */
    internal fun exists(name: String): Boolean =
        try {
            modifiedMillis(name)
            true
        } catch (e: RemoteException) {
            if (e.kind != Kind.NOT_FOUND) throw e
            false
        }

    // --- RemoteVaultRepository (moteur SyncEngine) ---

    override fun classifyConnectError(error: Exception): Kind {
        if (error is RemoteException) return error.kind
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
                t is UntrustedHostKeyException ||
                    t is JSchHostKeyException || "hostkey" in message || "host key" in message ->
                    return Kind.HOST_KEY
                // Refus du serveur, clé illisible ou fichier de clé introuvable.
                t is FileNotFoundException || t is java.nio.file.NoSuchFileException ||
                    "auth" in message || "privatekey" in message ||
                    "private key" in message ->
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
            if (e.kind != Kind.OTHER || !exists(name)) throw e
            false
        }

    override fun removeDirectory(name: String) = sftp { ch -> ch.rmdir(checked(name)) }

    override fun delete(name: String) = sftp { ch -> ch.rm(checked(name)) }

    override fun replace(from: String, to: String) = sftp { ch ->
        checkAtomicReplace(ch)
        ch.rename(checked(from), checked(to))
    }

    override fun requireAtomicReplace() = sftp { ch -> checkAtomicReplace(ch) }

    /**
     * JSch n'utilise posix-rename que si le serveur l'annonce ; sinon il envoie le renommage SFTP
     * simple, qui ne garantit pas le remplacement.
     */
    private fun checkAtomicReplace(ch: ChannelSftp) {
        if (ch.getExtension(POSIX_RENAME) == null) {
            throw RemoteException(Kind.UNSUPPORTED, "Server lacks $POSIX_RENAME")
        }
    }

    override fun abort() = socket.abort()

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
         * Dépôt correspondant aux réglages, ou `null` s'il manque l'hôte, l'utilisateur ou le choix
         * d'une clé. Une clé choisie dans le coffre ne se rabat jamais sur un fichier.
         */
        fun fromConfig(
            configRepo: ConfigRepository,
            vault: Vault,
            hostKeyStore: SshHostKeyStore
        ): AndroidSftpRepository? {
            val host = configRepo.getSftpHost()
            val user = configRepo.getSftpUser()
            if (host.isBlank() || user.isBlank()) return null

            val keyId = configRepo.getSftpKeyId()
            val keyPath = if (keyId.isBlank()) configRepo.getSftpKeyPath() else ""
            if (keyId.isBlank() && keyPath.isBlank()) return null
            // Clé absente ou supprimée : la connexion échouera sans rien présenter au serveur.
            val keyBytes = if (keyId.isBlank()) null else SshKeyService(vault).copyPrivateKey(keyId)

            return AndroidSftpRepository(
                host, configRepo.getSftpPort(), user, keyBytes, keyPath,
                configRepo.getSftpRemotePath(), hostKeyStore
            )
        }
    }
}

/** Fait ouvrir la socket de JSch par [AbortableSocket], pour qu'un verrouillage puisse la couper. */
private class AbortableSocketFactory(
    private val socket: AbortableSocket,
    private val timeoutMs: Int
) : SocketFactory {
    override fun createSocket(host: String, port: Int): Socket = socket.open(host, port, timeoutMs)
    override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
    override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
}
