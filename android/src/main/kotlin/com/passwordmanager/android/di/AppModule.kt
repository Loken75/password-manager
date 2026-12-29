package com.passwordmanager.android.di

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import com.passwordmanager.android.data.AndroidConfigRepository
import com.passwordmanager.android.data.AndroidSystemClipboard
import com.passwordmanager.android.data.AndroidVaultRepository
import com.passwordmanager.android.data.BiometricHelper
import com.passwordmanager.android.data.ConfigRepository
import com.passwordmanager.android.data.FaviconRepository
import com.passwordmanager.android.data.AndroidWorkspaceManager
import com.passwordmanager.android.data.SecretClipboard
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.data.WorkspaceManager
import com.passwordmanager.android.sync.DispatcherVaultThread
import com.passwordmanager.android.sync.SessionGuard
import com.passwordmanager.android.sync.SftpSyncSource
import com.passwordmanager.android.sync.SyncManager
import com.passwordmanager.sync.SyncScheduler
import com.passwordmanager.vault.store.FileVaultStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import javax.inject.Qualifier
import javax.inject.Singleton

/** Qualifies the background dispatcher used for blocking vault I/O (overridable in tests). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Singleton
    fun provideWorkspaceManager(
        @ApplicationContext context: Context,
        configRepository: ConfigRepository
    ): WorkspaceManager = AndroidWorkspaceManager(context, configRepository)

    @Provides
    @Singleton
    fun provideVaultRepository(workspaceManager: WorkspaceManager): AndroidVaultRepository =
        AndroidVaultRepository(workspaceManager.currentStore())

    @Provides
    @Singleton
    fun provideConfigRepository(@ApplicationContext context: Context): ConfigRepository =
        AndroidConfigRepository(context)

    @Provides
    @Singleton
    fun provideSessionHolder(
        repository: AndroidVaultRepository,
        syncManager: SyncManager
    ): SessionHolder {
        SessionHolder.init(repository, syncManager)
        return SessionHolder
    }

    @Provides
    @Singleton
    fun provideSyncManager(
        @ApplicationContext context: Context,
        repository: AndroidVaultRepository,
        source: SftpSyncSource
    ): SyncManager {
        // Un seul thread : les synchros se suivent, y compris d'une session à la suivante.
        val executor = ScheduledThreadPoolExecutor(1) { Thread(it, "vault-sync").apply { isDaemon = true } }
        executor.removeOnCancelPolicy = true
        return SyncManager(
            repository = repository,
            // Privé à l'appareil et exclu des sauvegardes, jamais dans le dossier de travail.
            stateDirectory = { FileVaultStore(File(context.filesDir, "sync").absolutePath) },
            source = source,
            vaultThread = DispatcherVaultThread(Dispatchers.Main.immediate),
            timer = SyncScheduler.timerOf(executor)
        )
    }

    @Provides
    @Singleton
    fun provideSessionGuard(
        sessionHolder: SessionHolder,
        syncManager: SyncManager,
        configRepository: ConfigRepository,
        secretClipboard: SecretClipboard,
        @ApplicationContext context: Context
    ): SessionGuard {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return SessionGuard(
            sessionHolder, syncManager, configRepository::getAutoLockMinutes,
            CoroutineScope(SupervisorJob() + Dispatchers.Main), SystemClock::elapsedRealtime,
            secretClipboard, power::isInteractive
        ).also { sessionHolder.listener = it }
    }

    @Provides
    @Singleton
    fun provideSecretClipboard(@ApplicationContext context: Context, configRepository: ConfigRepository): SecretClipboard =
        SecretClipboard(
            AndroidSystemClipboard(context), CoroutineScope(SupervisorJob() + Dispatchers.Main),
            configRepository::getClipboardClearSeconds
        )

    @Provides
    @Singleton
    fun provideBiometricHelper(@ApplicationContext context: Context): BiometricHelper =
        BiometricHelper(context)

    @Provides
    @Singleton
    fun provideSshHostKeyStore(@ApplicationContext context: Context): com.passwordmanager.android.data.SshHostKeyStore =
        com.passwordmanager.android.data.SshHostKeyStore(java.io.File(context.filesDir, "ssh/known_hosts"))

    @Provides
    @Singleton
    fun provideFaviconService(@ApplicationContext context: Context): com.passwordmanager.util.FaviconService =
        com.passwordmanager.util.FaviconService(context.cacheDir.absolutePath + "/favicons")

    @Provides
    @Singleton
    fun provideFaviconRepository(faviconService: com.passwordmanager.util.FaviconService): FaviconRepository =
        FaviconRepository(faviconService)
}
