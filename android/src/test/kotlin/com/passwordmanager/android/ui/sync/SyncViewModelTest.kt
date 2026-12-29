package com.passwordmanager.android.ui.sync

import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.data.SshHostKeyStore
import com.passwordmanager.android.data.UnknownHostKeyException
import com.passwordmanager.android.sync.SyncAction
import com.passwordmanager.android.test.FakeBiometricHelper
import com.passwordmanager.android.test.FakeConfigRepository
import com.passwordmanager.android.test.FakeWorkspaceManager
import com.passwordmanager.android.test.MainDispatcherExtension
import com.passwordmanager.android.test.SyncFixture
import com.passwordmanager.android.test.passwordEntry
import com.passwordmanager.sync.ConflictStrategy
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.SyncConflict
import com.passwordmanager.sync.SyncState
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(MainDispatcherExtension::class)
class SyncViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    private val fixture = SyncFixture()
    private val config = FakeConfigRepository()
    private val biometric = FakeBiometricHelper()
    private lateinit var hostKeys: SshHostKeyStore
    private lateinit var viewModel: SyncViewModel

    private val dialog get() = viewModel.uiState.value.dialog

    @BeforeEach
    fun setUp() {
        hostKeys = SshHostKeyStore(tempDir.resolve("known_hosts").toFile())
        fixture.unlockAndSync()
        viewModel = SyncViewModel(
            fixture.manager, SessionHolder, hostKeys, config, biometric,
            FakeWorkspaceManager("inutilise"), Dispatchers.Unconfined
        )
    }

    @AfterEach
    fun tearDown() {
        // SessionHolder est commun à tous les tests : un écran encore abonné ferait échouer les suivants.
        viewModel.viewModelScope.cancel()
        SessionHolder.lock()
    }

    private fun automaticSync() {
        fixture.returnLater()
        fixture.timer.runNow()
    }

    private fun manualSync() {
        viewModel.syncNow()
        fixture.timer.runNow()
    }

    /** Une entrée modifiée des deux côtés ; renvoie son identifiant. */
    private fun makeConflict(remoteChange: (String) -> Unit = { id ->
        fixture.other.edit(id) { it.notes = "ailleurs" }
    }): String {
        val entry = passwordEntry("Banque")
        SessionHolder.vaultService!!.addEntry(entry)
        SessionHolder.save()
        automaticSync()
        fixture.other.sync()
        remoteChange(entry.id)
        fixture.other.sync()
        editHere(entry.id, "ici")
        return entry.id
    }

    private fun decide(conflict: SyncConflict, choice: ConflictStrategy) {
        viewModel.choose(conflict, choice)
        viewModel.applyChoices()
    }

    private fun editHere(id: String, notes: String) {
        val entry = SessionHolder.vault!!.entries.first { it.id == id }
        entry.notes = notes
        SessionHolder.vaultService!!.updateEntry(entry)
        SessionHolder.save()
    }

    @Test
    fun `une synchro automatique n'ouvre jamais de dialogue`() {
        makeConflict()
        automaticSync()
        assertEquals(SyncState.CONFLICTS, viewModel.info.value!!.state)
        assertNull(dialog)
        fixture.server.refuseKey()
        automaticSync()
        assertNull(dialog)
    }

    @Test
    fun `mot de passe change ailleurs, demande une fois par ouverture du coffre`() {
        fixture.other.changePassword("Nouveau-Mot2Passe!")
        fixture.other.sync()
        automaticSync()
        assertEquals(SyncDialog.Password(), dialog)
        viewModel.dismiss()
        automaticSync()
        assertNull(dialog)

        SessionHolder.lock()
        fixture.unlockAndSync()
        assertEquals(SyncDialog.Password(), dialog)
        viewModel.confirmPassword("Nouveau-Mot2Passe!")
        assertIs<SyncDialog.PasswordAdopted>(dialog)
    }

    @Test
    fun `mot de passe change ailleurs, ne remplace pas ce qui est ouvert`() {
        viewModel.openDetails()
        fixture.other.changePassword("Nouveau-Mot2Passe!")
        fixture.other.sync()
        automaticSync()
        assertEquals(SyncDialog.Details, dialog)
        viewModel.dismiss()
        automaticSync()
        assertEquals(SyncDialog.Password(), dialog)
    }

    @Test
    fun `une synchro demandee annonce son resultat, ou s'explique`() {
        manualSync()
        assertEquals(SyncState.UP_TO_DATE, viewModel.uiState.value.notice)
        viewModel.noticeShown()
        assertNull(dialog)
        fixture.server.refuseKey()
        manualSync()
        assertEquals(SyncDialog.Details, dialog)
    }

    @Test
    fun `choisir une version, puis quitter efface les copies`() {
        val id = makeConflict()
        manualSync()
        viewModel.perform(SyncAction.RESOLVE_CONFLICTS)
        val first = assertIs<SyncDialog.Conflicts>(dialog).items.single()
        viewModel.dismiss()
        assertNull(first.local.title?.takeIf { it.isNotEmpty() })
        assertEquals(1, viewModel.info.value!!.conflictCount)

        viewModel.perform(SyncAction.RESOLVE_CONFLICTS)
        decide(assertIs<SyncDialog.Conflicts>(dialog).items.single(), ConflictStrategy.KEEP_BOTH)
        assertNull(dialog)
        val kept = SessionHolder.vault!!.entries.filter { !it.isDeleted }
        assertEquals(listOf("ailleurs", "ici"), kept.map { it.notes }.sorted())
        assertTrue(kept.any { it.id == id })
        fixture.timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, viewModel.info.value!!.state)
    }

    @Test
    fun `tous les choix se font avant d'appliquer, et partent en une synchro`() {
        val first = makeConflict()
        val second = makeConflict()
        manualSync()
        viewModel.perform(SyncAction.RESOLVE_CONFLICTS)
        val items = assertIs<SyncDialog.Conflicts>(dialog).items
        assertEquals(setOf(first, second), items.map { it.entryId }.toSet())
        items.forEach { viewModel.choose(it, ConflictStrategy.KEEP_LOCAL) }
        viewModel.choose(items[0], ConflictStrategy.KEEP_REMOTE)
        assertEquals(2, assertIs<SyncDialog.Conflicts>(dialog).choices.size)
        assertEquals(listOf("ici", "ici"), SessionHolder.vault!!.entries.map { it.notes })

        val connections = fixture.server.connections
        viewModel.applyChoices()
        assertNull(dialog)
        assertEquals(setOf("ailleurs", "ici"), SessionHolder.vault!!.entries.map { it.notes }.toSet())
        fixture.timer.runNow()
        assertEquals(connections + 1, fixture.server.connections)
        assertEquals(SyncState.UP_TO_DATE, viewModel.info.value!!.state)
    }

    @Test
    fun `un geste remplit tous les choix, chacun reste modifiable, rien ne part avant d'appliquer`() {
        makeConflict()
        makeConflict()
        makeConflict { fixture.other.delete(it) }
        manualSync()
        viewModel.perform(SyncAction.RESOLVE_CONFLICTS)
        val items = assertIs<SyncDialog.Conflicts>(dialog).items

        viewModel.chooseAll(ConflictStrategy.KEEP_REMOTE)
        val filled = assertIs<SyncDialog.Conflicts>(dialog).choices
        assertEquals(items.associateWith { ConflictStrategy.KEEP_REMOTE }, filled)
        assertEquals(1, SyncConflict.countDeletions(filled))
        assertEquals(listOf("ici", "ici", "ici"), SessionHolder.vault!!.entries.map { it.notes })

        viewModel.choose(items.first { it.remote.isDeleted }, ConflictStrategy.KEEP_LOCAL)
        assertEquals(0, SyncConflict.countDeletions(assertIs<SyncDialog.Conflicts>(dialog).choices))
        viewModel.applyChoices()
        assertNull(dialog)
        assertEquals(listOf("ailleurs", "ailleurs", "ici"), SessionHolder.vault!!.entries.map { it.notes }.sorted())
    }

    @Test
    fun `supprimee ailleurs et modifiee ici, l'appli demande`() {
        val id = makeConflict { fixture.other.delete(it) }
        manualSync()
        viewModel.perform(SyncAction.RESOLVE_CONFLICTS)
        val conflict = assertIs<SyncDialog.Conflicts>(dialog).items.single()
        assertTrue(conflict.remote.isDeleted)
        assertFalse(conflict.local.isDeleted)
        decide(conflict, ConflictStrategy.KEEP_REMOTE)
        assertTrue(SessionHolder.vault!!.entries.none { it.id == id && !it.isDeleted })
    }

    @Test
    fun `entree changee pendant le choix, l'appli relit et redemande`() {
        val id = makeConflict()
        manualSync()
        viewModel.perform(SyncAction.RESOLVE_CONFLICTS)
        val shown = assertIs<SyncDialog.Conflicts>(dialog).items.single()
        editHere(id, "ici, encore")
        decide(shown, ConflictStrategy.KEEP_REMOTE)
        val again = assertIs<SyncDialog.Conflicts>(dialog)
        assertTrue(again.changed)
        assertEquals("ici, encore", again.items.single().local.notes)
        assertEquals("ici, encore", SessionHolder.vault!!.entries.first { it.id == id }.notes)
    }

    @Test
    fun `le verrouillage ferme l'ecran de choix et efface ses copies`() {
        makeConflict()
        manualSync()
        viewModel.perform(SyncAction.RESOLVE_CONFLICTS)
        val conflict = assertIs<SyncDialog.Conflicts>(dialog).items.single()
        SessionHolder.lock()
        assertNull(dialog)
        assertNull(conflict.remote.title?.takeIf { it.isNotEmpty() })
    }

    @Test
    fun `nouveau mot de passe adopte, l'empreinte perimee est retiree`() {
        config.setBiometricEnabled(SyncFixture.USER, true)
        fixture.other.sync()
        fixture.other.changePassword("Nouveau-P@ss1")
        fixture.other.sync()
        manualSync()
        assertEquals(SyncDialog.Details, dialog)
        viewModel.perform(SyncAction.CONFIRM_PASSWORD)
        viewModel.confirmPassword("faux")
        assertEquals(SyncDialog.Password(wrong = true), dialog)
        assertTrue(config.isBiometricEnabled(SyncFixture.USER))
        viewModel.confirmPassword("Nouveau-P@ss1")
        assertEquals(SyncDialog.PasswordAdopted(biometricDisabled = true), dialog)
        assertFalse(config.isBiometricEnabled(SyncFixture.USER))
    }

    @Test
    fun `cle d'hote inconnue, epinglee seulement apres accord`() {
        val blob = byteArrayOf(0, 0, 0, 7) + "ssh-rsa".toByteArray() + ByteArray(8)
        fixture.server.failure = RemoteException.Kind.HOST_KEY to UnknownHostKeyException("h", 22, blob)
        manualSync()
        assertEquals("ssh-rsa", assertIs<SyncDialog.HostKey>(dialog).prompt.keyType)
        assertNull(hostKeys.pinnedKeyType("h", 22))
        viewModel.approveHostKey()
        assertNotNull(hostKeys.pinnedKeyType("h", 22))
        fixture.server.failure = null
        fixture.timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, viewModel.info.value!!.state)
    }

    @Test
    fun `coffre disparu du serveur, recree seulement sur confirmation`() {
        fixture.server.files.clear()
        automaticSync()
        assertTrue(fixture.server.files.isEmpty())
        viewModel.perform(SyncAction.RECREATE_REMOTE)
        assertEquals(SyncDialog.RecreateRemote, dialog)
        assertTrue(fixture.server.files.isEmpty())
        viewModel.recreateRemote()
        fixture.timer.runNow()
        assertTrue(fixture.server.files.keys.any { it.endsWith(".enc") })
    }
}
