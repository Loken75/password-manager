package com.passwordmanager.android.data

import com.passwordmanager.android.sync.SessionObserver
import com.passwordmanager.crypto.VaultSession
import com.passwordmanager.vault.Vault
import com.passwordmanager.vault.VaultService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Singleton holding the current unlocked vault session.
 * Acts as the source of truth for authentication state.
 *
 * Thread safety model:
 * - Individual field reads are safe via @Volatile (visibility guarantee across threads).
 * - Multi-field mutations (unlock/lock/save) are @Synchronized to ensure atomicity:
 *   a reader cannot observe a partially-unlocked state (e.g. vault set but session null).
 * - Callers reading multiple fields sequentially (e.g. vault + session) should be aware
 *   that a lock() call can interleave between reads. In practice this is safe because
 *   UI reads happen on Main and lock() posts _isUnlocked=false via StateFlow, which
 *   triggers recomposition before the next UI read.
 * - Ordre des verrous : ce moniteur, puis celui de l'enregistrement, puis celui du coffre. La
 *   synchro prend les deux derniers mais jamais le premier, et n'attend l'écran sans en tenir aucun.
 * - [isUnlockedFlow] is the canonical reactive signal for UI; prefer collecting it
 *   over polling [isUnlocked].
 */
object SessionHolder {

    private lateinit var repository: AndroidVaultRepository

    @Volatile
    private var observer: SessionObserver? = null

    /** Prévenu hors de tout verrou, sur le thread qui ouvre ou verrouille. */
    interface Listener {
        fun onUnlocked()
        fun onLocked()
    }

    @Volatile
    var listener: Listener? = null

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlockedFlow: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    @Volatile
    var vault: Vault? = null
        private set

    @Volatile
    var session: VaultSession? = null
        private set

    @Volatile
    var vaultService: VaultService? = null
        private set

    @Volatile
    var username: String? = null
        private set

    fun init(repository: AndroidVaultRepository, observer: SessionObserver? = null) {
        this.repository = repository
        this.observer = observer
    }

    private val noChanges = MutableStateFlow(0L)

    /** Change quand une synchro a modifié le coffre ouvert. */
    val vaultChanges: StateFlow<Long> get() = observer?.vaultChanges ?: noChanges

    fun getRepository(): AndroidVaultRepository = repository

    fun unlock(vault: Vault, session: VaultSession, username: String) {
        synchronized(this) {
            if (this.vault != null && this.vault !== vault) close()
            this.vault = vault
            this.session = session
            this.vaultService = VaultService(vault)
            this.username = username
            _isUnlocked.value = true
            observer?.onUnlocked(vault, session, username)
        }
        listener?.onUnlocked()
    }

    fun lock() {
        close()
        listener?.onLocked()
    }

    @Synchronized
    private fun close() {
        // La synchro s'arrête avant que le coffre et la clé soient effacés, quel que soit le
        // chemin qui verrouille (délai, écran éteint, bouton, changement de dossier).
        if (vault != null) observer?.onLocking()
        vault?.wipe()
        session?.destroy()
        vault = null
        session = null
        vaultService = null
        username = null
        _isUnlocked.value = false
    }

    fun isUnlocked(): Boolean = _isUnlocked.value

    /**
     * Enregistre une modification de l'utilisateur, puis la signale à la synchro. Ne pas appeler
     * en tenant le moniteur du coffre.
     */
    fun save() {
        synchronized(this) {
            val v = vault ?: return
            val s = session ?: return
            val u = username ?: return
            repository.saveVault(v, u, s)
        }
        notifySaved()
    }

    /** Le coffre a été enregistré autrement que par [save] (nouveau mot de passe maître). */
    fun notifySaved() {
        observer?.onSaved()
    }
}
