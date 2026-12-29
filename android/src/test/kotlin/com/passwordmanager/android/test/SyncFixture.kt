package com.passwordmanager.android.test

import com.passwordmanager.android.data.AndroidVaultRepository
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.sync.DispatcherVaultThread
import com.passwordmanager.android.sync.SftpSettings
import com.passwordmanager.android.sync.SyncManager
import com.passwordmanager.android.sync.SyncSource
import com.passwordmanager.crypto.VaultSession
import com.passwordmanager.sync.RemoteException
import com.passwordmanager.sync.RemoteFile
import com.passwordmanager.sync.RemoteVaultRepository
import com.passwordmanager.sync.SyncEngine
import com.passwordmanager.sync.SyncReport
import com.passwordmanager.sync.SyncScheduler
import com.passwordmanager.sync.SyncStateStore
import com.passwordmanager.sync.SyncTrigger
import com.passwordmanager.sync.VaultThread
import com.passwordmanager.vault.PasswordEntry
import com.passwordmanager.vault.Vault
import com.passwordmanager.vault.VaultManager
import com.passwordmanager.vault.store.VaultStore
import kotlinx.coroutines.Dispatchers
import java.io.FileNotFoundException
import java.util.TreeMap

/** Dossier en mémoire, sans chemin sur le disque : comme un dossier choisi par l'utilisateur (SAF). */
class MemoryVaultStore : VaultStore {
    val files = TreeMap<String, ByteArray>()

    @Synchronized override fun list(): List<String> = files.keys.toList()
    @Synchronized override fun exists(name: String) = name in files
    @Synchronized override fun size(name: String) = read(name).size.toLong()
    @Synchronized override fun read(name: String) = files[name]?.copyOf() ?: throw FileNotFoundException(name)
    @Synchronized override fun writeAtomic(name: String, data: ByteArray) { files[name] = data.copyOf() }
    @Synchronized override fun copy(from: String, to: String) { files[to] = read(from) }
    @Synchronized override fun delete(name: String) { files.remove(name) }
    override fun lastModified(name: String) = if (exists(name)) 1L else 0L
    override fun pathOf(name: String): String = throw UnsupportedOperationException("No path")
    override fun describe() = "memory"
}

/** Serveur en mémoire. Chaque appel à [connection] ouvre une connexion neuve sur les mêmes fichiers. */
class FakeServer {
    val files = TreeMap<String, ByteArray>()
    private val directories = mutableSetOf<String>()

    /** Levée par la prochaine connexion et les suivantes, avec sa nature. */
    @Volatile var failure: Pair<RemoteException.Kind, Exception>? = null
    @Volatile var connections = 0
    @Volatile var folderMissing = false
    @Volatile var atomicReplace = true
    /** Appelé après chaque connexion réussie, pendant la synchro. */
    @Volatile var onConnected: () -> Unit = {}

    fun refuseKey() { failure = RemoteException.Kind.AUTHENTICATION to Exception("Auth fail") }
    fun unplug() { failure = RemoteException.Kind.OFFLINE to Exception("timeout") }

    fun connection(): RemoteVaultRepository = object : RemoteVaultRepository {
        override fun connect() {
            connections++
            failure?.let { throw it.second }
            onConnected()
        }
        override fun classifyConnectError(error: Exception) = failure?.first ?: RemoteException.Kind.OFFLINE
        override fun disconnect() = Unit
        override fun requireAtomicReplace() {
            if (!atomicReplace) throw RemoteException(RemoteException.Kind.UNSUPPORTED, "posix-rename")
        }
        override fun read(name: String, maxBytes: Long): ByteArray =
            synchronized(files) { files[name]?.copyOf() ?: throw notFound() }
        override fun write(name: String, data: ByteArray) { synchronized(files) { files[name] = data.copyOf() } }
        override fun modifiedMillis(name: String): Long =
            synchronized(files) { if (name in files || name in directories) 1L else throw notFound() }
        override fun list(directory: String): List<RemoteFile> = synchronized(files) {
            if (folderMissing) throw notFound()
            val prefix = if (directory.isEmpty()) "" else "$directory/"
            files.keys.filter { it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }
                .map { RemoteFile(it.removePrefix(prefix), 1L) }
        }
        override fun createDirectory(name: String) = synchronized(files) { directories.add(name) }
        override fun removeDirectory(name: String) { synchronized(files) { directories.remove(name) } }
        override fun delete(name: String) { synchronized(files) { files.remove(name) } }
        override fun replace(from: String, to: String) {
            synchronized(files) { files[to] = files.remove(from) ?: throw notFound() }
        }
        private fun notFound() = RemoteException(RemoteException.Kind.NOT_FOUND, "absent")
    }
}

/** Minuterie avancée à la main : [runNow] exécute ce qui est dû tout de suite. */
class ManualTimer : SyncScheduler.Timer {
    private class Planned(val task: Runnable, val delay: Long)
    private val planned = mutableListOf<Planned>()

    override fun schedule(task: Runnable, delayMillis: Long): Runnable {
        val entry = Planned(task, delayMillis)
        synchronized(planned) { planned += entry }
        return Runnable { synchronized(planned) { planned -= entry } }
    }

