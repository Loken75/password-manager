package com.passwordmanager.android.data

import com.passwordmanager.android.test.passwordEntry
import com.passwordmanager.vault.AppEntry
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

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
}
