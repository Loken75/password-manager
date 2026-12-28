package com.passwordmanager.android.sync

import com.passwordmanager.android.data.AndroidSftpRepository
import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.android.data.SshHostKeyStore
import com.passwordmanager.android.data.WorkspaceManager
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

    override fun workspaceId(): String = workspaceManager.currentSpec()

    override fun savedSettings(): SftpSettings = SftpSettings.of(config)

    override fun connectionId(settings: SftpSettings, vault: Vault): String {
        if (!settings.remote) return "local"
        val key = if (settings.keyId.isBlank()) null else SshKeyService(vault).copyPrivateKey(settings.keyId)
        val digest = key?.let { Sha256.hex(it) }
        SecureWiper.wipe(key)
        return "$settings\n$digest"
    }

    override fun createRemote(settings: SftpSettings, vault: Vault): RemoteVaultRepository? =
        if (settings.remote) AndroidSftpRepository.fromSettings(settings, vault, hostKeyStore) else null
}
