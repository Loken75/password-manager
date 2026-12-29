package com.passwordmanager.vault;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.passwordmanager.crypto.EncryptedPayload;
import com.passwordmanager.crypto.EncryptionService;
import com.passwordmanager.crypto.VaultDecryptionException;
import com.passwordmanager.crypto.VaultEncryptionException;
import com.passwordmanager.crypto.VaultEnvelope;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.util.SecureCharsets;
import com.passwordmanager.util.SecureWiper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * Chiffre et déchiffre un coffre entre la mémoire et des octets, sans toucher au disque.
 * Porte le format du fichier de coffre v2.0 et celui, distinct, des fichiers d'état scellés
 * de la synchro (même DEK, mais donnée authentifiée différente : l'un ne passe pas pour l'autre).
 *
 * <p>Tout contenu illisible (JSON invalide, champ absent, base64 faux) donne une
 * {@link IOException} ; un échec d'authentification GCM, une {@link VaultDecryptionException}.
 */
public final class VaultCipher {
    static final String VAULT_VERSION = "2.0";
    private static final byte[] VAULT_AAD = VAULT_VERSION.getBytes(StandardCharsets.UTF_8);
    private static final String SEAL_PREFIX = "pm-sync/1|";
    private static final int GCM_IV_LENGTH = 12;
    private static final int WRAPPED_DEK_LENGTH = 48; // DEK de 32 octets + étiquette GCM de 16
    private static final int MIN_SALT_LENGTH = 16;

    private final EncryptionService cryptoService;

    public VaultCipher(EncryptionService cryptoService) {
        this.cryptoService = cryptoService;
    }

    /** Un coffre sorti d'un fichier scellé, avec le contexte authentifié qui l'accompagne. */
    public static final class Sealed {
        private final Vault vault;
        private final String context;

        Sealed(Vault vault, String context) {
            this.vault = vault;
            this.context = context;
        }

        public Vault getVault() { return vault; }
        public String getContext() { return context; }
    }

    /** Produit les octets d'un fichier de coffre, avec l'enveloppe donnée (qui doit envelopper la même DEK). */
    public byte[] encrypt(Vault vault, VaultSession session, VaultEnvelope envelope)
            throws VaultEncryptionException {
        return encryptAndWipe(encode(vault), session, envelope);
    }

    private static char[] encode(Vault vault) {
        synchronized (vault) {
            if (vault.isWiped()) throw new IllegalStateException("Refusing to encrypt a wiped vault");
            return VaultJsonCodec.encode(vault);
        }
    }

