package com.passwordmanager.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/** Un petit texte se lit à partir de 4,5 pour 1 (WCAG AA), sur tous les fonds où l'appli le pose. */
class ContrastTest {

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun surfaces(scheme: ColorScheme) = mapOf(
        "surface" to scheme.surface,
        "surfaceContainerLow" to scheme.surfaceContainerLow,
        "surfaceContainer" to scheme.surfaceContainer,
        "surfaceContainerHigh" to scheme.surfaceContainerHigh
    )

    private fun check(texts: Map<String, Color>, surfaces: Map<String, Color>) {
        val weak = texts.flatMap { (text, color) ->
            surfaces.filter { contrast(color, it.value) < 4.5f }
                .map { "$text sur ${it.key} : ${contrast(color, it.value)}" }
        }
        assertTrue(weak.isEmpty(), weak.joinToString("\n"))
    }

    private fun strengthTexts(colors: AppColors) = mapOf(
        "faible" to colors.statusWeakText, "moyen" to colors.statusMediumText,
        "fort" to colors.statusStrongText, "très fort" to colors.statusVeryStrongText
    )

    private fun schemeTexts(scheme: ColorScheme) = mapOf(
        "texte" to scheme.onSurface, "texte secondaire" to scheme.onSurfaceVariant,
        "accent" to scheme.primary, "erreur" to scheme.error
    )

    @Test
    fun `les textes de force se lisent en clair et en sombre`() {
        check(strengthTexts(LightAppColors), surfaces(LightColorScheme))
        check(strengthTexts(DarkAppColors), surfaces(DarkColorScheme))
    }

    /** À partir d'Android 12 les fonds suivent le fond d'écran : la palette de base sert de repère. */
    @Test
    fun `ils se lisent aussi sur les fonds de Material You`() {
        check(strengthTexts(LightAppColors), mapOf("surface" to Color(0xFFFEF7FF), "surfaceContainerHigh" to Color(0xFFECE6F0)))
        check(strengthTexts(DarkAppColors), mapOf("surface" to Color(0xFF141218), "surfaceContainerHigh" to Color(0xFF2B2930)))
    }

    @Test
    fun `les textes secondaires, les accents et les erreurs aussi`() {
        check(schemeTexts(LightColorScheme), surfaces(LightColorScheme))
        check(schemeTexts(DarkColorScheme), surfaces(DarkColorScheme))
    }
}
