package com.passwordmanager.android.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.components.LabelRow
import com.passwordmanager.android.ui.components.ScreenTopBar
import com.passwordmanager.android.ui.components.SectionCard
import com.passwordmanager.android.ui.components.SectionTitle
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.sync.HostKeyDialog
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.config.StorageMode
import com.passwordmanager.sync.RemoteException

/** Où synchroniser : serveur, clé SSH et dossier. */
@Composable
fun ServerSettingsScreen(
    onBack: () -> Unit,
    onManageSshKeys: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    // Au retour des clés SSH.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshSshKeys()
        onPauseOrDispose { }
    }

    // Les réglages s'appliquent en quittant l'écran : ni à chaque frappe, ni quand l'appli passe en
    // arrière-plan ou que l'activité est recréée, la saisie pouvant alors être en cours.
    DisposableEffect(Unit) {
        onDispose {
            val visible = (context as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED)
            if (visible == true) viewModel.applySyncSettings()
        }
    }

    val connectionText = state.connectionTestResult?.let { stringResource(connectionLabel(it)) }
    LaunchedEffect(connectionText) {
        if (connectionText != null) {
            snackbar.showSnackbar(connectionText)
            viewModel.clearConnectionTestResult()
        }
    }
    // Première connexion, ou clé d'hôte changée.
    state.hostKeyPrompt?.let {
        HostKeyDialog(it, onApprove = viewModel::confirmHostKey, onDismiss = viewModel::dismissHostKeyPrompt)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { ScreenTopBar(stringResource(R.string.settings_server), onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .screenPadding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MaterialTheme.spacing.screenEdge)
                .padding(bottom = MaterialTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)
        ) {
            SectionCard(Modifier.selectableGroup()) {
                RadioRow(R.string.settings_local_only, state.storageMode == StorageMode.LOCAL) {
                    viewModel.setStorageMode(StorageMode.LOCAL)
                }
                RadioRow(R.string.settings_remote_server, state.storageMode == StorageMode.REMOTE) {
                    viewModel.setStorageMode(StorageMode.REMOTE)
                }
            }
            if (state.storageMode == StorageMode.REMOTE) ServerFields(state, viewModel, onManageSshKeys)
        }
    }
}

@Composable
private fun ServerFields(state: SettingsUiState, viewModel: SettingsViewModel, onManageSshKeys: () -> Unit) {
    Field(state.sftpHost, viewModel::setSftpHost, R.string.settings_sftp_host, keyboard = KeyboardType.Uri)
    Field(state.sftpPort, viewModel::setSftpPort, R.string.settings_sftp_port, keyboard = KeyboardType.Number)
    Field(
        state.sftpUser, viewModel::setSftpUser, R.string.settings_sftp_user,
        hint = R.string.settings_sftp_user_hint, keyboard = KeyboardType.Ascii
    )
    Field(
        state.sftpRemotePath, viewModel::setSftpRemotePath, R.string.settings_sftp_remote_path,
        hint = R.string.settings_sftp_remote_path_hint, keyboard = KeyboardType.Uri, last = true
    )

    SectionTitle(stringResource(R.string.settings_sftp_key))
    SectionCard(Modifier.selectableGroup()) {
        if (state.sshKeys.isEmpty()) LabelRow(stringResource(R.string.ssh_key_none_available))
        state.sshKeys.forEach { key ->
            RadioRow(key.name, key.id == state.selectedSshKeyId) { viewModel.selectSshKey(key.id) }
        }
    }
    OutlinedButton(onClick = onManageSshKeys, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.ssh_key_manage))
    }
    FilledTonalButton(
        onClick = viewModel::testConnection,
        enabled = !state.connectionTesting,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    ) {
        Text(stringResource(R.string.settings_test_connection))
    }
    if (state.connectionTesting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    @StringRes hint: Int? = null,
    keyboard: KeyboardType,
    last: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        supportingText = hint?.let { { Text(stringResource(it)) } },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = keyboard,
            imeAction = if (last) ImeAction.Done else ImeAction.Next
        )
    )
}

@Composable
private fun RadioRow(@StringRes label: Int, selected: Boolean, onClick: () -> Unit) =
    RadioRow(stringResource(label), selected, onClick)

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) = LabelRow(
    label = label,
    modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
    leading = { RadioButton(selected = selected, onClick = null) }
)

@StringRes
internal fun connectionLabel(result: ConnectionResult): Int = when (result) {
    ConnectionResult.Success -> R.string.settings_connection_ok
    ConnectionResult.Incomplete -> R.string.sync_cause_disabled
    is ConnectionResult.Failed -> when (result.kind) {
        RemoteException.Kind.AUTHENTICATION -> R.string.sync_cause_authentication
        RemoteException.Kind.KEY_MISSING -> R.string.sync_cause_key_missing
        RemoteException.Kind.OFFLINE -> R.string.sync_cause_network
        RemoteException.Kind.HOST_KEY -> R.string.sync_cause_host_key
        RemoteException.Kind.NOT_FOUND -> R.string.sync_cause_path_missing
        RemoteException.Kind.ACCESS_DENIED -> R.string.sync_cause_access_denied
        RemoteException.Kind.UNSUPPORTED -> R.string.settings_connection_unsupported
        else -> R.string.settings_connection_fail
    }
}
