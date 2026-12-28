package com.passwordmanager.sync;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.KeyPair;
import com.passwordmanager.util.SecureCharsets;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.SshKeyEntry;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Création et lecture des clés SSH gardées dans le coffre. */
public final class SshKeys {
    private static final int RSA_BITS = 4096;

    private SshKeys() {}

    /** @param type {@code ED25519} ou {@code RSA} */
    public static SshKeyEntry generate(String name, String type) throws JSchException {
        boolean rsa = "RSA".equals(type);
        KeyPair pair = KeyPair.genKeyPair(new JSch(), rsa ? KeyPair.RSA : KeyPair.ED25519, rsa ? RSA_BITS : 0);
        ByteArrayOutputStream pem = new ByteArrayOutputStream();
        if (rsa) {
            pair.writePrivateKey(pem);
        } else {
            pair.writeOpenSSHv1PrivateKey(pem, null); // seul format défini pour Ed25519
        }
        return entry(name, pair, pem.toByteArray());
    }

    /** Lit une clé privée au format PEM ou OpenSSH ; {@code pem} est effacé. */
    public static SshKeyEntry read(String name, byte[] pem) throws JSchException {
        try {
            return entry(name, KeyPair.load(new JSch(), pem, null), pem);
        } finally {
            SecureWiper.wipe(pem);
        }
    }

    private static SshKeyEntry entry(String name, KeyPair pair, byte[] pem) {
        char[] secret = SecureCharsets.toChars(pem);
        try {
            ByteArrayOutputStream publicKey = new ByteArrayOutputStream();
            pair.writePublicKey(publicKey, name);
            return new SshKeyEntry(name, secret, publicKey.toString(StandardCharsets.UTF_8),
                typeName(pair.getKeyType()), pair.getFingerPrint());
        } finally {
            SecureWiper.wipe(secret);
            SecureWiper.wipe(pem);
            pair.dispose();
        }
    }

    private static String typeName(int type) {
        switch (type) {
            case KeyPair.RSA:     return "RSA";
            case KeyPair.ED25519: return "ED25519";
            case KeyPair.ECDSA:   return "ECDSA";
            default:              return "UNKNOWN";
        }
    }
}
