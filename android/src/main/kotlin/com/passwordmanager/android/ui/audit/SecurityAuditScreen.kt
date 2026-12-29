package com.passwordmanager.android.ui.audit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.components.LabelRow
import com.passwordmanager.android.ui.components.ScreenTopBar
import com.passwordmanager.android.ui.components.SectionCard
import com.passwordmanager.android.ui.components.SectionTitle
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.theme.appColors
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.vault.PasswordEntry

@Composable
fun SecurityAuditScreen(onEntryClick: (String) -> Unit, viewModel: SecurityAuditViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SecurityAuditContent(state, onEntryClick, viewModel::checkBreaches)
}

@Composable
fun SecurityAuditContent(
    state: SecurityAuditUiState,
    onEntryClick: (String) -> Unit,
    onCheckBreaches: () -> Unit
) {
    Scaffold(topBar = { ScreenTopBar(stringResource(R.string.audit_title)) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .screenPadding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MaterialTheme.spacing.screenEdge)
                .padding(bottom = MaterialTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)
        ) {
            Summary(state)

            SectionTitle(stringResource(R.string.audit_fix_first))
            // Du plus urgent au moins urgent ; une fuite connue passe devant dès qu'il y en a une.
            if (state.breachedEntries.isNotEmpty()) Breaches(state, onEntryClick, onCheckBreaches)
            Entries(
                R.string.audit_weak_passwords, stringResource(R.string.audit_weak_hint), state.weakEntries, onEntryClick,
                // Une longue liste attend un appui : ses lignes sont toutes dessinées d'un coup.
                openFirst = state.breachedEntries.isEmpty() && state.weakEntries.size <= 50
            )
            Entries(
                R.string.audit_duplicate_passwords, stringResource(R.string.audit_duplicate_hint), state.duplicateEntries,
                onEntryClick
            )
            Entries(
                R.string.audit_old_passwords,
                pluralStringResource(R.plurals.audit_old_hint, state.passwordExpiryDays, state.passwordExpiryDays),
                state.oldEntries, onEntryClick
            )
            if (state.breachedEntries.isEmpty()) Breaches(state, onEntryClick, onCheckBreaches)

            SectionTitle(stringResource(R.string.audit_strengths))
            Entries(R.string.audit_strong_passwords, null, state.strongEntries, onEntryClick, good = true)
            SectionCard { Stat(R.string.audit_stat_unique, "${state.uniquePercent} %") }

            SectionTitle(stringResource(R.string.audit_composition))
            SectionCard {
                Stat(R.string.audit_stat_categories, state.categoriesCount.toString())
                Stat(R.string.audit_stat_favorites, state.favoritesCount.toString())
                Stat(R.string.audit_stat_no_url, state.noUrlCount.toString())
                Stat(R.string.audit_stat_no_email, state.noEmailCount.toString())
            }

            SectionTitle(stringResource(R.string.audit_activity))
            SectionCard {
                Stat(R.string.audit_stat_added, state.addedLast30.toString())
                Stat(R.string.audit_stat_modified, state.modifiedLast30.toString())
                Stat(R.string.audit_stat_oldest, ageLabel(state.oldestAgeDays))
            }
        }
    }
}

