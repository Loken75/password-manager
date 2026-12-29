package com.passwordmanager.android.ui.login

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.*
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.BuildConfig
import com.passwordmanager.android.R
import com.passwordmanager.android.data.WorkspaceManager
import com.passwordmanager.android.ui.components.BottomActions
import com.passwordmanager.android.ui.components.LabelRow
import com.passwordmanager.android.ui.components.PasswordField
import com.passwordmanager.android.ui.components.SectionTitle
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.theme.PillShape
import com.passwordmanager.android.ui.theme.spacing
import com.passwordmanager.android.update.AndroidUpdateManager
import com.passwordmanager.android.update.UpdateResult
import com.passwordmanager.update.UpdateInfo

@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val activity = LocalContext.current as FragmentActivity

    val errorMessage = state.error?.let { key ->
        when (key) {
            "error_invalid_password" -> stringResource(R.string.error_invalid_password)
            "error_empty_password" -> stringResource(R.string.error_empty_password)
            "error_too_many_attempts" -> stringResource(R.string.error_too_many_attempts)
            else -> key
        }
    }

    val biometricErrorMessage = state.biometricError?.let { key ->
        when (key) {
            "biometric_key_invalidated" -> stringResource(R.string.biometric_key_invalidated)
            "biometric_credential_expired" -> stringResource(R.string.biometric_credential_expired)
            "biometric_lockout" -> stringResource(R.string.biometric_lockout)
            else -> key
        }
    }

    // Localized categories for new user creation
    val localizedCategories = listOf(
        stringResource(R.string.category_default_email),
        stringResource(R.string.category_default_banking),
        stringResource(R.string.category_default_social),
        stringResource(R.string.category_default_work),
        stringResource(R.string.category_default_other)
    )

    // Update check state
    val context = LocalContext.current

    // SAF folder picker: persist the grant, then switch the workspace to that tree.
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                viewModel.switchWorkspace(WorkspaceManager.safSpec(uri.toString()))
            } catch (e: SecurityException) {
                // The grant was not persistable — leave the workspace unchanged.
            }
        }
    }

    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }

    // Snackbar for user created success
    val snackbarHostState = remember { SnackbarHostState() }
    val userCreatedMsg = stringResource(R.string.login_user_created)

    LaunchedEffect(state.createSuccess) {
        if (state.createSuccess) {
            snackbarHostState.showSnackbar(userCreatedMsg)
            viewModel.clearCreateSuccess()
        }
    }

    // Auto-trigger biometric login when enabled for user
    LaunchedEffect(state.biometricEnabledForUser, state.selectedUser) {
        if (state.biometricEnabledForUser && state.selectedUser != null) {
            viewModel.loginWithBiometric(activity, onLoginSuccess)
        }
    }

    // Automatically check for updates once when the login screen appears.
    // If one is available, surface the dialog (and keep the top-right icon visible);
    // when up to date or offline we stay silent.
    LaunchedEffect(Unit) {
        val result = AndroidUpdateManager.checkForUpdate()
        if (result is UpdateResult.Available) {
            updateInfo = result.info
            showUpdateDialog = true
        }
    }

    LoginContent(
        state = state,
        passwordError = errorMessage,
        biometricError = biometricErrorMessage,
        snackbar = snackbarHostState,
        onPasswordChange = viewModel::updatePassword,
        onOpen = { viewModel.login(onLoginSuccess) },
        onBiometric = { viewModel.loginWithBiometric(activity, onLoginSuccess) },
        onSelectUser = viewModel::selectUser,
        onSelectFolder = viewModel::switchWorkspace,
        onChooseFolder = { folderPicker.launch(null) },
        onCreate = viewModel::showCreateDialog,
        onShowUpdate = if (updateInfo == null) null else { { showUpdateDialog = true } }
    )

    // Update available dialog
    if (showUpdateDialog && updateInfo != null) {
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = { Text(stringResource(R.string.update_available, updateInfo!!.version)) },
            confirmButton = {
                TextButton(onClick = {
                    showUpdateDialog = false
                    AndroidUpdateManager.openReleasePage(context, updateInfo!!)
                }) {
                    Text(stringResource(R.string.update_download))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateDialog = false }) {
                    Text(stringResource(R.string.update_dismiss))
                }
            }
        )
    }

    // Biometric enrollment dialog
    if (state.showBiometricEnrollDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissBiometricEnrollment() },
            title = { Text(stringResource(R.string.biometric_enroll_title)) },
            text = { Text(stringResource(R.string.biometric_enroll_message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.enrollBiometric(activity) }) {
                    Text(stringResource(R.string.biometric_enable))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissBiometricEnrollment() }) {
                    Text(stringResource(R.string.biometric_skip))
                }
            }
        )
    }

    // Workspace switch / migration dialog
    if (state.pendingWorkspaceSwitch != null) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelWorkspaceSwitch() },
            title = { Text(stringResource(R.string.workspace_migrate_title)) },
            text = {
                Text(
                    pluralStringResource(
                        R.plurals.workspace_migrate_message,
                        state.pendingWorkspaceVaultCount, state.pendingWorkspaceVaultCount
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmWorkspaceSwitch(migrate = true) }) {
                    Text(stringResource(R.string.workspace_migrate_move))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.confirmWorkspaceSwitch(migrate = false) }) {
                    Text(stringResource(R.string.workspace_migrate_keep))
                }
            }
        )
    }

    // Create user dialog
    if (state.showCreateDialog) {
        CreateUserDialog(
            state = state,
            onDismiss = { viewModel.dismissCreateDialog() },
            onUsernameChange = { viewModel.updateNewUsername(it) },
            onPasswordChange = { viewModel.updateNewPassword(it) },
            onConfirmChange = { viewModel.updateNewPasswordConfirm(it) },
            onCreate = { viewModel.createUser(localizedCategories) }
        )
    }
}

