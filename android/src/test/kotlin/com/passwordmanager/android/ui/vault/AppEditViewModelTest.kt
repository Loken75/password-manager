package com.passwordmanager.android.ui.vault

import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.test.MainDispatcherExtension
import com.passwordmanager.android.test.TestSessionHelper
import com.passwordmanager.sync.EntryEdit
import com.passwordmanager.vault.AppEntry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@ExtendWith(MainDispatcherExtension::class)
class AppEditViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    @AfterEach
    fun tearDown() = SessionHolder.lock()

    @Test
    fun `la saisie survit a la rotation et n'ecrase pas une version recue sans demander`() {
        val vault = TestSessionHelper.unlockWithEmptyVault(tempDir)
        val entry = AppEntry("Banque", "u", "1234".toCharArray(), "")
        SessionHolder.vaultService!!.appService.addEntry(entry)
        val viewModel = AppEditViewModel(SessionHolder)
        viewModel.loadEntry(entry.id)
        assertFalse(viewModel.isEdited(viewModel.uiState.value))
        viewModel.updateNotes("ma saisie")
        assertTrue(viewModel.isEdited(viewModel.uiState.value))
        viewModel.loadEntry(entry.id)
        assertEquals("ma saisie", viewModel.uiState.value.notes)

        entry.pin = "9999".toCharArray()
        assertFalse(viewModel.save())
        assertEquals(EntryEdit.Change.MODIFIED, viewModel.uiState.value.received)
        assertEquals("9999", String(entry.pin))
        assertTrue(viewModel.keepMine())
        val saved = vault.appEntries.single()
        assertEquals("1234", String(saved.pin))
        assertEquals("ma saisie", saved.notes)
    }
}
