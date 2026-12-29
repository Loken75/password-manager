package com.passwordmanager.android.ui.vault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.sync.SyncAction
import com.passwordmanager.android.sync.SyncInfo
import com.passwordmanager.android.ui.components.ScreenTopBar
import com.passwordmanager.android.ui.components.SectionTitle
import com.passwordmanager.android.ui.components.rememberCopyFeedback
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.sync.SyncBanner
import com.passwordmanager.android.ui.sync.SyncPill
import com.passwordmanager.android.ui.theme.PillShape
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.sync.EntryType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop

/** Ce que la liste peut faire, pour la montrer sans ViewModel dans un test. */
class VaultListActions(
    val open: (String) -> Unit = {},
    val create: (EntryType) -> Unit = {},
    /** Renvoie `true` si le secret est copié. */
    val copy: (VaultRow) -> Boolean = { true },
    val toggleFavorite: (String) -> Unit = {},
    val search: (String) -> Unit = {},
    val setFilters: (VaultFilters) -> Unit = {},
    val setSort: (VaultSort) -> Unit = {},
    val clearSearchAndFilters: () -> Unit = {},
    val toggleSelection: (String) -> Unit = {},
    val selectAll: () -> Unit = {},
    val clearSelection: () -> Unit = {},
    val setSelectionFavorite: (Boolean) -> Unit = {},
    val setSelectionCategory: (String) -> Unit = {},
    val deleteSelection: () -> Unit = {},
    val syncDetails: () -> Unit = {},
    val syncAction: (SyncAction) -> Unit = {},
    val lock: () -> Unit = {}
)

/** Mots de passe et applications. [searchRequests] : un second appui sur l'onglet, pour chercher. */
@Composable
fun VaultListScreen(
    sync: SyncInfo?,
    searchRequests: Flow<Unit>,
    onOpen: (String) -> Unit,
    onCreate: (EntryType) -> Unit,
    onSyncDetails: () -> Unit,
    onSyncAction: (SyncAction) -> Unit,
    onLock: () -> Unit,
    viewModel: VaultListViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val searchFocus = remember { FocusRequester() }

    // Au retour d'une fiche, d'une saisie ou d'un import.
    LaunchedEffect(Unit) { viewModel.refresh() }
    LaunchedEffect(searchRequests) {
        searchRequests.collect {
            // La recherche laisse sa place à la sélection : en sortir d'abord.
            if (viewModel.uiState.value.selection.isEmpty()) searchFocus.requestFocus()
        }
    }
    val copiedText = state.copied?.let {
        stringResource(if (it == EntryType.APP) R.string.entry_pin_copied else R.string.password_copied)
    }
    LaunchedEffect(copiedText) {
        if (copiedText != null) {
            snackbar.showSnackbar(copiedText)
            viewModel.copyAnnounced()
        }
    }

    VaultListContent(
        state = state,
        sync = sync,
        snackbar = snackbar,
        searchFocus = searchFocus,
        actions = VaultListActions(
            open = onOpen,
            create = onCreate,
            copy = viewModel::copySecret,
            toggleFavorite = viewModel::toggleFavorite,
            search = viewModel::search,
            setFilters = viewModel::setFilters,
            setSort = viewModel::setSort,
            clearSearchAndFilters = viewModel::clearSearchAndFilters,
            toggleSelection = viewModel::toggleSelection,
            selectAll = viewModel::selectAll,
            clearSelection = viewModel::clearSelection,
            setSelectionFavorite = viewModel::setSelectionFavorite,
            setSelectionCategory = viewModel::setSelectionCategory,
            deleteSelection = viewModel::deleteSelection,
            syncDetails = onSyncDetails,
            syncAction = onSyncAction,
            lock = onLock
        )
    )
}

@Composable
fun VaultListContent(
    state: VaultListUiState,
    sync: SyncInfo?,
    actions: VaultListActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    searchFocus: FocusRequester = remember { FocusRequester() }
) {
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    val selecting = state.selection.isNotEmpty()
    BackHandler(enabled = selecting, onBack = actions.clearSelection)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selecting) {
                SelectionTopBar(state.selection.size, actions.clearSelection, actions.selectAll)
            } else {
                ScreenTopBar(stringResource(R.string.nav_vault)) {
                    if (sync != null) SyncPill(sync, actions.syncDetails)
                    IconButton(onClick = actions.lock) {
                        Icon(Icons.Default.Lock, contentDescription = stringResource(R.string.menu_lock))
                    }
                }
            }
        },
        floatingActionButton = {
            if (!selecting) {
                FloatingActionButton(
                    onClick = {
                        actions.create(if (state.filters.kind == VaultKind.APPS) EntryType.APP else EntryType.PASSWORD)
                    }
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.vault_new_entry))
                }
            }
        },
        bottomBar = { if (selecting) SelectionActions(state, actions) }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().screenPadding(padding)) {
            if (!selecting) {
                SearchRow(state, searchFocus, actions.search) { filtersOpen = true }
                KindChips(state.filters, actions.setFilters)
            }
            val banner: @Composable () -> Unit = {
                if (sync != null && !selecting) {
                    SyncBanner(
                        sync, actions.syncAction, actions.syncDetails,
                        Modifier.padding(horizontal = MaterialTheme.spacing.screenEdge, vertical = MaterialTheme.spacing.xs)
                    )
                }
            }
            if (state.rows.isEmpty()) {
                banner()
                EmptyList(state, actions.clearSearchAndFilters)
            } else {
                Rows(state, selecting, actions, banner)
            }
        }
    }

    if (filtersOpen) VaultFilterSheet(state, actions, onDismiss = { filtersOpen = false })
}

