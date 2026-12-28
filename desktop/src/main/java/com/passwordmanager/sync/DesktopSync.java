package com.passwordmanager.sync;

import com.passwordmanager.config.AppConfig;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.util.SecureCharsets;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.util.Sha256;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultManager;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Synchro d'un coffre ouvert sur PC : réunit le moteur, l'ordonnanceur et les réglages de
 * connexion. Vit d'un déverrouillage au verrouillage suivant, même si la fenêtre est reconstruite.
 *
 * <p>Sauf mention contraire, les méthodes rendent la main aussitôt et s'appellent depuis l'EDT.
 */
public final class DesktopSync {
    private static final Logger LOGGER = Logger.getLogger(DesktopSync.class.getName());

    /** Ce que la fenêtre fait des événements de synchro. Appelée sur l'EDT. */
    public interface Screen {
        /** La synchro a modifié le coffre et l'enregistre elle-même : seulement rafraîchir. */
        void vaultChanged();

        /** @param answersUser vrai si c'est le résultat d'une synchro que l'utilisateur a demandée */
        void statusChanged(SyncStatus status, boolean answersUser);
    }

    private final Vault vault;
    private final SyncEngine engine;
    private final SyncScheduler scheduler;
    private final ScheduledExecutorService worker;
    private final SyncTracker tracker = new SyncTracker();
    private volatile SyncSettings settings;
    private volatile Screen screen;
    private volatile boolean stopped;
    private String appliedConnection;

    /** @param uiThread où prévenir {@link Screen}, sans attendre : {@code SwingUtilities::invokeLater} */
    public DesktopSync(Vault vault, String username, VaultSession session, VaultManager manager,
                       AppConfig config, VaultThread vaultThread, Executor uiThread) {
        this.vault = vault;
        this.settings = SyncSettings.of(config);
        this.appliedConnection = connectionId();
        this.worker = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "sync");
            thread.setDaemon(true); // une connexion qui traîne ne doit pas retenir l'application
            return thread;
        });
        this.engine = new SyncEngine(vault, username, session, manager,
            DeviceSyncState.open(username, manager.getVaultDirectory()), this::openRemote, vaultThread,
            () -> {
                Screen target = screen;
                if (target != null) target.vaultChanged();
            }, System::currentTimeMillis);
        this.scheduler = new SyncScheduler(engine, SyncScheduler.timerOf(worker),
            System::currentTimeMillis, status -> {
                boolean answersUser = tracker.onStatus(status);
                uiThread.execute(() -> {
                    Screen target = screen;
                    if (target != null && !stopped) target.statusChanged(status, answersUser);
                });
            });
    }

    /** Fenêtre à prévenir ; {@code null} pour ne plus prévenir personne. */
    public void setScreen(Screen screen) {
        this.screen = screen;
    }

    /** Coffre déverrouillé. */
    public void start() {
        scheduler.start();
    }

    /** L'utilisateur vient d'enregistrer une modification (jamais après une fusion du moteur). */
    public void userSaved() {
        if (stopped) return;
        tracker.saved();
        // La clé SSH de la connexion vit dans le coffre : elle a pu être modifiée.
        if (!connectionChanged()) scheduler.vaultSaved();
    }

    /** Réglages appliqués ; sans effet si la connexion est la même (un blocage reste alors en place). */
    public void settingsApplied(AppConfig config) {
        if (stopped) return;
        settings = SyncSettings.of(config);
        connectionChanged();
    }

    /** L'utilisateur a confirmé la clé du serveur. */
    public void hostKeyTrusted() {
        tracker.userAsked();
        resume();
    }

    /** Un essai de connexion vient de réussir : s'il porte sur les réglages en service, reprendre. */
    public void connectionVerified(SyncSettings verified) {
        if (verified.equals(settings) && tracker.isRefused()) scheduler.syncNow();
    }

    public void syncNow() {
        tracker.userAsked();
        scheduler.syncNow();
    }

    /** L'utilisateur confirme que le coffre absent du serveur doit y être recréé. */
    public void recreateRemote() {
        tracker.userAsked();
        scheduler.recreateRemote();
    }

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
            if (settings.remote() && tracker.hasPendingWork() && !tracker.isRefused()) {
                long run = tracker.nextRun();
                scheduler.start(); // essai automatique : respecte un refus d'authentification
                tracker.awaitSent(run, timeoutMillis);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            stop();
        }
    }

    // ------------------------------------------------------------------
    // Connexion
    // ------------------------------------------------------------------

    private RemoteVaultRepository openRemote() {
        SyncSettings current = settings;
        if (!current.remote()) return null;
        return current.open(current.usesVaultKey() ? vaultKey(current.vaultKeyId()) : null);
    }

    /** Clé SSH gardée dans le coffre, à effacer par l'appelant, ou {@code null}. */
    private byte[] vaultKey(String id) {
        synchronized (vault) {
            for (SshKeyEntry entry : vault.getSshKeyEntries()) {
                if (entry.getId().equals(id) && !entry.isDeleted()) return keyBytes(entry);
            }
            return null;
        }
    }

    public static byte[] keyBytes(SshKeyEntry entry) {
        char[] chars = entry.getPrivateKey();
        if (chars == null) return null;
        try {
            return SecureCharsets.toUtf8Bytes(chars);
        } finally {
            SecureWiper.wipe(chars);
        }
    }

    /** Identifie la connexion, contenu de la clé du coffre compris (par son empreinte). */
    private String connectionId() {
        SyncSettings current = settings;
        String keyDigest = "";
        if (current.remote() && current.usesVaultKey()) {
            byte[] key = vaultKey(current.vaultKeyId());
            keyDigest = key == null ? "absente" : Sha256.hex(key);
            SecureWiper.wipe(key);
        }
        return current + keyDigest;
    }

    private boolean connectionChanged() {
        String connection = connectionId();
        synchronized (this) {
            if (connection.equals(appliedConnection)) return false;
            appliedConnection = connection;
        }
        resume();
        return true;
    }

    /**
     * Lève un blocage et réessaie. Sur le thread de synchro, donc après l'essai en cours : son
     * échec, avec les anciens réglages, ne rebloque pas les nouveaux.
     */
    private void resume() {
        if (stopped) return;
        worker.execute(() -> {
            try {
                scheduler.settingsChanged();
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Cannot clear sync block", e);
                scheduler.syncNow();
            }
        });
    }
}
