package com.passwordmanager.crypto;

import com.loken.vaultcrypto.CryptoException;
import com.loken.vaultcrypto.Pbkdf2;

import javax.crypto.SecretKey;

/**
 * PBKDF2-HMAC-SHA256 key derivation — façade over the shared
 * {@code loken314r-vault-crypto} library (extracted 2026-09-11; this class used to hold the implementation).
 *
 * <p>Kept as the module's public API: 600 000 iterations by default, 32-byte
 * salts, checked {@link VaultEncryptionException} for callers. Vaults created
 * before the extraction derive the exact same keys.
 */
public class KeyDerivation {

    private static final int DEFAULT_ITERATIONS = Pbkdf2.DEFAULT_ITERATIONS;
    private static final int SALT_LENGTH = Pbkdf2.DEFAULT_SALT_LENGTH;

    public static int getDefaultIterations() {
        return DEFAULT_ITERATIONS;
    }

    public static SecretKey deriveKey(char[] password, byte[] salt) throws VaultEncryptionException {
        return deriveKey(password, salt, DEFAULT_ITERATIONS);
    }

    public static SecretKey deriveKey(char[] password, byte[] salt, int iterations) throws VaultEncryptionException {
        try {
            return Pbkdf2.deriveKey(password, salt, iterations);
        } catch (CryptoException e) {
            throw new VaultEncryptionException("Key derivation failed", e);
        }
    }

    public static byte[] deriveKeyBytes(char[] password, byte[] salt, int iterations) throws VaultEncryptionException {
        try {
            return Pbkdf2.deriveKeyBytes(password, salt, iterations);
        } catch (CryptoException e) {
            throw new VaultEncryptionException("Key derivation failed", e);
        }
    }

    public static byte[] generateSalt() {
        return Pbkdf2.generateSalt(SALT_LENGTH);
    }
}
