package com.passwordmanager.android.ui.vault

import androidx.lifecycle.viewModelScope
import com.passwordmanager.android.data.FaviconCache
import com.passwordmanager.android.data.FaviconRepository
import com.passwordmanager.android.data.SecretClipboard
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.test.FakeConfigRepository
import com.passwordmanager.android.test.FakeSystemClipboard
import com.passwordmanager.android.test.MainDispatcherExtension
import com.passwordmanager.android.test.TestSessionHelper
import com.passwordmanager.config.StorageMode
import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength
import com.passwordmanager.sync.EntryType
import com.passwordmanager.util.FaviconService
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.SortField
import com.passwordmanager.vault.SshKeyEntry
import com.passwordmanager.vault.Vault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherExtension::class)
class VaultListViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var vault: Vault
    private lateinit var viewModel: VaultListViewModel
    private val opened = mutableListOf<VaultListViewModel>()
    private val system = FakeSystemClipboard()
    // Sans serveur, une compilation de debug ajoute ses exemples.
    private val config = FakeConfigRepository().apply { setStorageMode(StorageMode.REMOTE) }

    private val state get() = viewModel.uiState.value
    private val titles get() = state.rows.map { it.title }

    @BeforeEach
    fun setUp() {
        vault = TestSessionHelper.unlockWithEmptyVault(tempDir)
        val service = SessionHolder.vaultService!!
        service.addEntry(PasswordEntry("Élysée", "marianne", "", STRONG.toCharArray(), "elysee.fr", "", "Work", listOf()))
        service.addEntry(PasswordEntry("Gmail", "", "e@x.fr", "azerty".toCharArray(), "", "", "Email", listOf("perso")))
        service.appService.addEntry(AppEntry("Banque", "", "1234".toCharArray(), ""))
        service.appService.addEntry(AppEntry("Alarme", "maison", "9137".toCharArray(), ""))
        vault.addSshKeyEntry(SshKeyEntry("Serveur", "cle".toCharArray(), "pub", "ED25519", "SHA256:x"))
        viewModel = newViewModel()
    }

    private fun newViewModel() = VaultListViewModel(
        SessionHolder, config, FaviconRepository(FaviconService(tempDir.resolve("icones").toString())), FaviconCache(),
        SecretClipboard(system, CoroutineScope(UnconfinedTestDispatcher())) { 30 }
    ).also { opened += it }

    @AfterEach
    fun tearDown() {
        // SessionHolder est commun à tous les tests : ne pas y laisser d'écran abonné.
        opened.forEach { it.viewModelScope.cancel() }
        SessionHolder.lock()
    }

    private fun id(title: String) = state.rows.single { it.title == title }.id

    @Test
    fun `mots de passe et applications ensemble, sans les cles SSH ni aucun secret`() {
        assertEquals(listOf("Alarme", "Banque", "Élysée", "Gmail"), titles)
        assertEquals(4, state.total)
        assertEquals(listOf(EntryType.APP, EntryType.APP, EntryType.PASSWORD, EntryType.PASSWORD), state.rows.map { it.type })
        assertEquals("e@x.fr", state.rows.last().subtitle, "l'e-mail quand il n'y a pas d'identifiant")
        assertEquals(listOf("Gmail"), state.rows.filter { it.weak }.map { it.title })
        for (secret in listOf(STRONG, "azerty", "1234", "9137")) assertFalse(secret in state.toString())
    }

    @Test
    fun `la recherche porte sur tout le coffre, quel que soit l'accent`() {
        viewModel.search("elysee")
        assertEquals(listOf("Élysée"), titles)
        viewModel.search("ALARME")
        assertEquals(listOf("Alarme"), titles)
        viewModel.search("perso")
        assertEquals(listOf("Gmail"), titles, "les étiquettes aussi")
        viewModel.search("rien")
        assertTrue(state.rows.isEmpty() && state.narrowed && state.total == 4)
        viewModel.clearSearchAndFilters()
        assertEquals(4, titles.size)
        assertFalse(state.narrowed)
    }

    @Test
    fun `filtres par type, favoris, categorie, force et date`() {
        viewModel.toggleFavorite(id("Banque"))
        viewModel.toggleFavorite(id("Gmail"))
        assertEquals(listOf("Banque", "Gmail", "Alarme", "Élysée"), titles, "les favoris en tête")
        assertTrue(state.grouped)

        viewModel.setFilters(VaultFilters(kind = VaultKind.APPS))
        assertEquals(listOf("Banque", "Alarme"), titles)
        assertFalse(state.grouped)
        viewModel.setFilters(VaultFilters(favoritesOnly = true))
        assertEquals(listOf("Banque", "Gmail"), titles)
        viewModel.setFilters(VaultFilters(kind = VaultKind.PASSWORDS, favoritesOnly = true))
        assertEquals(listOf("Gmail"), titles)
        viewModel.setFilters(VaultFilters(categories = setOf("Work")))
        assertEquals(listOf("Élysée"), titles)
        viewModel.setFilters(VaultFilters(strengths = setOf(Strength.WEAK)))
        assertEquals(listOf("Gmail"), titles)
        viewModel.setFilters(VaultFilters(createdSince = LocalDate.now().plusDays(2)))
        assertTrue(titles.isEmpty())
        viewModel.setFilters(VaultFilters(createdSince = LocalDate.now().minusDays(2)))
        assertEquals(4, titles.size)
    }

    @Test
    fun `passer aux applications retire les filtres qu'elles n'ont pas`() {
        viewModel.setFilters(VaultFilters(categories = setOf("Work"), strengths = setOf(Strength.STRONG)))
        assertEquals(2, state.filters.sheetCount)
        viewModel.setFilters(state.filters.copy(kind = VaultKind.APPS))
        assertEquals(0, state.filters.sheetCount)
        assertEquals(listOf("Alarme", "Banque"), titles)
    }

    @Test
    fun `tri`() {
        viewModel.setSort(VaultSort(SortField.TITLE, descending = true))
        assertEquals(listOf("Gmail", "Élysée", "Banque", "Alarme"), titles)
        viewModel.toggleFavorite(id("Banque"))
        assertEquals("Banque", titles.first())
        assertFalse(state.grouped, "les titres des groupes supposent l'ordre habituel")
    }

    @Test
    fun `copier depuis la ligne, pour les deux types`() {
        assertTrue(viewModel.copySecret(state.rows.single { it.title == "Gmail" }))
        assertEquals("azerty", system.content)
        assertTrue(viewModel.copySecret(state.rows.single { it.title == "Banque" }))
        assertEquals("1234", system.content)
        // Le coffre garde son secret.
        assertEquals("1234", String(vault.appEntries.single { it.title == "Banque" }.pin))
    }

    @Test
    fun `une action groupee ne touche que ce qui est affiche`() {
        val gmail = id("Gmail")
        viewModel.toggleSelection(gmail)
        viewModel.toggleSelection(id("Banque"))
        viewModel.search("Gmail")
        assertEquals(1, state.selection.size, "Banque n'est plus à l'écran")
        viewModel.deleteSelection()
        viewModel.search("")
        assertEquals(listOf("Alarme", "Banque", "Élysée"), titles)
        assertTrue(state.selection.isEmpty())
        assertTrue(vault.entries.single { it.id == gmail }.isDeleted, "marque de suppression, pour la synchro")
    }

    @Test
    fun `actions groupees sur les deux types a la fois`() {
        viewModel.selectAll()
        viewModel.setSelectionFavorite(true)
        assertTrue(state.rows.all { it.favorite })
        viewModel.selectAll()
        viewModel.setSelectionFavorite(false)
        assertTrue(state.rows.none { it.favorite })
        viewModel.selectAll()
        viewModel.setSelectionCategory("Other")
        assertEquals(setOf("Other"), vault.entries.map { it.category }.toSet())
        viewModel.selectAll()
        viewModel.deleteSelection()
        assertTrue(state.rows.isEmpty())
        assertEquals(0, state.total)
        assertFalse(vault.sshKeyEntries.single().isDeleted)
    }

    @Test
    fun `les exemples de debug ne partent pas vers un serveur`() {
        config.setStorageMode(StorageMode.LOCAL)
        viewModel = newViewModel()
        assertTrue(titles.size > 4, "exemples ajoutés en local")
        assertTrue(state.rows.any { it.type == EntryType.APP && it.title == "Carte SIM" })
    }

    private companion object {
        const val STRONG = "Tr0ub4dour&3xpl0it!Zq2026"
    }

    /** Témoin du défaut : la liste restait vide, filtrée sur une catégorie disparue. */
    @Test
    fun `une categorie supprimee ne filtre plus`() {
        SessionHolder.vaultService!!.addCategory("Loisirs")
        viewModel.setFilters(VaultFilters(categories = setOf("Loisirs")))
        assertEquals(emptyList(), titles)
        SessionHolder.vaultService!!.removeCategory("Loisirs")
        viewModel.refresh()
        assertEquals(4, titles.size)
        assertFalse(state.filters.active)
    }
}
