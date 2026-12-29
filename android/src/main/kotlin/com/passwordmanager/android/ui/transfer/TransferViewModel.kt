package com.passwordmanager.android.ui.transfer

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.passwordmanager.android.di.IoDispatcher
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.util.SecureWiper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/** Fin d'un import ou d'un export, à annoncer. */
sealed interface TransferResult {
    data class Imported(val count: Int) : TransferResult
    data object ImportFailed : TransferResult
    data object Exported : TransferResult
    data object ExportFailed : TransferResult
}

/** Import et export de tout le coffre. */
@HiltViewModel
class TransferViewModel @Inject constructor(
    sessionHolder: SessionHolder,
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher
) : ViewModel() {

    private val transfer = VaultTransfer(sessionHolder, context.cacheDir)

    private val _result = MutableStateFlow<TransferResult?>(null)
    val result: StateFlow<TransferResult?> = _result.asStateFlow()

    fun resultShown() {
        _result.value = null
    }

    fun importCsv(uri: Uri) = importFrom(uri, transfer::importCsv)

    fun importJson(uri: Uri) = importFrom(uri, transfer::importJson)

    /** [password] est effacé ici, quoi qu'il arrive. */
    fun importEncrypted(uri: Uri, password: CharArray) {
        importFrom(uri) { transfer.importEncrypted(it, password) }
            .invokeOnCompletion { SecureWiper.wipe(password) }
    }

    fun exportCsv(uri: Uri) = exportTo(uri, transfer::exportCsv)

    fun exportJson(uri: Uri) = exportTo(uri, transfer::exportJson)

    fun exportEncrypted(uri: Uri) = exportTo(uri, transfer::exportEncrypted)

    private fun importFrom(uri: Uri, read: (InputStream) -> Int) = work(TransferResult.ImportFailed) {
        TransferResult.Imported(open(context.contentResolver.openInputStream(uri)).use(read))
    }

    private fun exportTo(uri: Uri, write: (OutputStream) -> Unit) = work(TransferResult.ExportFailed) {
        open(context.contentResolver.openOutputStream(uri, "wt")).use(write)
        TransferResult.Exported
    }

    private fun <T : Any> open(stream: T?): T = checkNotNull(stream) { "fichier inaccessible" }

    private fun work(failure: TransferResult, action: () -> TransferResult) = viewModelScope.launch(io) {
        _result.value = try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("TransferViewModel", "Import ou export en échec", e)
            failure
        }
    }
}
