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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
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
     * Fois où une même enveloppe retirée est remplacée sur le serveur sans autre raison d'envoyer.
     * Au-delà, un autre appareil y tient : les données passent toujours, sans réécriture sans fin.
     */
    static final int MAX_ENVELOPE_PUSHES = 3;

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

    /** Connexion que {@link #close()} peut couper ; {@code null} pendant un envoi, qu'on laisse finir. */
    private final AtomicReference<RemoteVaultRepository> cuttable = new AtomicReference<>();

    /** Ce qui attend l'utilisateur, d'après l'état sur le disque. Écrits sous {@link #RUN_LOCK}. */
    private volatile int conflictCount;
    private volatile boolean passwordPending;
    private boolean pendingLoaded;

    /** Enveloppe retirée remplacée sur le serveur, et combien de fois. Sous {@link #RUN_LOCK}. */
    private String replacedEnvelope = "";
    private int envelopePushes;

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
        try {
            SyncReport report = attempt(trigger);
            if (report.getError() != null) {
                // Les classes seulement : un message d'erreur peut citer le serveur.
                LOGGER.log(Level.WARNING, "Sync {0}/{1}: {2}", new Object[] {
                    report.getState(), report.getCause(), report.getError().getClass().getName()});
            }
            return refresh(report);
        } finally {
            RUN_LOCK.unlock();
        }
    }

    @Override
    public SyncReport refresh(SyncReport report) {
        return report.withPending(conflictCount, passwordPending);
    }

    private SyncReport attempt(SyncTrigger trigger) {
        RemoteVaultRepository remote = null;
        try {
            checkOpen();
            loadPending();
            SyncCause block = state.readBlock();
            if (block != null && trigger == SyncTrigger.AUTOMATIC) {
                return SyncReport.of(SyncState.ERROR, block, null);
            }
            remote = remotes.get();
            if (remote == null) return SyncReport.of(SyncState.DISABLED, SyncCause.NONE, null);
            letCut(remote);
            try {
                remote.connect();
            } catch (Exception e) {
                return connectFailure(remote.classifyConnectError(e), e);
            }
            state.clearBlock();
            for (int round = 0; round < MAX_ROUNDS; round++) {
                letCut(remote);
                SyncReport report = runRound(remote, trigger);
                if (report != null) return report;
            }
            return SyncReport.of(SyncState.PENDING, SyncCause.CONTENTION, null);
        } catch (Exception e) {
            return failure(e);
        } finally {
            cuttable.set(null);
            if (remote != null) remote.disconnect();
        }
    }

    /** À partir d'ici, {@link #close()} coupe la connexion au lieu de la laisser attendre le réseau. */
    private void letCut(RemoteVaultRepository remote) {
        cuttable.set(remote);
        checkOpen(); // fermé juste avant : personne d'autre ne coupera
    }

    /**
     * Pendant un envoi, une coupure laisserait le verrou sur le serveur et ferait attendre tout le
     * monde deux minutes : on le laisse finir ou renoncer de lui-même.
     */
    private void forbidCut(RemoteVaultRepository remote) {
        if (!cuttable.compareAndSet(remote, null)) checkOpen();
    }

    private void loadPending() throws Exception {
        if (pendingLoaded) return;
        List<SyncConflict> conflicts = readConflicts();
        for (SyncConflict conflict : conflicts) conflict.wipe();
        passwordPending = state.readPendingEnvelope() != null;
        pendingLoaded = true;
    }

    private SyncReport connectFailure(Kind kind, Exception error) {
        // Coupée par close() : ne dit rien du serveur, et ne doit surtout pas passer pour un refus.
        if (closed) return failure(error);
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
            case KEY_MISSING:    return SyncReport.of(SyncState.ERROR, SyncCause.KEY_MISSING, error);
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
        }
        try {
            if (remoteBytes != null) state.settleInFlight(remoteBytes);
            return mergeAndPublish(remote, vaultName, remoteBytes, remoteVault, localEnvelope, remoteEnvelope);
        } finally {
            remoteVault.wipe();
        }
    }

    /** Même enveloppe, donc même clé : le fichier est abîmé. Sinon, c'est un autre coffre. */
    private SyncReport undecryptable(byte[] remoteBytes, VaultEnvelope localEnvelope, Exception error)
            throws IOException {
        String fingerprint = VaultCipher.readEnvelope(remoteBytes).fingerprint();
        SyncStateStore.Base base = state.readBase(cipher, session);
        base.vault.wipe();
        boolean knownKey = fingerprint.equals(localEnvelope.fingerprint())
            || fingerprint.equals(base.envelopeFingerprint)
            || EnvelopeHistory.read(state, cipher, session, localEnvelope.fingerprint()).contains(fingerprint);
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
        boolean retired;
        // Tout ce qui est en clair est effacé avant de retourner au réseau.
        SyncStateStore.Base base = state.readBase(cipher, session);
        Result merged = null;
        try {
            EnvelopeHistory history = EnvelopeHistory.read(state, cipher, session, localFingerprint);
            history.learn(base.envelopeFingerprint, state, cipher, session);
            boolean samePassword = remoteFingerprint.equals(localFingerprint);
            // Changé ici, appareil en retard, ou ancien fichier renvoyé par le serveur : dans les
            // trois cas, les données sont fusionnées et repartent sous notre enveloppe.
            retired = history.isRetired(remoteFingerprint);
            // Mot de passe changé ailleurs : l'enveloppe distante reste sur le serveur, la nôtre
            // reste ici, jusqu'à ce que l'utilisateur prouve qu'elle s'ouvre. Rien, dans le fichier
            // distant, ne permet de la vérifier : l'adopter d'office laisserait un serveur
            // malveillant rendre le coffre local inouvrable.
            boolean changedElsewhere = !samePassword && !retired;
            String baseFingerprint = changedElsewhere ? base.envelopeFingerprint : localFingerprint;

            merged = mergeIntoLiveVault(base.vault, remoteVault);

            checkOpen();
            state.writeConflicts(merged.conflictCount == 0 ? null
                : state.sealConflicts(merged.conflicts, cipher, session));
            conflictCount = merged.conflictCount;
            if (changedElsewhere) {
                state.writePendingEnvelope(remoteEnvelope);
            } else {
                state.clearPendingEnvelope();
            }
            passwordPending = changedElsewhere;

            if (retired && !replacedEnvelope.equals(remoteFingerprint + localFingerprint)) {
                replacedEnvelope = remoteFingerprint + localFingerprint;
                envelopePushes = 0;
            }
            boolean mustUpload = remoteBytes == null || merged.remoteChanged
                || (retired && envelopePushes < MAX_ENVELOPE_PUSHES);
            if (mustUpload) {
                merged.remote.setUpdatedAt(DateUtils.nextTimestamp(merged.remote.getUpdatedAt()));
                if (remoteBytes != null && !ThreeWayMerger.sameVault(base.vault, merged.acknowledged)) {
                    state.writeBase(state.sealBase(merged.acknowledged,
                        changedElsewhere ? base.envelopeFingerprint : remoteFingerprint, cipher, session));
                }
                upload = cipher.encrypt(merged.remote, session, changedElsewhere ? remoteEnvelope : localEnvelope);
            }
            if (mustUpload || !state.hasBase() || !baseFingerprint.equals(base.envelopeFingerprint)
                    || !ThreeWayMerger.sameVault(base.vault, merged.base)) {
                newBase = state.sealBase(merged.base, baseFingerprint, cipher, session);
            }
        } finally {
            base.vault.wipe();
            remoteVault.wipe(); // sans attendre l'appelant : l'envoi est long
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
            forbidCut(remote);
            switch (writer.replace(remoteBytes, uploaded, () -> {
                checkOpen();
                state.writeInFlight(uploaded, nextBase);
            })) {
                case REMOTE_CHANGED: return null;
                case LOCKED:         return SyncReport.of(SyncState.PENDING, SyncCause.LOCKED_BY_OTHER, null);
                default:             break;
            }
            // Seulement une fois écrite : une coupure ne doit pas épuiser les essais.
            if (retired) envelopePushes++;
        }
        if (newBase != null) {
            checkOpen();
            state.writeBase(newBase);
            state.clearInFlight();
        }
        return SyncReport.of(conflictCount > 0 ? SyncState.CONFLICTS : SyncState.UP_TO_DATE, SyncCause.NONE, null);
    }

    /**
     * Fusionne le distant dans le coffre vivant, puis enregistre celui-ci. La fusion est calculée
     * sur l'état du moment, moniteur tenu : une saisie faite pendant la lecture du distant en fait
     * partie.
     *
     * <p>Au retour, le fichier local contient tout ce que la fusion a vu, y compris ce qu'un
     * enregistrement précédent aurait manqué : la base et l'envoi peuvent s'appuyer dessus.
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
                    if (result.localChanged) {
                        vault.markUnsaved();
                        ThreeWayMerger.applyTo(vault, result);
                    }
                }
                if (result.localChanged) onVaultChanged.run();
                return result;
            });
            if (merged == null) continue;
            try {
                manager.saveIfUnsaved(vault, username, session);
            } catch (Exception e) {
                merged.wipe();
                throw e;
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
            return readConflicts();
        } finally {
            RUN_LOCK.unlock();
        }
    }

    private List<SyncConflict> readConflicts() throws Exception {
        List<SyncConflict> conflicts = new ArrayList<>();
        Vault remotes = state.readConflicts(cipher, session);
        if (remotes != null) {
            try {
                onVaultThread(() -> {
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
        }
        conflictCount = conflicts.size();
        return conflicts;
    }

    /** Un choix encore valable, avec la version distante à laquelle il s'applique. */
    private static final class Answer {
        final EntryType type;
        final SyncConflict conflict;
        final VaultItem remote;
        final ConflictStrategy choice;

        Answer(SyncConflict conflict, VaultItem remote, ConflictStrategy choice) {
            this.type = conflict.getType();
            this.conflict = conflict;
            this.remote = remote;
            if (choice == ConflictStrategy.KEEP_BOTH && conflict.getLocal().isDeleted()) {
                this.choice = ConflictStrategy.KEEP_REMOTE;
            } else if (choice == ConflictStrategy.KEEP_BOTH && remote.isDeleted()) {
                this.choice = ConflictStrategy.KEEP_LOCAL;
            } else {
                this.choice = choice;
            }
        }
    }

    /**
     * Applique les choix de l'utilisateur et les enregistre en local, en une fois : une copie de
     * secours, un enregistrement. Fonctionne hors ligne ; lancer ensuite une synchro pour les
     * envoyer. {@link ConflictStrategy#KEEP_BOTH} garde la version distante et ajoute la locale
     * comme nouvelle entrée ; si l'une des deux est supprimée, il garde l'autre.
     *
     * <p>Une coupure ne perd rien : un choix enregistré sans que son conflit soit effacé est, au
     * pire, demandé une seconde fois.
     *
     * @return les conflits dont une version a changé depuis l'affichage : rien n'est fait pour eux,
     *         relire {@link #getConflicts()} et redemander
     */
    public List<SyncConflict> resolveAll(Map<SyncConflict, ConflictStrategy> choices) throws Exception {
        RUN_LOCK.lock();
        Vault remotes = null;
        SyncStateStore.Base base = null;
        try {
            checkOpen();
            List<SyncConflict> outdated = new ArrayList<>();
            List<Answer> answers = new ArrayList<>();
            remotes = state.readConflicts(cipher, session);
            for (Map.Entry<SyncConflict, ConflictStrategy> entry : choices.entrySet()) {
                SyncConflict conflict = entry.getKey();
                EntryType type = conflict.getType();
                VaultItem remote = remotes == null ? null : type.find(remotes, conflict.getEntryId());
                if (remote == null || !type.identical(remote, conflict.getRemote())) {
                    outdated.add(conflict);
                } else {
                    answers.add(new Answer(conflict, remote, entry.getValue()));
                }
            }
            if (answers.stream().anyMatch(answer -> answer.choice != ConflictStrategy.KEEP_LOCAL)) {
                Vault before = snapshot();
                try {
                    backUp(before);
                } finally {
                    before.wipe();
                }
            }
            List<Answer> applied = applyAnswers(answers, outdated);
            if (applied.isEmpty()) return outdated;
            manager.saveIfUnsaved(vault, username, session);

            // Les versions distantes sont désormais connues et tranchées : elles entrent dans la base.
            base = state.readBase(cipher, session);
            for (Answer answer : applied) {
                answer.type.put(base.vault, answer.type.copy(answer.remote));
                answer.type.list(remotes).remove(answer.remote);
            }
            checkOpen();
            state.writeBase(state.sealBase(base.vault, base.envelopeFingerprint, cipher, session));
            state.writeConflicts(isEmpty(remotes) ? null : state.sealConflicts(remotes, cipher, session));
            conflictCount = Math.max(0, conflictCount - applied.size());
            for (Answer answer : applied) answer.type.wipeSecret(answer.remote);
            return outdated;
        } finally {
            if (remotes != null) remotes.wipe();
            if (base != null) base.vault.wipe();
            RUN_LOCK.unlock();
        }
    }

    /** Sous un seul moniteur : une synchro ou une saisie voit tous les choix, ou aucun. */
    private List<Answer> applyAnswers(List<Answer> answers, List<SyncConflict> outdated) throws Exception {
        List<Answer> applied = new ArrayList<>();
        if (answers.isEmpty()) return applied;
        return onVaultThread(() -> {
            synchronized (vault) {
                checkOpen();
                for (Answer answer : answers) {
                    VaultItem local = answer.type.find(vault, answer.conflict.getEntryId());
                    if (local == null || !answer.type.identical(local, answer.conflict.getLocal())) {
                        outdated.add(answer.conflict);
                    } else {
                        vault.markUnsaved();
                        apply(answer, local);
                        applied.add(answer);
                    }
                }
            }
            if (!applied.isEmpty()) onVaultChanged.run();
            return applied;
        });
    }

    private void apply(Answer answer, VaultItem local) {
        if (answer.choice == ConflictStrategy.KEEP_LOCAL) {
            restamp(local, answer.remote);
            return;
        }
        if (answer.choice == ConflictStrategy.KEEP_BOTH) {
            VaultItem duplicate = answer.type.copy(local);
            duplicate.setId(UUID.randomUUID().toString());
            restamp(duplicate, answer.remote);
            answer.type.list(vault).add(duplicate);
        }
        answer.type.put(vault, answer.type.copy(answer.remote));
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
            if (pending == null) return false;
            if (history().isRetired(pending.fingerprint())) {
                forgetPendingEnvelope();
                return false;
            }
            if (!cipher.envelopeOpens(pending, newPassword, session)) return false;
            checkOpen();
            manager.saveUnderEnvelope(vault, username, session, pending);
            forgetPendingEnvelope();
            return true;
        } finally {
            RUN_LOCK.unlock();
        }
    }

    private EnvelopeHistory history() {
        return EnvelopeHistory.read(state, cipher, session, session.getEnvelope().fingerprint());
    }

    private void forgetPendingEnvelope() throws IOException {
        state.clearPendingEnvelope();
        passwordPending = false;
    }

    /**
     * Garde le mot de passe de cet appareil : la synchro suivante l'impose au serveur, donc aux
     * autres appareils (qui devront le confirmer). L'autre ne sera plus proposé.
     */
    public void keepLocalPassword() throws Exception {
        RUN_LOCK.lock();
        try {
            checkOpen();
            VaultEnvelope pending = state.readPendingEnvelope();
            if (pending == null) return;
            history().refuse(pending.fingerprint(), state, cipher, session);
            forgetPendingEnvelope();
        } finally {
            RUN_LOCK.unlock();
        }
    }

    /**
     * Au déverrouillage, quand le mot de passe saisi n'ouvre pas le coffre local : essaie le mot de
     * passe changé sur un autre appareil, s'il en attend un. En cas de succès, le coffre local
     * l'adopte. Une enveloppe déjà retirée n'est pas acceptée : elle rouvrirait le coffre avec un
     * ancien mot de passe.
     *
     * @return le coffre ouvert, ou {@code null} si aucun changement n'est en attente
     * @throws VaultDecryptionException si le mot de passe est faux
     */
    public static VaultLoadResult unlockWithRemotePassword(VaultManager manager, SyncStateStore state,
                                                           String username, char[] password)
            throws VaultDecryptionException, VaultEncryptionException, IOException {
        VaultEnvelope pending = state.readPendingEnvelope();
        if (pending == null) return null;
        byte[] localFile = manager.readVaultBytes(username);
        String local = VaultCipher.readEnvelope(localFile).fingerprint();
        VaultLoadResult opened = manager.getCipher().openWith(pending, localFile, password);
        boolean adopted = false;
        try {
            if (!EnvelopeHistory.read(state, manager.getCipher(), opened.getSession(), local)
                    .isRetired(pending.fingerprint())) {
                manager.saveVault(opened.getVault(), username, opened.getSession());
                adopted = true;
            }
            state.clearPendingEnvelope();
            return adopted ? opened : null;
        } finally {
            if (!adopted) {
                opened.getVault().wipe();
                opened.getSession().destroy();
            }
        }
    }

    // ------------------------------------------------------------------
    // Cycle de vie
    // ------------------------------------------------------------------

    @Override
    public void clearBlock() throws IOException {
        state.clearBlock();
    }

    @Override
    public void recordRefusal() throws IOException {
        state.writeBlock(SyncCause.AUTHENTICATION);
    }

    @Override
    public void close() {
        // Sous le moniteur : au retour, aucune fusion n'est en cours ni ne pourra commencer.
        synchronized (vault) {
            closed = true;
        }
        RemoteVaultRepository remote = cuttable.getAndSet(null);
        if (remote == null) return;
        // Fermer une socket est du réseau pour Android : pas sur le thread de l'écran.
        Thread cutter = new Thread(remote::abort, "sync-abort");
        cutter.setDaemon(true);
        cutter.start();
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
