package com.passwordmanager.android.sync

import com.passwordmanager.sync.SyncCause
import com.passwordmanager.sync.SyncState

/** Ce que l'écran montre de la synchro. Ne contient aucun secret. */
data class SyncInfo(
    val state: SyncState,
    /** Cause du dernier résultat. */
    val cause: SyncCause = SyncCause.NONE,
    /** Heure de la dernière synchro réussie de cette session, ou 0. */
    val lastSuccessMillis: Long = 0,
    /** Conflits à trancher, connus aussi hors ligne. */
    val conflictCount: Int = 0,
    /** Le mot de passe maître a été changé sur un autre appareil. */
    val passwordChangePending: Boolean = false,
    /** Erreur du dernier résultat ; porte la clé d'hôte à confirmer. */
    val error: Throwable? = null
) {
    val actions: List<SyncAction>
        get() = buildList {
            if (cause == SyncCause.HOST_KEY) add(SyncAction.CHECK_HOST_KEY)
            if (conflictCount > 0) add(SyncAction.RESOLVE_CONFLICTS)
            if (passwordChangePending) add(SyncAction.CONFIRM_PASSWORD)
            if (cause == SyncCause.REMOTE_VAULT_MISSING) add(SyncAction.RECREATE_REMOTE)
        }

    /** À signaler (sans interrompre) : rien ne se réglera sans l'utilisateur. */
    val needsAttention: Boolean
        get() = actions.isNotEmpty() || state == SyncState.ERROR ||
            state == SyncState.KEY_MISMATCH || state == SyncState.REMOTE_SUSPECT
}

/** Ce que l'utilisateur seul peut décider. */
enum class SyncAction { CHECK_HOST_KEY, RESOLVE_CONFLICTS, CONFIRM_PASSWORD, RECREATE_REMOTE }
