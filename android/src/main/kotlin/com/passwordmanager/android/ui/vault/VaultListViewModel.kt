package com.passwordmanager.android.ui.vault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.graphics.Bitmap
import com.passwordmanager.android.BuildConfig
import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.android.data.DebugSampleData
import com.passwordmanager.android.data.FaviconCache
import com.passwordmanager.android.data.FaviconRepository
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.config.StorageMode
import com.passwordmanager.sync.EntryImporter
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.SortField
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.Vault
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import android.util.Log
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

data class VaultListUiState(
    val entries: List<PasswordEntry> = emptyList(),
    /** Full (unfiltered) password list — used by the dashboard so its stats/score
     *  reflect the whole vault (and match the Audit screen), not the current filter. */
    val allEntries: List<PasswordEntry> = emptyList(),
    val categories: List<String> = emptyList(),
    /** Categories to keep; empty = no category filter (show all). Multi-select. */
    val selectedCategories: Set<String> = emptySet(),
    val searchQuery: String = "",
    val sortField: SortField = SortField.TITLE,
    /** false = ascending, true = descending (reverses the sorted order). */
    val sortDescending: Boolean = false,
    val isSearchActive: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedEntryIds: Set<String> = emptySet(),
    val favoritesOnly: Boolean = false,
    /** Strengths to keep; empty = no strength filter (show all). Multi-select. */
    val selectedStrengths: Set<com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength> = emptySet(),
    val createdSince: java.time.LocalDate? = null,
    val modifiedSince: java.time.LocalDate? = null,
    val createdOn: java.time.LocalDate? = null,
    val modifiedOn: java.time.LocalDate? = null,
    val message: String? = null,
    val refreshToken: Long = 0,
    val favicons: Map<String, Bitmap> = emptyMap()
)

