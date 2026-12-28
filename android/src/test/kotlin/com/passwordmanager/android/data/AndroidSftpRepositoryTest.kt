package com.passwordmanager.android.data

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.SftpException
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.RemoteException.Kind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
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
        val error = assertThrows(RemoteException::class.java) { repo.remoteFileExists("vault_alice.enc") }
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
        assertEquals(Kind.HOST_KEY, repo.classifyConnectError(UnknownHostKeyException("h", 22, "f", "t", ByteArray(0))))
        assertEquals(Kind.HOST_KEY, repo.classifyConnectError(HostKeyChangedException("h", 22, "f", "t", ByteArray(0))))
        assertEquals(Kind.AUTHENTICATION, repo.classifyConnectError(JSchException("Auth fail for methods 'publickey'")))
        assertEquals(Kind.AUTHENTICATION, repo.classifyConnectError(IllegalStateException("No SSH key configured")))
        assertEquals(Kind.OFFLINE, repo.classifyConnectError(JSchException("refused", ConnectException())))
        assertEquals(Kind.OFFLINE,
            repo.classifyConnectError(JSchException("auth.exemple", UnknownHostException("auth.exemple"))))
        assertEquals(Kind.OFFLINE, repo.classifyConnectError(JSchException("timeout: socket is not established")))
    }
}
