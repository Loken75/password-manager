package com.passwordmanager.android.ui.vault

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.passwordmanager.android.BuildConfig
import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.android.data.DebugSampleData
import com.passwordmanager.android.data.FaviconCache
import com.passwordmanager.android.data.FaviconRepository
import com.passwordmanager.android.data.SecretClipboard
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.data.systemConfirmsCopy
import com.passwordmanager.config.StorageMode
import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength
import com.passwordmanager.sync.EntryType
import com.passwordmanager.util.FaviconService
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.SortField
import com.passwordmanager.vault.VaultItem
import com.passwordmanager.vault.VaultQuery
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

enum class VaultKind(val types: List<EntryType>) {
    ALL(listOf(EntryType.PASSWORD, EntryType.APP)),
    PASSWORDS(listOf(EntryType.PASSWORD)),
    APPS(listOf(EntryType.APP))
}

/** Un critère vide ne filtre pas. */
data class VaultFilters(
    val kind: VaultKind = VaultKind.ALL,
    val favoritesOnly: Boolean = false,
    val categories: Set<String> = emptySet(),
    val strengths: Set<Strength> = emptySet(),
    val createdOn: LocalDate? = null,
    val createdSince: LocalDate? = null,
    val modifiedOn: LocalDate? = null,
    val modifiedSince: LocalDate? = null
) {
    val active: Boolean get() = this != VaultFilters()

    /** Critères réglés dans la feuille ; ceux des puces se voient déjà. */
    val sheetCount: Int
        get() = listOf(categories.isNotEmpty(), strengths.isNotEmpty()).count { it } +
            listOfNotNull(createdOn, createdSince, modifiedOn, modifiedSince).size

    /** Mêmes puces, feuille remise à zéro. */
    fun withoutSheet() = VaultFilters(kind = kind, favoritesOnly = favoritesOnly)
}

data class VaultSort(
    val field: SortField = SortField.TITLE,
    /** Inverse l'ordre du champ ; les favoris restent en tête. */
    val descending: Boolean = false
)

/** Une ligne de la liste. Jamais de secret ici. */
data class VaultRow(
    val id: String,
    val type: EntryType,
    val title: String,
    val subtitle: String = "",
    val favorite: Boolean = false,
    val weak: Boolean = false,
    val hasSecret: Boolean = true,
    /** Site dont montrer l'icône. */
    val domain: String? = null
)

data class VaultListUiState(
    val rows: List<VaultRow> = emptyList(),
    /** Entrées du coffre, sans recherche ni filtre. */
    val total: Int = 0,
    val query: String = "",
    val filters: VaultFilters = VaultFilters(),
    val sort: VaultSort = VaultSort(),
    val categories: List<String> = emptyList(),
    val selection: Set<String> = emptySet(),
    /** Type de l'entrée copiée, à annoncer. */
    val copied: EntryType? = null,
    val favicons: Map<String, Bitmap> = emptyMap()
) {
    val narrowed: Boolean get() = query.isNotBlank() || filters.active

    /** Favoris et reste séparés par un titre : seulement quand la liste est complète et dans l'ordre habituel. */
    val grouped: Boolean get() = !narrowed && sort == VaultSort() && rows.any { it.favorite } && rows.any { !it.favorite }
}

