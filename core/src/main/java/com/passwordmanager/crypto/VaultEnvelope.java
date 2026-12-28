package com.passwordmanager.crypto;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Instantané immuable de l'enveloppe d'un coffre : le matériel dérivé du mot de passe maître
 * qui enveloppe la DEK. Rien n'y est secret (tout figure en clair dans le fichier), mais les
 * quatre champs vont ensemble : les mélanger rendrait le coffre inouvrable.
 */
public final class VaultEnvelope {
    private final byte[] salt;
    private final byte[] kekIv;
    private final byte[] encryptedDek;
    private final int kdfIterations;

    public VaultEnvelope(byte[] salt, byte[] kekIv, byte[] encryptedDek, int kdfIterations) {
        this.salt = salt.clone();
        this.kekIv = kekIv.clone();
        this.encryptedDek = encryptedDek.clone();
        this.kdfIterations = kdfIterations;
    }

    public byte[] getSalt() { return salt.clone(); }
    public byte[] getKekIv() { return kekIv.clone(); }
    public byte[] getEncryptedDek() { return encryptedDek.clone(); }
    public int getKdfIterations() { return kdfIterations; }

    /** Empreinte SHA-256 (hexadécimal) qui identifie cette enveloppe. */
    public String fingerprint() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (byte[] part : new byte[][] {salt, kekIv, encryptedDek}) {
                digest.update(ByteBuffer.allocate(4).putInt(part.length).array());
                digest.update(part);
            }
            digest.update(ByteBuffer.allocate(4).putInt(kdfIterations).array());
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
