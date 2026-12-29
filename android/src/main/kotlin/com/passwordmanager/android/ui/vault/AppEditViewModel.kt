package com.passwordmanager.android.ui.vault

import androidx.lifecycle.ViewModel
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.sync.EntryEdit
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.AppEntry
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
    val received: EntryEdit.Change? = null
) {
    /** Même saisie, sans compter ce que l'écran affiche autour. */
    fun sameInput(other: AppEditUiState): Boolean =
        copy(error = other.error, received = other.received) == other
}

@HiltViewModel
class AppEditViewModel @Inject constructor(
    private val sessionHolder: SessionHolder
) : ViewModel() {

    private val _uiState = MutableStateFlow(AppEditUiState())
    val uiState: StateFlow<AppEditUiState> = _uiState.asStateFlow()

    private var isLoaded = false

    /** Le formulaire tel qu'ouvert, pour savoir s'il y a une saisie à perdre. */
    private var opened = AppEditUiState()

    /** Entrée ouverte ; `null` pour une nouvelle. La saisie n'y est versée qu'à l'enregistrement. */
    private var edit: EntryEdit<AppEntry>? = null

    fun loadEntry(entryId: String?) {
        // La rotation rappelle cette fonction : garder la saisie en cours.
        if (isLoaded) return
        isLoaded = true
        val service = sessionHolder.vaultService?.appService ?: return
        edit = entryId?.let { EntryEdit.open(service, it) }?.also { _uiState.value = formOf(it.draft) }
        opened = _uiState.value
    }

    private fun formOf(entry: AppEntry): AppEditUiState {
        val pin = entry.pin
        return AppEditUiState(
            title = entry.title ?: "",
            username = entry.username ?: "",
            pin = pin?.let { String(it) } ?: "",
            notes = entry.notes ?: "",
            favorite = entry.isFavorite,
            isNew = false
        ).also { SecureWiper.wipe(pin) }
    }

    private fun fill(entry: AppEntry, state: AppEditUiState) {
        val pin = state.pin.toCharArray()
        entry.title = state.title
        entry.username = state.username
        entry.pin = pin
        entry.notes = state.notes
        entry.isFavorite = state.favorite
        SecureWiper.wipe(pin)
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
        SecureWiper.wipe(pin)
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.update { it.copy(pin = "") }
        opened = AppEditUiState()
        edit?.close()
    }

    /** Vrai si quitter perdrait une saisie. */
    fun isEdited(state: AppEditUiState): Boolean = !state.sameInput(opened)

    // --- Réponses à [AppEditUiState.received] ---

    fun dismissReceived() = _uiState.update { it.copy(received = null) }

    /** Remplace la version reçue. Si elle a encore changé depuis la question, redemande. */
    fun keepMine(): Boolean {
        edit?.acknowledge()
        dismissReceived()
        return save()
    }

    /** Enregistre la saisie comme nouvelle entrée, à côté de la version reçue ou supprimée. */
    fun keepBoth(): Boolean {
        dismissReceived()
        return save(asNew = true)
    }

    /** Abandonne la saisie pour la version reçue. `false` si l'entrée n'existe plus. */
    fun useReceived(): Boolean {
        val current = edit ?: return false
        dismissReceived()
        if (!current.reload()) return false
        _uiState.value = formOf(current.draft)
        opened = _uiState.value
        return true
    }

    fun save(): Boolean = save(asNew = false)

    private fun save(asNew: Boolean): Boolean {
        val state = _uiState.value
        if (state.title.isBlank()) {
            _uiState.update { it.copy(error = "title_required") }
            return false
        }

        val service = sessionHolder.vaultService?.appService ?: return false
        val current = edit
        if (current == null) {
            service.addEntry(AppEntry().also { fill(it, state) })
        } else {
            fill(current.draft, state)
            if (asNew) {
                current.saveAsNew()
            } else {
                val change = current.saveIfUnchanged()
                if (change != EntryEdit.Change.NONE) {
                    _uiState.update { it.copy(received = change) }
                    return false
                }
            }
        }

        sessionHolder.save()
        return true
    }
}
