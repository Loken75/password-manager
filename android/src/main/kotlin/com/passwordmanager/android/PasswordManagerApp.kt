package com.passwordmanager.android

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.passwordmanager.android.data.SecretClipboard
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.sync.SessionGuard
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class PasswordManagerApp : Application() {

    // Différé : lire les réglages chiffrés ralentirait le démarrage du seul service de remplissage.
    @Inject lateinit var sessionGuard: Lazy<SessionGuard>
    @Inject lateinit var secretClipboard: Lazy<SecretClipboard>

    override fun onCreate() {
        super.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = sessionGuard.get().onForeground()
            override fun onStop(owner: LifecycleOwner) = sessionGuard.get().onBackground()
        })
        registerReceiver(ScreenOffReceiver(secretClipboard), IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    /** Verrouille dès que l'écran s'éteint, et vide le presse-papiers même si le coffre l'est déjà. */
    private class ScreenOffReceiver(private val clipboard: Lazy<SecretClipboard>) : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF) return
            clipboard.get().clearAlways()
            SessionHolder.lock()
        }
    }
}
