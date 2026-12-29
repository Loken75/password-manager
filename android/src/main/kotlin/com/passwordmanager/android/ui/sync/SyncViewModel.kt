package com.passwordmanager.android.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.passwordmanager.android.data.BiometricHelper
import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.android.data.HostKeyPrompt
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.data.SshHostKeyStore
import com.passwordmanager.android.data.UntrustedHostKeyException
import com.passwordmanager.android.data.WorkspaceManager
import com.passwordmanager.android.di.IoDispatcher
import com.passwordmanager.android.sync.SyncAction
import com.passwordmanager.android.sync.SyncInfo
import com.passwordmanager.android.sync.SyncManager
import com.passwordmanager.sync.ConflictStrategy
import com.passwordmanager.sync.SyncConflict
import com.passwordmanager.sync.SyncReport
import com.passwordmanager.sync.SyncState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Ce qui est ouvert par-dessus les listes. Un seul élément à la fois. */
sealed interface SyncDialog {
    /** Explication de l'état et actions possibles. */
    data object Details : SyncDialog

    /**
     * [choices] : choix faits, pas encore appliqués. [changed] : des entrées ont changé pendant le
     * choix, il faut le refaire.
     */
    data class Conflicts(
        val items: List<SyncConflict>,
        val changed: Boolean = false,
        val choices: Map<SyncConflict, ConflictStrategy> = emptyMap()
    ) : SyncDialog

    data class Password(val wrong: Boolean = false) : SyncDialog

    /** Nouveau mot de passe adopté ; [biometricDisabled] : l'empreinte est à réactiver. */
    data class PasswordAdopted(val biometricDisabled: Boolean) : SyncDialog

    data class HostKey(val prompt: HostKeyPrompt) : SyncDialog

    data object RecreateRemote : SyncDialog

    /** L'action n'a pas pu être enregistrée ; rien n'est perdu. */
    data object Failed : SyncDialog
}

data class SyncUiState(
    val dialog: SyncDialog? = null,
    val busy: Boolean = false,
    /** Résultat d'une synchro demandée, à annoncer brièvement. */
    val notice: SyncState? = null
)

/**
 * Décisions de synchro. N'ouvre un dialogue qu'après un geste de l'utilisateur : toucher l'état,
 * ou une synchro demandée à la main. Seule exception, le mot de passe maître changé ailleurs, demandé
 * une fois par ouverture du coffre : sinon l'ancien continue d'ouvrir ce téléphone sans qu'on sache
 * pourquoi.
 */
