package com.passwordmanager.android.sync

import com.passwordmanager.android.data.AndroidSftpRepository
import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.android.data.SshHostKeyStore
import com.passwordmanager.android.data.WorkspaceManager
import com.passwordmanager.config.StorageMode
import com.passwordmanager.sync.RemoteVaultRepository
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.util.Sha256
import com.passwordmanager.vault.Vault
import com.passwordmanager.vault.SshKeyService
import javax.inject.Inject

/** Réglages SFTP de l'appli, clé SSH prise dans le coffre ouvert. */
class SftpSyncSource @Inject constructor(
    private val config: ConfigRepository,
    private val hostKeyStore: SshHostKeyStore,
    private val workspaceManager: WorkspaceManager
) : SyncSource {

    override fun isEnabled(): Boolean = config.getStorageMode() == StorageMode.REMOTE

    override fun workspaceId(): String = workspaceManager.currentSpec()

    override fun connectionId(vault: Vault): String {
        if (!isEnabled()) return "local"
        val keyId = config.getSftpKeyId()
        val key = if (keyId.isBlank()) null else SshKeyService(vault).copyPrivateKey(keyId)
        val digest = key?.let { Sha256.hex(it) }
        SecureWiper.wipe(key)
        return listOf(
            config.getSftpHost(), config.getSftpPort(), config.getSftpUser(), config.getSftpRemotePath(),
            config.getSftpKeyPath(), keyId, digest
        ).joinToString("\n")
    }

    override fun createRemote(vault: Vault): RemoteVaultRepository? =
        if (isEnabled()) AndroidSftpRepository.fromConfig(config, vault, hostKeyStore) else null
}
