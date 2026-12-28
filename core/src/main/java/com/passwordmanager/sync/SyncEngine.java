package com.passwordmanager.sync;

import com.passwordmanager.crypto.VaultDecryptionException;
import com.passwordmanager.crypto.VaultEncryptionException;
import com.passwordmanager.crypto.VaultEnvelope;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.sync.RemoteException.Kind;
import com.passwordmanager.sync.ThreeWayMerger.Result;
import com.passwordmanager.util.DateUtils;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultCipher;
import com.passwordmanager.vault.VaultItem;
import com.passwordmanager.vault.VaultLoadResult;
import com.passwordmanager.vault.VaultManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Synchronise un coffre ouvert avec sa copie sur le serveur, à l'identique sur PC et Android.
 *
 * <p>Un tour : lire le distant, le déchiffrer avec la DEK de la session, fusionner à trois voies
 * dans le coffre vivant, enregistrer en local, puis envoyer le résultat si le distant n'a pas bougé
 * (sinon, recommencer). Rien n'est écrit, d'aucun côté, si le distant est douteux ou a une autre
 * clé. Une coupure à n'importe quelle étape laisse un état que la synchro suivante reprend.
 *
 * <p>Threads : toutes les méthodes sauf {@link #close()} font du disque, du réseau ou du calcul ;
 * les appeler sur un thread de travail, <b>jamais</b> sur celui de {@link VaultThread} ni en tenant
 * le moniteur du coffre. Une seule s'exécute à la fois dans le processus. {@link #close()} se
 * contente du moniteur du coffre et doit être appelé <b>avant</b> d'effacer le coffre et la session.
 */
public final class SyncEngine implements SyncJob {
    private static final Logger LOGGER = Logger.getLogger(SyncEngine.class.getName());
    static final int MAX_ROUNDS = 4;

    /**
     * Commun au processus : après un verrouillage suivi d'un déverrouillage, le nouveau moteur
     * attend que l'ancien ait fini de se retirer.
     */
    private static final ReentrantLock RUN_LOCK = new ReentrantLock(true);

    private final Vault vault;
    private final String username;
    private final VaultSession session;
    private final VaultManager manager;
    private final VaultCipher cipher;
    private final SyncStateStore state;
    private final Supplier<? extends RemoteVaultRepository> remotes;
    private final VaultThread vaultThread;
    private final Runnable onVaultChanged;
    private final LongSupplier clock;
    private volatile boolean closed;

    /**
     * @param vault          coffre vivant ; le moteur le modifie sur place, l'instance reste la même
     * @param remotes        crée une connexion neuve par synchro, ou renvoie {@code null} si aucun
     *                       serveur n'est configuré
     * @param vaultThread    thread où le coffre est manipulé
     * @param onVaultChanged appelé sur ce thread quand la synchro a modifié le coffre ; doit
     *                       seulement rafraîchir l'écran (l'enregistrement est fait par le moteur)
     * @param clock          heure courante en millisecondes
     */
    public SyncEngine(Vault vault, String username, VaultSession session, VaultManager manager,
                      SyncStateStore state, Supplier<? extends RemoteVaultRepository> remotes,
                      VaultThread vaultThread, Runnable onVaultChanged, LongSupplier clock) {
        this.vault = vault;
        this.username = username;
        this.session = session;
        this.manager = manager;
        this.cipher = manager.getCipher();
        this.state = state;
        this.remotes = remotes;
        this.vaultThread = vaultThread;
        this.onVaultChanged = onVaultChanged;
        this.clock = clock;
    }

    // ------------------------------------------------------------------
    // Synchro
    // ------------------------------------------------------------------

    @Override
    public SyncReport synchronize(SyncTrigger trigger) {
        RUN_LOCK.lock();
        RemoteVaultRepository remote = null;
        try {
            checkOpen();
            SyncCause block = state.readBlock();
            if (block != null && trigger == SyncTrigger.AUTOMATIC) {
                return SyncReport.of(SyncState.ERROR, block, null);
            }
            remote = remotes.get();
            if (remote == null) return SyncReport.of(SyncState.DISABLED, SyncCause.NONE, null);
            try {
                remote.connect();
            } catch (Exception e) {
                return connectFailure(remote.classifyConnectError(e), e);
            }
            state.clearBlock();
            for (int round = 0; round < MAX_ROUNDS; round++) {
                SyncReport report = runRound(remote, trigger);
                if (report != null) return report;
            }
            return SyncReport.of(SyncState.PENDING, SyncCause.CONTENTION, null);
        } catch (Exception e) {
            return failure(e);
        } finally {
            if (remote != null) remote.disconnect();
            RUN_LOCK.unlock();
        }
    }

    private SyncReport connectFailure(Kind kind, Exception error) {
        SyncReport report = remoteFailure(kind, error);
        if (report.getCause().blocksAutomaticSync()) {
            try {
                state.writeBlock(report.getCause());
            } catch (IOException e) {
                // L'ordonnanceur s'arrête aussi de lui-même ; seul un redémarrage oublierait.
                LOGGER.log(Level.WARNING, "Cannot record sync block", e);
            }
        }
        return report;
    }

    private static SyncReport remoteFailure(Kind kind, Throwable error) {
        switch (kind) {
            case OFFLINE:        return SyncReport.of(SyncState.OFFLINE, SyncCause.NETWORK, error);
            case AUTHENTICATION: return SyncReport.of(SyncState.ERROR, SyncCause.AUTHENTICATION, error);
            case HOST_KEY:       return SyncReport.of(SyncState.ERROR, SyncCause.HOST_KEY, error);
            case ACCESS_DENIED:  return SyncReport.of(SyncState.ERROR, SyncCause.REMOTE_ACCESS_DENIED, error);
            case NOT_FOUND:      return SyncReport.of(SyncState.ERROR, SyncCause.REMOTE_PATH_MISSING, error);
            case TOO_LARGE:      return suspect(SyncCause.REMOTE_VAULT_TOO_LARGE, error);
            default:             return SyncReport.of(SyncState.ERROR, SyncCause.REMOTE_REFUSED, error);
        }
    }

    private SyncReport failure(Exception error) {
        if (closed) return SyncReport.of(SyncState.PENDING, SyncCause.CANCELLED, null);
        if (error instanceof RemoteException) return remoteFailure(((RemoteException) error).getKind(), error);
        LOGGER.log(Level.WARNING, "Sync failed: {0}", error.getClass().getName());
        return SyncReport.of(SyncState.ERROR,
            error instanceof IOException ? SyncCause.LOCAL_STORAGE : SyncCause.INTERNAL, error);
    }

    private static SyncReport suspect(SyncCause cause, Throwable error) {
        return SyncReport.of(SyncState.REMOTE_SUSPECT, cause, error);
    }

    /** Un tour complet ; {@code null} si le distant a changé pendant ce temps. */
    private SyncReport runRound(RemoteVaultRepository remote, SyncTrigger trigger) throws Exception {
        String vaultName = manager.vaultFilename(username);
        byte[] remoteBytes =
            RemoteVaultWriter.readOrNull(remote, vaultName, VaultManager.MAX_VAULT_FILE_SIZE);
        checkOpen();
        VaultEnvelope localEnvelope = session.getEnvelope();
        VaultEnvelope remoteEnvelope;
        Vault remoteVault;
        if (remoteBytes == null) {
            if (state.hasBase() && trigger != SyncTrigger.RECREATE_REMOTE) {
                return suspect(SyncCause.REMOTE_VAULT_MISSING, null);
            }
            remoteEnvelope = localEnvelope;
            remoteVault = lastKnownRemote();
        } else {
            if (remoteBytes.length == 0) return suspect(SyncCause.REMOTE_VAULT_EMPTY, null);
            try {
                remoteEnvelope = VaultCipher.readEnvelope(remoteBytes);
                remoteVault = cipher.decrypt(remoteBytes, session);
            } catch (IOException e) {
                return suspect(SyncCause.REMOTE_VAULT_UNREADABLE, e);
            } catch (VaultDecryptionException e) {
                checkOpen();
                return undecryptable(remoteBytes, localEnvelope, e);
            }
            state.settleInFlight(remoteBytes);
        }
        return mergeAndPublish(remote, vaultName, remoteBytes, remoteVault, localEnvelope, remoteEnvelope);
    }

    /** Même enveloppe, donc même clé : le fichier est abîmé. Sinon, c'est un autre coffre. */
    private SyncReport undecryptable(byte[] remoteBytes, VaultEnvelope localEnvelope, Exception error)
            throws IOException {
        String fingerprint = VaultCipher.readEnvelope(remoteBytes).fingerprint();
        SyncStateStore.Base base = state.readBase(cipher, session);
        base.vault.wipe();
        boolean knownKey = fingerprint.equals(localEnvelope.fingerprint())
            || fingerprint.equals(base.envelopeFingerprint);
        return knownKey ? suspect(SyncCause.REMOTE_VAULT_UNREADABLE, error)
            : SyncReport.of(SyncState.KEY_MISMATCH, SyncCause.NONE, null);
    }

    /**
     * Ce que contenait le distant à la dernière synchro, versions en conflit comprises : recréer
     * le fichier ne fait pas perdre une version sur laquelle l'utilisateur n'a pas tranché.
     */
    private Vault lastKnownRemote() {
        Vault known = state.readBase(cipher, session).vault;
        Vault conflicts = state.readConflicts(cipher, session);
        if (conflicts != null) {
            for (EntryType type : EntryType.values()) {
                for (VaultItem item : type.list(conflicts)) type.put(known, type.copy(item));
            }
            conflicts.wipe();
        }
        return known;
    }

    private SyncReport mergeAndPublish(RemoteVaultRepository remote, String vaultName, byte[] remoteBytes,
                                       Vault remoteVault, VaultEnvelope localEnvelope,
                                       VaultEnvelope remoteEnvelope) throws Exception {
        String localFingerprint = localEnvelope.fingerprint();
        String remoteFingerprint = remoteEnvelope.fingerprint();
        byte[] upload = null;
        byte[] newBase = null;
        boolean passwordPending;
        int conflictCount;

        // Tout ce qui est en clair est effacé avant de retourner au réseau.
        SyncStateStore.Base base = state.readBase(cipher, session);
        Result merged = null;
        try {
            // Mot de passe changé ailleurs : l'enveloppe distante reste sur le serveur, la nôtre
            // reste ici, jusqu'à ce que l'utilisateur prouve qu'elle s'ouvre. Rien, dans le fichier
            // distant, ne permet de la vérifier : l'adopter d'office laisserait un serveur
            // malveillant rendre le coffre local inouvrable.
            boolean samePassword = remoteFingerprint.equals(localFingerprint);
            boolean changedHereOnly = remoteFingerprint.equals(base.envelopeFingerprint);
            passwordPending = !samePassword && !changedHereOnly;
            String baseFingerprint = passwordPending ? base.envelopeFingerprint : localFingerprint;

            merged = mergeIntoLiveVault(base.vault, remoteVault);
            conflictCount = merged.conflictCount;

            checkOpen();
            state.writeConflicts(conflictCount == 0 ? null
                : state.sealConflicts(merged.conflicts, cipher, session));
            if (passwordPending) {
                state.writePendingEnvelope(remoteEnvelope);
            } else {
                state.clearPendingEnvelope();
            }

            boolean mustUpload = remoteBytes == null || merged.remoteChanged
                || (!samePassword && changedHereOnly);
            if (mustUpload) {
                merged.remote.setUpdatedAt(DateUtils.nextTimestamp(merged.remote.getUpdatedAt()));
                if (remoteBytes != null && !ThreeWayMerger.sameVault(base.vault, merged.acknowledged)) {
                    state.writeBase(state.sealBase(merged.acknowledged,
                        passwordPending ? base.envelopeFingerprint : remoteFingerprint, cipher, session));
                }
                upload = cipher.encrypt(merged.remote, session, passwordPending ? remoteEnvelope : localEnvelope);
            }
            if (mustUpload || !state.hasBase() || !baseFingerprint.equals(base.envelopeFingerprint)
                    || !ThreeWayMerger.sameVault(base.vault, merged.base)) {
                newBase = state.sealBase(merged.base, baseFingerprint, cipher, session);
            }
        } finally {
            base.vault.wipe();
            remoteVault.wipe();
            if (merged != null) merged.wipe();
        }

        if (upload != null) {
            if (upload.length > VaultManager.MAX_VAULT_FILE_SIZE) {
                throw new IOException("Merged vault exceeds maximum size");
            }
            byte[] uploaded = upload;
            byte[] nextBase = newBase;
            RemoteVaultWriter writer =
                new RemoteVaultWriter(remote, vaultName, VaultManager.MAX_VAULT_FILE_SIZE);
            switch (writer.replace(remoteBytes, uploaded, () -> {
                checkOpen();
                state.writeInFlight(uploaded, nextBase);
            })) {
                case REMOTE_CHANGED: return null;
                case LOCKED:         return SyncReport.of(SyncState.PENDING, SyncCause.LOCKED_BY_OTHER, null);
                default:             break;
            }
        }
        if (newBase != null) {
            checkOpen();
            state.writeBase(newBase);
            state.clearInFlight();
        }
        return new SyncReport(conflictCount > 0 ? SyncState.CONFLICTS : SyncState.UP_TO_DATE,
            SyncCause.NONE, conflictCount, passwordPending, null);
    }

    /**
     * Fusionne le distant dans le coffre vivant, puis enregistre celui-ci. La fusion est calculée
     * sur l'état du moment, moniteur tenu : une saisie faite pendant la lecture du distant en fait
     * partie.
     */
    private Result mergeIntoLiveVault(Vault base, Vault remoteVault) throws Exception {
        boolean backedUp = false;
        while (true) {
            if (!backedUp) {
                Vault before = snapshot();
                Result preview = ThreeWayMerger.merge(base, before, remoteVault);
                try {
                    if (preview.localChanged) {
                        backUp(before);
                        backedUp = true;
                    }
                } finally {
                    preview.wipe();
                    before.wipe();
                }
            }
            boolean mayChange = backedUp;
            Result merged = onVaultThread(() -> {
                Result result;
                synchronized (vault) {
                    checkOpen();
                    result = ThreeWayMerger.merge(base, vault, remoteVault);
                    // Une saisie toute récente rend la copie de secours nécessaire : on refait un passage.
                    if (result.localChanged && !mayChange) {
                        result.wipe();
                        return null;
                    }
                    if (result.localChanged) ThreeWayMerger.applyTo(vault, result);
                }
                if (result.localChanged) onVaultChanged.run();
                return result;
            });
            if (merged == null) continue;
            if (merged.localChanged) {
                try {
                    manager.saveVault(vault, username, session);
                } catch (Exception e) {
                    merged.wipe();
                    throw e;
                }
            }
            return merged;
        }
    }

    // ------------------------------------------------------------------
    // Conflits
    // ------------------------------------------------------------------

    /**
     * Conflits en attente, lisibles hors ligne et après un redémarrage. L'appelant efface les
     * copies avec {@link SyncConflict#wipe()}.
     */
    public List<SyncConflict> getConflicts() throws Exception {
        RUN_LOCK.lock();
        try {
            checkOpen();
            Vault remotes = state.readConflicts(cipher, session);
            if (remotes == null) return Collections.emptyList();
            try {
                return onVaultThread(() -> {
                    List<SyncConflict> conflicts = new ArrayList<>();
                    synchronized (vault) {
                        checkOpen();
                        for (EntryType type : EntryType.values()) {
                            for (VaultItem remote : type.list(remotes)) {
                                VaultItem local = type.find(vault, remote.getId());
                                if (local != null && !type.sameContent(local, remote)) {
                                    conflicts.add(new SyncConflict(type, type.copy(local), type.copy(remote)));
                                }
                            }
                        }
                    }
                    return conflicts;
                });
            } finally {
                remotes.wipe();
            }
        } finally {
            RUN_LOCK.unlock();
        }
    }

    /**
     * Applique le choix de l'utilisateur et l'enregistre en local. Fonctionne hors ligne ; lancer
     * ensuite une synchro pour l'envoyer. {@link ConflictStrategy#KEEP_BOTH} garde la version
     * distante et ajoute la locale comme nouvelle entrée ; si l'une des deux est supprimée, il
     * garde l'autre.
     *
     * @return {@code false} si l'une des versions a changé depuis l'affichage : rien n'est fait,
     *         relire {@link #getConflicts()} et redemander
     */
    public boolean resolve(SyncConflict conflict, ConflictStrategy choice) throws Exception {
        RUN_LOCK.lock();
        Vault remotes = null;
        SyncStateStore.Base base = null;
        try {
            checkOpen();
            EntryType type = conflict.getType();
            remotes = state.readConflicts(cipher, session);
            VaultItem remote = remotes == null ? null : type.find(remotes, conflict.getEntryId());
            if (remote == null || !type.identical(remote, conflict.getRemote())) return false;

            ConflictStrategy effective = choice;
            if (choice == ConflictStrategy.KEEP_BOTH && conflict.getLocal().isDeleted()) {
                effective = ConflictStrategy.KEEP_REMOTE;
            } else if (choice == ConflictStrategy.KEEP_BOTH && remote.isDeleted()) {
                effective = ConflictStrategy.KEEP_LOCAL;
            }
            if (effective != ConflictStrategy.KEEP_LOCAL) {
                Vault before = snapshot();
                try {
                    backUp(before);
                } finally {
                    before.wipe();
                }
            }
            if (!applyChoice(type, conflict, remote, effective)) return false;
            manager.saveVault(vault, username, session);

            // La version distante est désormais connue et tranchée : elle entre dans la base.
            base = state.readBase(cipher, session);
            type.put(base.vault, type.copy(remote));
            type.list(remotes).remove(remote);
            checkOpen();
            state.writeBase(state.sealBase(base.vault, base.envelopeFingerprint, cipher, session));
            state.writeConflicts(isEmpty(remotes) ? null : state.sealConflicts(remotes, cipher, session));
            type.wipeSecret(remote);
            return true;
        } finally {
            if (remotes != null) remotes.wipe();
            if (base != null) base.vault.wipe();
            RUN_LOCK.unlock();
        }
    }

    private boolean applyChoice(EntryType type, SyncConflict conflict, VaultItem remote,
                                ConflictStrategy choice) throws Exception {
        return onVaultThread(() -> {
            synchronized (vault) {
                checkOpen();
                VaultItem local = type.find(vault, conflict.getEntryId());
                if (local == null || !type.identical(local, conflict.getLocal())) return false;
                if (choice == ConflictStrategy.KEEP_LOCAL) {
                    restamp(local, remote);
                } else {
                    if (choice == ConflictStrategy.KEEP_BOTH) {
                        VaultItem duplicate = type.copy(local);
                        duplicate.setId(UUID.randomUUID().toString());
                        restamp(duplicate, remote);
                        type.list(vault).add(duplicate);
                    }
                    type.put(vault, type.copy(remote));
                }
            }
            onVaultChanged.run();
            return true;
        });
    }

    /** La version choisie doit porter une date postérieure à celle qu'elle remplace. */
    private static void restamp(VaultItem kept, VaultItem discarded) {
        String stamp = DateUtils.nextTimestamp(
            DateUtils.laterOf(EntryType.stamp(kept), EntryType.stamp(discarded)));
        kept.setUpdatedAt(stamp);
        if (kept.isDeleted()) kept.setDeletedAt(stamp);
    }

    private static boolean isEmpty(Vault conflicts) {
        for (EntryType type : EntryType.values()) {
            if (!type.list(conflicts).isEmpty()) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Mot de passe maître changé sur un autre appareil
    // ------------------------------------------------------------------

    /**
     * Adopte le mot de passe changé sur un autre appareil, après avoir vérifié qu'il ouvre bien
     * ce coffre. L'appelant efface {@code newPassword}.
     *
     * @return {@code false} s'il n'y a rien à confirmer ou si le mot de passe est faux
     */
    public boolean confirmRemotePassword(char[] newPassword) throws Exception {
        RUN_LOCK.lock();
        try {
            checkOpen();
            VaultEnvelope pending = state.readPendingEnvelope();
            if (pending == null || !cipher.envelopeOpens(pending, newPassword, session)) return false;
            checkOpen();
            cipher.adoptEnvelope(session, pending);
            manager.saveVault(vault, username, session);
            state.clearPendingEnvelope();
            return true;
        } finally {
            RUN_LOCK.unlock();
        }
    }

    /**
     * Garde le mot de passe de cet appareil : la synchro suivante l'impose au serveur, donc aux
     * autres appareils (qui devront le confirmer).
     */
    public void keepLocalPassword() throws Exception {
        RUN_LOCK.lock();
        try {
            checkOpen();
            VaultEnvelope pending = state.readPendingEnvelope();
            if (pending == null) return;
            SyncStateStore.Base base = state.readBase(cipher, session);
            try {
                state.writeBase(state.sealBase(base.vault, pending.fingerprint(), cipher, session));
            } finally {
                base.vault.wipe();
            }
            state.clearPendingEnvelope();
        } finally {
            RUN_LOCK.unlock();
        }
    }

    /**
     * Au déverrouillage, quand le mot de passe saisi n'ouvre pas le coffre local : essaie le mot de
     * passe changé sur un autre appareil, s'il en attend un. En cas de succès, le coffre local
     * l'adopte.
     *
     * @return le coffre ouvert, ou {@code null} si aucun changement n'est en attente
     * @throws VaultDecryptionException si le mot de passe est faux
     */
    public static VaultLoadResult unlockWithRemotePassword(VaultManager manager, SyncStateStore state,
                                                           String username, char[] password)
            throws VaultDecryptionException, VaultEncryptionException, IOException {
        VaultEnvelope pending = state.readPendingEnvelope();
        if (pending == null) return null;
        VaultLoadResult opened =
            manager.getCipher().openWith(pending, manager.readVaultBytes(username), password);
        manager.saveVault(opened.getVault(), username, opened.getSession());
        state.clearPendingEnvelope();
        return opened;
    }

    // ------------------------------------------------------------------
    // Cycle de vie
    // ------------------------------------------------------------------

    @Override
    public void clearBlock() throws IOException {
        state.clearBlock();
    }

    @Override
    public void close() {
        // Sous le moniteur : au retour, aucune fusion n'est en cours ni ne pourra commencer.
        synchronized (vault) {
            closed = true;
        }
    }

    private void checkOpen() {
        if (closed || session.isDestroyed() || vault.isWiped()) {
            closed = true;
            throw new IllegalStateException("Vault locked during sync");
        }
    }

    private Vault snapshot() throws Exception {
        return onVaultThread(() -> {
            synchronized (vault) {
                checkOpen();
                return ThreeWayMerger.copyOf(vault);
            }
        });
    }

    private void backUp(Vault before) throws IOException, VaultEncryptionException {
        state.writeBackup(cipher.encrypt(before, session, session.getEnvelope()), clock.getAsLong());
    }

    private <T> T onVaultThread(Supplier<T> action) throws Exception {
        List<T> result = new ArrayList<>(1);
        vaultThread.runAndWait(() -> result.add(action.get()));
        if (result.isEmpty()) throw new IllegalStateException("VaultThread did not run the action");
        return result.get(0);
    }
}
