package com.passwordmanager.android.sync

import com.passwordmanager.android.data.AndroidVaultRepository
import com.passwordmanager.crypto.VaultSession
import com.passwordmanager.sync.ConflictStrategy
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.RemoteFile
import com.passwordmanager.sync.RemoteVaultRepository
import com.passwordmanager.sync.SyncCause
import com.passwordmanager.sync.SyncConflict
import com.passwordmanager.sync.SyncEngine
import com.passwordmanager.sync.SyncJob
import com.passwordmanager.sync.SyncReport
import com.passwordmanager.sync.SyncScheduler
import com.passwordmanager.sync.SyncState
import com.passwordmanager.sync.SyncStateStore
import com.passwordmanager.sync.SyncStatus
import com.passwordmanager.sync.SyncTrigger
import com.passwordmanager.sync.VaultThread
import com.passwordmanager.vault.Vault
import com.passwordmanager.vault.VaultLoadResult
import com.passwordmanager.vault.store.VaultStore
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import java.util.logging.Logger

/** D'où viennent la connexion et les réglages de synchro. */
interface SyncSource {
    /** Vrai si l'utilisateur a choisi le serveur, même si les réglages sont incomplets. */
    fun isEnabled(): Boolean

    /** Identifiant stable du dossier de travail. */
    fun workspaceId(): String

    /** Connexion neuve, ou `null` si les réglages sont incomplets. */
    fun createRemote(vault: Vault): RemoteVaultRepository?
}

/**
 * Synchro de la session ouverte. Vit avec l'appli et suit la session, pas un écran : elle survit
 * aux changements d'écran et à la rotation, et s'arrête au verrouillage.
 *
 * Les fonctions marquées « bloquante » font du disque ou attendent une synchro en cours : jamais
 * sur le thread de l'écran.
 */
