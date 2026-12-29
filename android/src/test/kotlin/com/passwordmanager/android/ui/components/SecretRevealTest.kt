package com.passwordmanager.android.ui.components

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SecretRevealTest {
    private val scope = TestScope()
    private val reveal = SecretReveal(scope)

    private fun elapse(seconds: Int) {
        scope.advanceTimeBy(seconds * 1000L)
        scope.runCurrent()
    }

    @Test
    fun `masque au depart, chaque appui bascule`() {
        assertFalse(reveal.visible)
        reveal.toggle()
        assertTrue(reveal.visible)
        reveal.toggle()
        assertFalse(reveal.visible)
    }

    @Test
    fun `le secret se remasque seul apres trente secondes`() {
        reveal.toggle()
        elapse(29)
        assertTrue(reveal.visible)
        elapse(1)
        assertFalse(reveal.visible)
    }

    @Test
    fun `remasquer puis remontrer repart pour trente secondes`() {
        reveal.toggle()
        elapse(20)
        reveal.hide()
        reveal.toggle()
        elapse(20)
        assertTrue(reveal.visible)
        elapse(10)
        assertFalse(reveal.visible)
    }
}
