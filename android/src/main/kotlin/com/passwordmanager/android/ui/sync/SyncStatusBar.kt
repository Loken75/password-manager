package com.passwordmanager.android.ui.sync

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passwordmanager.android.R
import com.passwordmanager.android.sync.SyncInfo
import com.passwordmanager.sync.SyncState

/**
 * État de la synchro sous les listes. Discret : TalkBack le lit quand on s'y pose, mais ne
 * l'annonce pas à chaque synchro automatique.
 */
@Composable
fun SyncStatusBar(info: SyncInfo, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = if (info.needsAttention) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clickable(
                    onClickLabel = stringResource(R.string.sync_details), role = Role.Button, onClick = onClick
                )
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp)
        ) {
            Icon(
                imageVector = when {
                    info.needsAttention -> Icons.Default.Warning
                    info.state == SyncState.UP_TO_DATE -> Icons.Default.Check
                    else -> Icons.Default.Sync
                },
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = statusLine(info),
                style = MaterialTheme.typography.bodySmall,
                color = color,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun statusTitle(info: SyncInfo): String =
    if (info.conflictCount > 0 && info.state != SyncState.RUNNING) {
        val conflicts = pluralStringResource(R.plurals.sync_conflict_count, info.conflictCount, info.conflictCount)
        if (info.state == SyncState.CONFLICTS) conflicts
        else "${stringResource(stateLabel(info.state))} · $conflicts"
    } else {
        stringResource(stateLabel(info.state))
    }

@Composable
fun lastSyncText(info: SyncInfo): String? =
    if (info.lastSuccessMillis <= 0) null else stringResource(
        R.string.sync_last_success,
        DateUtils.formatDateTime(
            LocalContext.current, info.lastSuccessMillis, DateUtils.FORMAT_SHOW_TIME
        )
    )

@Composable
private fun statusLine(info: SyncInfo): String {
    val title = if (info.passwordChangePending) stringResource(R.string.sync_state_password)
        else statusTitle(info)
    return listOfNotNull(title, lastSyncText(info)).joinToString(" · ")
}
