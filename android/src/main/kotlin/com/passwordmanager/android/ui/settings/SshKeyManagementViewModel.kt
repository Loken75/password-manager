package com.passwordmanager.android.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jcraft.jsch.KeyPair
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.data.SshCrypto
import com.passwordmanager.util.SecureCharsets
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.SshKeyEntry
import com.passwordmanager.vault.SshKeyService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import javax.inject.Inject

data class SshKeyManagementUiState(
    val keys: List<SshKeyMeta> = emptyList(),
    val showPublicKey: String? = null,
    val error: String? = null
)

/** Lightweight view of an SshKeyEntry without sensitive data. */
data class SshKeyMeta(
    val id: String,
    val name: String,
    val keyType: String,
    val fingerprint: String,
    val createdAt: String
)

@HiltViewModel
class SshKeyManagementViewModel @Inject constructor(
    private val sessionHolder: SessionHolder
) : ViewModel() {

    private val _uiState = MutableStateFlow(SshKeyManagementUiState())
    val uiState: StateFlow<SshKeyManagementUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { sessionHolder.vaultChanges.collect { load() } }
    }

    fun load() {
        val vault = sessionHolder.vault ?: return
        val metas = SshKeyService(vault).activeList.map { entry ->
            SshKeyMeta(
                id = entry.id,
                name = entry.title ?: "",
                keyType = entry.keyType ?: "ED25519",
                fingerprint = entry.fingerprint ?: "",
                createdAt = entry.createdAt ?: ""
            )
        }
        _uiState.update { it.copy(keys = metas) }
    }

    fun generateKey(name: String, type: String) {
        if (name.isBlank()) {
            _uiState.update { it.copy(error = "ssh_key_name_required") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            addKey(name, errorKey = "ssh_key_generate_error") {
                val rsa = type == "RSA"
                val generated = KeyPair.genKeyPair(
                    SshCrypto.newJsch(), if (rsa) KeyPair.RSA else KeyPair.ED25519, if (rsa) 4096 else 0
                )
                val out = WipeableOutput()
                // JSch ne sait écrire une clé ED25519 que dans ce format, qu'il sait relire.
                if (rsa) generated.writePrivateKey(out) else generated.writeOpenSSHv1PrivateKey(out, null)
                generated to out.takeAndWipe()
            }
        }
    }

    /** Import from raw bytes (e.g. file picker). Validates with JSch, stores in vault. */
    fun importKeyFromBytes(name: String, pemBytes: ByteArray) =
        importKey(name, pemBytes, errorKey = "ssh_key_invalid")

    /** Import from pasted text content. Validates with JSch, stores in vault. */
    fun importKeyFromContent(name: String, content: String) {
        if (content.isBlank()) return
        // Normalize pasted content: strip trailing whitespace per line, normalize line endings
        val normalized = content.split(Regex("\\r?\\n"))
            .joinToString("\n") { it.trimEnd() }
            .trim() + "\n"
        importKey(name, normalized.toByteArray(Charsets.UTF_8), errorKey = "ssh_key_import_content_error")
    }

    private fun importKey(name: String, pemBytes: ByteArray, errorKey: String) {
        if (name.isBlank()) {
            pemBytes.fill(0)
            _uiState.update { it.copy(error = "ssh_key_name_required") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                addKey(name, errorKey) { KeyPair.load(SshCrypto.newJsch(), pemBytes, null) to pemBytes }
            } finally {
                pemBytes.fill(0)
            }
        }
    }

    /** Range dans le coffre la paire de [source] et sa clé privée au format texte, effacée ensuite. */
    private fun addKey(name: String, errorKey: String, source: () -> Pair<KeyPair, ByteArray>) {
        try {
            val (pair, pem) = source()
            val publicOut = ByteArrayOutputStream()
            pair.writePublicKey(publicOut, name)
            val type = when (pair.keyType) {
                KeyPair.RSA -> "RSA"
                KeyPair.ED25519 -> "ED25519"
                KeyPair.ECDSA -> "ECDSA"
                else -> "UNKNOWN"
            }
            val fingerprint = pair.fingerPrint
            pair.dispose()

            val privateKey = SecureCharsets.toChars(pem)
            pem.fill(0)
            val entry = SshKeyEntry(name, privateKey, String(publicOut.toByteArray(), Charsets.UTF_8), type, fingerprint)
            SecureWiper.wipe(privateKey)

            val vault = sessionHolder.vault ?: return
            vault.addSshKeyEntry(entry)
            sessionHolder.save()
            load()
        } catch (e: Exception) {
            _uiState.update { it.copy(error = errorKey) }
        }
    }

    /** Tampon dont le contenu s'efface vraiment, au contraire de celui du JDK. */
    private class WipeableOutput : ByteArrayOutputStream(8 * 1024) {
        fun takeAndWipe(): ByteArray = toByteArray().also { buf.fill(0); reset() }
    }

    fun deleteKey(keyId: String) {
        val vault = sessionHolder.vault ?: return
        // Marque de suppression, pas un retrait : sinon la synchro ferait revenir la clé.
        if (!SshKeyService(vault).deleteEntry(keyId)) return
        viewModelScope.launch(Dispatchers.IO) { sessionHolder.save() }
        load()
    }

    fun viewPublicKey(keyId: String) {
        val vault = sessionHolder.vault ?: return
        val entry = vault.sshKeyEntries.find { it.id == keyId } ?: return
        _uiState.update { it.copy(showPublicKey = entry.publicKey) }
    }

    fun dismissPublicKey() {
        _uiState.update { it.copy(showPublicKey = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}
