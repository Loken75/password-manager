package com.passwordmanager.crypto;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chiffrement réel, mais la dérivation PBKDF2 d'un même mot de passe sur une même enveloppe n'est
 * faite qu'une fois. Permet d'ouvrir beaucoup de coffres factices sans rallonger les tests.
 */
public class CachedKeyCrypto extends CryptoService {
    private static final Map<String, byte[]> KEYS = new ConcurrentHashMap<>();

    @Override
    public VaultSession openSession(byte[] salt, byte[] kekIv, byte[] encryptedDek,
                                    int kdfIterations, char[] masterPassword) throws VaultDecryptionException {
        String id = new VaultEnvelope(salt, kekIv, encryptedDek, kdfIterations).fingerprint()
            + new String(masterPassword);
        byte[] dek = KEYS.get(id);
        if (dek == null) {
            VaultSession opened = super.openSession(salt, kekIv, encryptedDek, kdfIterations, masterPassword);
            KEYS.put(id, opened.getDataKey().getEncoded());
            return opened;
        }
        return new VaultSession(dek, salt.clone(), kekIv.clone(), encryptedDek.clone(), kdfIterations);
    }
}
