package com.passwordmanager.android.ui.transfer

import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.sync.EntryImporter
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.Vault
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Import et export du coffre ouvert. Échoue par une exception, coffre verrouillé compris. */
class VaultTransfer(private val sessionHolder: SessionHolder, private val temporaryFolder: File) {

    private val vault: Vault get() = checkNotNull(sessionHolder.vault) { "coffre verrouillé" }

    /** @return le nombre d'entrées importées, comme les deux suivants */
    fun importCsv(input: InputStream): Int = saved(
        sessionHolder.getRepository().importFromCsv(vault, input.bufferedReader().readText())
    )

    fun importJson(input: InputStream): Int = saved(
        sessionHolder.getRepository().importFromJson(vault, input.bufferedReader().readText())
    )

    fun importEncrypted(input: InputStream, password: CharArray): Int {
        val target = vault
        val file = File.createTempFile("import_vault", ".enc", temporaryFolder)
        var source: Vault? = null
        try {
            file.outputStream().use { input.copyTo(it) }
            source = sessionHolder.getRepository().importEncryptedVault(password, file.absolutePath)
            return saved(EntryImporter.importInto(target, source))
        } finally {
            source?.wipe() // les entrées importées n'y sont plus
            file.delete()
        }
    }

    fun exportCsv(output: OutputStream) = output.writeText(sessionHolder.getRepository().exportAsCsv(vault))

    fun exportJson(output: OutputStream) = output.writeText(sessionHolder.getRepository().exportAsJson(vault))

    /** Le fichier chiffré tel quel : il s'ouvre avec le mot de passe maître. */
    fun exportEncrypted(output: OutputStream) {
        val username = checkNotNull(sessionHolder.username) { "coffre verrouillé" }
        output.write(sessionHolder.getRepository().readVaultBytes(username))
    }

    private fun saved(count: Int): Int {
        sessionHolder.save()
        return count
    }

    private fun OutputStream.writeText(data: CharArray) {
        try {
            write(String(data).toByteArray())
        } finally {
            SecureWiper.wipe(data)
        }
    }
}
