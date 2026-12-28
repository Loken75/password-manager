package com.passwordmanager.sync;

import com.passwordmanager.config.AppConfig;
import com.passwordmanager.config.StorageMode;

/** Réglages de connexion figés, lisibles depuis le thread de synchro. Deux réglages identiques sont égaux. */
public record SyncSettings(boolean remote, String host, int port, String user, String keyPath,
                           String vaultKeyId, String remotePath) {

    /** Clé du coffre à choisir, aucune ne l'étant : l'essai échouera sans se rabattre sur un fichier. */
    public static final String NO_VAULT_KEY = "aucune";

    public static SyncSettings of(AppConfig config) {
        return new SyncSettings(config.getStorageMode() == StorageMode.REMOTE, config.getSftpHost(),
            config.getSftpPort(), config.getSftpUser(), config.getSftpKeyPath(),
            config.getSftpVaultKeyId(), config.getSftpRemotePath());
    }

    public boolean usesVaultKey() { return !vaultKeyId.isEmpty(); }

    /**
     * Une connexion neuve, pas encore ouverte.
     *
     * @param vaultKey clé gardée dans le coffre, que la connexion effacera ; {@code null} si elle
     *                 n'y est plus (la connexion échouera sans rien présenter au serveur) ou si la
     *                 clé est un fichier
     */
    public SFTPRepository open(byte[] vaultKey) {
        return usesVaultKey()
            ? new SFTPRepository(host, port, user, vaultKey, remotePath)
            : new SFTPRepository(host, port, user, keyPath, remotePath);
    }
}
