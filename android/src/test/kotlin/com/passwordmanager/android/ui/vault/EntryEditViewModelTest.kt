package com.passwordmanager.android.ui.vault

import com.passwordmanager.android.data.FaviconCache
import com.passwordmanager.android.data.FaviconRepository
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.test.FakeConfigRepository
import com.passwordmanager.android.test.MainDispatcherExtension
import com.passwordmanager.android.test.TestSessionHelper
import com.passwordmanager.sync.EntryEdit
import com.passwordmanager.sync.EntryType
import com.passwordmanager.util.FaviconService
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.Vault
import com.passwordmanager.vault.PasswordEntry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@ExtendWith(MainDispatcherExtension::class)
class EntryEditViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var viewModel: EntryEditViewModel
    private lateinit var vault: Vault

    @BeforeEach
    fun setUp() {
        vault = TestSessionHelper.unlockWithEmptyVault(tempDir)
        val faviconRepository = FaviconRepository(FaviconService(tempDir.resolve("favicons").toString()))
        viewModel = EntryEditViewModel(SessionHolder, faviconRepository, FaviconCache(), FakeConfigRepository())
    }

    @AfterEach
    fun tearDown() {
        SessionHolder.lock()
    }

    @Test
    fun `loadEntry null id creates new entry form`() {
        viewModel.loadEntry(null)
        val state = viewModel.uiState.value
        assertTrue(state.isNew)
        assertTrue(state.categories.isNotEmpty())
    }

    @Test
    fun `loadEntry existing entry populates form`() {
        val entry = PasswordEntry("Gmail", "user", "pass123".toCharArray(), "https://gmail.com", "notes", "Email", listOf("tag1"))
        SessionHolder.vaultService!!.addEntry(entry)

        viewModel.loadEntry(entry.id)
        val state = viewModel.uiState.value
        assertFalse(state.isNew)
        assertEquals("Gmail", state.title)
        assertEquals("user", state.username)
        assertEquals("pass123", state.password)
        assertEquals("https://gmail.com", state.url)
        assertEquals("notes", state.notes)
        assertEquals("Email", state.category)
        assertEquals("tag1", state.tags)
    }

    @Test
    fun `updateTitle clears error`() {
        viewModel.loadEntry(null)
        // Trigger error first
        viewModel.save()
        assertEquals("title_required", viewModel.uiState.value.error)
        viewModel.updateTitle("New Title")
        assertEquals(null, viewModel.uiState.value.error)
        assertEquals("New Title", viewModel.uiState.value.title)
    }

    @Test
    fun `update fields`() {
        viewModel.loadEntry(null)
        viewModel.updateUsername("user1")
        assertEquals("user1", viewModel.uiState.value.username)
        viewModel.updatePassword("pass1")
        assertEquals("pass1", viewModel.uiState.value.password)
        viewModel.updateUrl("http://test.com")
        assertEquals("http://test.com", viewModel.uiState.value.url)
        viewModel.updateNotes("some notes")
        assertEquals("some notes", viewModel.uiState.value.notes)
        viewModel.updateCategory("Work")
        assertEquals("Work", viewModel.uiState.value.category)
        viewModel.updateTags("t1, t2")
        assertEquals("t1, t2", viewModel.uiState.value.tags)
    }

    @Test
    fun `save new entry returns true`() {
        viewModel.loadEntry(null)
        viewModel.updateTitle("New Entry")
        viewModel.updatePassword("mypassword")
        assertTrue(viewModel.save())
        assertEquals(1, vault.getEntries().size)
    }

    @Test
    fun `save existing entry returns true`() {
        val entry = PasswordEntry("Original", "u", "p".toCharArray(), "", "", "Email", null)
        SessionHolder.vaultService!!.addEntry(entry)
        viewModel.loadEntry(entry.id)
        viewModel.updateTitle("Updated Title")
        assertTrue(viewModel.save())
    }

    @Test
    fun `save with empty title fails`() {
        viewModel.loadEntry(null)
        viewModel.updateTitle("   ")
        assertFalse(viewModel.save())
        assertEquals("title_required", viewModel.uiState.value.error)
    }

    @Test
    fun `setGeneratedPassword updates state`() {
        viewModel.loadEntry(null)
        viewModel.setGeneratedPassword("generated123!")
        assertEquals("generated123!", viewModel.uiState.value.password)
    }

    @Test
    fun `toggleFavorite toggles state`() {
        viewModel.loadEntry(null)
        assertFalse(viewModel.uiState.value.favorite)
        viewModel.toggleFavorite()
        assertTrue(viewModel.uiState.value.favorite)
        viewModel.toggleFavorite()
        assertFalse(viewModel.uiState.value.favorite)
    }

    // --- Quitter sans enregistrer ---

    private fun isEdited() = viewModel.isEdited(viewModel.uiState.value)

    @Test
    fun `ouvrir n'est pas une saisie, taper en est une, revenir au texte de depart non`() {
        viewModel.loadEntry(null)
        assertFalse(isEdited())
        viewModel.save()
        assertFalse(isEdited(), "l'erreur affichée n'est pas une saisie")
        viewModel.updateTitle("Banque")
        assertTrue(isEdited())
        viewModel.updateTitle("")
        assertFalse(isEdited())
        viewModel.setGeneratedPassword("généré")
        assertTrue(isEdited())
    }

    @Test
    fun `reprendre la version recue remet le depart`() {
        val entry = openGmail()
        assertTrue(isEdited())
        entry.title = "Recu"
        viewModel.save()
        viewModel.useReceived()
        assertFalse(isEdited())
        viewModel.toggleFavorite()
        assertTrue(isEdited())
    }

    // --- Applications ---

    private fun openBanque(): AppEntry {
        val entry = AppEntry("Banque", "u", "1234".toCharArray(), "")
        SessionHolder.vaultService!!.appService.addEntry(entry)
        viewModel.loadEntry(entry.id)
        return entry
    }

    @Test
    fun `la saisie d'une application survit a la rotation et n'ecrase pas une version recue sans demander`() {
        val entry = openBanque()
        assertEquals(EntryType.APP, viewModel.uiState.value.type)
        assertFalse(isEdited())
        viewModel.updateNotes("ma saisie")
        assertTrue(isEdited())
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
        assertEquals("u", saved.username)
        assertTrue(vault.entries.isEmpty())
    }

    @Test
    fun `une nouvelle entree peut changer de type sans perdre la saisie`() {
        viewModel.loadEntry(null, EntryType.APP)
        viewModel.setType(EntryType.PASSWORD)
        assertFalse(isEdited(), "choisir le type n'est pas une saisie")
        viewModel.updateTitle("Digicode")
        viewModel.setType(EntryType.APP)
        viewModel.generatePin()
        val pin = viewModel.uiState.value.password
        assertTrue(Regex("[0-9]{4,6}").matches(pin))
        assertTrue(viewModel.save())
        val saved = vault.appEntries.single()
        assertEquals("Digicode", saved.title)
        assertEquals(pin, String(saved.pin))
        assertTrue(vault.entries.isEmpty())
    }

    @Test
    fun `le type d'une entree existante ne change pas`() {
        openBanque()
        viewModel.setType(EntryType.PASSWORD)
        assertEquals(EntryType.APP, viewModel.uiState.value.type)
    }

    // --- Synchro pendant la saisie ---

    private fun openGmail(): PasswordEntry {
        val entry = PasswordEntry("Gmail", "user", "pass123".toCharArray(), "", "notes", "Email", listOf("tag1"))
        SessionHolder.vaultService!!.addEntry(entry)
        viewModel.loadEntry(entry.id)
        viewModel.updateNotes("ma saisie")
        return entry
    }

    @Test
    fun `version recue pendant la saisie, rien n'est ecrase sans demander`() {
        val entry = openGmail()
        entry.password = "recu".toCharArray()

        assertFalse(viewModel.save())
        assertEquals(EntryEdit.Change.MODIFIED, viewModel.uiState.value.received)
        assertEquals("notes", entry.notes)

        // Encore une version : la réponse portait sur la précédente, on redemande.
        entry.username = "recu aussi"
        assertFalse(viewModel.keepMine())
        assertEquals(EntryEdit.Change.MODIFIED, viewModel.uiState.value.received)
        assertTrue(viewModel.keepMine())
        val saved = vault.entries.single { it.id == entry.id }
        assertEquals("ma saisie", saved.notes)
        assertEquals("pass123", String(saved.password))
    }

    @Test
    fun `garder les deux, ou prendre la version recue`() {
        val entry = openGmail()
        entry.title = "Recu"
        assertFalse(viewModel.save())
        assertTrue(viewModel.useReceived())
        assertEquals("Recu", viewModel.uiState.value.title)
        assertEquals("notes", viewModel.uiState.value.notes)

        viewModel.updateNotes("autre saisie")
        entry.title = "Recu 2"
        assertFalse(viewModel.save())
        assertTrue(viewModel.keepBoth())
        assertEquals(listOf("Recu", "Recu 2"), vault.entries.map { it.title }.sorted())
        assertEquals("notes", entry.notes)
    }

    @Test
    fun `entree supprimee ailleurs pendant la saisie`() {
        val entry = openGmail()
        SessionHolder.vaultService!!.passwordService.deleteEntry(entry.id)
        assertFalse(viewModel.save())
        assertEquals(EntryEdit.Change.DELETED, viewModel.uiState.value.received)
        assertTrue(viewModel.keepBoth())
        assertEquals("ma saisie", vault.entries.single { !it.isDeleted }.notes)
    }
}
