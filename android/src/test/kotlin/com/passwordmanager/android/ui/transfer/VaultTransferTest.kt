package com.passwordmanager.android.ui.transfer

import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.test.TestSessionHelper
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.Vault
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VaultTransferTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var vault: Vault
    private lateinit var transfer: VaultTransfer
    private val cache get() = tempDir.resolve("cache").toFile()

    @BeforeEach
    fun setUp() {
        vault = TestSessionHelper.unlockWithEmptyVault(tempDir)
        SessionHolder.vaultService!!.addEntry(PasswordEntry("Gmail", "u", "e@x.fr", "secret".toCharArray(), "", "", "Email", listOf()))
        SessionHolder.vaultService!!.appService.addEntry(AppEntry("Banque", "u", "1234".toCharArray(), ""))
        SessionHolder.save()
        cache.mkdir()
        transfer = VaultTransfer(SessionHolder, cache)
    }

    @AfterEach
    fun tearDown() = SessionHolder.lock()

    private fun exported(write: (OutputStream) -> Unit) = ByteArrayOutputStream().also(write).toByteArray()

    /** Ouvre un autre coffre, vide. */
    private fun openOther() {
        SessionHolder.lock()
        vault = TestSessionHelper.unlockWithEmptyVault(Files.createDirectory(tempDir.resolve("autre")))
    }

    private fun assertBothImported() {
        assertEquals("secret", String(vault.entries.single().password))
        assertEquals("1234", String(vault.appEntries.single().pin))
    }

    @Test
    fun `un export CSV se reimporte, les deux types compris`() {
        val file = exported(transfer::exportCsv)
        openOther()
        assertEquals(2, transfer.importCsv(file.inputStream()))
        assertBothImported()
    }

    @Test
    fun `un export JSON se reimporte`() {
        val file = exported(transfer::exportJson)
        openOther()
        assertEquals(2, transfer.importJson(file.inputStream()))
        assertBothImported()
    }

    @Test
    fun `la sauvegarde chiffree se reimporte avec son mot de passe, sans laisser de copie`() {
        val file = exported(transfer::exportEncrypted)
        assertFalse("Gmail" in String(file))
        openOther()
        assertThrows<Exception> { transfer.importEncrypted(file.inputStream(), "faux".toCharArray()) }
        assertTrue(vault.entries.isEmpty())
        assertTrue(cache.list()!!.isEmpty())

        assertEquals(2, transfer.importEncrypted(file.inputStream(), "TestP@ssw0rd!123".toCharArray()))
        assertBothImported()
        assertTrue(cache.list()!!.isEmpty())
    }

    @Test
    fun `coffre verrouille, rien ne sort`() {
        SessionHolder.lock()
        val output = ByteArrayOutputStream()
        assertThrows<IllegalStateException> { transfer.exportCsv(output) }
        assertThrows<IllegalStateException> { transfer.exportEncrypted(output) }
        assertEquals(0, output.size())
    }
}