@Composable
private fun SearchRow(
    state: VaultListUiState,
    focus: FocusRequester,
    onSearch: (String) -> Unit,
    onOpenFilters: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = MaterialTheme.spacing.screenEdge, end = MaterialTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onSearch,
            modifier = Modifier.weight(1f).focusRequester(focus),
            placeholder = { Text(stringResource(R.string.vault_search), maxLines = 1) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (state.query.isEmpty()) null else {
                {
                    IconButton(onClick = { onSearch("") }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.vault_search_clear))
                    }
                }
            },
            singleLine = true,
            shape = PillShape,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
        )
        val count = state.filters.sheetCount
        val label = if (count == 0) stringResource(R.string.vault_filter_sort)
            else pluralStringResource(R.plurals.vault_filter_sort_active, count, count)
        IconButton(onClick = onOpenFilters) {
            BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
                Icon(Icons.Default.FilterList, contentDescription = label)
            }
        }
    }
}

@Composable
private fun KindChips(filters: VaultFilters, onChange: (VaultFilters) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = MaterialTheme.spacing.screenEdge),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)
    ) {
        listOf(
            VaultKind.ALL to R.string.vault_kind_all,
            VaultKind.PASSWORDS to R.string.tab_passwords,
            VaultKind.APPS to R.string.tab_applications
        ).forEach { (kind, label) ->
            FilterChip(
                selected = filters.kind == kind,
                onClick = { onChange(filters.copy(kind = kind)) },
                label = { Text(stringResource(label)) }
            )
        }
        FilterChip(
            selected = filters.favoritesOnly,
            onClick = { onChange(filters.copy(favoritesOnly = !filters.favoritesOnly)) },
            label = { Text(stringResource(R.string.filter_favorites_only)) }
        )
    }
}

@Composable
private fun Rows(
    state: VaultListUiState,
    selecting: Boolean,
    actions: VaultListActions,
    banner: @Composable () -> Unit
) {
    val list = rememberLazyListState()
    // Une autre recherche ou un autre tri se lit depuis le haut ; revenir d'une fiche garde la place.
    val order by rememberUpdatedState(Triple(state.query, state.filters, state.sort))
    LaunchedEffect(list) { snapshotFlow { order }.drop(1).collect { list.scrollToItem(0) } }

    val copied = rememberCopyFeedback<String>()
    val row: @Composable (VaultRow) -> Unit = { entry ->
        VaultRowItem(
            row = entry,
            favicon = entry.domain?.let { state.favicons[it] },
            copied = copied.what == entry.id,
            selecting = selecting,
            selected = entry.id in state.selection,
            onClick = { if (selecting) actions.toggleSelection(entry.id) else actions.open(entry.id) },
            onSelect = { actions.toggleSelection(entry.id) },
            onCopy = { if (actions.copy(entry)) copied.show(entry.id) },
            onToggleFavorite = { actions.toggleFavorite(entry.id) }
        )
    }

    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        // La dernière ligne remonte au-dessus du bouton « + ».
        contentPadding = PaddingValues(bottom = 88.dp)
    ) {
        // Dans la liste, pour défiler avec elle : agrandi, il cacherait les entrées.
        item(key = "banner") { banner() }
        if (state.grouped) {
            val (favorites, others) = state.rows.partition { it.favorite }
            item(key = "title-favorites") { ListTitle(stringResource(R.string.entry_favorite)) }
            items(favorites, key = { it.id }) { row(it) }
            item(key = "title-others") { ListTitle(stringResource(R.string.vault_others, others.size)) }
            items(others, key = { it.id }) { row(it) }
        } else {
            item(key = "title-count") {
                ListTitle(pluralStringResource(R.plurals.vault_count, state.rows.size, state.rows.size))
            }
            items(state.rows, key = { it.id }) { row(it) }
        }
    }
}

@Composable
private fun ListTitle(text: String) =
    SectionTitle(text, Modifier.padding(horizontal = MaterialTheme.spacing.md))

@Composable
private fun EmptyList(state: VaultListUiState, onClear: () -> Unit) {
    if (state.narrowed && state.total > 0) {
        EmptyMessage(
            Icons.Default.SearchOff,
            stringResource(R.string.vault_search_empty),
            if (state.query.isNotBlank()) stringResource(R.string.vault_search_empty_for, state.query.trim())
            else stringResource(R.string.vault_filter_empty)
        ) {
            Button(onClick = onClear) { Text(stringResource(R.string.vault_clear_all), textAlign = TextAlign.Center) }
        }
    } else {
        EmptyMessage(
            Icons.Default.LockOpen,
            stringResource(R.string.vault_empty), stringResource(R.string.vault_empty_subtitle)
        )
    }
}

@Composable
private fun EmptyMessage(icon: ImageVector, title: String, text: String, action: @Composable () -> Unit = {}) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MaterialTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm, Alignment.CenterVertically)
    ) {
        Icon(
            icon, contentDescription = null, modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.sm))
        action()
    }
}
