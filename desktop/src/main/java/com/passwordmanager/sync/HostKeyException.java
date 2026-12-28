package com.passwordmanager.sync;

import com.jcraft.jsch.JSchException;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * Connexion refusée parce que l'identité du serveur n'est pas connue ({@link #isChanged()} faux)
 * ou ne correspond pas à celle déjà enregistrée. Porte de quoi la montrer et, si elle est
 * seulement inconnue, l'enregistrer avec {@link KnownHosts#trust}.
 */
public final class HostKeyException extends JSchException {
    private static final long serialVersionUID = 1L;

    private final String hostPattern;
    private final String keyType;
    private final String encodedKey;
    private final String fingerprint;
    private final boolean changed;

    HostKeyException(String hostPattern, String keyType, byte[] publicKey, boolean changed, Throwable cause) {
        super("Host key " + (changed ? "changed" : "unknown") + " for " + hostPattern, cause);
        this.hostPattern = hostPattern;
        this.keyType = keyType;
        this.encodedKey = Base64.getEncoder().encodeToString(publicKey);
        this.fingerprint = fingerprintOf(publicKey);
        this.changed = changed;
    }

    /** Serveur, sous la forme de known_hosts : {@code hôte} ou {@code [hôte]:port}. */
    public String getHostPattern() { return hostPattern; }

    public String getKeyType() { return keyType; }

    /** Empreinte au format d'OpenSSH ({@code SHA256:…}), à comparer avec celle du serveur. */
    public String getFingerprint() { return fingerprint; }

    /** Vrai si une autre clé est déjà enregistrée pour ce serveur : alerte, pas de confirmation. */
    public boolean isChanged() { return changed; }

    String getEncodedKey() { return encodedKey; }

    private static String fingerprintOf(byte[] publicKey) {
        try {
            return "SHA256:" + Base64.getEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(publicKey));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
