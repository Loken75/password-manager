package com.passwordmanager.android.sync

import com.passwordmanager.android.data.AndroidVaultRepository
import com.passwordmanager.crypto.VaultSession
import com.passwordmanager.sync.ConflictStrategy
import com.passwordmanager.sync.ConnectionTest
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.RemoteVaultRepository
import com.passwordmanager.sync.SyncCause
import com.passwordmanager.sync.SyncConflict
import com.passwordmanager.sync.SyncEngine
import com.passwordmanager.sync.SyncReport
import com.passwordmanager.sync.SyncScheduler
import com.passwordmanager.sync.SyncStateStore
import com.passwordmanager.sync.SyncStatus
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

/** D'où viennent la connexion et les réglages de synchro. */
interface SyncSource {
    /** Identifiant stable du dossier de travail. */
    fun workspaceId(): String

    /** Réglages enregistrés, à figer au moment où ils s'appliquent. */
    fun savedSettings(): SftpSettings

    /**
     * Identifie la connexion, contenu de la clé SSH compris (par son empreinte) : deux
     * valeurs égales, même connexion. Rapide, sans réseau.
     */
    fun connectionId(settings: SftpSettings, vault: Vault): String

    /** Connexion neuve, ou `null` si les réglages sont incomplets. */
    fun createRemote(settings: SftpSettings, vault: Vault): RemoteVaultRepository?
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
        active?.scheduler?.stop()
        _status.value = null
        active = ActiveSync(vault, session, username).also { it.scheduler.start() }
    }

    override fun onSaved() {
        // Sans le regroupement de quelques secondes du PC : sur un téléphone, on enregistre et on
        // quitte, et le système peut geler ou arrêter l'appli aussitôt.
        active?.scheduler?.run {
            vaultSaved()
            flush()
        }
    }

    override fun onLocking() {
        active?.scheduler?.stop()
        active = null
        _status.value = null
    }

    /** L'appli passe en arrière-plan : tenter d'envoyer tout de suite ce qui ne l'est pas. */
    fun onBackground() {
        active?.scheduler?.flush()
    }

    /** L'appli revient, coffre encore ouvert. */
    fun onForeground() {
        active?.scheduler?.resumed()
    }

    // --- Demandes de l'utilisateur ---

    fun syncNow() {
        active?.scheduler?.syncNow()
    }

    fun recreateRemote() {
        active?.scheduler?.recreateRemote()
    }

    /** Réglages enregistrés ; sans effet si la connexion est restée la même. */
    fun settingsApplied() {
        active?.applySettings()
    }

    /** L'utilisateur a accepté la clé d'hôte. */
    fun hostKeyTrusted() {
        active?.scheduler?.hostKeyTrusted()
    }

    /**
     * Essaie des réglages affichés, pas forcément appliqués. S'ils sont ceux en service, un refus
     * suspend la synchro automatique (le serveur bannit l'adresse après quelques refus) et une
     * réussite la relance ; sinon, un refus n'est retenu que si ces réglages sont ensuite appliqués.
     * Bloquante, réseau. `null` si les réglages sont incomplets.
     */
    fun testConnection(tried: SftpSettings): ConnectionTest? {
        val current = active ?: return null
        val connection = source.connectionId(tried, current.vault)
        val result = ConnectionTest.run(source.createRemote(tried, current.vault) ?: return null)
        current.tested(connection, result)
        return result
    }

    /** Bloquante. L'appelant efface chaque conflit reçu. */
    fun conflicts(): List<SyncConflict> = active?.engine?.conflicts.orEmpty()

    /**
     * Bloquante. Applique tous les choix d'un coup. Renvoie les conflits dont l'entrée a changé
     * depuis : relire [conflicts] et redemander.
     */
    fun resolveAll(choices: Map<SyncConflict, ConflictStrategy>): List<SyncConflict> {
        val current = active ?: return emptyList()
        val outdated = current.engine.resolveAll(choices)
        current.scheduler.decisionTaken()
        return outdated
    }

    /** Bloquante. `false` si le mot de passe n'est pas celui choisi sur l'autre appareil. */
    fun confirmRemotePassword(newPassword: CharArray): Boolean {
        val current = active ?: return false
        if (!current.engine.confirmRemotePassword(newPassword)) return false
        current.scheduler.decisionTaken()
        return true
    }

    /** Bloquante. */
    fun keepLocalPassword() {
        val current = active ?: return
        current.engine.keepLocalPassword()
        current.scheduler.decisionTaken()
    }

    /**
     * Au déverrouillage, quand [password] n'ouvre pas le coffre local : essaie le mot de passe
     * changé sur un autre appareil. Bloquante. `null` si aucun changement n'est en attente.
     */
    fun unlockWithRemotePassword(username: String, password: CharArray): VaultLoadResult? =
        SyncEngine.unlockWithRemotePassword(repository.vaultManager, stateStore(username), username, password)

    private fun stateStore(username: String) =
        SyncStateStore(stateDirectory(), username, source.workspaceId())

    private inner class ActiveSync(val vault: Vault, session: VaultSession, username: String) {
        /** Réglages en service, figés : ceux de l'écran peuvent être à moitié tapés. */
        @Volatile
        private var settings = source.savedSettings()

        /** Connexion refusée par le serveur pendant un essai, avant d'être appliquée. */
        @Volatile
        private var refused: String? = null

        val engine = SyncEngine(
            vault, username, session, repository.vaultManager, stateStore(username),
            { source.createRemote(settings, vault) }, vaultThread, { _vaultChanges.update { it + 1 } }, { clock() }
        )
        val scheduler = SyncScheduler(engine, timer, { clock() }, ::connectionId, ::publish)

        private fun connectionId() = source.connectionId(settings, vault)

        fun applySettings() {
            settings = source.savedSettings()
            // Déjà refusée à l'essai : ne pas représenter la même clé de soi-même.
            if (refused != null && refused == connectionId()) scheduler.connectionRefused() else scheduler.settingsApplied()
            refused = null
        }

        fun tested(connection: String, result: ConnectionTest) {
            val inService = connection == connectionId()
            when (result.failure()) {
                null -> if (inService) scheduler.connectionVerified() else refused = null
                RemoteException.Kind.AUTHENTICATION ->
                    if (inService) scheduler.connectionRefused() else refused = connection
                else -> Unit
            }
        }

        /** Reçoit chaque état dans l'ordre ; rapide, et ne prend aucun verrou. */
        private fun publish(status: SyncStatus) {
            val report = status.lastReport
            _status.value = if (!settings.remote) null else SyncInfo(
                state = status.state,
                cause = report?.cause ?: SyncCause.NONE,
                lastSuccessMillis = status.lastSuccessMillis,
                conflictCount = report?.conflictCount ?: 0,
                passwordChangePending = report?.isPasswordChangePending ?: false,
                error = report?.error
            )
            if (status.answersUser() && report != null) _requestedReports.tryEmit(report)
        }
    }
}
