package com.passwordmanager.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.passwordmanager.android.R
import com.passwordmanager.android.sync.SyncAction
import com.passwordmanager.android.sync.SyncInfo
import com.passwordmanager.android.ui.audit.SecurityAuditContent
import com.passwordmanager.android.ui.audit.SecurityAuditUiState
import com.passwordmanager.android.ui.generator.GeneratorActions
import com.passwordmanager.android.ui.generator.GeneratorContent
import com.passwordmanager.android.ui.generator.GeneratorUiState
import com.passwordmanager.android.ui.settings.SettingsActions
import com.passwordmanager.android.ui.settings.SettingsContent
import com.passwordmanager.android.ui.settings.SettingsUiState
import com.passwordmanager.android.ui.sync.ConflictResolutionScreen
import com.passwordmanager.android.ui.theme.PasswordManagerTheme
import com.passwordmanager.android.ui.vault.EntryDetailContent
import com.passwordmanager.android.ui.vault.EntryDetails
import com.passwordmanager.android.ui.vault.VaultFilters
import com.passwordmanager.android.ui.vault.VaultKind
import com.passwordmanager.android.ui.vault.VaultListActions
import com.passwordmanager.android.ui.vault.VaultListContent
import com.passwordmanager.android.ui.vault.VaultListUiState
import com.passwordmanager.android.ui.vault.VaultRow
import com.passwordmanager.sync.EntryType
import com.passwordmanager.sync.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** L'essentiel de chaque écran, sans Hilt ni coffre, sur un petit téléphone au texte agrandi à 200 %. */
@RunWith(AndroidJUnit4::class)
class ScreensInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private fun text(id: Int, vararg args: Any) = resources.getString(id, *args)

    private fun show(fontScale: Float = 2f, content: @Composable () -> Unit) = rule.setContent {
        PasswordManagerTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.requiredSize(360.dp, 640.dp).testTag(SCREEN)) { content() }
            }
        }
    }

    /** Visible, et en entier au-dessus du bas de l'écran. */
    private fun SemanticsNodeInteraction.assertInsideScreen() {
        assertIsDisplayed()
        val screen = rule.onNodeWithTag(SCREEN).getUnclippedBoundsInRoot()
        assertTrue(getUnclippedBoundsInRoot().bottom <= screen.bottom)
    }

    /**
     * Zone qui répond au doigt, et non le dessin : Material dessine un bouton d'icône sur 40 dp mais lui
     * réserve 48 dp.
     */
    private fun SemanticsNodeInteraction.assertTouchable() = apply {
        val touch = fetchSemanticsNode().touchBoundsInRoot
        val least = with(rule.density) { 48.dp.toPx() } - 1f
        assertTrue("zone de ${touch.width} x ${touch.height} px", touch.width >= least && touch.height >= least)
    }

    /** Chaque bouton a sa zone de 48 dp, sans empiéter sur celle d'un voisin. */
    private fun assertTouchableApart(vararg descriptions: Int) {
        val zones = descriptions.map {
            rule.onNodeWithContentDescription(text(it)).assertTouchable().fetchSemanticsNode().touchBoundsInRoot.deflate(1f)
        }
        for (i in zones.indices) for (j in 0 until i) {
            assertTrue("${text(descriptions[i])} / ${text(descriptions[j])}", !zones[i].overlaps(zones[j]))
        }
    }

    private val rows = listOf(
        VaultRow("1", EntryType.PASSWORD, "Gmail", "e@x.fr", favorite = true),
        VaultRow("2", EntryType.APP, "Banque")
    )

    // --- Coffre ---

    @Test
    fun laListeSeFiltreEtSeCherche() {
        var state by mutableStateOf(VaultListUiState(rows = rows, total = 2))
        show(fontScale = 1f) {
            VaultListContent(
                state, sync = null,
                actions = VaultListActions(
                    setFilters = { state = state.copy(filters = it) },
                    search = { state = state.copy(query = it) }
                )
            )
        }
        rule.onNodeWithText(text(R.string.tab_applications)).performClick().assertIsSelected()
        assertEquals(VaultKind.APPS, state.filters.kind)
        rule.onNodeWithText(text(R.string.filter_favorites_only)).performScrollTo().performClick()
        assertEquals(VaultFilters(kind = VaultKind.APPS, favoritesOnly = true), state.filters)

        rule.onNodeWithText(text(R.string.vault_search)).performTextInput("gm")
        rule.onNodeWithContentDescription(text(R.string.vault_search_clear)).assertTouchable().performClick()
        assertEquals("", state.query)
    }

    @Test
    fun chaqueLigneSeCopieDUnBoutonOuDepuisTalkBack() {
        val copied = mutableListOf<String>()
        show { VaultListContent(VaultListUiState(rows = rows, total = 2), null, VaultListActions(copy = { copied += it.id; true })) }
        rule.onNodeWithContentDescription("${text(R.string.entry_copy_password)}, Gmail").assertTouchable().performClick()
        assertEquals(listOf("1"), copied)

        val actions = rule.onNode(hasText("Banque") and hasClickAction()).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(
            listOf(text(R.string.entry_copy_pin), text(R.string.favorite_add), text(R.string.vault_select)),
            actions.map { it.label }
        )
        rule.runOnIdle { actions.first().action() }
        assertEquals(listOf("1", "2"), copied)
    }

    @Test
    fun verrouillerRechercherEtAjouterOntUneDescription() {
        show { VaultListContent(VaultListUiState(rows = rows, total = 2), null, VaultListActions()) }
        assertTouchableApart(R.string.menu_lock, R.string.vault_new_entry, R.string.vault_filter_sort)
        rule.onNodeWithContentDescription(text(R.string.vault_new_entry)).assertInsideScreen()
    }

    @Test
    fun unConflitSeVoitEtMeneAuChoix() {
        var action: SyncAction? = null
        show {
            VaultListContent(
                VaultListUiState(rows = rows, total = 2), SyncInfo(SyncState.CONFLICTS, conflictCount = 2),
                VaultListActions(syncAction = { action = it })
            )
        }
        rule.onNodeWithText(text(R.string.sync_notice_conflicts)).performClick()
        assertEquals(SyncAction.RESOLVE_CONFLICTS, action)
    }

    // --- Autres écrans : le bas reste atteignable ---

    @Test
    fun laFicheMontreSesBoutonsDeCopieEtDefileJusquEnBas() {
        val copied = mutableListOf<String>()
        val entry = EntryDetails(
            "1", EntryType.PASSWORD, "Gmail", username = "moi", email = "e@x.fr", url = "x.fr", category = "Email",
            notes = "une note\n".repeat(20) + "la fin", hasSecret = true
        )
        show { EntryDetailContent(entry, { "secret" }, {}, {}, {}, {}, {}, { copied += it }, {}) }
        rule.onNodeWithText(text(R.string.entry_copy_password)).assertInsideScreen()
        rule.onNodeWithText(text(R.string.entry_copy_password)).performClick()
        rule.onNodeWithText(text(R.string.entry_copy_username)).performClick()
        assertEquals(listOf("secret", "moi"), copied)
        rule.onNodeWithText("la fin", substring = true).performScrollTo().assertIsDisplayed()
        // Le secret reste masqué tant qu'on ne le demande pas.
        rule.onNodeWithText("secret").assertDoesNotExist()
        assertTouchableApart(R.string.common_back, R.string.favorite_add, R.string.vault_edit_entry, R.string.vault_menu)
    }

    @Test
    fun leGenerateurRegleLaLongueurEtDefile() {
        var length = 0
        val state = GeneratorUiState(password = "aB3$".repeat(32).toCharArray(), length = 128)
        show { GeneratorContent(state, null, null, GeneratorActions(setLength = { length = it })) }
        rule.onNodeWithText(text(R.string.generator_copy)).assertInsideScreen()
        rule.onNodeWithContentDescription(text(R.string.generator_shorter)).performScrollTo().assertTouchable().performClick()
        assertEquals(127, length)
        rule.onNodeWithText(text(R.string.generator_exclude_ambiguous)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun lesReglagesDefilentJusquALExport() {
        var exported = false
        show { SettingsContent(SettingsUiState(), null, SettingsActions(export = { exported = true })) }
        rule.onNodeWithText(text(R.string.menu_export)).performScrollTo().assertIsDisplayed().performClick()
        assertTrue(exported)
    }

    @Test
    fun lAuditDitCombienRevoirEtDefileJusquEnBas() {
        show { SecurityAuditContent(SecurityAuditUiState(toReview = 3), {}, {}) }
        rule.onNodeWithText(resources.getQuantityString(R.plurals.audit_to_review, 3, 3)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.audit_weak_passwords)).performScrollTo().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.audit_collapsed))
        )
        rule.onNodeWithText(text(R.string.audit_stat_oldest)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun lesConflitsGardentLeBoutonAppliquerALEcran() {
        show { ConflictResolutionScreen(emptyList(), emptyMap(), changed = false, enabled = true, { _, _ -> }, {}, {}, {}) }
        rule.onNodeWithText(text(R.string.sync_conflicts_apply), substring = true).assertInsideScreen()
        rule.onNodeWithText(text(R.string.sync_conflicts_all_remote)).performScrollTo().assertTouchable()
        rule.onRoot().assertIsDisplayed()
    }

    private companion object {
        const val SCREEN = "ecran"
    }
}
