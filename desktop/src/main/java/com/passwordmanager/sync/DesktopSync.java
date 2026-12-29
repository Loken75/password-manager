package com.passwordmanager.sync;

import com.passwordmanager.config.AppConfig;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.util.Sha256;
import com.passwordmanager.vault.SshKeyService;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultManager;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Synchro d'un coffre ouvert sur PC : réunit le moteur, l'ordonnanceur et les réglages de
 * connexion. Vit d'un déverrouillage au verrouillage suivant, même si la fenêtre est reconstruite.
 *
 * <p>Sauf mention contraire, les méthodes rendent la main aussitôt et s'appellent depuis l'EDT.
 */
public final class DesktopSync {
    /** Ce que la fenêtre fait des événements de synchro. Appelée sur l'EDT. */
    public interface Screen {
        /** La synchro a modifié le coffre et l'enregistre elle-même : seulement rafraîchir. */
        void vaultChanged();

        void statusChanged(SyncStatus status);
    }

    private final SshKeyService keys;
    private final SyncEngine engine;
    private final SyncScheduler scheduler;
    private final ScheduledExecutorService worker;
    private volatile SyncSettings settings;
    private volatile Screen screen;
    private volatile boolean stopped;

    /** @param uiThread où prévenir {@link Screen}, sans attendre : {@code SwingUtilities::invokeLater} */
    public DesktopSync(Vault vault, String username, VaultSession session, VaultManager manager,
                       AppConfig config, VaultThread vaultThread, Executor uiThread) {
        this.keys = new SshKeyService(vault);
        this.settings = SyncSettings.of(config);
        this.worker = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "sync");
            thread.setDaemon(true); // une connexion qui traîne ne doit pas retenir l'application
            return thread;
        });
        this.engine = new SyncEngine(vault, username, session, manager,
            DeviceSyncState.open(username, manager.getVaultDirectory()), () -> open(settings), vaultThread,
            () -> {
                Screen target = screen;
                if (target != null) target.vaultChanged();
            }, System::currentTimeMillis);
        this.scheduler = new SyncScheduler(engine, SyncScheduler.timerOf(worker),
            System::currentTimeMillis, () -> connectionId(settings), status -> uiThread.execute(() -> {
                Screen target = screen;
                if (target != null && !stopped) target.statusChanged(status);
            }));
    }

    /** Fenêtre à prévenir ; {@code null} pour ne plus prévenir personne. */
    public void setScreen(Screen screen) {
        this.screen = screen;
    }

    /** Coffre déverrouillé. */
    public void start() { scheduler.start(); }

    /** L'utilisateur vient d'enregistrer une modification (jamais après une fusion du moteur). */
    public void userSaved() { scheduler.vaultSaved(); }

    /** Réglages appliqués ; sans effet si la connexion est la même (un blocage reste alors en place). */
    public void settingsApplied(AppConfig config) {
        settings = SyncSettings.of(config);
        scheduler.settingsApplied();
    }

    /** L'utilisateur a confirmé la clé du serveur. */
    public void hostKeyTrusted() { scheduler.hostKeyTrusted(); }

    /** L'utilisateur a tranché des conflits ou un changement de mot de passe. */
    public void decisionTaken() { scheduler.decisionTaken(); }

    public void syncNow() { scheduler.syncNow(); }

    /** L'utilisateur confirme que le coffre absent du serveur doit y être recréé. */
    public void recreateRemote() { scheduler.recreateRemote(); }

    public SyncStatus getStatus() { return scheduler.getStatus(); }
    public boolean isStopped() { return stopped; }

    /** Conflits et mot de passe changé ailleurs. Jamais sur l'EDT : attend la synchro en cours. */
    public SyncEngine getEngine() { return engine; }

    /** Verrouillage : à appeler avant d'effacer le coffre et la session. */
    public void stop() {
        stopped = true;
        scheduler.stop();
        worker.shutdown();
    }

    /**
     * Fermeture : laisse au plus {@code timeoutMillis} à l'envoi de ce qui ne l'est pas encore, puis
     * {@link #stop()}. Bloquant ; jamais sur l'EDT, dont la synchro a besoin.
     */
    public void finishThenStop(long timeoutMillis) {
        try {
            scheduler.finishThenStop(timeoutMillis);
        } finally {
            stop();
        }
    }

    // ------------------------------------------------------------------
    // Connexion
    // ------------------------------------------------------------------

    /**
     * Essaie des réglages saisis, pas forcément appliqués. S'ils sont ceux en service, le résultat
     * vaut pour la synchro : un refus la suspend, une réussite la relance. Réseau ; jamais sur l'EDT.
     */
    public ConnectionTest testConnection(SyncSettings tried) {
        String connection = connectionId(tried);
        ConnectionTest result = ConnectionTest.run(open(tried));
        if (connection.equals(connectionId(settings))) {
            if (result.ok()) scheduler.connectionVerified();
            if (result.failure() == RemoteException.Kind.AUTHENTICATION) scheduler.connectionRefused();
        }
        return result;
    }

    private RemoteVaultRepository open(SyncSettings current) {
        if (!current.remote()) return null;
        return current.open(current.usesVaultKey() ? keys.copyPrivateKey(current.vaultKeyId()) : null);
    }

    /** Identifie la connexion, contenu de la clé du coffre compris (par son empreinte). */
    private String connectionId(SyncSettings current) {
        if (!current.remote() || !current.usesVaultKey()) return current.toString();
        byte[] key = keys.copyPrivateKey(current.vaultKeyId());
        String digest = key == null ? "absente" : Sha256.hex(key);
        SecureWiper.wipe(key);
        return current + digest;
    }
}
