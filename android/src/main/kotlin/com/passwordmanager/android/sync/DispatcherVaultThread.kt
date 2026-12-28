package com.passwordmanager.android.sync

import com.passwordmanager.sync.VaultThread
import kotlinx.coroutines.CoroutineDispatcher
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Exécute une action sur le thread de [dispatcher] (l'écran) et attend sa fin.
 *
 * Pas d'interblocage : l'écran n'attend jamais le moteur. Il n'appelle que
 * [com.passwordmanager.sync.SyncScheduler], qui rend la main, et le moteur ne tient ici aucun
 * verrou que l'écran pourrait demander (ni enregistrement, ni moniteur du coffre).
 */
class DispatcherVaultThread(private val dispatcher: CoroutineDispatcher) : VaultThread {
    override fun runAndWait(action: Runnable) {
        val task = FutureTask(action, Unit)
        if (dispatcher.isDispatchNeeded(EmptyCoroutineContext)) {
            dispatcher.dispatch(EmptyCoroutineContext, task)
        } else {
            task.run()
        }
        try {
            task.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }
}
