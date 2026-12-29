package com.passwordmanager.android.ui.theme

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

/**
 * Mêmes fichiers que l'appli de bureau, où `AppFontsTest` compare les dessins des caractères proches
 * et vérifie les accents.
 */
class FontFilesTest {
    private val desktop = File("../desktop/src/main/resources/fonts")

    @Test
    fun `the embedded fonts are the ones checked on desktop`() {
        val pairs = listOf("Regular", "SemiBold", "Bold").map {
            "atkinson-hyperlegible-next/AtkinsonHyperlegibleNext-$it.ttf" to "atkinson_next_${it.lowercase()}.ttf"
        } + listOf("Regular", "SemiBold").map {
            "atkinson-hyperlegible-mono/AtkinsonHyperlegibleMono-$it.ttf" to "atkinson_mono_${it.lowercase()}.ttf"
        }
        for ((source, copy) in pairs) {
            assertContentEquals(File(desktop, source).readBytes(), File("src/main/res/font", copy).readBytes(), copy)
        }
    }

    @Test
    fun `their licence ships with the app`() {
        for (family in listOf("next", "mono")) {
            val licence = File("src/main/assets/licences/atkinson-hyperlegible-$family-OFL.txt").readText()
            assertTrue("SIL Open Font License, Version 1.1" in licence)
        }
    }
}
