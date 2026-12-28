package com.passwordmanager.android.sync

import com.passwordmanager.android.data.SecretClipboard
import com.passwordmanager.android.data.SessionHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Verrouillage automatique et synchro quand l'appli passe en arrière-plan ou en revient. Lié à
 * l'appli, pas à l'activité : celle-ci peut être détruite pendant que le coffre reste ouvert.
 * À appeler sur le thread de l'écran, sauf les avis de [SessionHolder.Listener].
 */
class SessionGuard(
    private val sessionHolder: SessionHolder,
    private val syncManager: SyncManager,
    private val autoLockMinutes: () -> Int,
    private val scope: CoroutineScope,
    /** Horloge qui avance aussi pendant la veille, en millisecondes. */
    private val clock: () -> Long,
    private val clipboard: SecretClipboard,
    private val screenOn: () -> Boolean
) : SessionHolder.Listener {
    private var lockJob: Job? = null
    private var deadline: Long? = null
    private var foreground = false

    /**
     * Le déverrouillage prend du temps et peut finir après le départ de l'appli ou l'extinction de
     * l'écran, dont les avis n'ont alors rien trouvé à verrouiller.
     */
    override fun onUnlocked() {
        val unlockedAt = clock()
        scope.launch {
            when {
                !sessionHolder.isUnlocked() -> Unit
                !screenOn() -> sessionHolder.lock()
                !foreground -> armLock(unlockedAt)
            }
        }
    }

    override fun onLocked() = clipboard.clearOwn()

    fun onBackground() {
        foreground = false
        if (!sessionHolder.isUnlocked()) return
        syncManager.onBackground()
        armLock(clock())
    }

    private fun armLock(since: Long) {
        val delayMillis = autoLockMinutes() * 60_000L
        deadline = since + delayMillis
        lockJob?.cancel()
        lockJob = scope.launch {
            delay(delayMillis)
            sessionHolder.lock()
        }
    }

    fun onForeground() {
        foreground = true
        lockJob?.cancel()
        lockJob = null
        // Le système peut geler l'appli : le délai a pu passer sans que la minuterie tourne.
        val expired = deadline?.let { clock() >= it } ?: false
        deadline = null
        if (expired) sessionHolder.lock() else syncManager.onForeground()
    }
}
