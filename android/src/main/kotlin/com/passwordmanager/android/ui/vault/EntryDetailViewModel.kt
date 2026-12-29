package com.passwordmanager.android.ui.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.crypto.PasswordStrengthAnalyzer
import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength
import com.passwordmanager.sync.EntryType
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.VaultItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Ce que montre la fiche d'un mot de passe ou d'une application. Copie sans secret : il se demande à
 * part, par [EntryDetailViewModel.readSecret], le temps d'un affichage ou d'une copie.
 */
data class EntryDetails(
    val id: String,
    val type: EntryType,
    val title: String,
    val username: String = "",
    val email: String = "",
    val url: String = "",
    val category: String = "",
    val tags: List<String> = emptyList(),
    val notes: String = "",
    val favorite: Boolean = false,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val hasSecret: Boolean = false,
    val strength: Strength? = null,
    val score: Int = 0
)

data class EntryDetailUiState(val entry: EntryDetails? = null)

@HiltViewModel
class EntryDetailViewModel @Inject constructor(
    private val sessionHolder: SessionHolder
) : ViewModel() {

    private val _uiState = MutableStateFlow(EntryDetailUiState())
    val uiState: StateFlow<EntryDetailUiState> = _uiState.asStateFlow()

    private var entryId: String? = null

    init {
        viewModelScope.launch { sessionHolder.vaultChanges.drop(1).collect { entryId?.let(::loadEntry) } }
    }

    fun loadEntry(entryId: String) {
        this.entryId = entryId
        _uiState.value = EntryDetailUiState(sessionHolder.findEntry(entryId)?.let(::detailsOf))
    }

    private fun detailsOf(item: VaultItem): EntryDetails {
        val password = item as? PasswordEntry
        val type = EntryType.of(item)
        val secret = type.copySecret(item)
        try {
            val filled = secret != null && secret.isNotEmpty()
            val rated = filled && password != null
            return EntryDetails(
                id = item.id,
                type = type,
                title = item.title.orEmpty(),
                username = (password?.username ?: (item as? AppEntry)?.username).orEmpty(),
                email = password?.email.orEmpty(),
                url = password?.url.orEmpty(),
                category = password?.category.orEmpty(),
                tags = password?.tags.orEmpty(),
                notes = item.notes.orEmpty(),
                favorite = item.isFavorite,
                createdAt = item.createdAt,
                updatedAt = item.updatedAt,
                hasSecret = filled,
                strength = if (rated) PasswordStrengthAnalyzer.analyze(secret) else null,
                score = if (rated) PasswordStrengthAnalyzer.getScore(secret) else 0
            )
        } finally {
            SecureWiper.wipe(secret)
        }
    }

    /** Le secret en clair, à ne pas garder : l'affichage et le presse-papiers n'acceptent que du texte. */
    fun readSecret(): String = entryId?.let { sessionHolder.readSecret(it) }.orEmpty()

    fun toggleFavorite(entryId: String) {
        val item = sessionHolder.findEntry(entryId) ?: return
        sessionHolder.serviceOf(item)?.toggleFavorite(entryId)
        save()
        loadEntry(entryId)
    }

    fun duplicateEntry(entryId: String, prefix: String = "Copy of"): String? {
        val service = sessionHolder.vaultService ?: return null
        val item = sessionHolder.findEntry(entryId) ?: return null
        val secret = EntryType.of(item).copySecret(item)
        try {
            val title = "$prefix ${item.title}"
            val copy: VaultItem = when (item) {
                is PasswordEntry -> PasswordEntry(
                    title, item.username, item.email, secret, item.url, item.notes, item.category, ArrayList(item.tags)
                ).also(service.passwordService::addEntry)
                is AppEntry -> AppEntry(title, item.username, secret, item.notes).also(service.appService::addEntry)
                else -> return null
            }
            save()
            return copy.id
        } finally {
            SecureWiper.wipe(secret)
        }
    }

    fun deleteEntry(entryId: String): Boolean {
        val item = sessionHolder.findEntry(entryId) ?: return false
        val deleted = sessionHolder.serviceOf(item)?.deleteEntry(entryId) ?: false
        if (deleted) sessionHolder.save()
        return deleted
    }

    private fun save() {
        viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.value = EntryDetailUiState()
    }
}