/** Le mot de passe d'abord ; l'utilisateur, le dossier et la création passent derrière le nom du coffre. */
@Composable
fun LoginContent(
    state: LoginUiState,
    passwordError: String?,
    biometricError: String?,
    snackbar: SnackbarHostState,
    onPasswordChange: (String) -> Unit,
    onOpen: () -> Unit,
    onBiometric: () -> Unit,
    onSelectUser: (String) -> Unit,
    onSelectFolder: (String) -> Unit,
    onChooseFolder: () -> Unit,
    onCreate: () -> Unit,
    onShowUpdate: (() -> Unit)?
) {
    var vaultsOpen by rememberSaveable { mutableStateOf(false) }
    val user = state.selectedUser

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            BottomActions {
                Button(
                    onClick = if (user == null) onCreate else onOpen,
                    enabled = !state.isLoading && !state.isRateLimited,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(if (user == null) R.string.login_create_user else R.string.login_open))
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().screenPadding(padding)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = MaterialTheme.spacing.xl, vertical = MaterialTheme.spacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md, Alignment.CenterVertically)
            ) {
                Image(
                    painter = painterResource(R.drawable.logo_transparent),
                    contentDescription = null,
                    modifier = Modifier.size(88.dp)
                )
                Text(
                    stringResource(if (user == null) R.string.login_first_vault else R.string.login_your_vault),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() }
                )
                VaultPill(user ?: workspaceSpecLabel(state.workspaceSpec)) { vaultsOpen = true }

                if (user != null) {
                    PasswordField(
                        value = state.password,
                        onValueChange = onPasswordChange,
                        label = stringResource(R.string.login_password),
                        modifier = Modifier.fillMaxWidth(),
                        isError = passwordError != null,
                        supportingText = passwordError?.let { { Text(it) } },
                        onDone = onOpen
                    )
                    if (state.biometricEnabledForUser) {
                        FilledTonalButton(
                            onClick = onBiometric, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) {
                            Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.biometric_unlock))
                        }
                    }
                    if (biometricError != null) {
                        Text(
                            biometricError, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                }
                Text(
                    "V${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (onShowUpdate != null) {
                IconButton(onClick = onShowUpdate, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    Icon(
                        Icons.Default.Autorenew,
                        contentDescription = stringResource(R.string.update_available_icon),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }

    if (vaultsOpen) {
        VaultsSheet(
            state,
            onSelectUser = { vaultsOpen = false; onSelectUser(it) },
            onSelectFolder = { vaultsOpen = false; onSelectFolder(it) },
            onChooseFolder = { vaultsOpen = false; onChooseFolder() },
            onCreate = { vaultsOpen = false; onCreate() },
            onDismiss = { vaultsOpen = false }
        )
    }
}

@Composable
private fun VaultPill(name: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = PillShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.heightIn(min = 40.dp).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                name, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = stringResource(R.string.login_change_vault))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VaultsSheet(
    state: LoginUiState,
    onSelectUser: (String) -> Unit,
    onSelectFolder: (String) -> Unit,
    onChooseFolder: () -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        // La feuille prend elle-même la marge de la barre du système.
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = MaterialTheme.spacing.lg)) {
            if (state.users.isNotEmpty()) {
                SectionTitle(stringResource(R.string.login_vaults))
                Column(modifier = Modifier.selectableGroup()) {
                    state.users.forEach { user -> Option(user, user == state.selectedUser) { onSelectUser(user) } }
                }
            }
            SectionTitle(stringResource(R.string.workspace_label))
            Column(modifier = Modifier.selectableGroup()) {
                state.workspaceOptions.forEach { spec ->
                    Option(workspaceSpecLabel(spec), spec == state.workspaceSpec) { onSelectFolder(spec) }
                }
            }
            TextButton(onClick = onChooseFolder) { Text(stringResource(R.string.workspace_choose_folder)) }
            HorizontalDivider()
            TextButton(onClick = onCreate, modifier = Modifier.padding(bottom = MaterialTheme.spacing.lg)) {
                Text(stringResource(R.string.login_create_user))
            }
        }
    }
}

