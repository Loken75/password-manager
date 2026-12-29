package com.passwordmanager.android.ui.vault

import com.passwordmanager.android.ui.components.rememberSecretReveal
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import com.passwordmanager.android.R
import com.passwordmanager.android.data.copySecret
import com.passwordmanager.android.ui.components.ConfirmDialog
import com.passwordmanager.android.ui.components.PasswordStrengthBar
import com.passwordmanager.android.ui.theme.appColors
import androidx.compose.ui.platform.LocalUriHandler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryDetailScreen(
    entryId: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDeleted: () -> Unit,
    onDuplicated: ((String) -> Unit)? = null,
    viewModel: EntryDetailViewModel = hiltViewModel()
) {
    LaunchedEffect(entryId) { viewModel.loadEntry(entryId) }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val entry = state.entry
    val reveal = rememberSecretReveal(entryId)
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(entry?.title ?: "") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    // Favorite star toggle
                    if (entry != null) {
                        IconButton(onClick = { viewModel.toggleFavorite(entryId) }) {
                            Icon(
                                imageVector = if (entry.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = stringResource(
                                    if (entry.isFavorite) R.string.favorite_remove else R.string.favorite_add
                                ),
                                tint = if (entry.isFavorite) MaterialTheme.appColors.favorite else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    val dupPrefix = stringResource(R.string.menu_duplicate_prefix)
                    IconButton(onClick = {
                        val dupId = viewModel.duplicateEntry(entryId, dupPrefix)
                        if (dupId != null) onDuplicated?.invoke(dupId)
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.menu_duplicate))
                    }
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.vault_edit_entry))
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.vault_delete_entry))
                    }
                }
            )
        }
    ) { padding ->
        if (entry == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding))
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // ── Section: Information ──
            Text(
                text = stringResource(R.string.detail_section_info),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            // Username
            DetailRow(
                icon = Icons.Default.Person,
                label = stringResource(R.string.entry_username),
                value = entry.username ?: "",
                onCopy = { context.copySecret(entry.username ?: "") }
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Email
            if (!entry.email.isNullOrBlank()) {
                DetailRow(
                    icon = Icons.Default.Email,
                    label = stringResource(R.string.entry_email),
                    value = entry.email,
                    onCopy = { context.copySecret(entry.email) }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            // URL (clickable)
            if (!entry.url.isNullOrBlank()) {
                DetailRow(
                    icon = Icons.Default.Link,
                    label = stringResource(R.string.entry_url),
                    value = entry.url,
                    onCopy = { context.copySecret(entry.url) },
                    onClick = {
                        val url = entry.url
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            uriHandler.openUri(url)
                        }
                    }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Category
            if (!entry.category.isNullOrBlank()) {
                DetailRow(
                    icon = Icons.AutoMirrored.Filled.Label,
                    label = stringResource(R.string.entry_category),
                    value = entry.category
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Tags
            if (!entry.tags.isNullOrEmpty()) {
                DetailRow(
                    icon = Icons.Default.Tag,
                    label = stringResource(R.string.entry_tags),
                    value = entry.tags.joinToString(", ")
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

            // ── Section: Security ──
            Text(
                text = stringResource(R.string.detail_section_security),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            // Password
            DetailRow(
                icon = Icons.Default.Lock,
                label = stringResource(R.string.entry_password),
                value = if (reveal.visible) entry.password?.let { String(it) } ?: ""
                    else "\u2022".repeat(12),
                onCopy = {
                    entry.password?.let { pwd ->
                        val text = String(pwd)
                        context.copySecret(text)
                        // char[] clone from getPassword() is wiped; the String is
                        // unavoidable as Android's ClipData only accepts CharSequence.
                    }
                },
                trailing = {
                    IconButton(onClick = { reveal.toggle() }) {
                        Icon(
                            imageVector = if (reveal.visible) Icons.Default.VisibilityOff
                                else Icons.Default.Visibility,
                            contentDescription = stringResource(
                                if (reveal.visible) R.string.field_hide else R.string.field_show, stringResource(R.string.entry_password)
                            )
                        )
                    }
                }
            )

            entry.password?.let {
                Spacer(modifier = Modifier.height(8.dp))
                PasswordStrengthBar(password = it)
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Notes
            if (!entry.notes.isNullOrBlank()) {
                DetailRow(
                    icon = Icons.AutoMirrored.Filled.Notes,
                    label = stringResource(R.string.entry_notes),
                    value = entry.notes,
                    onCopy = { context.copySecret(entry.notes) }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(12.dp))

            // ── Footer: Timestamps ──
            DetailRow(
                icon = Icons.Default.CalendarToday,
                label = stringResource(R.string.entry_created),
                value = entry.createdAt ?: ""
            )
            Spacer(modifier = Modifier.height(8.dp))
            DetailRow(
                icon = Icons.Default.Update,
                label = stringResource(R.string.entry_updated),
                value = entry.updatedAt ?: ""
            )
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.vault_delete_entry),
            message = stringResource(R.string.vault_delete_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                showDeleteConfirm = false
                if (viewModel.deleteEntry(entryId)) onDeleted()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    icon: ImageVector? = null,
    onCopy: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp, end = 12.dp)
                    .size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (onClick != null) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable { onClick() }
                )
            } else {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        trailing?.invoke()
        if (onCopy != null) {
            IconButton(onClick = onCopy) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = stringResource(R.string.entry_copy),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
