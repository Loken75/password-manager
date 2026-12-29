package com.passwordmanager.android.ui.vault

import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.sync.EntryType
import com.passwordmanager.util.SecureWiper
import com.passwordmanager.vault.AppEntry
import com.passwordmanager.vault.BaseVaultService
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.VaultItem

/** Mot de passe ou application [id], sauf si elle est supprimée. Les clés SSH vivent dans les réglages. */
fun SessionHolder.findEntry(id: String): VaultItem? {
    val service = vaultService ?: return null
    return service.passwordService.activeList.find { it.id == id }
        ?: service.appService.activeList.find { it.id == id }
}

fun SessionHolder.serviceOf(item: VaultItem): BaseVaultService<out VaultItem>? = when (item) {
    is PasswordEntry -> vaultService?.passwordService
    is AppEntry -> vaultService?.appService
    else -> null
}

/** Texte en clair du mot de passe ou du code, ou `null` s'il n'y en a pas. */
fun SessionHolder.readSecret(id: String): String? {
    val item = findEntry(id) ?: return null
    val secret = EntryType.of(item).copySecret(item) ?: return null
    return String(secret).also { SecureWiper.wipe(secret) }.ifEmpty { null }
}
