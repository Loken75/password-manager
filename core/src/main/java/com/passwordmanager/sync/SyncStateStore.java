package com.passwordmanager.sync;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.passwordmanager.crypto.VaultDecryptionException;
import com.passwordmanager.crypto.VaultEncryptionException;
import com.passwordmanager.crypto.VaultEnvelope;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.util.Sha256;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultCipher;
import com.passwordmanager.vault.store.VaultStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * État local de la synchro d'un utilisateur dans un dossier de travail : base, versions
 * distantes en conflit, envoi en cours, enveloppe à confirmer, enveloppes déjà connues, blocage,
 * copies de secours.
 *
 * <p>Il doit vivre dans un dossier <b>privé à cet appareil</b>, jamais dans le dossier de travail
 * choisi par l'utilisateur : partagée par un autre outil (Syncthing), la base d'un appareil
 * passerait pour celle d'un autre. Tout contenu de coffre y est chiffré avec la DEK.
 */
public final class SyncStateStore {
    private static final Logger LOGGER = Logger.getLogger(SyncStateStore.class.getName());
    static final int MAX_BACKUPS = 10;
    static final int MAX_ENVELOPES = 200;
    private static final DateTimeFormatter BACKUP_STAMP =
        DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS").withZone(ZoneOffset.UTC);

    private final VaultStore store;
    private final String username;
    private final String prefix;
    private final String backupPrefix;

    /**
     * @param store       dossier privé à l'appareil
     * @param username    utilisateur du coffre
     * @param workspaceId identifiant stable du dossier de travail (chemin canonique, URI SAF…)
     */
    public SyncStateStore(VaultStore store, String username, String workspaceId) {
        if (username == null || !username.matches("[a-zA-Z0-9_]+")) {
            throw new IllegalArgumentException("Username contains invalid characters");
        }
        this.store = store;
        this.username = username;
        String key = Sha256.hex(workspaceId.getBytes(StandardCharsets.UTF_8)).substring(0, 16);
        this.prefix = "sync_" + username + "_" + key;
        this.backupPrefix = "avant-synchro_" + username + "_" + key + "_";
    }

    /** Dernier état synchronisé, avec l'empreinte de l'enveloppe d'alors (vide si inconnue). */
    static final class Base {
        final Vault vault;
        final String envelopeFingerprint;

        Base(Vault vault, String envelopeFingerprint) {
            this.vault = vault;
            this.envelopeFingerprint = envelopeFingerprint;
        }
    }

    // --- Base ---

    /** Vrai si une synchro a déjà abouti, même si la base est devenue illisible. */
    boolean hasBase() {
        return store.exists(prefix + ".base");
    }

    /** Lit la base ; absente ou illisible, renvoie une base vide (fusion prudente). */
    Base readBase(VaultCipher cipher, VaultSession session) {
        String expected = "base|" + username + "|";
        VaultCipher.Sealed sealed = readSealed(".base", expected, cipher, session);
        return sealed == null
            ? new Base(ThreeWayMerger.emptyVault(), "")
            : new Base(sealed.getVault(), sealed.getContext().substring(expected.length()));
    }

    byte[] sealBase(Vault vault, String envelopeFingerprint, VaultCipher cipher, VaultSession session)
            throws VaultEncryptionException {
        return cipher.seal(vault, session, "base|" + username + "|" + envelopeFingerprint);
    }

    void writeBase(byte[] sealedBase) throws IOException {
        store.writeAtomic(prefix + ".base", sealedBase);
    }

    // --- Versions distantes en conflit ---

    /** Versions distantes en attente d'un choix, ou {@code null} s'il n'y en a pas. */
    Vault readConflicts(VaultCipher cipher, VaultSession session) {
        VaultCipher.Sealed sealed = readSealed(".conflicts", "conflicts|" + username, cipher, session);
        return sealed == null ? null : sealed.getVault();
    }

    byte[] sealConflicts(Vault conflicts, VaultCipher cipher, VaultSession session)
            throws VaultEncryptionException {
        return cipher.seal(conflicts, session, "conflicts|" + username);
    }

    /** {@code null} : plus aucun conflit. */
    void writeConflicts(byte[] sealedConflicts) throws IOException {
        if (sealedConflicts == null) {
            store.delete(prefix + ".conflicts");
        } else {
            store.writeAtomic(prefix + ".conflicts", sealedConflicts);
        }
    }

    private VaultCipher.Sealed readSealed(String suffix, String contextPrefix, VaultCipher cipher,
                                          VaultSession session) {
        if (!store.exists(prefix + suffix)) return null;
        try {
            VaultCipher.Sealed sealed = cipher.unseal(store.read(prefix + suffix), session);
            if (sealed.getContext().startsWith(contextPrefix)) return sealed;
            sealed.getVault().wipe();
        } catch (IOException | VaultDecryptionException e) {
            LOGGER.log(Level.WARNING, "Unreadable sync state {0}, ignored", suffix);
        }
        return null;
    }

    // --- Envoi en cours ---