@HiltViewModel
class SyncViewModel @Inject constructor(
    private val syncManager: SyncManager,
    private val sessionHolder: SessionHolder,
    private val hostKeyStore: SshHostKeyStore,
    private val configRepo: ConfigRepository,
    private val biometricHelper: BiometricHelper,
    private val workspaceManager: WorkspaceManager,
    @IoDispatcher private val io: CoroutineDispatcher
) : ViewModel() {

    val info: StateFlow<SyncInfo?> = syncManager.status

    private val _uiState = MutableStateFlow(SyncUiState())
    val uiState: StateFlow<SyncUiState> = _uiState.asStateFlow()

    private var untrustedKey: UntrustedHostKeyException? = null
    private var passwordAsked = false

    init {
        // UNDISPATCHED : abonné avant que l'utilisateur puisse demander une synchro.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            syncManager.requestedReports.collect(::onRequestedReport)
        }
        viewModelScope.launch {
            sessionHolder.isUnlockedFlow.collect { unlocked ->
                if (!unlocked) {
                    passwordAsked = false
                    show(null)
                }
            }
        }
        viewModelScope.launch {
            info.collect { if (it?.passwordChangePending == true) askPasswordOnce() }
        }
    }

    private fun askPasswordOnce() {
        if (passwordAsked || _uiState.value.busy || _uiState.value.dialog != null) return
        show(SyncDialog.Password())
    }

    // --- Demandes ---

    fun syncNow() {
        show(null)
        syncManager.syncNow()
    }

    fun noticeShown() = _uiState.update { it.copy(notice = null) }

    fun openDetails() = show(SyncDialog.Details)

    /** Fermer reporte la décision : rien n'est perdu, la synchro la redemandera. */
    fun dismiss() {
        // Un choix en cours d'enregistrement utilise encore les copies que fermer effacerait.
        if (_uiState.value.busy && _uiState.value.dialog is SyncDialog.Conflicts) return
        show(null)
    }

    fun perform(action: SyncAction) {
        when (action) {
            SyncAction.RESOLVE_CONFLICTS -> loadConflicts(changed = false)
            SyncAction.CONFIRM_PASSWORD -> show(SyncDialog.Password())
            SyncAction.RECREATE_REMOTE -> show(SyncDialog.RecreateRemote)
            SyncAction.CHECK_HOST_KEY -> {
                val key = info.value?.error as? UntrustedHostKeyException
                // Après un redémarrage, on sait que la clé est à vérifier mais on ne l'a plus :
                // un essai demandé par l'utilisateur la fait représenter.
                if (key != null) askHostKey(key) else syncNow()
            }
        }
    }

    private fun onRequestedReport(report: SyncReport) {
        val key = report.error as? UntrustedHostKeyException
        when {
            key != null -> askHostKey(key)
            report.isPasswordChangePending -> openDetails()
            report.state == SyncState.UP_TO_DATE || report.state == SyncState.OFFLINE ||
                report.state == SyncState.PENDING -> _uiState.update { it.copy(notice = report.state) }
            else -> openDetails()
        }
    }

    // --- Clé d'hôte ---

    private fun askHostKey(key: UntrustedHostKeyException) {
        untrustedKey = key
        show(SyncDialog.HostKey(key.prompt))
    }

    fun approveHostKey() {
        val key = untrustedKey ?: return
        show(null)
        viewModelScope.launch(io) {
            key.approve(hostKeyStore)
            syncManager.hostKeyTrusted()
        }
    }

    // --- Coffre absent du serveur ---

    fun recreateRemote() {
        show(null)
        syncManager.recreateRemote()
    }

    // --- Conflits ---

    /** Retient un choix ; rien n'est appliqué avant [applyChoices]. */
    fun choose(conflict: SyncConflict, choice: ConflictStrategy) {
        _uiState.update {
            val dialog = it.dialog
            if (it.busy || dialog !is SyncDialog.Conflicts) it
            else it.copy(dialog = dialog.copy(choices = dialog.choices + (conflict to choice)))
        }
    }

    /** Le même choix pour tous ; chacun reste modifiable, et rien ne part avant [applyChoices]. */
    fun chooseAll(choice: ConflictStrategy) {
        _uiState.update {
            val dialog = it.dialog
            if (it.busy || dialog !is SyncDialog.Conflicts) it
            else it.copy(dialog = dialog.copy(choices = SyncConflict.chooseAll(dialog.items, choice)))
        }
    }

    fun applyChoices() {
        val choices = (_uiState.value.dialog as? SyncDialog.Conflicts)?.choices.orEmpty()
        if (choices.isEmpty()) return
        work {
            val outdated = withContext(io) { syncManager.resolveAll(choices) }
            if (outdated.isEmpty()) show(null) else showConflicts(changed = true)
        }
    }

    private fun loadConflicts(changed: Boolean) = work { showConflicts(changed) }

    private suspend fun showConflicts(changed: Boolean) {
        val conflicts = withContext(io) { syncManager.conflicts() }
        if (!sessionHolder.isUnlocked()) {
            conflicts.forEach { it.wipe() }
            return
        }
        show(if (conflicts.isEmpty()) null else SyncDialog.Conflicts(conflicts, changed))
    }

    // --- Mot de passe maître changé ailleurs ---

    fun confirmPassword(password: String) = work {
        val chars = password.toCharArray()
        try {
            val adopted = withContext(io) { syncManager.confirmRemotePassword(chars) }
            show(
                if (adopted) SyncDialog.PasswordAdopted(biometricDisabled = forgetBiometric())
                else SyncDialog.Password(wrong = true)
            )
        } finally {
            chars.fill('\u0000')
        }
    }

    fun keepLocalPassword() = work {
        withContext(io) { syncManager.keepLocalPassword() }
        show(null)
    }

    private fun forgetBiometric(): Boolean {
        val username = sessionHolder.username ?: return false
        return biometricHelper.forget(configRepo, workspaceManager.biometricAccount(username))
    }

    // --- Commun ---

    private fun work(action: suspend () -> Unit) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                show(if (sessionHolder.isUnlocked()) SyncDialog.Failed else null)
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    /** Remplace le dialogue, puis efface les copies en clair de celui qui se ferme. */
    private fun show(dialog: SyncDialog?) {
        val previous = _uiState.value.dialog
        if (dialog is SyncDialog.Password) passwordAsked = true
        _uiState.update { it.copy(dialog = dialog) }
        if (previous is SyncDialog.Conflicts && previous !== dialog) previous.items.forEach { it.wipe() }
        if (dialog !is SyncDialog.HostKey) untrustedKey = null
    }

    override fun onCleared() = show(null)
}
