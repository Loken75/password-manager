package com.passwordmanager.android.sync

import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.test.SyncFixture
import com.passwordmanager.android.test.eventually
import com.passwordmanager.android.test.passwordEntry
import com.passwordmanager.sync.ConflictStrategy
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.SyncCause
import com.passwordmanager.sync.SyncScheduler
import com.passwordmanager.sync.SyncState
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Timeout(60)
class SyncManagerTest {

    private val fixture = SyncFixture()
    private val manager = fixture.manager
    private val server = fixture.server
    private val timer = fixture.timer

    private val state get() = manager.status.value?.state

    @AfterEach
    fun tearDown() = SessionHolder.lock()

    private fun addAndSave(title: String): String {
        val entry = passwordEntry(title)
        SessionHolder.vaultService!!.addEntry(entry)
        SessionHolder.save()
        return entry.id
    }

    @Test
    fun `le deverrouillage synchronise et l'etat suit`() {
        assertNull(manager.status.value)
        fixture.unlock()
        assertEquals(0, server.connections)
        timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, state)
        assertTrue(server.files.keys.any { it.endsWith(".enc") })
    }

    @Test
    fun `chaque enregistrement est envoye, une fusion ne se renvoie pas`() {
        fixture.unlockAndSync()
        val id = addAndSave("Banque")
        assertEquals(SyncState.PENDING, state)
        timer.runUpTo(60_000)
        assertEquals(SyncState.UP_TO_DATE, state)

        val other = fixture.other
        other.edit(id) { it.notes = "ailleurs" }
        other.sync()
        val before = manager.vaultChanges.value
        fixture.returnLater()
        timer.runNow()
        assertEquals("ailleurs", SessionHolder.vault!!.entries.first { it.id == id }.notes)
        assertEquals(before + 1, manager.vaultChanges.value)
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `sans serveur choisi, aucun etat ni connexion`() {
        fixture.enabled = false
        fixture.unlockAndSync()
        assertNull(manager.status.value)
        addAndSave("Local")
        timer.runUpTo(60_000)
        assertEquals(0, server.connections)

        fixture.enabled = true
        fixture.configured = false
        manager.settingsApplied()
        timer.runNow()
        assertEquals(SyncState.DISABLED, state)

        fixture.configured = true
        manager.settingsApplied()
        timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `le verrouillage arrete la synchro avant d'effacer le coffre`() {
        val calls = mutableListOf<String>()
        val vault = fixture.unlockAndSync()
        SessionHolder.init(fixture.repository, object : SessionObserver by manager {
            override fun onLocking() {
                calls += if (vault.isWiped) "efface" else "intact"
                manager.onLocking()
            }
        })
        SessionHolder.lock()
        assertEquals(listOf("intact"), calls)
        assertTrue(vault.isWiped)
        assertNull(manager.status.value)
        timer.runUpTo(Long.MAX_VALUE)
        assertEquals(1, server.connections)
    }

    @Test
    fun `verrouiller pendant une synchro ne touche plus au coffre ni au fichier`() {
        fixture.unlockAndSync()
        val id = addAndSave("Banque")
        timer.runUpTo(60_000)
        fixture.other.edit(id) { it.notes = "ailleurs" }
        fixture.other.sync()
        val file = fixture.store.files.toMap()
        server.onConnected = { SessionHolder.lock() }
        fixture.returnLater()
        timer.runNow()
        assertNull(manager.status.value)
        file.forEach { (name, bytes) -> assertTrue(bytes.contentEquals(fixture.store.files[name])) }
        server.onConnected = {}
        fixture.unlockAndSync()
        assertEquals("ailleurs", SessionHolder.vault!!.entries.first { it.id == id }.notes)
    }

    @Test
    fun `un enregistrement part aussitot, sans attendre la sortie de l'appli`() {
        fixture.unlockAndSync()
        val connections = server.connections
        addAndSave("Banque")
        timer.runNow()
        assertEquals(connections + 1, server.connections)
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `en arriere-plan, seul ce qui n'est pas envoye part tout de suite`() {
        fixture.unlockAndSync()
        val connections = server.connections
        manager.onBackground()
        timer.runNow()
        assertEquals(connections, server.connections)

        addAndSave("Banque")
        manager.onBackground()
        timer.runNow()
        assertEquals(connections + 1, server.connections)
        assertEquals(SyncState.UP_TO_DATE, state)
        manager.onBackground()
        timer.runNow()
        assertEquals(connections + 1, server.connections)
    }

    @Test
    fun `coupure reseau, etat hors ligne puis reprise`() {
        server.unplug()
        fixture.unlockAndSync()
        assertEquals(SyncState.OFFLINE, state)
        assertFalse(manager.status.value!!.needsAttention)
        assertTrue(timer.delays().isNotEmpty())
        server.failure = null
        fixture.returnLater()
        timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `cle refusee, plus aucun essai automatique meme apres reverrouillage`() {
        server.refuseKey()
        fixture.unlockAndSync()
        assertEquals(SyncCause.AUTHENTICATION, manager.status.value!!.cause)
        addAndSave("Banque")
        manager.onBackground()
        fixture.returnLater()
        timer.runUpTo(Long.MAX_VALUE)
        SessionHolder.lock()
        fixture.unlockAndSync()
        assertEquals(1, server.connections)
        assertEquals(SyncCause.AUTHENTICATION, manager.status.value!!.cause)

        manager.syncNow()
        timer.runNow()
        assertEquals(2, server.connections)
    }

    @Test
    fun `cle refusee pendant un test de connexion, la synchro ne la represente pas`() {
        fixture.unlockAndSync()
        server.refuseKey()
        assertEquals(RemoteException.Kind.AUTHENTICATION, manager.testConnection(fixture.savedSettings())!!.failure())
        val connections = server.connections
        timer.runNow()
        assertEquals(SyncCause.AUTHENTICATION, manager.status.value!!.cause)
        SessionHolder.lock()
        fixture.unlockAndSync()
        assertEquals(connections, server.connections)

        manager.settingsApplied()
        timer.runNow()
        assertEquals(connections, server.connections, "mêmes réglages, même refus")
        server.failure = null
        fixture.settings = "corriges"
        manager.settingsApplied()
        timer.runNow()
        assertEquals(connections + 1, server.connections)
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `premier essai refuse avant toute synchro, la cle n'est pas representee`() {
        fixture.enabled = false
        fixture.unlockAndSync()
        fixture.enabled = true
        server.refuseKey()
        manager.testConnection(fixture.savedSettings())
        manager.settingsApplied()
        timer.runUpTo(Long.MAX_VALUE)
        assertEquals(1, server.connections)
        assertEquals(SyncCause.AUTHENTICATION, manager.status.value!!.cause)
    }

    /** Des réglages retouchés sans être appliqués ne servent à aucune synchro, puis reviennent à l'origine. */
    @Test
    fun `des reglages a moitie saisis ne servent jamais a la synchro`() {
        fixture.unlockAndSync()
        for (partial in listOf("exem", "exemple.te")) {
            fixture.settings = partial
            addAndSave(partial)
            timer.runUpTo(60_000)
            fixture.returnLater()
            manager.syncNow()
            timer.runNow()
        }
        assertEquals(setOf("initiaux"), fixture.hosts.toSet())
        assertEquals(SyncState.UP_TO_DATE, state)

        fixture.settings = "initiaux"
        val connections = server.connections
        manager.settingsApplied()
        timer.runNow()
        assertEquals(connections, server.connections, "même connexion, rien à refaire")
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `un essai refuse avec des valeurs partielles ne suspend pas la synchro en service`() {
        fixture.unlockAndSync()
        server.refuseKey()
        manager.testConnection(fixture.savedSettings().copy(user = "cof"))
        server.failure = null
        addAndSave("Banque")
        timer.runUpTo(60_000)
        assertEquals(SyncState.UP_TO_DATE, state)

        // Appliquées telles quelles malgré le refus : la même clé n'est pas représentée d'elle-même.
        fixture.readSettings = { fixture.savedSettings().copy(user = "cof") }
        val connections = server.connections
        manager.settingsApplied()
        timer.runUpTo(Long.MAX_VALUE)
        assertEquals(connections, server.connections)
        assertEquals(SyncCause.AUTHENTICATION, manager.status.value!!.cause)

        // Puis retour aux valeurs d'origine.
        fixture.readSettings = fixture::savedSettings
        manager.settingsApplied()
        timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `cle refusee deux fois, puis corrigee, la synchro reprend`() {
        server.refuseKey()
        fixture.unlockAndSync()
        manager.testConnection(fixture.savedSettings())
        timer.runNow()
        server.failure = null
        fixture.settings = "corriges"
        manager.settingsApplied()
        timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `un essai reussi relance la synchro suspendue`() {
        server.refuseKey()
        fixture.unlockAndSync()
        server.failure = null
        assertTrue(manager.testConnection(fixture.savedSettings())!!.ok())
        timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, state)
    }

    @Test
    fun `retour rapide au premier plan, pas de synchro inutile`() {
        fixture.unlockAndSync()
        manager.onForeground()
        timer.runNow()
        assertEquals(1, server.connections)
        fixture.returnLater()
        timer.runNow()
        assertEquals(2, server.connections)
    }

    @Test
    fun `un conflit attend le choix, reste connu hors ligne, puis se tranche`() {
        fixture.unlock()
        val id = addAndSave("Banque")
        timer.runNow()
        val other = fixture.other
        other.sync()
        other.edit(id) { it.notes = "ailleurs" }
        other.sync()
        SessionHolder.vaultService!!.updateEntry(
            SessionHolder.vault!!.entries.first { it.id == id }.apply { notes = "ici" }
        )
        SessionHolder.save()
        timer.runUpTo(60_000)
        assertEquals(SyncState.CONFLICTS, state)
        assertEquals("ici", SessionHolder.vault!!.entries.first { it.id == id }.notes)

        server.unplug()
        SessionHolder.lock()
        fixture.unlockAndSync()
        assertEquals(1, manager.status.value!!.conflictCount)
        assertTrue(SyncAction.RESOLVE_CONFLICTS in manager.status.value!!.actions)

        server.failure = null
        val conflict = manager.conflicts().single()
        assertTrue(manager.resolveAll(mapOf(conflict to ConflictStrategy.KEEP_REMOTE)).isEmpty())
        assertEquals("ailleurs", SessionHolder.vault!!.entries.first { it.id == id }.notes)
        timer.runNow()
        assertEquals(SyncState.UP_TO_DATE, state)
        assertEquals(0, manager.status.value!!.conflictCount)
    }

    @Test
    fun `mot de passe change ailleurs, adopte dans la session puis demande au deverrouillage`() {
        fixture.unlockAndSync()
        fixture.other.sync()
        fixture.other.changePassword("Nouveau-P@ss1")
        fixture.other.sync()
        fixture.returnLater()
        timer.runNow()
        assertTrue(manager.status.value!!.passwordChangePending)

        assertFalse(manager.confirmRemotePassword("faux".toCharArray()))
        assertTrue(manager.confirmRemotePassword("Nouveau-P@ss1".toCharArray()))
        assertFalse(manager.status.value!!.passwordChangePending)
        SessionHolder.lock()
        assertNotNull(fixture.unlock("Nouveau-P@ss1"))
    }

    @Test
    fun `changement de mot de passe maitre ici, envoye comme un enregistrement`() {
        val vault = fixture.unlockAndSync()
        fixture.repository.changeMasterPassword(
            SyncFixture.USER, vault, SessionHolder.session!!, "Nouveau-P@ss1".toCharArray()
        )
        SessionHolder.notifySaved()
        assertEquals(SyncState.PENDING, state)
        timer.runUpTo(60_000)
        assertEquals(SyncState.UP_TO_DATE, state)
        assertFalse(manager.status.value!!.passwordChangePending)
    }

    /** L'écran enregistre et verrouille pendant que le moteur attend l'écran : personne ne reste bloqué. */
    @Test
    fun `pas d'interblocage entre l'ecran et le moteur`() {
        val screen = Executors.newSingleThreadExecutor()
        val worker = Executors.newSingleThreadScheduledExecutor()
        try {
            val manager = fixture.newManager(
                SyncScheduler.timerOf(worker), DispatcherVaultThread(screen.asCoroutineDispatcher())
            )
            SessionHolder.init(fixture.repository, manager)
            repeat(10) { round ->
                val connected = CountDownLatch(1)
                server.onConnected = { connected.countDown() }
                screen.submit { fixture.unlock() }.get(10, TimeUnit.SECONDS)
                assertTrue(connected.await(10, TimeUnit.SECONDS))
                repeat(5) { i ->
                    screen.submit { addAndSave("E$round-$i"); manager.syncNow() }.get(10, TimeUnit.SECONDS)
                }
                if (round % 2 == 0) eventually { manager.status.value?.state == SyncState.UP_TO_DATE }
                screen.submit { SessionHolder.lock() }.get(10, TimeUnit.SECONDS)
            }
            server.onConnected = {}
            screen.submit { fixture.unlock() }.get(10, TimeUnit.SECONDS)
            assertEquals(50, SessionHolder.vault!!.entries.size)
            screen.submit { SessionHolder.lock() }.get(10, TimeUnit.SECONDS)
        } finally {
            worker.shutdown()
            screen.shutdown()
        }
    }
}
