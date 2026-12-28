package com.passwordmanager.android.ui.vault

import androidx.lifecycle.ViewModel
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.Vault
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class AppEditUiState(
    val title: String = "",
    val username: String = "",
    val pin: String = "",
    val notes: String = "",
    val favorite: Boolean = false,
    val isNew: Boolean = true,
    val error: String? = null,
    /** La synchro a changé cette entrée depuis l'ouverture : demander avant d'enregistrer. */
    val received: ReceivedChange? = null
)

@HiltViewModel
class AppEditViewModel @Inject constructor(
    private val sessionHolder: SessionHolder
) : ViewModel() {

    private val _uiState = MutableStateFlow(AppEditUiState())
    val uiState: StateFlow<AppEditUiState> = _uiState.asStateFlow()

    private var existingEntryId: String? = null
    private var isLoaded = false

    /** Contenu du coffre que la saisie remplace : celui de l'ouverture, ou celui montré depuis. */
    private var replacedForm: AppEditUiState? = null
    /** Version reçue sur laquelle porte la question en cours ; `null` si l'entrée a été supprimée. */
    private var receivedForm: AppEditUiState? = null

    fun loadEntry(entryId: String?) {
        // La rotation rappelle cette fonction : garder la saisie en cours.
        if (isLoaded) return
        isLoaded = true
        val vault = sessionHolder.vault ?: return
        val form = entryId?.let { id -> synchronized(vault) { find(vault, id)?.let(::formOf) } } ?: return
        existingEntryId = entryId
        replacedForm = form
        _uiState.value = form
    }

    private fun find(vault: Vault, entryId: String): AppEntry? =
        vault.appEntries.find { it.id == entryId && !it.isDeleted }

    private fun formOf(entry: AppEntry): AppEditUiState {
        val pinChars = entry.pin
        return AppEditUiState(
            title = entry.title ?: "",
            username = entry.username ?: "",
            pin = pinChars?.let { String(it) } ?: "",
            notes = entry.notes ?: "",
            favorite = entry.isFavorite,
            isNew = false
        ).also { com.passwordmanager.util.SecureWiper.wipe(pinChars) }
    }

    fun updateTitle(value: String) = _uiState.update { it.copy(title = value, error = null) }
    fun updateUsername(value: String) = _uiState.update { it.copy(username = value) }
    fun updatePin(value: String) = _uiState.update { it.copy(pin = value) }
    fun updateNotes(value: String) = _uiState.update { it.copy(notes = value) }
    fun toggleFavorite() = _uiState.update { it.copy(favorite = !it.favorite) }

    fun generatePin() {
        val random = java.security.SecureRandom()
        val length = 4 + random.nextInt(3) // 4, 5, or 6 digits
        val pin = CharArray(length) { ('0' + random.nextInt(10)) }
        _uiState.update { it.copy(pin = String(pin)) }
        com.passwordmanager.util.SecureWiper.wipe(pin)
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.update { it.copy(pin = "") }
        replacedForm = null
        receivedForm = null
    }

    // --- Réponses à [AppEditUiState.received] ---

    fun dismissReceived() = _uiState.update { it.copy(received = null) }

    /** Remplace la version reçue. Si elle a encore changé depuis la question, redemande. */
    fun keepMine(): Boolean {
        replacedForm = receivedForm
        dismissReceived()
        return save()
    }

    /** Enregistre la saisie comme nouvelle entrée, à côté de la version reçue ou supprimée. */
    fun keepBoth(): Boolean {
        existingEntryId = null
        dismissReceived()
        return save()
    }

    /** Abandonne la saisie pour la version reçue. `false` si l'entrée n'existe plus. */
    fun useReceived(): Boolean {
        val form = receivedForm
        dismissReceived()
        if (form == null) return false
        replacedForm = form
        _uiState.value = form
        return true
    }

    fun save(): Boolean {
        val state = _uiState.value
        if (state.title.isBlank()) {
            _uiState.update { it.copy(error = "title_required") }
            return false
        }

        val appService = sessionHolder.vaultService?.getAppService() ?: return false

        val entryId = existingEntryId
        if (entryId != null) {
            val vault = appService.vault
            synchronized(vault) {
                val existing = find(vault, entryId)
                val current = existing?.let(::formOf)
                if (existing == null || current != replacedForm) {
                    receivedForm = current
                    val change = if (existing == null) ReceivedChange.DELETED else ReceivedChange.MODIFIED
                    _uiState.update { it.copy(received = change) }
                    return false
                }
                existing.title = state.title
                existing.username = state.username
                existing.setPin(state.pin.toCharArray())
                existing.notes = state.notes
                existing.isFavorite = state.favorite
                appService.updateEntry(existing)
            }
        } else {
            val entry = AppEntry(
                state.title,
                state.username,
                state.pin.toCharArray(),
                state.notes
            )
            entry.isFavorite = state.favorite
            appService.addEntry(entry)
        }

        sessionHolder.save()
        return true
    }
}