    /**
     * Note l'envoi qui va être validé. Si la réponse du serveur se perd, la synchro suivante
     * reconnaît son propre fichier et ne signale pas de faux conflit.
     */
    void writeInFlight(byte[] uploaded, byte[] sealedBase) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("sha256", Sha256.hex(uploaded));
        json.addProperty("base", Base64.getEncoder().encodeToString(sealedBase));
        store.writeAtomic(prefix + ".inflight", json.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Si le distant est bien l'envoi noté, sa base devient la base. Dans tous les cas, oublie la note. */
    void settleInFlight(byte[] remoteBytes) throws IOException {
        String name = prefix + ".inflight";
        if (!store.exists(name)) return;
        try {
            JsonObject json = parse(store.read(name));
            if (json.get("sha256").getAsString().equals(Sha256.hex(remoteBytes))) {
                writeBase(Base64.getDecoder().decode(json.get("base").getAsString()));
            }
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Unreadable in-flight record, ignored");
        }
        store.delete(name);
    }

    void clearInFlight() throws IOException {
        store.delete(prefix + ".inflight");
    }

    // --- Mot de passe changé ailleurs ---

    void writePendingEnvelope(VaultEnvelope envelope) throws IOException {
        store.writeAtomic(prefix + ".envelope", VaultCipher.writeEnvelope(envelope));
    }

    /** Enveloppe d'un autre appareil en attente de confirmation, ou {@code null}. */
    VaultEnvelope readPendingEnvelope() {
        try {
            return store.exists(prefix + ".envelope")
                ? VaultCipher.readEnvelope(store.read(prefix + ".envelope")) : null;
        } catch (IOException e) {
            return null;
        }
    }

    void clearPendingEnvelope() throws IOException {
        store.delete(prefix + ".envelope");
    }

    // --- Enveloppes déjà connues ---

    /**
     * Empreintes des enveloppes que cet appareil a utilisées ou refusées, de la plus ancienne à la
     * dernière utilisée. Absente (état d'une version antérieure) ou illisible, la liste est vide :
     * le moteur la refait à partir de ce qu'il sait encore.
     */
    List<String> readEnvelopes(VaultCipher cipher, VaultSession session) {
        String expected = "envelopes|" + username + "|";
        VaultCipher.Sealed sealed = readSealed(".envelopes", expected, cipher, session);
        List<String> known = new ArrayList<>();
        if (sealed == null) return known;
        for (String fingerprint : sealed.getContext().substring(expected.length()).split(",")) {
            if (!fingerprint.isEmpty()) known.add(fingerprint);
        }
        return known;
    }

    /** Scellée comme la base ; au-delà de {@link #MAX_ENVELOPES}, les plus anciennes sont oubliées. */
    void writeEnvelopes(List<String> known, VaultCipher cipher, VaultSession session)
            throws IOException, VaultEncryptionException {
        List<String> kept = known.subList(Math.max(0, known.size() - MAX_ENVELOPES), known.size());
        store.writeAtomic(prefix + ".envelopes", cipher.seal(ThreeWayMerger.emptyVault(), session,
            "envelopes|" + username + "|" + String.join(",", kept)));
    }

    // --- Blocage des essais automatiques ---

    void writeBlock(SyncCause cause) throws IOException {
        store.writeAtomic(prefix + ".blocked", cause.name().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Cause qui interdit les essais automatiques, ou {@code null}. Un fichier illisible bloque
     * aussi : mieux vaut un essai manuel de trop qu'un bannissement.
     */
    SyncCause readBlock() {
        if (!store.exists(prefix + ".blocked")) return null;
        try {
            SyncCause cause = SyncCause.valueOf(
                new String(store.read(prefix + ".blocked"), StandardCharsets.UTF_8));
            return cause.blocksAutomaticSync() ? cause : SyncCause.AUTHENTICATION;
        } catch (IOException | IllegalArgumentException e) {
            return SyncCause.AUTHENTICATION;
        }
    }

    void clearBlock() throws IOException {
        store.delete(prefix + ".blocked");
    }

    // --- Copies de secours ---

    /** Garde un fichier de coffre complet (importable) et supprime les plus anciens. */
    void writeBackup(byte[] encryptedVault, long nowMillis) throws IOException {
        String stamp = BACKUP_STAMP.format(Instant.ofEpochMilli(nowMillis));
        String name;
        int rank = 0;
        do {
            // Rang à largeur fixe : l'ordre alphabétique reste l'ordre chronologique.
            name = backupPrefix + stamp + String.format(Locale.ROOT, "-%03d", rank++) + ".enc";
        } while (store.exists(name));
        store.writeAtomic(name, encryptedVault);
        List<String> names = listBackups();
        for (int i = 0; i < names.size() - MAX_BACKUPS; i++) store.delete(names.get(i));
    }

    /** Noms des copies de secours, de la plus ancienne à la plus récente. */
    public List<String> listBackups() throws IOException {
        List<String> names = new ArrayList<>();
        for (String name : store.list()) {
            if (name.startsWith(backupPrefix) && name.endsWith(".enc")) names.add(name);
        }
        Collections.sort(names);
        return names;
    }

    private static JsonObject parse(byte[] bytes) {
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

}
