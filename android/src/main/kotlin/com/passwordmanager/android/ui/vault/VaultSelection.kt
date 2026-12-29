package com.passwordmanager.android.ui.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.components.BottomActions
import com.passwordmanager.android.ui.components.ConfirmDialog
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.sync.EntryType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionTopBar(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit) {
    TopAppBar(
        title = {
            Text(
                pluralStringResource(R.plurals.vault_selected, count, count),
                maxLines = 1,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.vault_selection_close))
            }
        },
        actions = {
            IconButton(onClick = onSelectAll) {
                Icon(Icons.Default.SelectAll, contentDescription = stringResource(R.string.vault_select_all))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectionActions(state: VaultListUiState, actions: VaultListActions) {
    var choosingCategory by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val hasPassword = state.rows.any { it.id in state.selection && it.type == EntryType.PASSWORD }

    BottomActions {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
            FilledTonalButton(onClick = { actions.setSelectionFavorite(true) }) {
                Text(stringResource(R.string.favorite_add))
            }
            FilledTonalButton(onClick = { actions.setSelectionFavorite(false) }) {
                Text(stringResource(R.string.favorite_remove))
            }
            // Une application n'a pas de catégorie.
            if (hasPassword && state.categories.isNotEmpty()) {
                FilledTonalButton(onClick = { choosingCategory = true }) {
                    Text(stringResource(R.string.vault_change_category))
                }
            }
            FilledTonalButton(
                onClick = { confirmDelete = true },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Text(stringResource(R.string.common_delete))
            }
        }
    }

    if (confirmDelete) {
        val count = state.selection.size
        ConfirmDialog(
            title = stringResource(R.string.common_delete),
            message = pluralStringResource(R.plurals.vault_delete_selected, count, count),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                confirmDelete = false
                actions.deleteSelection()
            },
            onDismiss = { confirmDelete = false }
        )
    }
    if (choosingCategory) {
        CategoryDialog(
            state.categories,
            onDismiss = { choosingCategory = false },
            onConfirm = {
                choosingCategory = false
                actions.setSelectionCategory(it)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(categories: List<String>, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var chosen by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vault_change_category)) },
        text = {
            FlowRow(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)
            ) {
                categories.forEach { category ->
                    FilterChip(
                        selected = category == chosen,
                        onClick = { chosen = category },
                        label = { Text(category) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { chosen?.let(onConfirm) }, enabled = chosen != null) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}
