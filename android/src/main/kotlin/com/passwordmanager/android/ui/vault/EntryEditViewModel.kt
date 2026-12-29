package com.passwordmanager.android.ui.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.android.data.FaviconCache
import com.passwordmanager.android.data.FaviconRepository
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.sync.EntryEdit
import com.passwordmanager.sync.EntryType
import com.passwordmanager.util.FaviconService
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.VaultItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.SecureRandom
import javax.inject.Inject

/** Formulaire des deux types. Une application n'utilise que titre, identifiant, code et notes. */
data class EntryEditUiState(
    val type: EntryType = EntryType.PASSWORD,
    val title: String = "",
    val username: String = "",
    val email: String = "",
    /** Mot de passe, ou code d'une application. */
    val password: String = "",
    val url: String = "",
    val notes: String = "",
    val category: String = "",
    val tags: String = "",
    val categories: List<String> = emptyList(),
    val favorite: Boolean = false,
    val isNew: Boolean = true,
    val error: String? = null,
    /** La synchro a changé cette entrée depuis l'ouverture : demander avant d'enregistrer. */
    val received: EntryEdit.Change? = null
) {
    /** Même saisie, sans compter le type choisi ni ce que l'écran affiche autour. */
    fun sameInput(other: EntryEditUiState): Boolean =
        copy(type = other.type, error = other.error, received = other.received, categories = other.categories) == other
}

@HiltViewModel
class EntryEditViewModel @Inject constructor(
    private val sessionHolder: SessionHolder,
    private val faviconRepository: FaviconRepository,
    private val faviconCache: FaviconCache,
    private val configRepository: ConfigRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(EntryEditUiState())
    val uiState: StateFlow<EntryEditUiState> = _uiState.asStateFlow()

    private var isLoaded = false

    /** Le formulaire tel qu'ouvert, pour savoir s'il y a une saisie à perdre. */
    private var opened = EntryEditUiState()

    /** Entrée ouverte ; `null` pour une nouvelle. La saisie n'y est versée qu'à l'enregistrement. */
    private var edit: EntryEdit<out VaultItem>? = null

    /** [newType] : type proposé si [entryId] est `null`. */
    fun loadEntry(entryId: String?, newType: EntryType = EntryType.PASSWORD) {
        if (isLoaded) return
        isLoaded = true

        val service = sessionHolder.vaultService ?: return
        val categories = service.vault.categories.sorted()
        edit = entryId?.let { EntryEdit.open(service.passwordService, it) ?: EntryEdit.open(service.appService, it) }
        _uiState.value = edit?.let { formOf(it.draft, categories) } ?: EntryEditUiState(
            type = newType,
            categories = categories,
            category = categories.find { it.equals("Other", ignoreCase = true) || it.equals("Autre", ignoreCase = true) } ?: categories.lastOrNull() ?: ""
        )
        opened = _uiState.value
    }

    private fun formOf(entry: VaultItem, categories: List<String>): EntryEditUiState {
        val type = EntryType.of(entry)
        val secret = type.copySecret(entry)
        val form = EntryEditUiState(
            type = type,
            title = entry.title ?: "",
            password = secret?.let { String(it) } ?: "",
            notes = entry.notes ?: "",
            categories = categories,
            favorite = entry.isFavorite,
            isNew = false
        )
        SecureWiper.wipe(secret)
        return when (entry) {
            is PasswordEntry -> form.copy(
                username = entry.username ?: "",
                email = entry.email ?: "",
                url = entry.url ?: "",
                category = entry.category ?: "",
                tags = entry.tags?.joinToString(", ") ?: ""
            )
            is AppEntry -> form.copy(username = entry.username ?: "")
            else -> form
        }
    }

    private fun fill(entry: VaultItem, state: EntryEditUiState) {
        val secret = state.password.toCharArray()
        entry.title = state.title
        entry.notes = state.notes
        entry.isFavorite = state.favorite
        when (entry) {
            is PasswordEntry -> {
                entry.username = state.username
                entry.email = state.email
                entry.password = secret
                entry.url = state.url
                entry.category = state.category
                entry.tags = state.tags.split(",").map { it.trim() }.filter { it.isNotBlank() }
            }
            is AppEntry -> {
                entry.username = state.username
                entry.pin = secret
            }
        }
        SecureWiper.wipe(secret)
    }

    /** Pour une nouvelle entrée seulement. Ce qui est déjà tapé reste, même si l'autre type le cache. */
    fun setType(type: EntryType) = _uiState.update { if (it.isNew) it.copy(type = type) else it }

    /** Code de 4 à 6 chiffres. */
    fun generatePin() {
        val random = SecureRandom()
        val pin = CharArray(4 + random.nextInt(3)) { '0' + random.nextInt(10) }
        _uiState.update { it.copy(password = String(pin)) }
        SecureWiper.wipe(pin)
    }

    fun updateTitle(value: String) = _uiState.update { it.copy(title = value, error = null) }
    fun updateUsername(value: String) = _uiState.update { it.copy(username = value) }
    fun updateEmail(value: String) = _uiState.update { it.copy(email = value) }
    fun updatePassword(value: String) = _uiState.update { it.copy(password = value) }
    fun updateUrl(value: String) = _uiState.update { it.copy(url = value) }
    fun updateNotes(value: String) = _uiState.update { it.copy(notes = value) }
    fun updateCategory(value: String) = _uiState.update { it.copy(category = value) }
    fun updateTags(value: String) = _uiState.update { it.copy(tags = value) }
    fun toggleFavorite() = _uiState.update { it.copy(favorite = !it.favorite) }

    fun setGeneratedPassword(password: String) {
        _uiState.update { it.copy(password = password) }
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.update { it.copy(password = "") }
        opened = EntryEditUiState()
        edit?.close()
    }

    /** Vrai si quitter perdrait une saisie. */
    fun isEdited(state: EntryEditUiState): Boolean = !state.sameInput(opened)

    // --- Réponses à [EntryEditUiState.received] ---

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
        _uiState.value = formOf(current.draft, _uiState.value.categories)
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

        val service = sessionHolder.vaultService ?: return false
        val current = edit
        if (current == null) {
            if (state.type == EntryType.APP) service.appService.addEntry(AppEntry().also { fill(it, state) })
            else service.passwordService.addEntry(PasswordEntry().also { fill(it, state) })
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
        if (state.type == EntryType.PASSWORD) warmFavicon(state.url)
        return true
    }

    /**
     * Fetches the favicon for a saved URL over the network, warming the on-disk
     * cache so the list can show it later without any request at display time.
     * Fire-and-forget; failures are ignored. No-op when no URL is set.
     */
    private fun warmFavicon(url: String) {
        if (url.isBlank() || !configRepository.isFaviconsEnabled()) return
        val domain = FaviconService.extractDomain(url) ?: return
        viewModelScope.launch {
            runCatching {
                faviconRepository.getFavicon(url)?.let { faviconCache.put(domain, it) }
            }
        }
    }
}