    byte[] encryptAndWipe(char[] vaultChars, VaultSession session, VaultEnvelope envelope)
            throws VaultEncryptionException {
        JsonObject json = envelopeFields(envelope);
        addPayload(json, vaultChars, session, VAULT_AAD);
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void addPayload(JsonObject json, char[] vaultChars, VaultSession session, byte[] aad)
            throws VaultEncryptionException {
        byte[] plain = null;
        try {
            plain = SecureCharsets.toUtf8Bytes(vaultChars);
            EncryptedPayload payload = cryptoService.encryptData(plain, session.getDataKey(), aad);
            json.addProperty("data_iv", base64(payload.getIv()));
            json.addProperty("encrypted_data", base64(payload.getCiphertext()));
        } finally {
            SecureWiper.wipe(vaultChars);
            SecureWiper.wipe(plain);
        }
    }

    /** Déchiffre un fichier de coffre avec la DEK de la session ; l'enveloppe du fichier n'est pas utilisée. */
    public Vault decrypt(byte[] fileBytes, VaultSession session)
            throws VaultDecryptionException, IOException {
        JsonObject json = parse(fileBytes);
        byte[] iv = field(json, "data_iv");
        byte[] ciphertext = field(json, "encrypted_data");
        byte[] plain;
        try {
            plain = cryptoService.decryptData(iv, ciphertext, session.getDataKey(), VAULT_AAD);
        } catch (VaultDecryptionException e) {
            // Coffres d'avant la donnée authentifiée.
            plain = cryptoService.decryptData(iv, ciphertext, session.getDataKey());
        }
        return decodeAndWipe(plain);
    }

    static Vault decodeAndWipe(byte[] plain) throws IOException {
        char[] chars = null;
        try {
            chars = SecureCharsets.toChars(plain);
            Vault vault = VaultJsonCodec.decode(chars);
            vault.ensureInitialized();
            return vault;
        } catch (RuntimeException e) {
            // Sans la cause : son message pourrait citer un morceau du contenu en clair.
            throw new IOException("Corrupted vault content");
        } finally {
            SecureWiper.wipe(plain);
            SecureWiper.wipe(chars);
        }
    }

    /** L'enveloppe seule, dans les mêmes champs qu'un fichier de coffre ; relue par {@link #readEnvelope}. */
    public static byte[] writeEnvelope(VaultEnvelope envelope) {
        return envelopeFields(envelope).toString().getBytes(StandardCharsets.UTF_8);
    }

    private static JsonObject envelopeFields(VaultEnvelope envelope) {
        JsonObject json = new JsonObject();
        json.addProperty("version", VAULT_VERSION);
        json.addProperty("kdf", "PBKDF2WithHmacSHA256");
        json.addProperty("kdf_iterations", envelope.getKdfIterations());
        json.addProperty("salt", base64(envelope.getSalt()));
        json.addProperty("kek_iv", base64(envelope.getKekIv()));
        json.addProperty("encrypted_dek", base64(envelope.getEncryptedDek()));
        return json;
    }

    /** Lit et contrôle l'enveloppe d'un fichier de coffre v2.0 (source non fiable). */
    public static VaultEnvelope readEnvelope(byte[] fileBytes) throws IOException {
        JsonObject json = parse(fileBytes);
        try {
            if (!json.has("version") || !VAULT_VERSION.equals(json.get("version").getAsString())) {
                throw new IOException("Unsupported vault version");
            }
        } catch (RuntimeException e) {
            throw new IOException("Corrupted vault file: invalid version", e);
        }
        VaultManager.requireJsonField(json, "kdf_iterations");
        byte[] salt = field(json, "salt");
        byte[] kekIv = field(json, "kek_iv");
        byte[] encryptedDek = field(json, "encrypted_dek");
        if (salt.length < MIN_SALT_LENGTH || kekIv.length != GCM_IV_LENGTH
                || encryptedDek.length != WRAPPED_DEK_LENGTH) {
            throw new IOException("Corrupted vault file: invalid envelope");
        }
        return new VaultEnvelope(salt, kekIv, encryptedDek, VaultManager.readKdfIterations(json));
    }

    /** Vrai si {@code password} ouvre cette enveloppe et qu'elle contient bien la DEK de la session. */
    public boolean envelopeOpens(VaultEnvelope envelope, char[] password, VaultSession session) {
        byte[] expected = null;
        byte[] actual = null;
        try (VaultSession opened = open(envelope, password)) {
            expected = session.getDataKey().getEncoded();
            actual = opened.getDataKey().getEncoded();
            return MessageDigest.isEqual(expected, actual);
        } catch (VaultDecryptionException e) {
            return false;
        } finally {
            SecureWiper.wipe(expected);
            SecureWiper.wipe(actual);
        }
    }

    /** Fait adopter l'enveloppe par la session. À n'appeler qu'après {@link #envelopeOpens}. */
    public void adoptEnvelope(VaultSession session, VaultEnvelope envelope) {
        cryptoService.adoptEnvelope(session, envelope.getSalt(), envelope.getKekIv(),
            envelope.getEncryptedDek(), envelope.getKdfIterations());
    }

    /**
     * Ouvre un fichier de coffre avec une autre enveloppe que la sienne. Le déchiffrement des
     * données prouve que l'enveloppe contient la bonne DEK.
     */
    public VaultLoadResult openWith(VaultEnvelope envelope, byte[] fileBytes, char[] password)
            throws VaultDecryptionException, IOException {
        VaultSession session = open(envelope, password);
        try {
            return new VaultLoadResult(decrypt(fileBytes, session), session);
        } catch (VaultDecryptionException | IOException | RuntimeException e) {
            session.destroy();
            throw e;
        }
    }

    private VaultSession open(VaultEnvelope envelope, char[] password) throws VaultDecryptionException {
        return cryptoService.openSession(envelope.getSalt(), envelope.getKekIv(),
            envelope.getEncryptedDek(), envelope.getKdfIterations(), password);
    }

    /** Scelle un coffre dans un fichier d'état ; {@code context} est en clair mais authentifié. */
    public byte[] seal(Vault vault, VaultSession session, String context) throws VaultEncryptionException {
        JsonObject json = new JsonObject();
        json.addProperty("context", context);
        addPayload(json, encode(vault), session, sealAad(context));
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Ouvre un fichier scellé par {@link #seal}. */
    public Sealed unseal(byte[] fileBytes, VaultSession session) throws VaultDecryptionException, IOException {
        JsonObject json = parse(fileBytes);
        VaultManager.requireJsonField(json, "context");
        String context = json.get("context").getAsString();
        byte[] plain = cryptoService.decryptData(field(json, "data_iv"), field(json, "encrypted_data"),
            session.getDataKey(), sealAad(context));
        return new Sealed(decodeAndWipe(plain), context);
    }

    private static byte[] sealAad(String context) {
        return (SEAL_PREFIX + context).getBytes(StandardCharsets.UTF_8);
    }

    static JsonObject parse(byte[] fileBytes) throws IOException {
        try {
            return JsonParser.parseString(new String(fileBytes, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("Not a vault file (invalid JSON)", e);
        }
    }

    static byte[] field(JsonObject json, String name) throws IOException {
        VaultManager.requireJsonField(json, name);
        try {
            return Base64.getDecoder().decode(json.get(name).getAsString());
        } catch (RuntimeException e) {
            throw new IOException("Corrupted vault file: invalid field '" + name + "'", e);
        }
    }

    private static String base64(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }
}