@Composable
private fun Summary(state: SecurityAuditUiState) {
    SectionCard {
        Column(
            modifier = Modifier.padding(MaterialTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)
        ) {
            Text(
                text = if (state.toReview == 0) stringResource(R.string.audit_nothing_to_review)
                else pluralStringResource(R.plurals.audit_to_review, state.toReview, state.toReview),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                stringResource(R.string.audit_score, state.score20),
                style = MaterialTheme.typography.titleMedium,
                color = statusColor(state.score)
            )
            LinearProgressIndicator(
                progress = { state.score / 100f },
                // Déjà dit par le texte au-dessus.
                modifier = Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics {},
                color = statusColor(state.score),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun Entries(
    title: Int,
    hint: String?,
    entries: List<PasswordEntry>,
    onEntryClick: (String) -> Unit,
    good: Boolean = false,
    openFirst: Boolean = false
) = ExpandableCard(title, entries.size, good, openFirst && entries.isNotEmpty()) {
    if (entries.isEmpty()) Note(stringResource(if (good) R.string.audit_none else R.string.audit_no_issues))
    else {
        hint?.let { Note(it) }
        EntryRows(entries, onEntryClick)
    }
}

@Composable
private fun Breaches(state: SecurityAuditUiState, onEntryClick: (String) -> Unit, onCheck: () -> Unit) =
    ExpandableCard(
        R.string.audit_breached_passwords, state.breachedEntries.size.takeIf { state.breachesChecked },
        good = false, openFirst = true
    ) {
        Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            when {
                state.isCheckingBreaches -> {
                    Note(stringResource(R.string.audit_breach_checking))
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.lg)
                    )
                }
                state.breachError -> Note(stringResource(R.string.audit_breach_error), MaterialTheme.colorScheme.error)
                state.breachesChecked && state.breachedEntries.isEmpty() -> Note(stringResource(R.string.audit_no_issues))
                !state.breachesChecked -> Note(stringResource(R.string.audit_breach_hint))
            }
        }
        EntryRows(state.breachedEntries, onEntryClick)
        FilledTonalButton(
            onClick = onCheck,
            enabled = !state.isCheckingBreaches,
            modifier = Modifier.padding(MaterialTheme.spacing.lg)
        ) {
            Text(stringResource(R.string.audit_check_now))
        }
    }

/** [count] `null` : pas encore vérifié. */
@Composable
private fun ExpandableCard(
    title: Int,
    count: Int?,
    good: Boolean,
    openFirst: Boolean,
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(openFirst) }
    val expandedText = stringResource(if (expanded) R.string.audit_expanded else R.string.audit_collapsed)
    val countColor = when {
        count == null || (count == 0 && good) -> MaterialTheme.colorScheme.onSurfaceVariant
        good || count == 0 -> MaterialTheme.appColors.statusStrongText
        else -> MaterialTheme.appColors.statusWeakText
    }
    SectionCard {
        LabelRow(
            label = stringResource(title),
            modifier = Modifier
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = expandedText },
            trailing = {
                Text(count?.toString() ?: stringResource(R.string.audit_not_checked), style = MaterialTheme.typography.titleMedium, color = countColor)
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
            }
        )
        AnimatedVisibility(visible = expanded) {
            Column {
                HorizontalDivider()
                content()
            }
        }
    }
}

@Composable
private fun EntryRows(entries: List<PasswordEntry>, onEntryClick: (String) -> Unit) = entries.forEach { entry ->
    LabelRow(
        label = entry.title.orEmpty(),
        supporting = entry.subtitle.ifBlank { null },
        modifier = Modifier.clickable(role = Role.Button) { onEntryClick(entry.id) },
        trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
    )
}

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = color,
    modifier = Modifier.padding(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.md)
)

@Composable
private fun Stat(label: Int, value: String) = LabelRow(
    label = stringResource(label),
    modifier = Modifier.semantics(mergeDescendants = true) {},
    trailing = { Text(value, style = MaterialTheme.typography.titleMedium) }
)

@Composable
private fun statusColor(score: Int): Color = when {
    score >= 80 -> MaterialTheme.appColors.statusStrongText
    score >= 50 -> MaterialTheme.appColors.statusMediumText
    else -> MaterialTheme.appColors.statusWeakText
}

@Composable
private fun ageLabel(days: Long?): String = when {
    days == null -> stringResource(R.string.audit_age_none)
    days < 60 -> stringResource(R.string.audit_age_days, days.toInt())
    days < 730 -> stringResource(R.string.audit_age_months, (days / 30).toInt())
    else -> stringResource(R.string.audit_age_years, (days / 365).toInt())
}
