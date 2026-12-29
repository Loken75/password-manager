package com.passwordmanager.android.sync

import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.config.StorageMode

/**
 * Réglages de connexion figés. La synchro garde ceux qui sont appliqués ; l'écran des réglages a les
 * siens, qui changent à chaque frappe et ne servent qu'à l'essai de connexion.
 */
data class SftpSettings(
    /** Vrai si l'utilisateur a choisi le serveur, même si le reste est incomplet. */
    val remote: Boolean,
    val host: String,
    val port: Int,
    val user: String,
    val keyPath: String,
    val keyId: String,
    val remotePath: String
) {
    fun saveTo(config: ConfigRepository) {
        config.setStorageMode(if (remote) StorageMode.REMOTE else StorageMode.LOCAL)
        config.setSftpHost(host)
        config.setSftpPort(port)
        config.setSftpUser(user)
        config.setSftpKeyPath(keyPath)
        config.setSftpKeyId(keyId)
        config.setSftpRemotePath(remotePath)
    }

    companion object {
        fun of(config: ConfigRepository) = SftpSettings(
            config.getStorageMode() == StorageMode.REMOTE, config.getSftpHost(), config.getSftpPort(),
            config.getSftpUser(), config.getSftpKeyPath(), config.getSftpKeyId(), config.getSftpRemotePath()
        )
    }
}
