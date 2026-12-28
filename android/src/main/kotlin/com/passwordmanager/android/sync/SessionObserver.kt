package com.passwordmanager.android.sync

import com.passwordmanager.crypto.VaultSession
import com.passwordmanager.vault.Vault
import kotlinx.coroutines.flow.StateFlow

/** Ce que [com.passwordmanager.android.data.SessionHolder] signale à la synchro. */
interface SessionObserver {
    /** Change quand une synchro a modifié le coffre : les écrans se relisent. */
    val vaultChanges: StateFlow<Long>

    fun onUnlocked(vault: Vault, session: VaultSession, username: String)

    /** L'utilisateur vient d'enregistrer une modification. Jamais appelé pour une fusion. */
    fun onSaved()

    /** Appelé avant d'effacer le coffre et la session. Doit rendre la main aussitôt. */
    fun onLocking()
}
