package com.passwordmanager.android.ui.vault

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import com.passwordmanager.android.R
import com.passwordmanager.sync.EntryEdit

/**
 * [change] : ce que la synchro a fait de l'entrée pendant qu'elle était ouverte en modification.
 * Demandé à l'enregistrement. Fermer revient à la saisie, sans rien enregistrer.
 */
@Composable
fun ReceivedChangeDialog(
    change: EntryEdit.Change,
    onKeepMine: () -> Unit,
    onKeepBoth: () -> Unit,
    onUseReceived: () -> Unit,
    onDismiss: () -> Unit
) {
    val deleted = change == EntryEdit.Change.DELETED
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_received_title)) },
        text = {
            Text(stringResource(if (deleted) R.string.edit_received_deleted else R.string.edit_received_modified))
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (deleted) {
                    TextButton(onClick = onKeepBoth) { Text(stringResource(R.string.edit_received_recreate)) }
                    TextButton(onClick = onUseReceived) { Text(stringResource(R.string.edit_received_discard)) }
                } else {
                    TextButton(onClick = onKeepMine) { Text(stringResource(R.string.edit_received_mine)) }
                    TextButton(onClick = onKeepBoth) { Text(stringResource(R.string.edit_received_both)) }
                    TextButton(onClick = onUseReceived) { Text(stringResource(R.string.edit_received_theirs)) }
                }
            }
        }
    )
}