class SyncManager(
    private val repository: AndroidVaultRepository,
    private val stateDirectory: () -> VaultStore,
    private val source: SyncSource,
    private val vaultThread: VaultThread,
    private val timer: SyncScheduler.Timer,
    private val clock: () -> Long = System::currentTimeMillis
) : SessionObserver {

    private val _status = MutableStateFlow<SyncInfo?>(null)
    /** État à montrer, ou `null` si aucune session n'est ouverte ou si la synchro n'est pas choisie. */
    val status: StateFlow<SyncInfo?> = _status.asStateFlow()

    private val _vaultChanges = MutableStateFlow(0L)
    override val vaultChanges: StateFlow<Long> = _vaultChanges.asStateFlow()

    private val _requestedReports =
        MutableSharedFlow<SyncReport>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Résultats des seules synchros demandées par l'utilisateur. */
    val requestedReports: SharedFlow<SyncReport> = _requestedReports.asSharedFlow()

    @Volatile
    private var active: ActiveSync? = null

    // --- Session ---

    override fun onUnlocked(vault: Vault, session: VaultSession, username: String) {
        active?.stop()
        _status.value = null
        active = ActiveSync(vault, session, username).also { it.scheduler.start() }
    }

    override fun onSaved() {
        val current = active ?: return
        current.saves.incrementAndGet()
        current.scheduler.vaultSaved()
    }

    override fun onLocking() {
        active?.stop()
        active = null
        _status.value = null
    }

    /** L'appli passe en arrière-plan : tenter d'envoyer tout de suite ce qui ne l'est pas. */
    fun onBackground() {
        active?.let { if (it.hasUnsentChanges()) it.scheduler.start() }
    }

    /** L'appli revient, coffre encore ouvert. */
    fun onForeground() {
        active?.scheduler?.start()
    }

    // --- Demandes de l'utilisateur ---

    fun syncNow() {
        active?.scheduler?.syncNow()
    }

    fun recreateRemote() {
        active?.scheduler?.recreateRemote()
    }

    /**
     * Réglages de connexion modifiés, ou clé d'hôte acceptée. Fait sur le thread de synchro, donc
     * après celle en cours : le blocage qu'elle poserait avec les anciens réglages est levé aussi.
     */
    fun settingsChanged() {
        val current = active ?: return
        timer.schedule({
            try {
                current.scheduler.settingsChanged()
            } catch (e: IOException) {
                LOGGER.warning("Cannot clear sync block: ${e.javaClass.name}")
            }
        }, 0)
    }

    /**
     * Un essai de connexion fait hors du moteur a été refusé : la synchro automatique ne doit pas
     * représenter la même clé (le serveur bannit l'adresse après quelques refus).
     */
    fun connectionRefused() {
        val current = active ?: return
        current.keyRefused = true
        current.scheduler.start()
    }

    /** Bloquante. L'appelant efface chaque conflit reçu. */
    fun conflicts(): List<SyncConflict> = active?.engine?.conflicts.orEmpty()

    /** Bloquante. `false` : l'entrée a changé depuis, relire [conflicts] et redemander. */
    fun resolve(conflict: SyncConflict, choice: ConflictStrategy): Boolean {
        val current = active ?: return false
        if (!current.engine.resolve(conflict, choice)) return false
        current.conflictResolved()
        current.scheduler.start()
        return true
    }

    /** Bloquante. `false` si le mot de passe n'est pas celui choisi sur l'autre appareil. */
    fun confirmRemotePassword(newPassword: CharArray): Boolean {
        val current = active ?: return false
        if (!current.engine.confirmRemotePassword(newPassword)) return false
        current.passwordSettled()
        current.scheduler.start()
        return true
    }

    /** Bloquante. */
    fun keepLocalPassword() {
        val current = active ?: return
        current.engine.keepLocalPassword()
        current.passwordSettled()
        current.scheduler.start()
    }

    /**
     * Au déverrouillage, quand [password] n'ouvre pas le coffre local : essaie le mot de passe
     * changé sur un autre appareil. Bloquante. `null` si aucun changement n'est en attente.
     */
    fun unlockWithRemotePassword(username: String, password: CharArray): VaultLoadResult? =
        SyncEngine.unlockWithRemotePassword(repository.vaultManager, stateStore(username), username, password)

    private fun stateStore(username: String) =
        SyncStateStore(stateDirectory(), username, source.workspaceId())

    private inner class ActiveSync(vault: Vault, session: VaultSession, username: String) : SyncJob {
        @Volatile var keyRefused = false

        val saves = AtomicLong()
        @Volatile private var savesSent = 0L
        @Volatile private var savesInRun = 0L

        val engine = SyncEngine(
            vault, username, session, repository.vaultManager, stateStore(username),
            { connect(vault) }, vaultThread, { _vaultChanges.update { it + 1 } }, { clock() }
        )
        val scheduler = SyncScheduler(this, timer, { clock() }, ::publish)

        /** `null` tant que rien ne l'a dit dans cette session. */
        @Volatile private var conflictCount: Int? = null
        @Volatile private var passwordChangePending = false

        fun hasUnsentChanges(): Boolean = saves.get() > maxOf(savesSent, savesInRun)

        fun stop() = scheduler.stop()

        fun conflictResolved() {
            conflictCount = conflictCount?.let { maxOf(0, it - 1) }
            refreshCounts()
        }

        fun passwordSettled() {
            passwordChangePending = false
            refreshCounts()
        }

        private fun refreshCounts() = _status.update {
            it?.copy(conflictCount = conflictCount ?: 0, passwordChangePending = passwordChangePending)
        }

        /** Une synchro interrompue ne dit rien des conflits : ceux déjà connus restent à trancher. */
        private fun remember(report: SyncReport) {
            if (report.isSynchronized) {
                conflictCount = report.conflictCount
                passwordChangePending = report.isPasswordChangePending
            } else if (conflictCount == null) {
                try {
                    val pending = engine.conflicts
                    conflictCount = pending.size
                    pending.forEach { it.wipe() }
                } catch (_: Exception) {
                    // Coffre verrouillé entre-temps, ou état illisible : la prochaine synchro le dira.
                }
            }
        }

        private fun connect(vault: Vault): RemoteVaultRepository? {
            if (!keyRefused) return source.createRemote(vault)
            keyRefused = false
            return RefusedKey
        }

        /** Reçoit chaque état dans l'ordre ; rapide, et ne prend aucun verrou. */
        private fun publish(status: SyncStatus) {
            if (status.state == SyncState.RUNNING) {
                savesInRun = saves.get()
            } else {
                if (status.state == SyncState.UP_TO_DATE || status.state == SyncState.CONFLICTS) {
                    savesSent = savesInRun
                }
                savesInRun = 0
            }
            _status.value = if (!source.isEnabled()) null else SyncInfo(
                state = status.state,
                cause = status.lastReport?.cause ?: SyncCause.NONE,
                lastSuccessMillis = status.lastSuccessMillis,
                conflictCount = conflictCount ?: 0,
                passwordChangePending = passwordChangePending,
                error = status.lastReport?.error
            )
        }

        override fun synchronize(trigger: SyncTrigger): SyncReport {
            if (trigger != SyncTrigger.AUTOMATIC) keyRefused = false
            val report = engine.synchronize(trigger)
            remember(report)
            // Les classes seulement : un message d'erreur peut citer le serveur.
            report.error?.let { LOGGER.warning("Sync ${report.state}/${report.cause}: ${it.javaClass.name}") }
            if (trigger != SyncTrigger.AUTOMATIC) _requestedReports.tryEmit(report)
            return report
        }

        override fun clearBlock() = engine.clearBlock()

        override fun close() = engine.close()
    }

    /**
     * Connexion que le serveur a déjà refusée. Le moteur la voit échouer sans toucher au réseau, et
     * retient lui-même le blocage, y compris après un redémarrage de l'appli.
     */
    private object RefusedKey : RemoteVaultRepository {
        override fun connect() = throw RemoteException(RemoteException.Kind.AUTHENTICATION, "Key already refused")
        override fun classifyConnectError(error: Exception) = RemoteException.Kind.AUTHENTICATION
        override fun disconnect() = Unit
        override fun read(name: String, maxBytes: Long): ByteArray = notConnected()
        override fun write(name: String, data: ByteArray) = notConnected()
        override fun modifiedMillis(name: String): Long = notConnected()
        override fun list(directory: String): List<RemoteFile> = notConnected()
        override fun createDirectory(name: String): Boolean = notConnected()
        override fun removeDirectory(name: String) = notConnected()
        override fun delete(name: String) = notConnected()
        override fun replace(from: String, to: String) = notConnected()

        private fun notConnected(): Nothing = throw RemoteException(RemoteException.Kind.OFFLINE, "Not connected")
    }

    private companion object {
        val LOGGER: Logger = Logger.getLogger("SyncManager")
    }
}
