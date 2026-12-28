package com.passwordmanager.util;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** SHA-256, présent dans toute plateforme Java : son absence n'est pas une erreur à gérer. */
public final class Sha256 {
    private Sha256() {}

    public static byte[] digest(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Empreinte en hexadécimal minuscule. */
    public static String hex(byte[] data) {
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest(data)) hex.append(String.format("%02x", b));
        return hex.toString();
    }
}
