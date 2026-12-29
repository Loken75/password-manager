package com.passwordmanager.android.ui.sync

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.data.HostKeyPrompt
import com.passwordmanager.android.sync.SyncAction
import com.passwordmanager.android.sync.SyncInfo
import com.passwordmanager.android.ui.components.ConfirmDialog
import com.passwordmanager.android.ui.components.PasswordField

/**
 * Dialogues de synchro. À placer après le contenu de l'écran : les conflits le recouvrent en entier,
 * dans la même fenêtre. Dans un `Dialog`, le bas de la page sortait de l'écran sous Android 15 et plus.
 */
@Composable
fun SyncDialogs(viewModel: SyncViewModel) {
    val info by viewModel.info.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val notice = state.notice?.let { stringResource(stateLabel(it)) }
    LaunchedEffect(notice) {
        if (notice != null) {
            Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
            viewModel.noticeShown()
        }
    }

    when (val dialog = state.dialog) {
        null -> Unit
        SyncDialog.Details -> info?.let {
            DetailsDialog(it, state.busy, viewModel::syncNow, viewModel::perform, viewModel::dismiss)
        }
        is SyncDialog.Conflicts -> {
            BackHandler(onBack = viewModel::dismiss)
            ConflictResolutionScreen(
                conflicts = dialog.items,
                choices = dialog.choices,
                changed = dialog.changed,
                enabled = !state.busy,
                onChoose = viewModel::choose,
                onChooseAll = viewModel::chooseAll,
                onApply = viewModel::applyChoices,
                onBack = viewModel::dismiss
            )
        }
        is SyncDialog.Password -> RemotePasswordDialog(
            wrong = dialog.wrong,
            enabled = !state.busy,
            onConfirm = viewModel::confirmPassword,
            onKeepLocal = viewModel::keepLocalPassword,
            onDismiss = viewModel::dismiss
        )
        is SyncDialog.PasswordAdopted -> InfoDialog(
            title = stringResource(R.string.sync_password_title),
            message = stringResource(R.string.sync_password_adopted) +
                if (dialog.biometricDisabled) "\n\n" + stringResource(R.string.sync_password_biometric) else "",
            onDismiss = viewModel::dismiss
        )
        is SyncDialog.HostKey -> HostKeyDialog(dialog.prompt, viewModel::approveHostKey, viewModel::dismiss)
        SyncDialog.RecreateRemote -> ConfirmDialog(
            title = stringResource(R.string.sync_action_recreate),
            message = stringResource(R.string.sync_recreate_message),
            confirmText = stringResource(R.string.sync_recreate_confirm),
            onConfirm = viewModel::recreateRemote,
            onDismiss = viewModel::dismiss
        )
        SyncDialog.Failed -> InfoDialog(
            title = stringResource(R.string.sync_state_error),
            message = stringResource(R.string.sync_action_failed),
            onDismiss = viewModel::dismiss
        )
    }
}

@Composable
private fun InfoDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } }
    )
}

@Composable
private fun DetailsDialog(
    info: SyncInfo,
    busy: Boolean,
    onSyncNow: () -> Unit,
    onAction: (SyncAction) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(statusTitle(info)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                causeText(info.state, info.cause)?.let { Text(stringResource(it)) }
                Text(lastSyncText(info) ?: stringResource(R.string.sync_never))
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                info.actions.forEach { action ->
                    Button(
                        onClick = { onAction(action) }, enabled = !busy, modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(actionLabel(action)))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onSyncNow) { Text(stringResource(R.string.menu_sync_now)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sync_close)) } }
    )
}

@Composable
private fun RemotePasswordDialog(
    wrong: Boolean,
    enabled: Boolean,
    onConfirm: (String) -> Unit,
    onKeepLocal: () -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sync_password_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(stringResource(R.string.sync_password_message))
                if (!enabled) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                PasswordField(
                    value = password,
                    onValueChange = { password = it },
                    label = stringResource(R.string.sync_password_field),
                    modifier = Modifier.fillMaxWidth(),
                    isError = wrong,
                    supportingText = if (wrong) {
                        { Text(stringResource(R.string.sync_password_wrong)) }
                    } else null,
                    onDone = { if (enabled && password.isNotEmpty()) onConfirm(password) }
                )
                Text(stringResource(R.string.sync_password_keep_message))
                OutlinedButton(onClick = onKeepLocal, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.sync_password_keep))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password) }, enabled = enabled && password.isNotEmpty()) {
                Text(stringResource(R.string.sync_password_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sync_later)) } }
    )
}

/** Confirmation de la clé du serveur par son empreinte ; alerte si elle a changé. */
@Composable
fun HostKeyDialog(prompt: HostKeyPrompt, onApprove: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = stringResource(
            if (prompt.changed) R.string.sftp_hostkey_changed_title else R.string.sftp_hostkey_title
        ),
        message = stringResource(
            if (prompt.changed) R.string.sftp_hostkey_changed_message else R.string.sftp_hostkey_message,
            "${prompt.host}:${prompt.port}", prompt.keyType, prompt.fingerprint
        ),
        confirmText = stringResource(
            if (prompt.changed) R.string.sftp_hostkey_trust_changed else R.string.sftp_hostkey_trust
        ),
        onConfirm = onApprove,
        onDismiss = onDismiss
    )
}
