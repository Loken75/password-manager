package com.passwordmanager.android.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.sync.SyncInfo
import com.passwordmanager.android.ui.components.LabelRow
import com.passwordmanager.android.ui.components.PasswordField
import com.passwordmanager.android.ui.components.ScreenTopBar
import com.passwordmanager.android.ui.components.SectionCard
import com.passwordmanager.android.ui.components.SectionTitle
import com.passwordmanager.android.ui.components.SwitchRow
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.sync.lastSyncText
import com.passwordmanager.android.ui.sync.syncTitle
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.android.ui.transfer.Transfer
import com.passwordmanager.android.ui.transfer.TransferDialogs
import com.passwordmanager.config.StorageMode
import com.passwordmanager.config.ThemeMode

/** Ce que les réglages peuvent faire, pour les montrer sans ViewModel dans un test. */
class SettingsActions(
    val setTheme: (ThemeMode) -> Unit = {},
    val setLanguage: (String) -> Unit = {},
    val setAutoLock: (Int) -> Unit = {},
    val setClipboardClear: (Int) -> Unit = {},
    val setFavicons: (Boolean) -> Unit = {},
    val setBiometric: (Boolean) -> Unit = {},
    val changeMasterPassword: () -> Unit = {},
    val syncDetails: () -> Unit = {},
    val server: () -> Unit = {},
    val sshKeys: () -> Unit = {},
    val autofill: () -> Unit = {},
    val categories: () -> Unit = {},
    val import: () -> Unit = {},
    val export: () -> Unit = {}
)

@Composable
fun SettingsScreen(
    sync: SyncInfo?,
    onSyncDetails: () -> Unit,
    onChangeMasterPassword: () -> Unit,
    onServer: () -> Unit,
    onManageCategories: () -> Unit,
    onManageSshKeys: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var transfer by rememberSaveable { mutableStateOf<Transfer?>(null) }

    // Le serveur se règle sur un autre écran.
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    SettingsContent(
        state = state,
        sync = sync,
        snackbar = snackbar,
        actions = SettingsActions(
            setTheme = viewModel::setTheme,
            setLanguage = viewModel::setLanguage,
            setAutoLock = viewModel::setAutoLockMinutes,
            setClipboardClear = viewModel::setClipboardClearSeconds,
            setFavicons = viewModel::setFaviconsEnabled,
            // L'activer demande d'abord le mot de passe maître.
            setBiometric = { if (it) viewModel.showBiometricPasswordPrompt() else viewModel.disableBiometric() },
            changeMasterPassword = onChangeMasterPassword,
            syncDetails = onSyncDetails,
            server = onServer,
            sshKeys = onManageSshKeys,
            autofill = { openAutofillSettings(context) },
            categories = onManageCategories,
            import = { transfer = Transfer.IMPORT },
            export = { transfer = Transfer.EXPORT }
        )
    )
    TransferDialogs(open = transfer, onClose = { transfer = null }, snackbar = snackbar)
    if (state.showBiometricPasswordDialog) {
        BiometricDialog(
            state,
            onChange = viewModel::updateBiometricPasswordInput,
            onConfirm = { viewModel.confirmBiometricPassword(context as FragmentActivity) },
            onDismiss = viewModel::dismissBiometricPasswordPrompt
        )
    }
}

private fun openAutofillSettings(context: Context) {
    val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).setData(Uri.parse("package:${context.packageName}"))
    try {
        context.startActivity(intent)
    } catch (_: android.content.ActivityNotFoundException) {
        // Pas de remplissage automatique sur cet appareil.
    }
}

