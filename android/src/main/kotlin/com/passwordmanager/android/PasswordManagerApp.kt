package com.passwordmanager.android

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.sync.SessionGuard
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class PasswordManagerApp : Application() {

    // Différé : lire les réglages chiffrés ralentirait le démarrage du seul service de remplissage.
    @Inject lateinit var sessionGuard: Lazy<SessionGuard>

    override fun onCreate() {
        super.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = sessionGuard.get().onForeground()
            override fun onStop(owner: LifecycleOwner) = sessionGuard.get().onBackground()
        })
        registerReceiver(ScreenOffReceiver(), IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    /** Verrouille dès que l'écran s'éteint. */
    private class ScreenOffReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF || !SessionHolder.isUnlocked()) return
            // Clear clipboard before locking to prevent password exposure
            try {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            } catch (_: Exception) {}
            SessionHolder.lock()
        }
    }
}
