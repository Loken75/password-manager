package com.passwordmanager.android.ui.audit

import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.test.MainDispatcherExtension
import com.passwordmanager.android.test.TestSessionHelper
import com.passwordmanager.security.HibpChecker
import com.passwordmanager.vault.Vault
import com.passwordmanager.vault.PasswordEntry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@ExtendWith(MainDispatcherExtension::class)
class SecurityAuditViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var vault: Vault

    @BeforeEach
    fun setUp() {
        vault = TestSessionHelper.unlockWithEmptyVault(tempDir)
    }

    @AfterEach
    fun tearDown() {
        SessionHolder.lock()
    }

    @Test
    fun `audit on empty vault has zero issues`() {
        val viewModel = SecurityAuditViewModel(SessionHolder)
        val state = viewModel.uiState.value
        assertEquals(0, state.totalIssues)
        assertTrue(state.weakEntries.isEmpty())
        assertTrue(state.duplicateEntries.isEmpty())
        assertTrue(state.oldEntries.isEmpty())
    }

    @Test
    fun `weak passwords are detected`() {
        val entry = PasswordEntry("Weak", "u", "abc".toCharArray(), "", "", "Cat", null)
        SessionHolder.vaultService!!.addEntry(entry)
        val viewModel = SecurityAuditViewModel(SessionHolder)
        assertTrue(viewModel.uiState.value.weakEntries.isNotEmpty())
    }

    @Test
    fun `duplicate passwords are detected`() {
        SessionHolder.vaultService!!.addEntry(
            PasswordEntry("Site1", "u", "SameP@ssword123!".toCharArray(), "", "", "Cat", null)
        )
        SessionHolder.vaultService!!.addEntry(
            PasswordEntry("Site2", "u", "SameP@ssword123!".toCharArray(), "", "", "Cat", null)
        )
        val viewModel = SecurityAuditViewModel(SessionHolder)
        assertTrue(viewModel.uiState.value.duplicateEntries.isNotEmpty())
    }

    @Test
    fun `old passwords are detected`() {
        val old = PasswordEntry("Old", "u", "p@ssW0rd!123".toCharArray(), "", "", "Cat", null)
        // Use a fixed ISO 8601 timestamp well in the past (200+ days)
        old.updatedAt = "2024-01-01T00:00:00Z"
        vault.addEntry(old)

        val viewModel = SecurityAuditViewModel(SessionHolder)
        assertTrue(viewModel.uiState.value.oldEntries.isNotEmpty())
    }

    @Test
    fun `totalIssues sums all categories`() {
        // Add weak
        SessionHolder.vaultService!!.addEntry(
            PasswordEntry("Weak", "u", "abc".toCharArray(), "", "", "Cat", null)
        )
        // Add duplicates
        SessionHolder.vaultService!!.addEntry(
            PasswordEntry("Dup1", "u", "SameP@ssword123!".toCharArray(), "", "", "Cat", null)
        )
        SessionHolder.vaultService!!.addEntry(
            PasswordEntry("Dup2", "u", "SameP@ssword123!".toCharArray(), "", "", "Cat", null)
        )

        val viewModel = SecurityAuditViewModel(SessionHolder)
        val state = viewModel.uiState.value
        assertEquals(state.weakEntries.size + state.duplicateEntries.size + state.oldEntries.size, state.totalIssues)
        assertTrue(state.totalIssues > 0)
    }

    @Test
    fun `une entree qui cumule les defauts n'est a revoir qu'une fois`() {
        val service = SessionHolder.vaultService!!
        for (title in listOf("A", "B")) {
            service.addEntry(PasswordEntry(title, "u", "azerty".toCharArray(), "", "", "Cat", null))
        }
        val state = SecurityAuditViewModel(SessionHolder).uiState.value
        assertEquals(4, state.totalIssues)
        assertEquals(2, state.toReview)
    }

    /** Témoin du défaut : hors ligne, l'audit annonçait une vérification faite, sans aucune fuite. */
    @Test
    fun `une verification sans reponse n'est pas une bonne nouvelle`() {
        val offline = SecurityAuditUiState(isCheckingBreaches = true).withScan(HibpChecker.Scan(emptyList(), true))
        assertTrue(offline.breachError)
        assertFalse(offline.breachesChecked)
        assertFalse(offline.isCheckingBreaches)
        assertTrue(SecurityAuditUiState().withScan(HibpChecker.Scan(emptyList(), false)).breachesChecked)
    }

    @Test
    fun `une fuite deja connue reste si la verification suivante echoue`() {
        val leaked = PasswordEntry("Fuite", "u", "abc".toCharArray(), "", "", "Cat", null)
        val known = SecurityAuditUiState().withScan(HibpChecker.Scan(listOf(leaked), false))
        val after = known.withScan(HibpChecker.Scan(emptyList(), true))
        assertEquals(listOf(leaked), after.breachedEntries)
        assertEquals(1, after.toReview)
    }

    /** Témoin du défaut : un mot de passe changé restait annoncé comme fuité. */
    @Test
    fun `un mot de passe change n'est plus signale`() {
        val leaked = PasswordEntry("Fuite", "u", "abc".toCharArray(), "", "", "Cat", null)
        val scan = HibpChecker.Scan(listOf(leaked), false)
        val state = SecurityAuditUiState().withScan(scan)
        assertEquals(listOf(leaked), state.scans.flatMap { it.stillBreached(listOf(leaked)) })
        leaked.password = "autre".toCharArray()
        assertTrue(state.scans.flatMap { it.stillBreached(listOf(leaked)) }.isEmpty())
    }
}
