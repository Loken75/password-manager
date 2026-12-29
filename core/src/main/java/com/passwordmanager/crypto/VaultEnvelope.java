package com.passwordmanager.crypto;

import com.passwordmanager.util.Sha256;

import java.nio.ByteBuffer;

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
        ByteBuffer parts = ByteBuffer.allocate(16 + salt.length + kekIv.length + encryptedDek.length);
        for (byte[] part : new byte[][] {salt, kekIv, encryptedDek}) parts.putInt(part.length).put(part);
        return Sha256.hex(parts.putInt(kdfIterations).array());
    }
}
