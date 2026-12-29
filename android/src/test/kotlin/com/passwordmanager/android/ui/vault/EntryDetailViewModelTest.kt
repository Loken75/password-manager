package com.passwordmanager.android.ui.vault

import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.test.MainDispatcherExtension
import com.passwordmanager.android.test.TestSessionHelper
import com.passwordmanager.vault.Vault
import com.passwordmanager.sync.EntryType
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.PasswordEntry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(MainDispatcherExtension::class)
class EntryDetailViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var viewModel: EntryDetailViewModel
    private lateinit var vault: Vault

    @BeforeEach
    fun setUp() {
        vault = TestSessionHelper.unlockWithEmptyVault(tempDir)
        viewModel = EntryDetailViewModel(SessionHolder)
    }

    @AfterEach
    fun tearDown() {
        SessionHolder.lock()
    }

    @Test
    fun `loadEntry existing entry`() {
        val entry = PasswordEntry("Gmail", "user@gmail.com", "pass".toCharArray(), "", "", "Email", null)
        SessionHolder.vaultService!!.addEntry(entry)

        viewModel.loadEntry(entry.id)
        val state = viewModel.uiState.value
        assertNotNull(state.entry)
        assertEquals("Gmail", state.entry!!.title)
    }

    @Test
    fun `loadEntry unknown id sets null`() {
        viewModel.loadEntry("non-existent-id")
        assertNull(viewModel.uiState.value.entry)
    }

    @Test
    fun `deleteEntry returns true for existing`() {
        val entry = PasswordEntry("ToDelete", "u", "p".toCharArray(), "", "", "Cat", null)
        SessionHolder.vaultService!!.addEntry(entry)
        assertTrue(viewModel.deleteEntry(entry.id))
    }

    @Test
    fun `deleteEntry returns false for non-existent`() {
        assertFalse(viewModel.deleteEntry("non-existent-id"))
    }

    @Test
    fun `la fiche d'une application, sans son code dans l'etat`() {
        val entry = AppEntry("Banque", "u", "1234".toCharArray(), "")
        SessionHolder.vaultService!!.appService.addEntry(entry)
        viewModel.loadEntry(entry.id)
        val shown = viewModel.uiState.value.entry!!
        assertEquals(EntryType.APP, shown.type)
        assertTrue(shown.hasSecret)
        assertNull(shown.strength, "un code n'a pas de force")
        assertFalse("1234" in viewModel.uiState.value.toString())
        assertEquals("1234", viewModel.readSecret())
        assertEquals("1234", String(entry.pin), "lire ne doit pas effacer")
    }

    @Test
    fun `dupliquer garde tout sauf le titre, pour les deux types`() {
        val service = SessionHolder.vaultService!!
        val password = PasswordEntry("Gmail", "u", "e@x.fr", "secret".toCharArray(), "x.fr", "n", "Email", listOf("t"))
        val app = AppEntry("Banque", "u", "1234".toCharArray(), "n")
        service.addEntry(password)
        service.appService.addEntry(app)

        val copyId = viewModel.duplicateEntry(password.id, "Copie de")
        val copy = service.search("").single { it.id == copyId }
        assertEquals("Copie de Gmail", copy.title)
        assertEquals(listOf("u", "e@x.fr", "secret", "x.fr", "n", "Email", "t"),
            listOf(copy.username, copy.email, String(copy.password), copy.url, copy.notes, copy.category, copy.tags.single()))
        val appCopyId = viewModel.duplicateEntry(app.id, "Copie de")
        val appCopy = service.appService.activeList.single { it.id == appCopyId }
        assertEquals(listOf("Copie de Banque", "1234", "n"), listOf(appCopy.title, String(appCopy.pin), appCopy.notes))
        assertEquals("secret", String(password.password))
    }

    @Test
    fun `favori et suppression d'une application`() {
        val entry = AppEntry("Banque", "u", "1234".toCharArray(), "")
        SessionHolder.vaultService!!.appService.addEntry(entry)
        viewModel.loadEntry(entry.id)
        viewModel.toggleFavorite(entry.id)
        assertTrue(viewModel.uiState.value.entry!!.favorite)
        assertTrue(viewModel.deleteEntry(entry.id))
        viewModel.loadEntry(entry.id)
        assertNull(viewModel.uiState.value.entry)
    }

    @Test
    fun `seule une adresse web s'ouvre`() {
        assertEquals("https://x.fr/a", webAddress(" https://x.fr/a "))
        assertEquals("https://x.fr:8443/a?b", webAddress("x.fr:8443/a?b"))
        for (other in listOf("", "mon site", "intent://x.fr", "javascript:alert(1)", "tel:15", "file:///x", "localhost")) {
            assertNull(webAddress(other), other)
        }
    }
}
