package com.passwordmanager.android.ui.transfer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.components.ExportDialog
import com.passwordmanager.android.ui.components.ImportDialog
import com.passwordmanager.util.SecureWiper

/** Ce que l'utilisateur a demandé ; `null` : rien d'ouvert. */
enum class Transfer { IMPORT, EXPORT }

/** Dialogues et choix de fichier de l'import et de l'export ; le résultat s'annonce dans [snackbar]. */
@Composable
fun TransferDialogs(
    open: Transfer?,
    onClose: () -> Unit,
    snackbar: SnackbarHostState,
    viewModel: TransferViewModel = hiltViewModel()
) {
    // Gardé le temps de choisir le fichier, puis effacé par le ViewModel, ou ici si l'écran se ferme.
    val password = remember { PendingPassword() }
    DisposableEffect(Unit) { onDispose(password::wipe) }

    val importCsv = filePicker(viewModel::importCsv)
    val importJson = filePicker(viewModel::importJson)
    val importEncrypted = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val chars = password.take()
        // Mot de passe perdu si l'activité a été recréée entre-temps : l'import échoue et le dit.
        if (uri != null) viewModel.importEncrypted(uri, chars ?: CharArray(0)) else SecureWiper.wipe(chars)
    }
    val exportCsv = fileCreator("text/csv", viewModel::exportCsv)
    val exportJson = fileCreator("application/json", viewModel::exportJson)
    val exportEncrypted = fileCreator("application/octet-stream", viewModel::exportEncrypted)

    when (open) {
        null -> Unit
        Transfer.IMPORT -> ImportDialog(
            onDismiss = onClose,
            onImportCsv = { importCsv(arrayOf("text/*")) },
            onImportJson = { importJson(arrayOf("application/json", "text/*")) },
            onImportEncrypted = { chars ->
                password.set(chars)
                importEncrypted.launch(arrayOf("application/octet-stream", "*/*"))
            }
        )
        Transfer.EXPORT -> ExportDialog(
            onDismiss = onClose,
            onExportCsv = { exportCsv("vault_export.csv") },
            onExportJson = { exportJson("vault_export.json") },
            onExportEncrypted = { exportEncrypted("vault_backup.enc") }
        )
    }

    val result by viewModel.result.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(result) {
        val text = when (val done = result) {
            null -> return@LaunchedEffect
            is TransferResult.Imported ->
                context.resources.getQuantityString(R.plurals.import_done, done.count, done.count)
            TransferResult.ImportFailed -> context.getString(R.string.import_error)
            TransferResult.Exported -> context.getString(R.string.export_success)
            TransferResult.ExportFailed -> context.getString(R.string.export_error)
        }
        snackbar.showSnackbar(text)
        viewModel.resultShown()
    }
}

@Composable
private fun filePicker(onPicked: (Uri) -> Unit): (Array<String>) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onPicked) }
    return launcher::launch
}

@Composable
private fun fileCreator(type: String, onCreated: (Uri) -> Unit): (String) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri -> uri?.let(onCreated) }
    return launcher::launch
}

private class PendingPassword {
    private var chars: CharArray? = null

    fun set(value: CharArray) {
        wipe()
        chars = value
    }

    fun take(): CharArray? = chars.also { chars = null }

    fun wipe() = SecureWiper.wipe(take())
}