/** La liste du coffre : mots de passe et applications ensemble. */
@HiltViewModel
class VaultListViewModel @Inject constructor(
    private val sessionHolder: SessionHolder,
    private val configRepo: ConfigRepository,
    private val faviconRepository: FaviconRepository,
    private val faviconCache: FaviconCache,
    private val clipboard: SecretClipboard
) : ViewModel() {

    private val _uiState = MutableStateFlow(VaultListUiState())
    val uiState: StateFlow<VaultListUiState> = _uiState.asStateFlow()

    init {
        // Icônes arrivées depuis (enregistrement d'une entrée), pour les sites affichés.
        viewModelScope.launch {
            faviconCache.favicons.collect { shared ->
                _uiState.update { state ->
                    val shown = state.rows.mapNotNullTo(HashSet()) { it.domain }
                    val relevant = shared.filterKeys { it in shown }
                    if (relevant.isEmpty()) state else state.copy(favicons = state.favicons + relevant)
                }
            }
        }
        // Compilation de debug : des exemples variés. Jamais avec un serveur, la synchro les enverrait
        // aux autres appareils.
        if (BuildConfig.DEBUG && configRepo.getStorageMode() == StorageMode.LOCAL &&
            DebugSampleData.ensureSamples(sessionHolder)
        ) save()
        refresh()
        viewModelScope.launch { sessionHolder.vaultChanges.drop(1).collect { refresh() } }
    }

    fun refresh() {
        val vault = sessionHolder.vault ?: return
        // Une catégorie supprimée depuis, ici ou par la synchro, laisserait une liste vide sans raison visible.
        _uiState.update {
            it.copy(filters = it.filters.copy(categories = it.filters.categories intersect vault.categories.toSet()))
        }
        val state = _uiState.value
        val filters = state.filters
        val rows = VaultQuery()
            .text(state.query)
            .types(filters.kind.types)
            .favoritesOnly(filters.favoritesOnly)
            .categories(filters.categories)
            .strengths(filters.strengths)
            .createdOn(filters.createdOn).createdSince(filters.createdSince)
            .modifiedOn(filters.modifiedOn).modifiedSince(filters.modifiedSince)
            .sort(state.sort.field, state.sort.descending)
            .run(vault)
            .map(::rowOf)
        val total = VaultQuery().types(VaultKind.ALL.types).runUnsorted(vault).size
        val shown = rows.mapTo(HashSet()) { it.id }
        _uiState.update {
            // Une entrée qui n'est plus affichée sort de la sélection : une action groupée ne doit
            // toucher que ce qu'on voit.
            it.copy(rows = rows, total = total, categories = vault.categories.sorted(), selection = it.selection intersect shown)
        }
        loadFavicons(rows)
    }

    private fun rowOf(item: VaultItem): VaultRow {
        val type = EntryType.of(item)
        val secret = type.copySecret(item)
        val filled = secret != null && secret.isNotEmpty()
        SecureWiper.wipe(secret)
        return VaultRow(
            id = item.id,
            type = type,
            title = item.title.orEmpty(),
            subtitle = item.subtitle,
            favorite = item.isFavorite,
            weak = VaultQuery.strengthOf(item) == Strength.WEAK,
            hasSecret = filled,
            domain = (item as? PasswordEntry)?.url?.takeIf { it.isNotBlank() }?.let(FaviconService::extractDomain)
        )
    }

    /** Cache seulement : ouvrir la liste ne doit dire à personne quels sites sont dans le coffre. */
    private fun loadFavicons(rows: List<VaultRow>) {
        if (!configRepo.isFaviconsEnabled()) {
            _uiState.update { it.copy(favicons = emptyMap()) }
            return
        }
        val domains = rows.mapNotNull { it.domain }.distinct().take(MAX_FAVICONS)
        _uiState.update { state ->
            val known = domains.mapNotNull { domain ->
                (state.favicons[domain] ?: faviconCache.get(domain))?.let { domain to it }
            }
            state.copy(favicons = known.toMap())
        }
        for (domain in domains - _uiState.value.favicons.keys) {
            // Le résultat revient par faviconCache.favicons.
            viewModelScope.launch {
                faviconRepository.getCachedFavicon("https://$domain")?.let { faviconCache.put(domain, it) }
            }
        }
    }

    // --- Recherche, filtres, tri ---

    fun search(query: String) = change { it.copy(query = query) }

    fun setFilters(filters: VaultFilters) = change {
        // Une application n'a ni catégorie ni force : ces filtres, cachés, videraient la liste.
        it.copy(
            filters = if (filters.kind == VaultKind.APPS) filters.copy(categories = emptySet(), strengths = emptySet())
            else filters
        )
    }

    fun setSort(sort: VaultSort) = change { it.copy(sort = sort) }

    fun clearSearchAndFilters() = change { it.copy(query = "", filters = VaultFilters()) }

    private fun change(transform: (VaultListUiState) -> VaultListUiState) {
        _uiState.update(transform)
        refresh()
    }

    // --- Actions sur une ligne ---

    /** @return `true` si le secret est dans le presse-papiers */
    fun copySecret(row: VaultRow): Boolean {
        val secret = sessionHolder.readSecret(row.id) ?: return false
        clipboard.copy(secret)
        if (!systemConfirmsCopy()) _uiState.update { it.copy(copied = row.type) }
        return true
    }

    fun copyAnnounced() = _uiState.update { it.copy(copied = null) }

    fun toggleFavorite(id: String) {
        val item = sessionHolder.findEntry(id) ?: return
        sessionHolder.serviceOf(item)?.toggleFavorite(id)
        saved()
    }

    // --- Sélection ---

    fun toggleSelection(id: String) = _uiState.update {
        it.copy(selection = if (id in it.selection) it.selection - id else it.selection + id)
    }

    fun selectAll() = _uiState.update { state -> state.copy(selection = state.rows.mapTo(LinkedHashSet()) { it.id }) }

    fun clearSelection() = _uiState.update { it.copy(selection = emptySet()) }

    fun setSelectionFavorite(favorite: Boolean) = onSelection { ids ->
        passwordService.bulkSetFavorite(ids, favorite)
        appService.bulkSetFavorite(ids, favorite)
    }

    /** Sans effet sur les applications, qui n'ont pas de catégorie. */
    fun setSelectionCategory(category: String) = onSelection { ids -> bulkChangeCategory(ids, category) }

    fun deleteSelection() = onSelection { ids ->
        passwordService.bulkDelete(ids)
        appService.bulkDelete(ids)
    }

    private fun onSelection(action: com.passwordmanager.vault.VaultService.(List<String>) -> Unit) {
        val service = sessionHolder.vaultService ?: return
        service.action(_uiState.value.selection.toList())
        clearSelection()
        saved()
    }

    private fun saved() {
        save()
        refresh()
    }

    private fun save() {
        viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.value = VaultListUiState()
    }

    companion object {
        private const val MAX_FAVICONS = 50
    }
}
