package com.passwordmanager.android.data

import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.SshKeyEntry
import com.passwordmanager.vault.VaultItem

/** Champs d'une entrée que l'utilisateur peut comparer. */
enum class EntryField {
    TITLE, USERNAME, EMAIL, PASSWORD, PIN, PRIVATE_KEY, URL, CATEGORY, TAGS, KEY_TYPE, FINGERPRINT, NOTES, FAVORITE;

    val isSecret: Boolean get() = this == PASSWORD || this == PIN || this == PRIVATE_KEY
}

/** Champs non secrets et non vides. FAVORITE n'est présent que s'il est coché. */
fun VaultItem.plainFields(): Map<EntryField, String> = buildMap {
    fun add(field: EntryField, value: String?) { if (!value.isNullOrEmpty()) put(field, value) }
    val item = this@plainFields
    add(EntryField.TITLE, item.title)
    when (item) {
        is PasswordEntry -> {
            add(EntryField.USERNAME, item.username)
            add(EntryField.EMAIL, item.email)
            add(EntryField.URL, item.url)
            add(EntryField.CATEGORY, item.category)
            add(EntryField.TAGS, item.tags?.joinToString(", "))
        }
        is AppEntry -> add(EntryField.USERNAME, item.username)
        is SshKeyEntry -> {
            add(EntryField.KEY_TYPE, item.keyType)
            add(EntryField.FINGERPRINT, item.fingerprint)
        }
    }
    add(EntryField.NOTES, item.notes)
    if (item.isFavorite) put(EntryField.FAVORITE, "")
}

fun VaultItem.secretField(): EntryField = when (this) {
    is PasswordEntry -> EntryField.PASSWORD
    is AppEntry -> EntryField.PIN
    else -> EntryField.PRIVATE_KEY
}

/** Copie du secret, à effacer par l'appelant. */
fun VaultItem.copySecret(): CharArray? = when (this) {
    is PasswordEntry -> password
    is AppEntry -> pin
    is SshKeyEntry -> privateKey
    else -> null
}

/** Champs qui diffèrent entre deux versions d'une même entrée, dans l'ordre d'affichage. */
fun differingFields(a: VaultItem, b: VaultItem): List<EntryField> {
    val left = a.plainFields()
    val right = b.plainFields()
    val secret = a.secretField()
    return EntryField.entries.filter { field ->
        if (field.isSecret) field == secret && !sameSecret(a, b) else left[field] != right[field]
    }
}

private fun sameSecret(a: VaultItem, b: VaultItem): Boolean {
    val left = a.copySecret() ?: CharArray(0)
    val right = b.copySecret() ?: CharArray(0)
    try {
        return left.contentEquals(right)
    } finally {
        SecureWiper.wipe(left)
        SecureWiper.wipe(right)
    }
}
