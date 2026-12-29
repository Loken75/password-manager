package com.passwordmanager.android.data

import com.passwordmanager.android.test.FakeSystemClipboard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SecretClipboardTest {
    private val system = FakeSystemClipboard()
    private val scope = TestScope()
    private var delaySeconds = 30
    private val clipboard = SecretClipboard(system, scope) { delaySeconds }

    private fun elapse(seconds: Int) {
        scope.advanceTimeBy(seconds * 1000L)
        scope.runCurrent()
    }

    @Test
    fun `le secret s'efface apres le delai, compte depuis la derniere copie`() {
        clipboard.copy("un")
        elapse(20)
        clipboard.copy("deux")
        elapse(29)
        assertEquals("deux", system.content)
        elapse(1)
        assertEquals("", system.content)
    }

    @Test
    fun `le delai est celui des reglages, relu a chaque copie`() {
        delaySeconds = 90
        clipboard.copy("long")
        elapse(89)
        assertEquals("long", system.content)
        elapse(1)
        assertEquals("", system.content)
        delaySeconds = 10
        clipboard.copy("court")
        elapse(10)
        assertEquals("", system.content)
    }

    @Test
    fun `ce que l'utilisateur a copie ailleurs reste, au delai comme au verrouillage`() {
        clipboard.copy("secret")
        system.copyElsewhere("adresse")
        elapse(30)
        assertEquals("adresse", system.content)

        clipboard.copy("secret")
        system.copyElsewhere("adresse")
        clipboard.clearOwn()
        assertEquals("adresse", system.content)
    }

    @Test
    fun `contenu cache par le systeme, efface dans le doute`() {
        clipboard.copy("secret")
        system.readable = false
        clipboard.clearOwn()
        assertEquals("", system.content)
    }

    @Test
    fun `rien n'a ete copie ici, rien n'est efface`() {
        system.copyElsewhere("adresse")
        system.readable = false
        clipboard.clearOwn()
        assertEquals("adresse", system.content)
    }

    @Test
    fun `ecran eteint, toujours efface`() {
        system.copyElsewhere("adresse")
        clipboard.clearAlways()
        assertEquals("", system.content)
    }
}
