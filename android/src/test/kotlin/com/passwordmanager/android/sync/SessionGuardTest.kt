package com.passwordmanager.android.sync

import com.passwordmanager.android.data.SecretClipboard
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.test.FakeSystemClipboard
import com.passwordmanager.android.test.SyncFixture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SessionGuardTest {

    private val fixture = SyncFixture()
    private val scope = TestScope()
    private var now = 0L
    private var screenOn = true
    private val system = FakeSystemClipboard()
    private val clipboard = SecretClipboard(system, scope) { 30 }
    private val guard = SessionGuard(SessionHolder, fixture.manager, { 15 }, scope, { now }, clipboard, { screenOn })

    @BeforeEach
    fun setUp() {
        SessionHolder.listener = guard
        guard.onForeground()
        fixture.unlockAndSync()
        scope.runCurrent()
    }

    @AfterEach
    fun tearDown() {
        SessionHolder.lock()
        SessionHolder.listener = null
    }

    private fun elapse(minutes: Int) {
        now += minutes * 60_000L
        fixture.now += minutes * 60_000L
        scope.advanceTimeBy(minutes * 60_000L)
        scope.runCurrent()
    }

    @Test
    fun `verrouille apres le delai, sans attendre une activite`() {
        guard.onBackground()
        elapse(14)
        assertTrue(SessionHolder.isUnlocked())
        elapse(1)
        assertFalse(SessionHolder.isUnlocked())
    }

    @Test
    fun `deverrouillage au premier plan, aucune echeance`() {
        elapse(60)
        assertTrue(SessionHolder.isUnlocked())
    }

    @Test
    fun `deverrouillage termine en arriere-plan, l'echeance court quand meme`() {
        SessionHolder.lock()
        guard.onBackground()
        fixture.unlock()
        scope.runCurrent()
        elapse(14)
        assertTrue(SessionHolder.isUnlocked())
        elapse(1)
        assertFalse(SessionHolder.isUnlocked())
    }

    @Test
    fun `deverrouillage termine en arriere-plan, appli gelee ensuite, verrouillee au retour`() {
        SessionHolder.lock()
        guard.onBackground()
        fixture.unlock()
        now += 16 * 60_000L // gelée avant même que l'avis soit traité
        scope.runCurrent()
        guard.onForeground()
        assertFalse(SessionHolder.isUnlocked())
    }

    @Test
    fun `deverrouillage termine ecran eteint, verrouille aussitot`() {
        SessionHolder.lock()
        screenOn = false
        fixture.unlock()
        scope.runCurrent()
        assertFalse(SessionHolder.isUnlocked())
    }

    @Test
    fun `tout verrouillage efface le secret copie`() {
        clipboard.copy("secret")
        SessionHolder.lock()
        assertEquals("", system.content)
    }

    @Test
    fun `retour avant le delai, coffre ouvert et synchro`() {
        guard.onBackground()
        elapse(10)
        val before = fixture.server.connections
        guard.onForeground()
        fixture.timer.runNow()
        assertEquals(before + 1, fixture.server.connections)
        elapse(20)
        assertTrue(SessionHolder.isUnlocked())
    }

    @Test
    fun `appli gelee par le systeme, verrouillee au retour si le delai est passe`() {
        guard.onBackground()
        now += 16 * 60_000L // la minuterie, gelée, n'a pas avancé
        guard.onForeground()
        assertFalse(SessionHolder.isUnlocked())
    }
}
