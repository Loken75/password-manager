package com.passwordmanager.android.data

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.TestSession
import com.passwordmanager.android.test.FakeConfigRepository
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.RemoteException.Kind
import com.passwordmanager.vault.Vault
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException

class AndroidSftpRepositoryTest {

    private val repo = AndroidSftpRepository(
        "127.0.0.1", 22, "coffre", ByteArray(1), null, "/coffres",
        SshHostKeyStore(File("inexistant/known_hosts"))
    )

    /** Témoin du bug : répondait « absent », et l'appelant écrasait alors le serveur. */
    @Test
    fun `une erreur ne vaut pas fichier absent`() {
        val error = assertThrows(RemoteException::class.java) { repo.exists("vault_alice.enc") }
        assertEquals(Kind.OFFLINE, error.kind)
    }

    @Test
    fun `seule la reponse du serveur vaut absence`() {
        fun kind(id: Int, connected: Boolean = true, cause: Throwable? = null) =
            AndroidSftpRepository.kindOf(SftpException(id, "x", cause), connected)
        assertEquals(Kind.NOT_FOUND, kind(ChannelSftp.SSH_FX_NO_SUCH_FILE))
        assertEquals(Kind.ACCESS_DENIED, kind(ChannelSftp.SSH_FX_PERMISSION_DENIED))
        assertEquals(Kind.OFFLINE, kind(ChannelSftp.SSH_FX_CONNECTION_LOST))
        assertEquals(Kind.OTHER, kind(ChannelSftp.SSH_FX_FAILURE))
        assertEquals(Kind.OFFLINE, kind(ChannelSftp.SSH_FX_FAILURE, connected = false))
        assertEquals(Kind.OFFLINE, kind(ChannelSftp.SSH_FX_FAILURE, cause = IOException()))
    }

    @Test
    fun `refus de cle et cle hote se distinguent du reseau`() {
        assertEquals(Kind.HOST_KEY, repo.classifyConnectError(UnknownHostKeyException("h", 22, ByteArray(0))))
        assertEquals(Kind.HOST_KEY, repo.classifyConnectError(HostKeyChangedException("h", 22, ByteArray(0))))
        assertEquals(Kind.AUTHENTICATION, repo.classifyConnectError(JSchException("Auth fail for methods 'publickey'")))
        assertEquals(Kind.AUTHENTICATION, repo.classifyConnectError(IllegalStateException("No SSH key configured")))
        assertEquals(Kind.OFFLINE, repo.classifyConnectError(JSchException("refused", ConnectException())))
        assertEquals(Kind.OFFLINE,
            repo.classifyConnectError(JSchException("auth.exemple", UnknownHostException("auth.exemple"))))
        assertEquals(Kind.OFFLINE, repo.classifyConnectError(JSchException("timeout: socket is not established")))
    }

    @Test
    fun `session SSH ouverte mais sans canal SFTP, elle est refermee`() {
        lateinit var session: TestSession
        val key = ByteArrayOutputStream().also {
            KeyPair.genKeyPair(SshCrypto.newJsch(), KeyPair.ED25519, 0).writeOpenSSHv1PrivateKey(it, null)
        }.toByteArray()
        val repository = AndroidSftpRepository(
            "127.0.0.1", 22, "coffre", key, null, "/coffres",
            SshHostKeyStore(File("inexistant/known_hosts")), newSession = { TestSession(it).also { s -> session = s } }
        )
        assertThrows(JSchException::class.java) { repository.connect() }
        assertTrue(session.connected)
        repository.disconnect()
        assertFalse(session.connected)
    }

    /** Pas de repli sur un fichier : rien ne doit être présenté au serveur. */
    @Test
    fun `cle du coffre choisie mais absente, la connexion echoue d'elle-meme`() {
        val config = FakeConfigRepository().apply {
            setSftpHost("127.0.0.1")
            setSftpUser("coffre")
            setSftpKeyPath("une/cle")
            setSftpKeyId("disparue")
        }
        val vault = Vault("alice")
        val repository = AndroidSftpRepository.fromConfig(config, vault, SshHostKeyStore(File("inexistant/known_hosts")))!!
        val error = assertThrows(IllegalStateException::class.java) { repository.connect() }
        assertEquals(Kind.AUTHENTICATION, repository.classifyConnectError(error))
    }
}