@Composable
fun SettingsContent(
    state: SettingsUiState,
    sync: SyncInfo?,
    actions: SettingsActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { ScreenTopBar(stringResource(R.string.nav_settings)) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .screenPadding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MaterialTheme.spacing.screenEdge)
                .padding(bottom = MaterialTheme.spacing.xl)
        ) {
            Group(R.string.settings_security) {
                if (state.biometricAvailable) {
                    SwitchRow(stringResource(R.string.settings_biometric), state.biometricEnabled, actions.setBiometric)
                    HorizontalDivider()
                }
                LinkRow(stringResource(R.string.settings_change_master), onClick = actions.changeMasterPassword)
                HorizontalDivider()
                ChoiceRow(
                    label = stringResource(R.string.settings_auto_lock),
                    choices = withCurrent(AUTO_LOCK_CHOICES, state.autoLockMinutes),
                    selected = state.autoLockMinutes,
                    text = { stringResource(R.string.duration_minutes, it) },
                    onSelect = actions.setAutoLock
                )
                HorizontalDivider()
                ChoiceRow(
                    label = stringResource(R.string.settings_clipboard_clear),
                    choices = withCurrent(CLIPBOARD_CHOICES, state.clipboardClearSeconds),
                    selected = state.clipboardClearSeconds,
                    text = { stringResource(R.string.duration_seconds, it) },
                    onSelect = actions.setClipboardClear
                )
            }
            Group(R.string.settings_sync) {
                if (sync != null) {
                    LinkRow(syncTitle(sync), lastSyncText(sync), actions.syncDetails)
                    HorizontalDivider()
                }
                LinkRow(
                    stringResource(R.string.settings_server),
                    when {
                        state.storageMode == StorageMode.LOCAL -> stringResource(R.string.settings_local_only)
                        state.sftpHost.isBlank() -> stringResource(R.string.sync_state_disabled)
                        else -> state.sftpHost
                    },
                    actions.server
                )
                HorizontalDivider()
                LinkRow(stringResource(R.string.ssh_key_management_title), onClick = actions.sshKeys)
            }
            Group(R.string.settings_appearance) {
                ChoiceRow(
                    label = stringResource(R.string.settings_theme),
                    choices = ThemeMode.entries,
                    selected = state.themeMode,
                    text = { stringResource(themeLabel(it)) },
                    onSelect = actions.setTheme
                )
                HorizontalDivider()
                ChoiceRow(
                    label = stringResource(R.string.settings_language),
                    choices = listOf("fr", "en"),
                    selected = state.language,
                    text = { if (it == "fr") "Français" else "English" },
                    onSelect = actions.setLanguage
                )
                HorizontalDivider()
                SwitchRow(
                    stringResource(R.string.settings_favicons), state.faviconsEnabled, actions.setFavicons,
                    stringResource(R.string.settings_favicons_hint)
                )
            }
            Group(R.string.nav_vault) {
                LinkRow(stringResource(R.string.settings_autofill), onClick = actions.autofill)
                HorizontalDivider()
                LinkRow(stringResource(R.string.settings_manage_categories), onClick = actions.categories)
                HorizontalDivider()
                LinkRow(stringResource(R.string.menu_import), stringResource(R.string.settings_import_hint), actions.import)
                HorizontalDivider()
                LinkRow(stringResource(R.string.menu_export), stringResource(R.string.settings_export_hint), actions.export)
            }
        }
    }
}

@Composable
private fun Group(title: Int, content: @Composable () -> Unit) {
    SectionTitle(stringResource(title), Modifier.padding(top = MaterialTheme.spacing.md))
    SectionCard { content() }
}

@Composable
private fun LinkRow(label: String, supporting: String? = null, onClick: () -> Unit) {
    LabelRow(
        label = label,
        supporting = supporting,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(
    label: String,
    choices: List<T>,
    selected: T,
    text: @Composable (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = MaterialTheme.spacing.lg, vertical = MaterialTheme.spacing.sm)
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
            choices.forEach { choice ->
                FilterChip(
                    selected = choice == selected,
                    onClick = { onSelect(choice) },
                    label = { Text(text(choice)) }
                )
            }
        }
    }
}

private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

private val AUTO_LOCK_CHOICES = listOf(1, 5, 15, 30, 60)
private val CLIPBOARD_CHOICES = listOf(10, 30, 60, 120)

/** Une durée réglée autrement auparavant reste visible, à sa place dans l'ordre. */
internal fun withCurrent(choices: List<Int>, current: Int): List<Int> = (choices + current).distinct().sorted()

@Composable
private fun BiometricDialog(
    state: SettingsUiState,
    onChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val error = state.biometricPasswordError?.let {
        if (it == "error_invalid_password") stringResource(R.string.error_invalid_password) else it
    }
    val ready = !state.biometricPasswordLoading && state.biometricPasswordInput.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.biometric_enroll_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.lg)
            ) {
                Text(stringResource(R.string.biometric_enroll_message), style = MaterialTheme.typography.bodyMedium)
                PasswordField(
                    value = state.biometricPasswordInput,
                    onValueChange = onChange,
                    label = stringResource(R.string.login_password),
                    modifier = Modifier.fillMaxWidth(),
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    onDone = { if (ready) onConfirm() }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = ready) {
                if (state.biometricPasswordLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.biometric_enable))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}
