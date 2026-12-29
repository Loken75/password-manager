package com.passwordmanager.android.ui

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * TalkBack ne lit un bouton d'icône que par la description de son icône. Lu dans les sources : tous
 * les écrans sont couverts, y compris ceux à venir.
 */
class ScreenReaderTest {
    private val sources = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
        .associate { it.name to it.readText() }

    /** Contenu du bloc `{ … }` qui suit chaque appel à [call]. */
    private fun blocksOf(call: String, source: String): List<String> =
        Regex("\\b$call\\(").findAll(source).map { match ->
            val end = closing(source, match.range.last, '(', ')')
            val open = source.indexOf('{', end)
            if (open < 0 || source.substring(end + 1, open).isNotBlank()) ""
            else source.substring(open, closing(source, open, '{', '}'))
        }.toList()

    private fun closing(source: String, open: Int, up: Char, down: Char): Int {
        var depth = 0
        for (i in open until source.length) {
            if (source[i] == up) depth++
            if (source[i] == down && --depth == 0) return i
        }
        error("bloc non fermé")
    }

    @Test
    fun `chaque bouton d'icone a une description`() {
        val buttons = listOf("IconButton", "FloatingActionButton", "SmallFloatingActionButton")
        var checked = 0
        val silent = sources.flatMap { (name, source) ->
            buttons.flatMap { blocksOf(it, source) }.filter { it.isNotEmpty() }
                .onEach { checked++ }
                .filter { "contentDescription = null" in it || "contentDescription" !in it }
                .map { "$name : ${it.lines().take(3).joinToString(" ") { line -> line.trim() }}" }
        }
        assertEquals(emptyList(), silent)
        assertTrue(checked >= 8, "le test ne trouve plus les boutons ($checked)")
    }

    @Test
    fun `aucune description n'est ecrite en dur`() {
        val literal = Regex("contentDescription\\s*=\\s*(if\\s*\\([^)]*\\)\\s*)?\"")
        assertEquals(emptyList(), sources.filterValues { literal.containsMatchIn(it) }.keys.toList())
    }
}
