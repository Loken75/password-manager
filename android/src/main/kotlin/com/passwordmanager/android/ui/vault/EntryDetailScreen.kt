package com.passwordmanager.android.ui.vault

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.data.copySecret
import com.passwordmanager.android.ui.components.BottomActions
import com.passwordmanager.android.ui.components.ConfirmDialog
import com.passwordmanager.android.ui.components.ScreenTopBar
import com.passwordmanager.android.ui.components.SectionCard
import com.passwordmanager.android.ui.components.StrengthBar
import com.passwordmanager.android.ui.components.dateText
import com.passwordmanager.android.ui.components.rememberCopyFeedback
import com.passwordmanager.android.ui.components.rememberSecretReveal
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.theme.SecretTextStyle
import com.passwordmanager.android.ui.theme.appColors
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.sync.EntryField
import com.passwordmanager.sync.EntryType

/** Fiche d'un mot de passe ou d'une application. */
@Composable
fun EntryDetailScreen(
    entryId: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDeleted: () -> Unit,
    onDuplicated: (String) -> Unit,
    viewModel: EntryDetailViewModel = hiltViewModel()
) {
    LaunchedEffect(entryId) { viewModel.loadEntry(entryId) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val copyPrefix = stringResource(R.string.menu_duplicate_prefix)

    EntryDetailContent(
        entry = state.entry,
        readSecret = viewModel::readSecret,
        onBack = onBack,
        onEdit = onEdit,
        onToggleFavorite = { viewModel.toggleFavorite(entryId) },
        onDuplicate = { viewModel.duplicateEntry(entryId, copyPrefix)?.let(onDuplicated) },
        onDelete = { if (viewModel.deleteEntry(entryId)) onDeleted() },
        onCopy = context::copySecret,
        // Aucun navigateur installé : rien à ouvrir.
        onOpenSite = { address -> runCatching { uriHandler.openUri(address) } }
    )
}

@Composable
fun EntryDetailContent(
    entry: EntryDetails?,
    readSecret: () -> String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onCopy: (String) -> Unit,
    onOpenSite: (String) -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val copied = rememberCopyFeedback<EntryField>()
    fun copy(field: EntryField, text: String) {
        onCopy(text)
        copied.show(field)
    }

    Scaffold(
        topBar = {
            ScreenTopBar(entry?.title.orEmpty(), onBack) {
                if (entry != null) {
                    DetailActions(entry, onToggleFavorite, onEdit, onDuplicate, onOpenSite) { confirmDelete = true }
                }
            }
        },
        bottomBar = {
            if (entry != null) CopyButtons(entry, copied.what, readSecret, ::copy)
        }
    ) { padding ->
        if (entry == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding))
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .screenPadding(padding)
                .verticalScroll(rememberScrollState())
                .padding(MaterialTheme.spacing.screenEdge),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)
        ) {
            SectionCard {
                SecretField(entry, readSecret)
                if (entry.username.isNotBlank()) {
                    HorizontalDivider()
                    Field(R.string.entry_username, entry.username, copied.what == EntryField.USERNAME, SecretTextStyle) {
                        copy(EntryField.USERNAME, entry.username)
                    }
                }
            }
            OtherFields(entry, copied.what, ::copy, onOpenSite)
            Dates(entry)
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.vault_delete_entry),
            message = stringResource(R.string.vault_delete_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
private fun DetailActions(
    entry: EntryDetails,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onOpenSite: (String) -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val address = webAddress(entry.url)

    FavoriteButton(entry.favorite, onToggleFavorite)
    IconButton(onClick = onEdit) {
        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.vault_edit_entry))
    }
    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.vault_menu))
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            fun close(action: () -> Unit) {
                menuOpen = false
                action()
            }
            if (address != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.entry_open_site)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                    onClick = { close { onOpenSite(address) } }
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_duplicate)) },
                leadingIcon = { Icon(Icons.Default.FileCopy, contentDescription = null) },
                onClick = { close(onDuplicate) }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.vault_delete_entry), color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = { close(onDelete) }
            )
        }
    }
}

@Composable
fun FavoriteButton(favorite: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            imageVector = if (favorite) Icons.Default.Star else Icons.Default.StarBorder,
            contentDescription = stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add),
            tint = if (favorite) MaterialTheme.appColors.favorite else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Les deux gestes les plus fréquents, sous le pouce : le secret, puis de quoi s'identifier. */
