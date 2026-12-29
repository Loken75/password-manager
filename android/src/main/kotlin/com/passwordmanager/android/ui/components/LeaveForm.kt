package com.passwordmanager.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.passwordmanager.android.R

/**
 * Sortie d'un écran de saisie : demande avant de perdre ce qui a été tapé ([edited]). Le retour du
 * système passe par ici ; la flèche appelle la fonction renvoyée.
 */
@Composable
fun rememberLeaveForm(edited: Boolean, onLeave: () -> Unit): () -> Unit {
    var asking by rememberSaveable { mutableStateOf(false) }
    val leave = { if (edited) asking = true else onLeave() }
    BackHandler(enabled = edited, onBack = leave)
    if (asking) {
        ConfirmDialog(
            title = stringResource(R.string.edit_discard_title),
            message = stringResource(R.string.edit_discard_message),
            confirmText = stringResource(R.string.edit_discard_confirm),
            dismissText = stringResource(R.string.edit_discard_keep),
            onConfirm = {
                asking = false
                onLeave()
            },
            onDismiss = { asking = false }
        )
    }
    return leave
}
