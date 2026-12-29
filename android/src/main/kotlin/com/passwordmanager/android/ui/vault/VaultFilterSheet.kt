package com.passwordmanager.android.ui.vault

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.components.DateFilterChip
import com.passwordmanager.android.ui.components.FilterSection
import com.passwordmanager.android.ui.components.FilterSheet
import com.passwordmanager.android.ui.components.strengthLabel
import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength
import com.passwordmanager.vault.SortField

/** Tri, puis filtres que les puces de la liste ne montrent pas. Chaque choix s'applique aussitôt. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VaultFilterSheet(state: VaultListUiState, actions: VaultListActions, onDismiss: () -> Unit) {
    val filters = state.filters
    val sort = state.sort
    FilterSheet(
        resultCount = state.rows.size,
        canReset = filters.sheetCount > 0 || sort != VaultSort(),
        onReset = {
            actions.setFilters(filters.withoutSheet())
            actions.setSort(VaultSort())
        },
        onDismiss = onDismiss
    ) {
        FilterSection(stringResource(R.string.vault_sort)) {
            sortLabels(filters.kind).forEach { (field, label) ->
                FilterChip(
                    selected = sort.field == field,
                    onClick = { actions.setSort(sort.copy(field = field)) },
                    label = { Text(stringResource(label)) }
                )
            }
        }
        FilterSection(stringResource(R.string.sort_direction)) {
            listOf(false to R.string.sort_normal, true to R.string.sort_reversed).forEach { (descending, label) ->
                FilterChip(
                    selected = sort.descending == descending,
                    onClick = { actions.setSort(sort.copy(descending = descending)) },
                    label = { Text(stringResource(label)) }
                )
            }
        }
        // Une application n'a ni catégorie ni force.
        if (filters.kind != VaultKind.APPS) {
            if (state.categories.isNotEmpty()) {
                FilterSection(stringResource(R.string.entry_category)) {
                    state.categories.forEach { category ->
                        FilterChip(
                            selected = category in filters.categories,
                            onClick = { actions.setFilters(filters.copy(categories = filters.categories.toggled(category))) },
                            label = { Text(category) }
                        )
                    }
                }
            }
            FilterSection(stringResource(R.string.filter_strength)) {
                Strength.entries.forEach { strength ->
                    FilterChip(
                        selected = strength in filters.strengths,
                        onClick = { actions.setFilters(filters.copy(strengths = filters.strengths.toggled(strength))) },
                        label = { Text(stringResource(strengthLabel(strength))) }
                    )
                }
            }
        }
        FilterSection(stringResource(R.string.filter_dates)) {
            DateFilterChip(stringResource(R.string.filter_created_on), filters.createdOn) {
                actions.setFilters(filters.copy(createdOn = it))
            }
            DateFilterChip(stringResource(R.string.filter_created_since), filters.createdSince) {
                actions.setFilters(filters.copy(createdSince = it))
            }
            DateFilterChip(stringResource(R.string.filter_modified_on), filters.modifiedOn) {
                actions.setFilters(filters.copy(modifiedOn = it))
            }
            DateFilterChip(stringResource(R.string.filter_modified_since), filters.modifiedSince) {
                actions.setFilters(filters.copy(modifiedSince = it))
            }
        }
    }
}

private fun <T> Set<T>.toggled(value: T): Set<T> = if (value in this) this - value else this + value

/** Une application n'a ni e-mail, ni site, ni catégorie, ni force. */
private fun sortLabels(kind: VaultKind): List<Pair<SortField, Int>> = buildList {
    add(SortField.TITLE to R.string.entry_title)
    add(SortField.USERNAME to R.string.entry_username)
    if (kind != VaultKind.APPS) {
        add(SortField.EMAIL to R.string.entry_email)
        add(SortField.URL to R.string.sort_site)
        add(SortField.CATEGORY to R.string.entry_category)
        add(SortField.STRENGTH to R.string.filter_strength)
    }
    add(SortField.CREATED to R.string.sort_created)
    add(SortField.DATE to R.string.sort_modified)
}