@Composable
private fun CopyButtons(
    entry: EntryDetails,
    copied: EntryField?,
    readSecret: () -> String,
    onCopy: (EntryField, String) -> Unit
) {
    val secretField = secretFieldOf(entry.type)
    BottomActions {
        Button(
            onClick = { onCopy(secretField, readSecret()) },
            enabled = entry.hasSecret,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            CopyLabel(copyLabel(entry.type), copied == secretField)
        }
        val login = when {
            entry.username.isNotBlank() -> Triple(EntryField.USERNAME, R.string.entry_copy_username, entry.username)
            entry.email.isNotBlank() -> Triple(EntryField.EMAIL, R.string.entry_copy_email, entry.email)
            else -> null
        }
        if (login != null) {
            val (field, label, text) = login
            FilledTonalButton(
                onClick = { onCopy(field, text) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                CopyLabel(label, copied == field)
            }
        }
    }
}

@Composable
private fun CopyLabel(label: Int, copied: Boolean) {
    Icon(
        if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
        contentDescription = null,
        modifier = Modifier.size(20.dp)
    )
    Spacer(modifier = Modifier.width(MaterialTheme.spacing.sm))
    Text(stringResource(if (copied) R.string.entry_copied else label))
}

fun secretFieldOf(type: EntryType): EntryField = if (type == EntryType.APP) EntryField.PIN else EntryField.PASSWORD

fun copyLabel(type: EntryType): Int =
    if (type == EntryType.APP) R.string.entry_copy_pin else R.string.entry_copy_password

@Composable
private fun SecretField(entry: EntryDetails, readSecret: () -> String) {
    val reveal = rememberSecretReveal(entry.id)
    val label = stringResource(if (entry.type == EntryType.APP) R.string.entry_pin else R.string.entry_password)
    Column(modifier = Modifier.padding(MaterialTheme.spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                FieldLabel(label)
                Text(
                    text = when {
                        !entry.hasSecret -> stringResource(R.string.sync_value_empty)
                        // Relu si l'entrée change ; oublié dès que le champ est masqué.
                        reveal.visible -> remember(entry) { readSecret() }
                        else -> MASK
                    },
                    style = SecretTextStyle.copy(
                        fontSize = MaterialTheme.typography.titleLarge.fontSize,
                        lineHeight = MaterialTheme.typography.titleLarge.lineHeight
                    ),
                    // Masqué : le nom du champ et le bouton suffisent, sans lire dix points.
                    modifier = if (entry.hasSecret && !reveal.visible) Modifier.clearAndSetSemantics {} else Modifier
                )
            }
            if (entry.hasSecret) {
                IconButton(onClick = reveal::toggle) {
                    Icon(
                        if (reveal.visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = stringResource(
                            if (reveal.visible) R.string.field_hide else R.string.field_show, label
                        )
                    )
                }
            }
        }
        if (entry.strength != null) {
            StrengthBar(entry.strength, entry.score, modifier = Modifier.padding(top = MaterialTheme.spacing.sm))
        }
    }
}

@Composable
private fun OtherFields(
    entry: EntryDetails,
    copied: EntryField?,
    onCopy: (EntryField, String) -> Unit,
    onOpenSite: (String) -> Unit
) {
    val labels = (listOf(entry.category) + entry.tags).filter { it.isNotBlank() }
    if (entry.email.isBlank() && entry.url.isBlank() && entry.notes.isBlank() && labels.isEmpty()) return
    val address = webAddress(entry.url)
    SectionCard {
        if (entry.email.isNotBlank()) {
            Field(R.string.entry_email, entry.email, copied == EntryField.EMAIL, SecretTextStyle) {
                onCopy(EntryField.EMAIL, entry.email)
            }
        }
        if (entry.url.isNotBlank()) {
            Field(
                R.string.entry_url, entry.url, copied == EntryField.URL,
                onOpen = address?.let { { onOpenSite(it) } }
            ) { onCopy(EntryField.URL, entry.url) }
        }
        if (labels.isNotEmpty()) Field(R.string.entry_category_tags, labels.joinToString(" · "))
        if (entry.notes.isNotBlank()) {
            Field(R.string.entry_notes, entry.notes, copied == EntryField.NOTES) {
                onCopy(EntryField.NOTES, entry.notes)
            }
        }
    }
}

@Composable
private fun Field(
    label: Int,
    value: String,
    copied: Boolean = false,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    onOpen: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null
) {
    val name = stringResource(label)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .padding(start = MaterialTheme.spacing.lg, end = MaterialTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val open = if (onOpen == null) Modifier else Modifier.heightIn(min = 48.dp).clickable(
            onClickLabel = stringResource(R.string.entry_open_site), role = Role.Button, onClick = onOpen
        )
        Column(modifier = Modifier.weight(1f).then(open).padding(vertical = MaterialTheme.spacing.sm)) {
            FieldLabel(name)
            Text(
                value,
                style = style,
                color = if (onOpen == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary
            )
        }
        if (onCopy != null) {
            IconButton(onClick = onCopy) {
                Icon(
                    if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                    contentDescription = stringResource(if (copied) R.string.entry_copied else R.string.field_copy, name),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Dates(entry: EntryDetails) {
    val lines = listOfNotNull(
        dateText(entry.createdAt)?.let { stringResource(R.string.entry_created_at, it) },
        dateText(entry.updatedAt)?.let { stringResource(R.string.entry_updated_at, it) }
    )
    Column(modifier = Modifier.padding(horizontal = MaterialTheme.spacing.lg)) {
        lines.forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

const val MASK = "••••••••••"
