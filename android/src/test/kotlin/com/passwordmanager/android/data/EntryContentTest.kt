package com.passwordmanager.android.data

import com.passwordmanager.android.test.passwordEntry
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.Vault
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class EntryContentTest {

    private val old = "2020-01-01T00:00:00Z"

    private fun entry(id: String, title: String, notes: String = "") = passwordEntry(title).apply {
        this.id = id
        this.notes = notes
        updatedAt = old
    }

    @Test
    fun `seuls les champs differents sont montres`() {
        val a = entry("1", "Banque", "a")
        val b = entry("1", "Banque", "b")
        assertEquals(listOf(EntryField.NOTES), differingFields(a, b))
        b.password = "autre".toCharArray()
        b.isFavorite = true
        assertEquals(listOf(EntryField.PASSWORD, EntryField.NOTES, EntryField.FAVORITE), differingFields(a, b))
        assertEquals(
            listOf(EntryField.PIN),
            differingFields(AppEntry("T", "u", "12".toCharArray(), ""), AppEntry("T", "u", "34".toCharArray(), ""))
        )
    }

    @Test
    fun `l'import n'ecrase rien, ignore l'identique et date ce qu'il ajoute`() {
        val target = Vault("a").apply {
            addEntry(entry("meme", "Meme"))
            addEntry(entry("change", "Ici"))
            addEntry(entry("supprimee", "Partie").apply { markDeleted() })
        }
        val source = Vault("b").apply {
            addEntry(entry("meme", "Meme"))
            addEntry(entry("change", "Ailleurs"))
            addEntry(entry("supprimee", "Partie"))
            addEntry(entry("neuve", "Neuve"))
            addEntry(entry("marque", "Marque").apply { markDeleted() })
        }
        val deletedAt = target.entries.first { it.id == "supprimee" }.deletedAt

        assertEquals(3, importEntries(target, source))

        val active: List<PasswordEntry> = target.entries.filter { !it.isDeleted }
        assertEquals(listOf("Ailleurs", "Ici", "Meme", "Neuve", "Partie"), active.map { it.title }.sorted())
        assertEquals("Ici", active.first { it.id == "change" }.title)
        assertNotEquals("change", active.first { it.title == "Ailleurs" }.id)
        for (title in listOf("Ailleurs", "Neuve", "Partie")) {
            assertTrue(active.first { it.title == title }.updatedAt > old, title)
        }
        assertTrue(active.first { it.title == "Partie" }.updatedAt >= deletedAt)
        assertEquals(old, active.first { it.title == "Meme" }.updatedAt)
    }
}
