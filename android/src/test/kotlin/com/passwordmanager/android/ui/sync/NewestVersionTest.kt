package com.passwordmanager.android.ui.sync

import com.passwordmanager.vault.PasswordEntry
import org.junit.jupiter.api.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

class NewestVersionTest {

    private fun entry(updated: String?, deleted: String? = null) =
        PasswordEntry("Gmail", "u", "x".toCharArray(), "", "", "", listOf()).apply {
            updatedAt = updated
            if (deleted != null) {
                isDeleted = true
                deletedAt = deleted
            }
        }

    @Test
    fun `la plus recente, une suppression comptant a sa date`() {
        val old = entry("2026-01-01T08:00:00Z")
        val new = entry("2026-02-01T08:00:00Z")
        assertSame(new, newestOf(old, new))
        assertSame(new, newestOf(new, old))
        val deleted = entry("2025-01-01T08:00:00Z", deleted = "2026-03-01T08:00:00Z")
        assertSame(deleted, newestOf(new, deleted))
    }

    @Test
    fun `sans date sure, aucune n'est designee`() {
        val dated = entry("2026-01-01T08:00:00Z")
        assertNull(newestOf(dated, entry("2026-01-01T08:00:00Z")))
        assertNull(newestOf(dated, entry(null)))
        assertNull(newestOf(entry("hier"), dated))
    }
}