@HiltViewModel
class VaultListViewModel @Inject constructor(
    private val sessionHolder: SessionHolder,
    private val configRepo: ConfigRepository,
    private val faviconRepository: FaviconRepository,
    private val faviconCache: FaviconCache,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(VaultListUiState())
    val uiState: StateFlow<VaultListUiState> = _uiState.asStateFlow()

    init {
        // Reflect favicons warmed elsewhere (e.g. on create/edit) immediately, for
        // domains relevant to the currently displayed entries.
        viewModelScope.launch {
            faviconCache.favicons.collect { shared ->
                _uiState.update { state ->
                    val relevant = shared.filterKeys { domain ->
                        state.entries.any {
                            com.passwordmanager.util.FaviconService.extractDomain(it.url ?: "") == domain
                        }
                    }
                    if (relevant.isEmpty()) state else state.copy(favicons = state.favicons + relevant)
                }
            }
        }
        // Debug builds: ensure varied sample data is present to exercise sorts/filters.
        // Idempotent (adds only missing samples), so it tops up on every debug launch.
        // Jamais avec un serveur : la synchro enverrait ces exemples aux autres appareils.
        if (BuildConfig.DEBUG && configRepo.getStorageMode() == StorageMode.LOCAL &&
            DebugSampleData.ensureSamples(sessionHolder)
        ) {
            viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
        }
        refreshEntries()
        viewModelScope.launch { sessionHolder.vaultChanges.drop(1).collect { refreshEntries() } }
    }

    fun refreshEntries() {
        val service = sessionHolder.vaultService ?: return
        val vault = sessionHolder.vault ?: return

        val s = _uiState.value
        val allEntries = service.search("")
        val entries = if (s.searchQuery.isNotBlank()) service.search(s.searchQuery) else allEntries

        // Favorites stay grouped first in both directions; only the in-block order flips.
        val sorted = service.sorted(entries, s.sortField, s.sortDescending)

        // Category filter (multi-select): empty set = show all categories.
        val categoryFiltered = if (s.selectedCategories.isEmpty()) sorted
            else sorted.filter { it.category in s.selectedCategories }

        val filtered = if (s.favoritesOnly) categoryFiltered.filter { it.isFavorite } else categoryFiltered

        // Strength filter (multi-select): empty set = show all strengths.
        val strengthFiltered = if (s.selectedStrengths.isEmpty()) filtered
            else filtered.filter { entry ->
                val pw = entry.password
                if (pw != null) {
                    val st = com.passwordmanager.crypto.PasswordStrengthAnalyzer.analyze(pw)
                    com.passwordmanager.util.SecureWiper.wipe(pw)
                    st in s.selectedStrengths
                } else false
            }

        val dateFiltered = applyDateFilters(strengthFiltered)

        _uiState.update {
            it.copy(entries = dateFiltered, allEntries = allEntries, categories = vault.categories, refreshToken = it.refreshToken + 1)
        }
        loadFavicons(dateFiltered)
    }

    private fun applyDateFilters(list: List<PasswordEntry>): List<PasswordEntry> {
        val s = _uiState.value
        if (s.createdSince == null && s.modifiedSince == null && s.createdOn == null && s.modifiedOn == null) return list
        return list.filter { e ->
            val c = dateOf(e.createdAt)
            val m = dateOf(e.updatedAt)
            when {
                s.createdSince != null && (c == null || c.isBefore(s.createdSince)) -> false
                s.modifiedSince != null && (m == null || m.isBefore(s.modifiedSince)) -> false
                s.createdOn != null && c != s.createdOn -> false
                s.modifiedOn != null && m != s.modifiedOn -> false
                else -> true
            }
        }
    }

    private fun dateOf(iso: String?): java.time.LocalDate? {
        if (iso == null || iso.length < 10) return null
        return try { java.time.LocalDate.parse(iso.substring(0, 10)) } catch (e: Exception) { null }
    }

    fun setCreatedSince(d: java.time.LocalDate?) { _uiState.update { it.copy(createdSince = d) }; refreshEntries() }
    fun setModifiedSince(d: java.time.LocalDate?) { _uiState.update { it.copy(modifiedSince = d) }; refreshEntries() }
    fun setCreatedOn(d: java.time.LocalDate?) { _uiState.update { it.copy(createdOn = d) }; refreshEntries() }
    fun setModifiedOn(d: java.time.LocalDate?) { _uiState.update { it.copy(modifiedOn = d) }; refreshEntries() }
    fun clearDateFilters() {
        _uiState.update { it.copy(createdSince = null, modifiedSince = null, createdOn = null, modifiedOn = null) }
        refreshEntries()
    }

    private fun loadFavicons(entries: List<PasswordEntry>) {
        if (!configRepo.isFaviconsEnabled()) return
        val neededDomains = entries.mapNotNull { entry ->
            val url = entry.url ?: return@mapNotNull null
            if (url.isBlank()) return@mapNotNull null
            com.passwordmanager.util.FaviconService.extractDomain(url)
        }.toSet()

        // Evict stale favicons not needed by current entries
        val currentFavicons = _uiState.value.favicons
        if (currentFavicons.size > MAX_FAVICONS) {
            val toKeep = currentFavicons.filterKeys { it in neededDomains }
            _uiState.update { it.copy(favicons = toKeep) }
        }

        for (entry in entries) {
            val url = entry.url ?: continue
            if (url.isBlank()) continue
            val domain = com.passwordmanager.util.FaviconService.extractDomain(url) ?: continue
            if (_uiState.value.favicons.containsKey(domain)) continue
            if (_uiState.value.favicons.size >= MAX_FAVICONS) break
            // Prefer the shared in-memory cache (e.g. just warmed on create/edit).
            val cached = faviconCache.get(domain)
            if (cached != null) {
                _uiState.update { state ->
                    if (state.favicons.size < MAX_FAVICONS) state.copy(favicons = state.favicons + (domain to cached)) else state
                }
                continue
            }
            viewModelScope.launch(Dispatchers.IO) {
                // Cache-only on display: never hit the network when listing entries,
                // so unlocking the vault discloses no domains. The network fetch runs
                // only on create/edit (EntryEditViewModel.save).
                val bitmap = faviconRepository.getCachedFavicon(url)
                if (bitmap != null) {
                    faviconCache.put(domain, bitmap)
                    _uiState.update { state ->
                        if (state.favicons.size < MAX_FAVICONS) {
                            state.copy(favicons = state.favicons + (domain to bitmap))
                        } else state
                    }
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        refreshEntries()
    }

    fun toggleSearch() {
        _uiState.update { it.copy(isSearchActive = !it.isSearchActive, searchQuery = "") }
        refreshEntries()
    }

    /** Add/remove a category from the multi-select filter. */
    fun toggleCategory(category: String) {
        _uiState.update { st ->
            val next = st.selectedCategories.toMutableSet().apply { if (!add(category)) remove(category) }
            st.copy(selectedCategories = next)
        }
        refreshEntries()
    }

    fun setSortField(field: SortField) {
        _uiState.update { it.copy(sortField = field) }
        refreshEntries()
    }

    fun toggleSortDirection() {
        _uiState.update { it.copy(sortDescending = !it.sortDescending) }
        refreshEntries()
    }

    fun toggleFavorite(entryId: String) {
        val service = sessionHolder.vaultService ?: return
        service.toggleFavorite(entryId)
        viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
        refreshEntries()
    }

    fun toggleFavoritesFilter() {
        _uiState.update { it.copy(favoritesOnly = !it.favoritesOnly) }
        refreshEntries()
    }

    /** Add/remove a strength level from the multi-select filter. */
    fun toggleStrength(strength: com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength) {
        _uiState.update { st ->
            val next = st.selectedStrengths.toMutableSet().apply { if (!add(strength)) remove(strength) }
            st.copy(selectedStrengths = next)
        }
        refreshEntries()
    }

    /** Reset every filter (category, favorites, strength, dates) while keeping search and sort. */
    fun clearAllFilters() {
        _uiState.update {
            it.copy(
                selectedCategories = emptySet(),
                favoritesOnly = false,
                selectedStrengths = emptySet(),
                createdSince = null,
                modifiedSince = null,
                createdOn = null,
                modifiedOn = null
            )
        }
        refreshEntries()
    }

    fun deleteEntry(entryId: String) {
        val service = sessionHolder.vaultService ?: return
        if (service.deleteEntry(entryId)) {
            viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
            refreshEntries()
        }
    }

    fun copyPasswordForEntry(entryId: String) {
        val service = sessionHolder.vaultService ?: return
        val entry = _uiState.value.entries.find { it.id == entryId } ?: return
        val password = entry.password ?: return

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("", String(password))
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboard.setPrimaryClip(clip)
        _uiState.update { it.copy(message = "password_copied") }

        val clearDelay = configRepo.getClipboardClearSeconds() * 1000L
        viewModelScope.launch {
            delay(clearDelay)
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }

    fun importCsv(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val content = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() } ?: return@launch
                val vault = sessionHolder.vault ?: return@launch
                val count = sessionHolder.getRepository().importFromCsv(vault, content)
                sessionHolder.save()
                refreshEntries()
                _uiState.update { it.copy(message = "import_success:$count") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "CSV import failed", e)
                _uiState.update { it.copy(message = "import_error") }
            }
        }
    }

    fun importJson(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val content = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() } ?: return@launch
                val vault = sessionHolder.vault ?: return@launch
                val count = sessionHolder.getRepository().importFromJson(vault, content)
                sessionHolder.save()
                refreshEntries()
                _uiState.update { it.copy(message = "import_success:$count") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "JSON import failed", e)
                _uiState.update { it.copy(message = "import_error") }
            }
        }
    }

    fun exportCsv(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val vault = sessionHolder.vault ?: return@launch
                val data = sessionHolder.getRepository().exportAsCsv(vault)
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(String(data).toByteArray())
                }
                SecureWiper.wipe(data)
                _uiState.update { it.copy(message = "export_success") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "CSV export failed", e)
                _uiState.update { it.copy(message = "export_error") }
            }
        }
    }

    fun exportJson(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val vault = sessionHolder.vault ?: return@launch
                val data = sessionHolder.getRepository().exportAsJson(vault)
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(String(data).toByteArray())
                }
                SecureWiper.wipe(data)
                _uiState.update { it.copy(message = "export_success") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "JSON export failed", e)
                _uiState.update { it.copy(message = "export_error") }
            }
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val username = sessionHolder.username ?: return@launch
                // Read the encrypted vault bytes (store-backed, SAF-safe) and write to the SAF uri
                val bytes = sessionHolder.getRepository().readVaultBytes(username)
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                _uiState.update { it.copy(message = "export_success") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Backup export failed", e)
                _uiState.update { it.copy(message = "export_error") }
            }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    // === Multi-select ===

    fun toggleSelection(entryId: String) {
        _uiState.update { state ->
            val newSet = state.selectedEntryIds.toMutableSet()
            if (newSet.contains(entryId)) newSet.remove(entryId) else newSet.add(entryId)
            state.copy(
                selectedEntryIds = newSet,
                isSelectionMode = newSet.isNotEmpty()
            )
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            state.copy(
                selectedEntryIds = state.entries.map { it.id }.toSet(),
                isSelectionMode = true
            )
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedEntryIds = emptySet(), isSelectionMode = false) }
    }

    fun bulkChangeCategory(newCategory: String) {
        val service = sessionHolder.vaultService ?: return
        service.bulkChangeCategory(_uiState.value.selectedEntryIds.toList(), newCategory)
        viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
        clearSelection()
        refreshEntries()
    }

    fun bulkSetFavorite(favorite: Boolean) {
        val service = sessionHolder.vaultService ?: return
        val selectedIds = _uiState.value.selectedEntryIds.toList()
        service.bulkSetFavorite(selectedIds, favorite)
        viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
        clearSelection()
        refreshEntries()
    }

    fun bulkToggleFavorite() {
        val service = sessionHolder.vaultService ?: return
        val selectedIds = _uiState.value.selectedEntryIds
        for (id in selectedIds) {
            service.toggleFavorite(id)
        }
        viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
        clearSelection()
        refreshEntries()
    }

    fun bulkDelete() {
        val service = sessionHolder.vaultService ?: return
        val selectedIds = _uiState.value.selectedEntryIds
        for (id in selectedIds) {
            service.deleteEntry(id)
        }
        viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
        clearSelection()
        refreshEntries()
    }

    // === Import encrypted vault ===

    fun importEncryptedVault(uri: Uri, password: CharArray) {
        viewModelScope.launch(Dispatchers.IO) {
            val tempFile = java.io.File.createTempFile("import_vault", ".enc", context.cacheDir)
            var sourceVault: Vault? = null
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().use { output -> input.copyTo(output) }
                }
                val source = sessionHolder.getRepository().importEncryptedVault(password, tempFile.absolutePath)
                sourceVault = source

                val vault = sessionHolder.vault ?: return@launch
                val count = EntryImporter.importInto(vault, source)
                sessionHolder.save()
                refreshEntries()
                _uiState.update { it.copy(message = "import_success:$count") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Encrypted vault import failed", e)
                _uiState.update { it.copy(message = "import_error") }
            } finally {
                sourceVault?.wipe() // les entrées importées n'y sont plus
                password.fill('\u0000')
                tempFile.delete()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Drop references to decrypted entries/favicons retained in UI state once the
        // screen is gone. The entry objects themselves are owned and wiped by the
        // vault/session, not here; this only releases this ViewModel's references.
        _uiState.value = VaultListUiState()
    }

    companion object {
        private const val TAG = "VaultListViewModel"
        private const val MAX_FAVICONS = 50
    }
}
