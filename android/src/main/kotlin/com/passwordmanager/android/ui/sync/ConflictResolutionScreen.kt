package com.passwordmanager.android.ui.sync

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.passwordmanager.android.R
import com.passwordmanager.sync.ConflictStrategy
import com.passwordmanager.sync.EntryField
import com.passwordmanager.sync.EntryType
import com.passwordmanager.sync.SyncConflict
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.VaultItem

/**
 * Entrées changées des deux côtés. Chaque choix s'applique aussitôt ; quitter reporte les autres,
 * dont les deux versions restent conservées.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictResolutionScreen(
    conflicts: List<SyncConflict>,
    changed: Boolean,
    enabled: Boolean,
    onResolve: (SyncConflict, ConflictStrategy) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sync_conflicts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.sync_later)
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
            items(conflicts, key = { "${it.type}/${it.entryId}" }) { conflict ->
                // Relu : les copies précédentes ont été effacées, ne rien garder d'elles.
                key(conflict) { ConflictCard(conflict, enabled) { onResolve(conflict, it) } }
            }
        }
    }
}

@Composable
private fun ConflictCard(conflict: SyncConflict, enabled: Boolean, onChoose: (ConflictStrategy) -> Unit) {
    val local = conflict.local
    val remote = conflict.remote
    val oneDeleted = local.isDeleted || remote.isDeleted
    val fields = remember { conflict.differingFields }
    var secretsVisible by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = (if (local.isDeleted) remote.title else local.title).orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = stringResource(typeLabel(conflict.type)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Une clé privée ne s'affiche jamais : son empreinte suffit à la reconnaître.
                if (fields.any { it == EntryField.PASSWORD || it == EntryField.PIN }) {
                    IconButton(onClick = { secretsVisible = !secretsVisible }) {
                        Icon(
                            if (secretsVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(
                                if (secretsVisible) R.string.sync_secrets_hide else R.string.sync_secrets_show
                            )
                        )
                    }
                }
            }

            Version(R.string.sync_version_local, R.string.sync_deleted_local, conflict.type, local, fields, secretsVisible)
            HorizontalDivider()
            Version(R.string.sync_version_remote, R.string.sync_deleted_remote, conflict.type, remote, fields, secretsVisible)

            Choice(
                if (local.isDeleted) R.string.sync_choose_delete else R.string.sync_choose_local, enabled
            ) { onChoose(ConflictStrategy.KEEP_LOCAL) }
            Choice(
                if (remote.isDeleted) R.string.sync_choose_delete else R.string.sync_choose_remote, enabled
            ) { onChoose(ConflictStrategy.KEEP_REMOTE) }
            if (!oneDeleted) {
                Choice(R.string.sync_choose_both, enabled) { onChoose(ConflictStrategy.KEEP_BOTH) }
            }
        }
    }
}

@Composable
private fun Choice(label: Int, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(label))
    }
}

@Composable
private fun Version(
    title: Int,
    deletedTitle: Int,
    type: EntryType,
    item: VaultItem,
    fields: List<EntryField>,
    secretsVisible: Boolean
) {
    Text(
        text = stringResource(if (item.isDeleted) deletedTitle else title),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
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
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(text = value, style = MaterialTheme.typography.bodyMedium)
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

private const val MASK = "••••••••"
