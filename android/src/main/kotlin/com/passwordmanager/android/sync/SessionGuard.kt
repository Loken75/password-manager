package com.passwordmanager.android.sync

import com.passwordmanager.android.data.SessionHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Verrouillage automatique et synchro quand l'appli passe en arrière-plan ou en revient. Lié à
 * l'appli, pas à l'activité : celle-ci peut être détruite pendant que le coffre reste ouvert.
 * À appeler sur le thread de l'écran.
 */
class SessionGuard(
    private val sessionHolder: SessionHolder,
    private val syncManager: SyncManager,
    private val autoLockMinutes: () -> Int,
    private val scope: CoroutineScope,
    /** Horloge qui avance aussi pendant la veille, en millisecondes. */
    private val clock: () -> Long
) {
    private var lockJob: Job? = null
    private var deadline: Long? = null

    fun onBackground() {
        if (!sessionHolder.isUnlocked()) return
        syncManager.onBackground()
        val delayMillis = autoLockMinutes() * 60_000L
        deadline = clock() + delayMillis
        lockJob?.cancel()
        lockJob = scope.launch {
            delay(delayMillis)
            sessionHolder.lock()
        }
    }

    fun onForeground() {
        lockJob?.cancel()
        lockJob = null
        // Le système peut geler l'appli : le délai a pu passer sans que la minuterie tourne.
        val expired = deadline?.let { clock() >= it } ?: false
        deadline = null
        if (expired) sessionHolder.lock() else syncManager.onForeground()
    }
}
