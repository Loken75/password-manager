package com.passwordmanager.android.ui.settings

import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.passwordmanager.android.data.AndroidSftpRepository
import com.passwordmanager.android.data.BiometricHelper
import com.passwordmanager.android.data.ConfigRepository

import com.passwordmanager.android.data.HostKeyPrompt
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.data.SshHostKeyStore
import com.passwordmanager.android.data.UntrustedHostKeyException
import com.passwordmanager.android.data.WorkspaceManager
import com.passwordmanager.android.sync.SyncManager
import com.passwordmanager.config.StorageMode
import com.passwordmanager.config.ThemeMode
import com.passwordmanager.sync.RemoteException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

import javax.inject.Inject

data class SshKeyOption(val id: String, val name: String)

data class SettingsUiState(
    val language: String = "en",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val autoLockMinutes: Int = 15,
    val clipboardClearSeconds: Int = 30,
    val faviconsEnabled: Boolean = true,
    val biometricAvailable: Boolean = false,
    val biometricEnabled: Boolean = false,
    val showBiometricPasswordDialog: Boolean = false,
    val biometricPasswordInput: String = "",
    val biometricPasswordError: String? = null,
    val biometricPasswordLoading: Boolean = false,
    val storageMode: StorageMode = StorageMode.LOCAL,
    val sftpHost: String = "",
    val sftpPort: String = "22",
    val sftpUser: String = "",
    val sftpKeyPath: String = "",
    val sftpRemotePath: String = "",
    val sshKeys: List<SshKeyOption> = emptyList(),
    val selectedSshKeyId: String = "",
    val connectionTestResult: String? = null,
    val connectionTesting: Boolean = false,
    /** Non-null when a host key needs user confirmation (first use or changed). */
    val hostKeyPrompt: HostKeyPrompt? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val configRepo: ConfigRepository,
    private val biometricHelper: BiometricHelper,
    private val sessionHolder: SessionHolder,
    private val hostKeyStore: SshHostKeyStore,
    private val workspaceManager: WorkspaceManager,
    private val syncManager: SyncManager
) : ViewModel() {

    /** Biometric enrollment is namespaced per workspace so same-named users don't collide. */
    private fun bioAccount(username: String): String = workspaceManager.biometricAccount(username)

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            language = configRepo.getLanguage(),
            themeMode = configRepo.getThemeMode(),
            autoLockMinutes = configRepo.getAutoLockMinutes(),
            clipboardClearSeconds = configRepo.getClipboardClearSeconds(),
            faviconsEnabled = configRepo.isFaviconsEnabled(),
            biometricAvailable = biometricHelper.canAuthenticate(),
            biometricEnabled = sessionHolder.username?.let { configRepo.isBiometricEnabled(bioAccount(it)) } ?: false,
            storageMode = configRepo.getStorageMode(),
            sftpHost = configRepo.getSftpHost(),
            sftpPort = configRepo.getSftpPort().toString(),
            sftpUser = configRepo.getSftpUser(),
            sftpKeyPath = configRepo.getSftpKeyPath(),
            sftpRemotePath = configRepo.getSftpRemotePath(),
            selectedSshKeyId = configRepo.getSftpKeyId()
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init { refreshSshKeys() }

    fun refreshSshKeys() {
        val vault = sessionHolder.vault ?: return
        val keys = vault.sshKeyEntries.filter { !it.isDeleted }.map { SshKeyOption(it.id, it.title ?: "") }
        _uiState.update { it.copy(sshKeys = keys) }
    }

    fun selectSshKey(keyId: String) {
        configRepo.setSftpKeyId(keyId)
        syncSettingsChanged = true
        _uiState.update { it.copy(selectedSshKeyId = keyId) }
    }

    fun setTheme(mode: ThemeMode) {
        configRepo.setThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setLanguage(language: String) {
        configRepo.setLanguage(language)
        _uiState.update { it.copy(language = language) }
        // Apply locale change via AndroidX AppCompat
        val localeList = androidx.core.os.LocaleListCompat.forLanguageTags(language)
        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(localeList)
    }

    fun setAutoLockMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(1, 60)
        configRepo.setAutoLockMinutes(clamped)
        _uiState.update { it.copy(autoLockMinutes = clamped) }
    }

    fun setClipboardClearSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(5, 120)
        configRepo.setClipboardClearSeconds(clamped)
        _uiState.update { it.copy(clipboardClearSeconds = clamped) }
    }

    fun setFaviconsEnabled(enabled: Boolean) {
        configRepo.setFaviconsEnabled(enabled)
        _uiState.update { it.copy(faviconsEnabled = enabled) }
    }

    // --- Biometric ---

    fun showBiometricPasswordPrompt() {
        _uiState.update { it.copy(showBiometricPasswordDialog = true, biometricPasswordInput = "", biometricPasswordError = null) }
    }

    fun dismissBiometricPasswordPrompt() {
        _uiState.update { it.copy(showBiometricPasswordDialog = false, biometricPasswordInput = "", biometricPasswordError = null) }
    }

    fun updateBiometricPasswordInput(value: String) {
        _uiState.update { it.copy(biometricPasswordInput = value, biometricPasswordError = null) }
    }

    fun confirmBiometricPassword(activity: FragmentActivity) {
        val username = sessionHolder.username ?: return
        val password = _uiState.value.biometricPasswordInput

        if (password.isBlank()) return

        _uiState.update { it.copy(biometricPasswordLoading = true) }

        viewModelScope.launch(Dispatchers.IO) {
            val passwordChars = password.toCharArray()
            try {
                // Verify the password by loading the vault
                val repo = sessionHolder.getRepository()
                val result = repo.loadVault(username, passwordChars)
                result.vault.wipe()
                result.session.destroy()

                // Password is correct — proceed with biometric enrollment
                launch(Dispatchers.Main) {
                    _uiState.update { it.copy(showBiometricPasswordDialog = false, biometricPasswordLoading = false) }
                    enrollBiometric(activity, password.toCharArray())
                }
            } catch (_: com.passwordmanager.crypto.VaultDecryptionException) {
                _uiState.update { it.copy(biometricPasswordLoading = false, biometricPasswordError = "error_invalid_password") }
            } catch (e: Exception) {
                _uiState.update { it.copy(biometricPasswordLoading = false, biometricPasswordError = e.message) }
            } finally {
                passwordChars.fill('\u0000')
            }
        }
    }

    private fun enrollBiometric(activity: FragmentActivity, password: CharArray) {
        val username = sessionHolder.username ?: run { password.fill('\u0000'); return }

        val account = bioAccount(username)
        biometricHelper.generateKey(account)
        val cipher = biometricHelper.getEncryptCipher(account)
        if (cipher == null) {
            biometricHelper.deleteKey(account)
            password.fill('\u0000')
            return
        }

        biometricHelper.showBiometricPrompt(
            activity = activity,
            cryptoObject = BiometricPrompt.CryptoObject(cipher),
            title = activity.getString(com.passwordmanager.android.R.string.biometric_enroll_title),
            subtitle = activity.getString(com.passwordmanager.android.R.string.biometric_enroll_subtitle),
            negativeText = activity.getString(com.passwordmanager.android.R.string.common_cancel),
            onSuccess = { crypto ->
                val authenticatedCipher = crypto?.cipher ?: run { password.fill('\u0000'); return@showBiometricPrompt }
                try {
                    val (encrypted, iv) = BiometricHelper.encryptPassword(authenticatedCipher, password)
                    configRepo.setBiometricEncryptedPassword(account, encrypted)
                    configRepo.setBiometricIv(account, iv)
                    configRepo.setBiometricEnabled(account, true)
                    _uiState.update { it.copy(biometricEnabled = true) }
                } finally {
                    password.fill('\u0000')
                }
            },
            onError = { _, _ ->
                biometricHelper.deleteKey(account)
                password.fill('\u0000')
            }
        )
    }

    fun disableBiometric() {
        val username = sessionHolder.username ?: return
        val account = bioAccount(username)
        configRepo.clearBiometricData(account)
        biometricHelper.deleteKey(account)
        _uiState.update { it.copy(biometricEnabled = false) }
    }

    // --- SFTP sync ---

    /** Réglages modifiés depuis le dernier essai ou la dernière application. */
    @Volatile
    private var syncSettingsChanged = false

    /** À l'écran quitté : la synchro reprend avec les nouveaux réglages. */
    fun applySyncSettings() {
        if (!syncSettingsChanged) return
        syncSettingsChanged = false
        syncManager.settingsChanged()
    }

    fun setStorageMode(mode: StorageMode) {
        syncSettingsChanged = true
        configRepo.setStorageMode(mode)
        _uiState.update { it.copy(storageMode = mode) }
    }

    fun setSftpHost(host: String) {
        syncSettingsChanged = true
        configRepo.setSftpHost(host)
        _uiState.update { it.copy(sftpHost = host) }
    }

    fun setSftpPort(port: String) {
        val portInt = port.toIntOrNull() ?: return
        syncSettingsChanged = true
        configRepo.setSftpPort(portInt)
        _uiState.update { it.copy(sftpPort = port) }
    }

    fun setSftpUser(user: String) {
        syncSettingsChanged = true
        configRepo.setSftpUser(user)
        _uiState.update { it.copy(sftpUser = user) }
    }

    fun setSftpKeyPath(path: String) {
        syncSettingsChanged = true
        configRepo.setSftpKeyPath(path)
        _uiState.update { it.copy(sftpKeyPath = path) }
    }

    fun setSftpRemotePath(path: String) {
        syncSettingsChanged = true
        configRepo.setSftpRemotePath(path)
        _uiState.update { it.copy(sftpRemotePath = path) }
    }

    /** Un seul essai par appui : chaque clé refusée rapproche d'un bannissement par le serveur. */
    fun testConnection() {
        if (_uiState.value.connectionTesting) return
        _uiState.update { it.copy(connectionTesting = true) }
        syncSettingsChanged = false

        viewModelScope.launch(Dispatchers.IO) {
            val repo = AndroidSftpRepository.fromConfig(
                configRepo, sessionHolder.vault, hostKeyStore, connectTimeoutMs = 10_000
            )
            val result = try {
                if (repo?.testConnection() == true) "ok" else "fail"
            } catch (e: UntrustedHostKeyException) {
                untrustedKey = e
                _uiState.update { it.copy(hostKeyPrompt = e.prompt) }
                null
            } catch (e: Exception) {
                when (repo?.classifyConnectError(e)) {
                    RemoteException.Kind.AUTHENTICATION -> "refused"
                    RemoteException.Kind.OFFLINE -> "offline"
                    else -> "fail"
                }
            }
            when (result) {
                "refused" -> syncManager.connectionRefused()
                null -> syncSettingsChanged = true // clé d'hôte en attente d'accord
                else -> syncManager.settingsChanged()
            }
            _uiState.update { it.copy(connectionTesting = false, connectionTestResult = result) }
        }
    }

    fun clearConnectionTestResult() {
        _uiState.update { it.copy(connectionTestResult = null) }
    }

    // Host key awaiting user confirmation (raw bytes kept out of UI state).
    @Volatile
    private var untrustedKey: UntrustedHostKeyException? = null

    /** User confirmed the presented host key: pin it and retry the connection test. */
    fun confirmHostKey() {
        val key = untrustedKey
        dismissHostKeyPrompt()
        if (key == null) return
        viewModelScope.launch(Dispatchers.IO) {
            key.approve(hostKeyStore)
            testConnection()
        }
    }

    /** User declined the host key: abort without pinning. */
    fun dismissHostKeyPrompt() {
        untrustedKey = null
        _uiState.update { it.copy(hostKeyPrompt = null) }
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.update { it.copy(biometricPasswordInput = "") }
    }
}
