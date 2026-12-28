package com.passwordmanager.crypto;

import com.loken.vaultcrypto.AesGcm;
import com.loken.vaultcrypto.CryptoException;
import com.loken.vaultcrypto.Envelope;
import com.loken.vaultcrypto.EnvelopeCrypto;
import com.passwordmanager.util.SecureWiper;

import javax.crypto.SecretKey;
import java.util.Arrays;

/**
 * AES-256-GCM vault encryption with DEK/KEK envelope — façade over the shared
 * {@code loken314r-vault-crypto} library (extracted 2026-09-11; the primitives used to
 * live here).
 *
 * <p>Wire format is unchanged: KEK = PBKDF2(master password, salt, iterations),
 * DEK wrapped under the KEK with a 12-byte IV and no AAD, data encrypted under
 * the DEK with a fresh IV and optional AAD. Existing vaults open as before.
 * This class keeps the module's checked exceptions and the legacy 100 000-
 * iteration path.
 */
public class CryptoService implements EncryptionService {

    private static final int LEGACY_ITERATIONS = 100_000;

    @Override
    public VaultSession createSession(char[] masterPassword) throws VaultEncryptionException {
        byte[] rawDek = EnvelopeCrypto.newDek();
        try {
            Envelope env = EnvelopeCrypto.wrap(rawDek, masterPassword,
                    KeyDerivation.getDefaultIterations(), KeyDerivation.generateSalt().length);
            return new VaultSession(rawDek, env.getSalt(), env.getKekIv(),
                    env.getEncryptedDek(), env.getKdfIterations());
        } catch (CryptoException e) {
            throw new VaultEncryptionException("Failed to create vault session", e);
        } finally {
            SecureWiper.wipe(rawDek);
        }
    }

    @Override
    public VaultSession openSession(byte[] salt, byte[] kekIv, byte[] encryptedDek,
                                    int kdfIterations, char[] masterPassword) throws VaultDecryptionException {
        byte[] rawDek = null;
        try {
            rawDek = EnvelopeCrypto.unwrap(new Envelope(salt, kekIv, encryptedDek, kdfIterations), masterPassword);
            return new VaultSession(rawDek,
                Arrays.copyOf(salt, salt.length),
                Arrays.copyOf(kekIv, kekIv.length),
                Arrays.copyOf(encryptedDek, encryptedDek.length),
                kdfIterations);
        } catch (Exception e) {
            throw new VaultDecryptionException("Invalid master password or corrupted vault", e);
        } finally {
            SecureWiper.wipe(rawDek);
        }
    }

    @Override
    public EncryptedPayload encryptData(byte[] plaintext, SecretKey dataKey, byte[] aad) throws VaultEncryptionException {
        try {
            byte[] iv = AesGcm.randomIv();
            return new EncryptedPayload(iv, AesGcm.encrypt(plaintext, dataKey, iv, aad));
        } catch (Exception e) {
            throw new VaultEncryptionException("Data encryption failed", e);
        }
    }

    @Override
    public byte[] decryptData(byte[] iv, byte[] ciphertext, SecretKey dataKey, byte[] aad) throws VaultDecryptionException {
        try {
            return AesGcm.decrypt(ciphertext, dataKey, iv, aad);
        } catch (Exception e) {
            throw new VaultDecryptionException("Data decryption failed", e);
        }
    }

    @Override
    public VaultSession changePassword(VaultSession session, char[] newPassword) throws VaultEncryptionException {
        byte[] rawDek = null;
        try {
            rawDek = session.getDataKey().getEncoded();
            Envelope env = EnvelopeCrypto.wrap(rawDek, newPassword,
                    KeyDerivation.getDefaultIterations(), KeyDerivation.generateSalt().length);
            session.updateEnvelope(env.getSalt(), env.getKekIv(), env.getEncryptedDek(), env.getKdfIterations());
            return session;
        } catch (CryptoException | IllegalStateException e) {
            throw new VaultEncryptionException("Password change failed", e);
        } finally {
            SecureWiper.wipe(rawDek);
        }
    }

    @Override
    public byte[] decryptLegacy(byte[] salt, byte[] iv, byte[] ciphertext,
                                char[] masterPassword) throws VaultDecryptionException {
        byte[] keyBytes = null;
        try {
            keyBytes = KeyDerivation.deriveKeyBytes(masterPassword, salt, LEGACY_ITERATIONS);
            return AesGcm.decrypt(ciphertext, AesGcm.keyFromBytes(keyBytes), iv, null);
        } catch (Exception e) {
            throw new VaultDecryptionException("Legacy vault decryption failed", e);
        } finally {
            SecureWiper.wipe(keyBytes);
        }
    }
}