    fun delays(): List<Long> = synchronized(planned) { planned.map { it.delay } }

    fun runNow() = runUpTo(0)

    /** Exécute une fois chaque tâche prévue dans ce délai, puis celles dues aussitôt. */
    fun runUpTo(maxDelay: Long) {
        var limit = maxDelay
        while (true) {
            val due = synchronized(planned) {
                planned.filter { it.delay <= limit }.also { planned.removeAll(it) }
            }
            if (due.isEmpty()) return
            due.forEach { it.task.run() }
            limit = 0
        }
    }
}

/**
 * Le téléphone testé ([SessionHolder] et [manager]) et un autre appareil ([other]), qui partagent
 * [server] et le même coffre d'origine.
 */
class SyncFixture(vaultThread: VaultThread = DispatcherVaultThread(Dispatchers.Unconfined)) {
    val server = FakeServer()
    val timer = ManualTimer()
    val store = MemoryVaultStore()
    val stateStore = MemoryVaultStore()
    val repository = AndroidVaultRepository(store)
    @Volatile var enabled = true
    @Volatile var configured = true
    /** Tient lieu de réglages de connexion : le changer, c'est les changer. */
    @Volatile var settings = "initiaux"
    @Volatile var now = System.currentTimeMillis()

    /** Hôtes joints, dans l'ordre. */
    val hosts = mutableListOf<String>()

    fun savedSettings() = SftpSettings(enabled, if (configured) settings else "", 22, "coffre", "", "cle", "/coffres")
    /** Remplaçable par de vrais réglages enregistrés. */
    @Volatile var readSettings: () -> SftpSettings = ::savedSettings

    private val source = object : SyncSource {
        override fun workspaceId() = "internal"
        override fun savedSettings() = readSettings()
        override fun connectionId(settings: SftpSettings, vault: Vault) = if (settings.remote) "$settings" else "local"
        override fun createRemote(settings: SftpSettings, vault: Vault): RemoteVaultRepository? {
            if (!settings.remote || settings.host.isBlank()) return null
            hosts += settings.host
            return server.connection()
        }
    }

    val manager = newManager(timer, vaultThread)

    fun newManager(timer: SyncScheduler.Timer, vaultThread: VaultThread) =
        SyncManager(repository, { stateStore }, source, vaultThread, timer) { now }

    init {
        repository.createVault(USER, PASSWORD.toCharArray(), listOf("Email", "Work", "Other")).also {
            it.vault.wipe()
            it.session.destroy()
        }
        SessionHolder.init(repository, manager)
    }

    fun unlock(password: String = PASSWORD): Vault {
        val loaded = repository.loadVault(USER, password.toCharArray())
        SessionHolder.unlock(loaded.vault, loaded.session, USER)
        return loaded.vault
    }

    /** Déverrouille et fait la première synchro. */
    fun unlockAndSync(): Vault = unlock().also { timer.runNow() }

    /** Retour au premier plan, assez tard pour que la dernière synchro ne suffise plus. */
    fun returnLater() {
        now += 120_000
        manager.onForeground()
    }

    /** Autre appareil, installé avec une copie du coffre actuel. */
    val other: OtherDevice by lazy { OtherDevice(server, store).also { it.sync() } }

    companion object {
        const val USER = "alice"
        const val PASSWORD = "TestP@ssw0rd!123"
    }
}

class OtherDevice(server: FakeServer, source: MemoryVaultStore) {
    private val store = MemoryVaultStore().apply { source.files.forEach { (k, v) -> files[k] = v.copyOf() } }
    private val vaults = VaultManager(store)
    val vault: Vault
    private val session: VaultSession
    private val engine: SyncEngine

    init {
        val loaded = vaults.loadVault(SyncFixture.USER, SyncFixture.PASSWORD.toCharArray())
        vault = loaded.vault
        session = loaded.session
        engine = SyncEngine(
            vault, SyncFixture.USER, session, vaults, SyncStateStore(MemoryVaultStore(), SyncFixture.USER, "other"),
            { server.connection() }, { it.run() }, { }, System::currentTimeMillis
        )
    }

    fun sync(): SyncReport = engine.synchronize(SyncTrigger.MANUAL)

    fun edit(id: String, change: (PasswordEntry) -> Unit) {
        synchronized(vault) {
            val entry = vault.entries.first { it.id == id }
            change(entry)
            entry.updatedAt = com.passwordmanager.util.DateUtils.nextTimestamp(entry.updatedAt)
        }
        vaults.saveVault(vault, SyncFixture.USER, session)
    }

    fun delete(id: String) {
        com.passwordmanager.vault.PasswordService(vault).deleteEntry(id)
        vaults.saveVault(vault, SyncFixture.USER, session)
    }

    fun changePassword(password: String) {
        vaults.changeMasterPassword(SyncFixture.USER, vault, session, password.toCharArray())
    }
}

fun passwordEntry(title: String, password: String = "secret-$title") =
    PasswordEntry(title, "user", password.toCharArray(), "", "", "Email", emptyList())
