package com.passwordmanager.sync;

import com.passwordmanager.crypto.VaultEncryptionException;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.vault.VaultCipher;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Enveloppes que cet appareil a utilisées ou refusées, par leur empreinte. Le serveur peut renvoyer
 * une ancienne enveloppe, valable pour un ancien mot de passe : sans cette mémoire, elle passerait
 * pour un changement fait ailleurs. Un changement voulu n'est jamais pris pour un retour : même avec
 * un mot de passe déjà utilisé, son sel est neuf, donc son empreinte aussi.
 */
final class EnvelopeHistory {
    private final List<String> known;
    private final String current;
    /** Le fichier local est revenu à une enveloppe antérieure à la dernière utilisée (copie remise en place). */
    private final boolean restored;

    private EnvelopeHistory(List<String> known, String current) {
        this.known = known;
        this.current = current;
        this.restored = known.contains(current) && !current.equals(last());
    }

    /** @param current empreinte de l'enveloppe du coffre local */
    static EnvelopeHistory read(SyncStateStore state, VaultCipher cipher, VaultSession session, String current) {
        return new EnvelopeHistory(state.readEnvelopes(cipher, session), current);
    }

    private String last() {
        return known.isEmpty() ? "" : known.get(known.size() - 1);
    }

    boolean contains(String fingerprint) {
        return known.contains(fingerprint);
    }

    /**
     * Vrai pour une enveloppe retirée : à ne plus proposer, adopter ni envoyer. Après la remise en
     * place d'un vieux fichier local, la dernière utilisée n'en fait pas partie : c'est elle, et non
     * celle du fichier, que les autres appareils attendent.
     */
    boolean isRetired(String fingerprint) {
        return known.contains(fingerprint) && !fingerprint.equals(current)
            && !(restored && fingerprint.equals(last()));
    }

    /** Retient l'enveloppe locale et celle de la dernière synchro, avant que la locale ne soit envoyée. */
    void learn(String lastSynced, SyncStateStore state, VaultCipher cipher, VaultSession session)
            throws IOException, VaultEncryptionException {
        if (restored) return;
        List<String> next = new ArrayList<>(known);
        next.remove(current);
        if (!lastSynced.isEmpty() && !lastSynced.equals(current) && !next.contains(lastSynced)) next.add(lastSynced);
        next.add(current);
        replace(next, state, cipher, session);
    }

    /** L'utilisateur garde l'enveloppe locale et refuse celle-ci. */
    void refuse(String fingerprint, SyncStateStore state, VaultCipher cipher, VaultSession session)
            throws IOException, VaultEncryptionException {
        List<String> next = new ArrayList<>(known);
        next.removeAll(List.of(fingerprint, current));
        next.add(fingerprint);
        next.add(current);
        replace(next, state, cipher, session);
    }

    private void replace(List<String> next, SyncStateStore state, VaultCipher cipher, VaultSession session)
            throws IOException, VaultEncryptionException {
        if (next.equals(known)) return;
        state.writeEnvelopes(next, cipher, session);
        known.clear();
        known.addAll(next);
    }
}
