package com.passwordmanager.util;

import com.passwordmanager.crypto.VaultEnvelope;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class Sha256Test {

    @Test
    void knownValue() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.hex("abc".getBytes(StandardCharsets.US_ASCII)));
    }

    /** Valeur gardée dans les bases de synchro existantes : elle ne doit jamais changer. */
    @Test
    void envelopeFingerprintIsStable() {
        VaultEnvelope envelope = new VaultEnvelope(new byte[] {1, 2}, new byte[] {3}, new byte[] {4, 5, 6}, 600_000);
        assertEquals("f30a7a94ee89612b0348e909412e95f1758dfd320826caf973c48104f1c0d27e", envelope.fingerprint());
    }
}
