package com.passwordmanager.android.ui.sync

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.components.BottomActions
import com.passwordmanager.android.ui.components.ScreenTopBar
import com.passwordmanager.android.ui.components.SectionCard
import com.passwordmanager.android.ui.components.dateText
import com.passwordmanager.android.ui.components.rememberSecretReveal
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.components.timestampMillis
import com.passwordmanager.android.ui.vault.MASK
import com.passwordmanager.android.ui.theme.SecretTextStyle
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.sync.ConflictStrategy
import com.passwordmanager.sync.EntryField
import com.passwordmanager.sync.EntryType
import com.passwordmanager.sync.SyncConflict
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.VaultItem

/**
 * Entrées changées des deux côtés. Les choix s'appliquent ensemble ; une entrée sans choix, ou
 * l'écran quitté, reporte la décision et garde les deux versions.
 */
@Composable
fun ConflictResolutionScreen(
    conflicts: List<SyncConflict>,
    choices: Map<SyncConflict, ConflictStrategy>,
    changed: Boolean,
    enabled: Boolean,
    onChoose: (SyncConflict, ConflictStrategy) -> Unit,
    onChooseAll: (ConflictStrategy) -> Unit,
    onApply: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            ScreenTopBar(stringResource(R.string.sync_conflicts_title), onBack)
        },
        bottomBar = {
            BottomActions {
                if (choices.isNotEmpty()) Deletions(SyncConflict.countDeletions(choices))
                Button(
                    onClick = onApply,
                    enabled = enabled && choices.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    Text(stringResource(R.string.sync_conflicts_apply) + " (${choices.size}/${conflicts.size})")
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().screenPadding(padding),
            contentPadding = PaddingValues(MaterialTheme.spacing.screenEdge),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)
        ) {
            if (!enabled) item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            item {
                Text(
                    text = stringResource(
                        if (changed) R.string.sync_conflicts_changed else R.string.sync_conflicts_message
                    ),
                    color = if (changed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
                    ChooseAll(R.string.sync_conflicts_all_local, enabled) { onChooseAll(ConflictStrategy.KEEP_LOCAL) }
                    ChooseAll(R.string.sync_conflicts_all_remote, enabled) { onChooseAll(ConflictStrategy.KEEP_REMOTE) }
                }
            }
            items(conflicts, key = { "${it.type}/${it.entryId}" }) { conflict ->
                // Relu : les copies précédentes ont été effacées, ne rien garder d'elles.
                key(conflict) { ConflictCard(conflict, choices[conflict], enabled) { onChoose(conflict, it) } }
            }
        }
    }
}

@Composable
private fun ChooseAll(label: Int, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(label))
    }
}

/** Annoncé avant d'appliquer, et relu par TalkBack à chaque changement. */
@Composable
private fun Deletions(count: Int) {
    Text(
        text = if (count == 0) stringResource(R.string.sync_conflicts_deletions_none)
        else pluralStringResource(R.plurals.sync_conflicts_deletions, count, count),
        color = if (count == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
private fun ConflictCard(
    conflict: SyncConflict,
    chosen: ConflictStrategy?,
    enabled: Boolean,
    onChoose: (ConflictStrategy) -> Unit
) {
    val local = conflict.local
    val remote = conflict.remote
    val oneDeleted = local.isDeleted || remote.isDeleted
    val fields = remember { conflict.differingFields }
    val reveal = rememberSecretReveal()
    val secretsVisible = reveal.visible

    val newest = newestOf(local, remote)

    SectionCard {
        Column(
            modifier = Modifier.padding(MaterialTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = (if (local.isDeleted) remote.title else local.title).orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = stringResource(typeLabel(conflict.type)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Une clé privée ne s'affiche jamais : son empreinte suffit à la reconnaître.
                if (fields.any { it == EntryField.PASSWORD || it == EntryField.PIN }) {
                    IconButton(onClick = { reveal.toggle() }) {
                        Icon(
                            if (secretsVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(
                                if (secretsVisible) R.string.sync_secrets_hide else R.string.sync_secrets_show
                            )
                        )
                    }
                }
            }

            Version(R.string.sync_version_local, R.string.sync_deleted_local, conflict.type, local, newest === local, fields, secretsVisible)
            HorizontalDivider()
            Version(R.string.sync_version_remote, R.string.sync_deleted_remote, conflict.type, remote, newest === remote, fields, secretsVisible)

            Column(modifier = Modifier.selectableGroup()) {
                @Composable
                fun choice(label: Int, strategy: ConflictStrategy) =
                    Choice(label, selected = chosen == strategy, enabled) { onChoose(strategy) }

                choice(
                    if (local.isDeleted) R.string.sync_choose_delete else R.string.sync_choose_local,
                    ConflictStrategy.KEEP_LOCAL
                )
                choice(
                    if (remote.isDeleted) R.string.sync_choose_delete else R.string.sync_choose_remote,
                    ConflictStrategy.KEEP_REMOTE
                )
                if (!oneDeleted) choice(R.string.sync_choose_both, ConflictStrategy.KEEP_BOTH)
            }
        }
    }
}

@Composable
private fun Choice(label: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(modifier = Modifier.width(12.dp))
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Version(
    title: Int,
    deletedTitle: Int,
    type: EntryType,
    item: VaultItem,
    newest: Boolean,
    fields: List<EntryField>,
    secretsVisible: Boolean
) {
    Text(
        text = stringResource(if (item.isDeleted) deletedTitle else title),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
    dateText(changedAt(item))?.let { date ->
        Text(
            text = if (newest) stringResource(R.string.sync_version_newest, date) else date,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (item.isDeleted) return
    fields.forEach { field ->
        val text = if (field.isSecret) "" else remember { type.text(item, field) }
        val value = when {
            field == EntryField.PRIVATE_KEY -> stringResource(R.string.sync_private_key_hidden)
            field.isSecret -> if (secretsVisible) remember { revealed(type, item) } else MASK
            field == EntryField.FAVORITE -> stringResource(
                if (text.isNotEmpty()) R.string.sync_value_yes else R.string.sync_value_no
            )
            else -> text.ifEmpty { stringResource(R.string.sync_value_empty) }
        }
        Column {
            Text(
                text = stringResource(fieldLabel(field)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = if (field.isSecret || field in EXACT) SecretTextStyle.copy(fontSize = 16.sp, lineHeight = 22.sp)
                    else MaterialTheme.typography.bodyLarge
            )
        }
    }
}

private fun revealed(type: EntryType, item: VaultItem): String {
    val secret = type.copySecret(item) ?: return ""
    return String(secret).also { SecureWiper.wipe(secret) }
}

private fun typeLabel(type: EntryType): Int = when (type) {
    EntryType.PASSWORD -> R.string.sync_type_password
    EntryType.APP -> R.string.sync_type_app
    EntryType.SSH_KEY -> R.string.sync_type_ssh_key
}

/** Champs où un caractère pris pour un autre compte. */
private val EXACT = setOf(EntryField.USERNAME, EntryField.EMAIL, EntryField.FINGERPRINT, EntryField.PUBLIC_KEY)

internal fun changedAt(item: VaultItem): String? = if (item.isDeleted) item.deletedAt ?: item.updatedAt else item.updatedAt

/** La version modifiée ou supprimée en dernier ; `null` si une date manque ou si elles sont égales. */
internal fun newestOf(local: VaultItem, remote: VaultItem): VaultItem? {
    val here = timestampMillis(changedAt(local)) ?: return null
    val there = timestampMillis(changedAt(remote)) ?: return null
    return when {
        here > there -> local
        there > here -> remote
        else -> null
    }
}
