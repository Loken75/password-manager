package com.passwordmanager.android.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Presse-papiers du système, réduit à ce qui sert ici. */
interface SystemClipboard {
    fun put(secret: String)
    fun clear()

    /** Vrai si le contenu vient de [put] ; `null` si on ne peut pas le savoir. */
    fun holdsOurs(): Boolean?
}

/** À partir d'Android 13, le système montre ce qui vient d'être copié : un message de l'appli ferait double. */
fun systemConfirmsCopy(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= Build.VERSION_CODES.TIRAMISU

/**
 * Seul chemin pour copier un secret : il s'efface après un délai et au verrouillage, sauf si
 * l'utilisateur a copié autre chose depuis. Lié à l'appli, pas à l'écran qui copie : fermer celui-ci
 * n'annule pas l'effacement.
 */
class SecretClipboard(
    private val system: SystemClipboard,
    private val scope: CoroutineScope,
    /** Délai réglé par l'utilisateur, relu à chaque copie : aucun écran ne le choisit. */
    private val clearAfterSeconds: () -> Int
) {
    private var pending = false
    private var clearJob: Job? = null

    @Synchronized
    fun copy(secret: String) {
        system.put(secret)
        pending = true
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(clearAfterSeconds() * 1000L)
            clearOwn()
        }
    }

    /**
     * Efface le secret copié ici, s'il y est encore. En arrière-plan, Android 10 et suivants cachent
     * le contenu : dans le doute, on efface, quitte à perdre une copie faite dans une autre appli.
     */
    @Synchronized
    fun clearOwn() {
        if (!pending) return
        if (system.holdsOurs() == false) forget() else clearAlways()
    }

    /** Efface quel que soit le contenu, pour l'extinction de l'écran. */
    @Synchronized
    fun clearAlways() {
        system.clear()
        forget()
    }

    private fun forget() {
        pending = false
        clearJob?.cancel()
        clearJob = null
    }
}

class AndroidSystemClipboard(private val context: Context) : SystemClipboard {
    private val manager by lazy { context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }

    override fun put(secret: String) {
        val clip = ClipData.newPlainText("", secret)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
            putBoolean(OURS, true)
        }
        manager.setPrimaryClip(clip)
    }

    override fun clear() {
        try {
            manager.setPrimaryClip(ClipData.newPlainText("", ""))
        } catch (e: RuntimeException) {
            Log.w("SecretClipboard", "Clear failed", e)
        }
    }

    override fun holdsOurs(): Boolean? = try {
        manager.primaryClipDescription?.let { it.extras?.getBoolean(OURS) ?: false }
    } catch (e: RuntimeException) {
        null
    }

    private companion object {
        /** Marque nos copies, sans rien dire du secret. */
        const val OURS = "com.passwordmanager.android.SECRET"
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SecretClipboardEntryPoint {
    fun secretClipboard(): SecretClipboard
}

fun Context.copySecret(secret: String) =
    EntryPointAccessors.fromApplication(applicationContext, SecretClipboardEntryPoint::class.java)
        .secretClipboard().copy(secret)
