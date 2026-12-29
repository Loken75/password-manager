package com.passwordmanager.android.ui.sync

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passwordmanager.android.R
import com.passwordmanager.android.sync.SyncAction
import com.passwordmanager.android.sync.SyncInfo
import com.passwordmanager.android.ui.theme.PillShape
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.sync.SyncState

/**
 * État de la synchro dans la barre de titre, en bouton. TalkBack le lit en entier quand on s'y pose,
 * mais ne l'annonce pas à chaque synchro automatique.
 */
@Composable
fun SyncPill(info: SyncInfo, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val full = listOfNotNull(syncTitle(info), lastSyncText(info), stringResource(R.string.sync_details)).joinToString(". ")
    Surface(
        onClick = onClick,
        shape = PillShape,
        color = if (info.needsAttention) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (info.needsAttention) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.semantics { contentDescription = full }
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)
        ) {
            Icon(syncIcon(info), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                shortSyncTitle(info),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp)
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

fun syncIcon(info: SyncInfo): ImageVector = when {
    info.needsAttention -> Icons.Default.Warning
    info.state == SyncState.UP_TO_DATE -> Icons.Default.Check
    info.state == SyncState.OFFLINE -> Icons.Default.CloudOff
    else -> Icons.Default.Sync
}

@Composable
private fun shortSyncTitle(info: SyncInfo): String = when {
    info.conflictCount > 0 ->
        pluralStringResource(R.plurals.sync_pill_conflicts, info.conflictCount, info.conflictCount)
    info.needsAttention -> stringResource(R.string.sync_pill_attention)
    else -> stringResource(
        when (info.state) {
            SyncState.UP_TO_DATE -> R.string.sync_pill_up_to_date
            SyncState.RUNNING -> R.string.sync_pill_running
            SyncState.OFFLINE -> R.string.sync_state_offline
            SyncState.DISABLED -> R.string.sync_pill_disabled
            else -> R.string.sync_pill_pending
        }
    )
}

/** Ce que le bandeau du coffre propose. [action] `null` : ouvrir les détails, ou rien si c'est juste une information. */
data class SyncNotice(@StringRes val title: Int?, @StringRes val text: Int?, val action: SyncAction?, val urgent: Boolean)

/** Bandeau à montrer au-dessus de la liste, ou `null` si tout va bien. */
fun noticeOf(info: SyncInfo): SyncNotice? = when {
    info.conflictCount > 0 ->
        SyncNotice(null, R.string.sync_notice_conflicts, SyncAction.RESOLVE_CONFLICTS, urgent = true)
    info.passwordChangePending ->
        SyncNotice(R.string.sync_state_password, R.string.sync_action_password, SyncAction.CONFIRM_PASSWORD, urgent = true)
    info.needsAttention ->
        SyncNotice(stateLabel(info.state), R.string.sync_notice_attention, action = null, urgent = true)
    info.state == SyncState.OFFLINE ->
        SyncNotice(R.string.sync_state_offline, R.string.sync_notice_offline, action = null, urgent = false)
    else -> null
}

@Composable
fun SyncBanner(info: SyncInfo, onAction: (SyncAction) -> Unit, onDetails: () -> Unit, modifier: Modifier = Modifier) {
    val notice = noticeOf(info) ?: return
    val title = notice.title?.let { stringResource(it) }
        ?: pluralStringResource(R.plurals.sync_conflict_count, info.conflictCount, info.conflictCount)
    Surface(
        onClick = { notice.action?.let(onAction) ?: onDetails() },
        shape = MaterialTheme.shapes.large,
        color = if (notice.urgent) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (notice.urgent) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp)
                .padding(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)
        ) {
            Icon(syncIcon(info), contentDescription = null)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                notice.text?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** Titre complet, avec le nombre de choix à faire. */
@Composable
fun syncTitle(info: SyncInfo): String = when {
    info.passwordChangePending -> stringResource(R.string.sync_state_password)
    info.conflictCount > 0 && info.state != SyncState.RUNNING -> {
        val conflicts = pluralStringResource(R.plurals.sync_conflict_count, info.conflictCount, info.conflictCount)
        if (info.state == SyncState.CONFLICTS) conflicts
        else "${stringResource(stateLabel(info.state))} · $conflicts"
    }
    else -> stringResource(stateLabel(info.state))
}

@Composable
fun lastSyncText(info: SyncInfo): String? =
    if (info.lastSuccessMillis <= 0) null else stringResource(
        R.string.sync_last_success,
        DateUtils.formatDateTime(LocalContext.current, info.lastSuccessMillis, DateUtils.FORMAT_SHOW_TIME)
    )
