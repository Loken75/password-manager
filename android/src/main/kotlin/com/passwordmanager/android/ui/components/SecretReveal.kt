package com.passwordmanager.android.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Durée d'affichage d'un secret, comme sur PC. */
const val SECRET_VISIBLE_MILLIS = 30_000L

/** Un secret montré à la demande, qui se remasque seul. */
@Stable
class SecretReveal(private val scope: CoroutineScope) {
    var visible by mutableStateOf(false)
        private set
    private var timer: Job? = null

    fun toggle() = if (visible) hide() else show()

    fun hide() {
        timer?.cancel()
        visible = false
    }

    private fun show() {
        visible = true
        timer = scope.launch {
            delay(SECRET_VISIBLE_MILLIS)
            visible = false
        }
    }
}

/** Remasqué aussi quand l'appli passe en arrière-plan, et oublié quand [key] change. */
@Composable
fun rememberSecretReveal(key: Any? = null): SecretReveal {
    val scope = rememberCoroutineScope()
    val reveal = remember(key) { SecretReveal(scope) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { reveal.hide() }
    return reveal
}
