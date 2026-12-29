package com.passwordmanager.android.ui.vault

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.theme.appColors
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.android.ui.theme.strengthTextColor
import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength
import com.passwordmanager.sync.EntryType

/**
 * Une entrée. Appui : la fiche ; appui long : la sélection. TalkBack propose aussi la sélection, la
 * copie et le favori dans son menu d'actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultRowItem(
    row: VaultRow,
    favicon: Bitmap?,
    copied: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onSelect: () -> Unit,
    onCopy: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val copyText = stringResource(copyLabel(row.type))
    val selectText = stringResource(R.string.vault_select)
    val favoriteText = stringResource(if (row.favorite) R.string.favorite_remove else R.string.favorite_add)
    fun action(label: String, run: () -> Unit) = CustomAccessibilityAction(label) { run(); true }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
            )
            .combinedClickable(
                onClickLabel = stringResource(if (selecting) R.string.vault_select else R.string.vault_open),
                onLongClickLabel = selectText,
                onLongClick = onSelect,
                onClick = onClick
            )
            .semantics {
                if (selecting) this.selected = selected
                customActions = buildList {
                    if (row.hasSecret) add(action(copyText, onCopy))
                    add(action(favoriteText, onToggleFavorite))
                    if (!selecting) add(action(selectText, onSelect))
                }
            }
            .heightIn(min = 68.dp)
            .padding(start = MaterialTheme.spacing.screenEdge, end = MaterialTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)
    ) {
        Avatar(row, favicon, selecting, selected)
        Column(modifier = Modifier.weight(1f).padding(vertical = MaterialTheme.spacing.sm)) {
            Text(
                row.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = row.subtitle.ifBlank {
                if (row.type == EntryType.APP && row.hasSecret) stringResource(R.string.vault_pin_saved) else ""
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (row.weak) {
            Text(
                stringResource(R.string.strength_weak),
                style = MaterialTheme.typography.labelMedium,
                color = strengthTextColor(Strength.WEAK)
            )
        }
        if (row.favorite) {
            Icon(
                Icons.Default.Star,
                contentDescription = stringResource(R.string.vault_is_favorite),
                tint = MaterialTheme.appColors.favorite,
                modifier = Modifier.size(20.dp)
            )
        }
        if (!selecting) {
            IconButton(onClick = onCopy, enabled = row.hasSecret) {
                Icon(
                    if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                    // Le titre aussi : hors de la ligne, « copier » ne dit pas quoi.
                    contentDescription = if (copied) stringResource(R.string.entry_copied) else "$copyText, ${row.title}",
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/** Décor : le titre à côté dit déjà tout. */
@Composable
private fun Avatar(row: VaultRow, favicon: Bitmap?, selecting: Boolean, selected: Boolean) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center
    ) {
        val tint = MaterialTheme.colorScheme.onSurfaceVariant
        when {
            selecting -> Icon(
                if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else tint
            )
            favicon != null -> Image(favicon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(28.dp))
            row.type == EntryType.APP -> Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = tint)
            else -> Text(
                row.title.trim().take(1).uppercase().ifEmpty { "?" },
                style = MaterialTheme.typography.titleMedium,
                color = tint
            )
        }
    }
}
