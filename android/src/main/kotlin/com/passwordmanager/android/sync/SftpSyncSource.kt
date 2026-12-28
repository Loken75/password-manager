package com.passwordmanager.android.sync

import com.passwordmanager.android.data.AndroidSftpRepository
import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.android.data.SshHostKeyStore
import com.passwordmanager.android.data.WorkspaceManager
import com.passwordmanager.config.StorageMode
import com.passwordmanager.sync.RemoteVaultRepository
import com.passwordmanager.vault.Vault
import javax.inject.Inject

/** Réglages SFTP de l'appli, clé SSH prise dans le coffre ouvert. */
class SftpSyncSource @Inject constructor(
    private val config: ConfigRepository,
    private val hostKeyStore: SshHostKeyStore,
    private val workspaceManager: WorkspaceManager
) : SyncSource {

    override fun isEnabled(): Boolean = config.getStorageMode() == StorageMode.REMOTE

    override fun workspaceId(): String = workspaceManager.currentSpec()

    override fun createRemote(vault: Vault): RemoteVaultRepository? =
        if (isEnabled()) AndroidSftpRepository.fromConfig(config, vault, hostKeyStore) else null
}