@Composable
private fun Option(label: String, selected: Boolean, onClick: () -> Unit) = LabelRow(
    label = label,
    modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
    leading = { RadioButton(selected = selected, onClick = null) }
)

@Composable
private fun workspaceSpecLabel(spec: String): String = when {
    spec == WorkspaceManager.SPEC_EXTERNAL -> stringResource(R.string.workspace_external)
    spec.startsWith(WorkspaceManager.SAF_PREFIX) -> {
        val context = LocalContext.current
        val fallback = stringResource(R.string.workspace_folder)
        // Resolve the folder name once per spec (a ContentResolver query), not every recomposition.
        remember(spec) {
            DocumentFile.fromTreeUri(context, Uri.parse(spec.removePrefix(WorkspaceManager.SAF_PREFIX)))
                ?.name ?: fallback
        }
    }
    else -> stringResource(R.string.workspace_internal)
}

@Composable
private fun CreateUserDialog(
    state: LoginUiState,
    onDismiss: () -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onConfirmChange: (String) -> Unit,
    onCreate: () -> Unit
) {
    val createErrorMessage = state.createError?.let { key ->
        when (key) {
            "error_empty_username" -> stringResource(R.string.error_empty_username)
            "error_invalid_username" -> stringResource(R.string.error_invalid_username)
            "error_user_exists" -> stringResource(R.string.error_user_exists)
            "security_password_mismatch" -> stringResource(R.string.security_password_mismatch)
            "security_password_requirements" -> stringResource(R.string.security_password_requirements)
            else -> key
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.login_create_user)) },
        text = {
            // Avec le clavier ouvert, la boîte est plus petite que son contenu.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = state.newUsername,
                    onValueChange = onUsernameChange,
                    label = { Text(stringResource(R.string.login_new_username)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                PasswordField(
                    value = state.newPassword,
                    onValueChange = onPasswordChange,
                    label = stringResource(R.string.security_new_password),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                PasswordField(
                    value = state.newPasswordConfirm,
                    onValueChange = onConfirmChange,
                    label = stringResource(R.string.security_confirm_password),
                    modifier = Modifier.fillMaxWidth(),
                    onDone = onCreate
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.security_password_requirements),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.security_no_recovery),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
                if (createErrorMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = createErrorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCreate, enabled = !state.isLoading) {
                Text(stringResource(R.string.login_create_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
