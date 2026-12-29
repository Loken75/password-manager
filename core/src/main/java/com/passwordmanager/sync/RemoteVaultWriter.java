package com.passwordmanager.sync;

import com.passwordmanager.sync.RemoteException.Kind;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Remplace le coffre distant sans jamais écraser une version qu'on n'a pas lue.
 *
 * <p>Verrou : un dossier {@code <coffre>.lock} (créer un dossier est atomique) où le propriétaire
 * dépose un jeton à son nom. Il est à lui s'il y est seul : même si deux appareils cassent en même
 * temps un verrou abandonné, au plus un des deux se voit seul. Un verrou sans activité depuis
 * {@link #LOCK_TTL_MILLIS} est abandonné ; l'âge se mesure avec la seule horloge du serveur, en y
 * écrivant un fichier témoin, donc l'heure des appareils ne compte pas.
 *
 * <p>Écriture : envoi sous un nom temporaire, relecture, nouveau contrôle du distant et du verrou,
 * puis renommage atomique.
 */
final class RemoteVaultWriter {
    static final long LOCK_TTL_MILLIS = 2 * 60 * 1000;

    enum Outcome { WRITTEN, REMOTE_CHANGED, LOCKED }

    /** Dernière étape avant le renommage ; peut lever une exception pour tout annuler. */
    interface BeforeCommit {
        void run() throws IOException;
    }

    private final RemoteVaultRepository remote;
    private final String vaultName;
    private final long maxBytes;
    private final String token;
    private final String lock;
    private final String lockToken;
    private final String temp;
    private final String probe;

    RemoteVaultWriter(RemoteVaultRepository remote, String vaultName, long maxBytes) {
        this.remote = remote;
        this.vaultName = vaultName;
        this.maxBytes = maxBytes;
        this.token = Long.toHexString(new SecureRandom().nextLong());
        this.lock = vaultName + ".lock";
        this.lockToken = lock + "/" + token;
        this.temp = vaultName + ".tmp-" + token;
        this.probe = vaultName + ".probe-" + token;
    }

    /** @param expected contenu distant lu au début du tour, {@code null} s'il était absent */
    Outcome replace(byte[] expected, byte[] data, BeforeCommit beforeCommit) throws IOException {
        if (!acquireLock()) return Outcome.LOCKED;
        boolean renamed = false;
        try {
            deleteLeftovers();
            remote.write(temp, data);
            if (!Arrays.equals(data, remote.read(temp, maxBytes))) {
                throw new RemoteException(Kind.OFFLINE, "Uploaded copy does not match");
            }
            if (!Arrays.equals(expected, readOrNull(remote, vaultName, maxBytes))) {
                return Outcome.REMOTE_CHANGED;
            }
            beforeCommit.run();
            if (!exists(lockToken)) return Outcome.LOCKED;
            remote.replace(temp, vaultName);
            renamed = true;
            return Outcome.WRITTEN;
        } finally {
            if (!renamed) quietly(() -> remote.delete(temp));
            releaseLock();
        }
    }

    /** Contenu du fichier, ou {@code null} si le serveur répond qu'il n'existe pas. */
    static byte[] readOrNull(RemoteVaultRepository remote, String name, long maxBytes) throws IOException {
        try {
            return remote.read(name, maxBytes);
        } catch (RemoteException e) {
            if (e.getKind() == Kind.NOT_FOUND) return null;
            throw e;
        }
    }

    private boolean acquireLock() throws IOException {
        if (!remote.createDirectory(lock) && !(breakAbandonedLock() && remote.createDirectory(lock))) {
            return false;
        }
        boolean owned = false;
        try {
            remote.write(lockToken, new byte[] {1});
            List<RemoteFile> owners = remote.list(lock);
            owned = owners.size() == 1 && owners.get(0).getName().equals(token);
            return owned;
        } catch (RemoteException e) {
            if (e.getKind() == Kind.NOT_FOUND) return false; // verrou cassé entre-temps
            throw e;
        } finally {
            if (!owned) releaseLock();
        }
    }

    /** Un dossier non vide ne se supprime pas : on ne peut pas retirer le verrou d'un autre. */
    private void releaseLock() {
        quietly(() -> remote.delete(lockToken));
        quietly(() -> remote.removeDirectory(lock));
    }

    private boolean breakAbandonedLock() throws IOException {
        try {
            List<RemoteFile> owners = remote.list(lock);
            long lastActivity = remote.modifiedMillis(lock);
            for (RemoteFile owner : owners) lastActivity = Math.max(lastActivity, owner.getModifiedMillis());
            // Un envoi lent fait avancer la date de son fichier temporaire : il est vivant.
            for (RemoteFile file : remote.list("")) {
                if (file.getName().startsWith(vaultName + ".tmp-")) {
                    lastActivity = Math.max(lastActivity, file.getModifiedMillis());
                }
            }
            // Valeur absolue : une horloge de serveur remise en arrière ne doit pas figer le verrou.
            if (Math.abs(serverNow() - lastActivity) < LOCK_TTL_MILLIS) return false;
            for (RemoteFile owner : owners) quietly(() -> remote.delete(lock + "/" + owner.getName()));
            quietly(() -> remote.removeDirectory(lock));
            return true;
        } catch (RemoteException e) {
            if (e.getKind() == Kind.NOT_FOUND) return true; // libéré pendant l'examen
            throw e;
        }
    }

    private long serverNow() throws IOException {
        remote.write(probe, new byte[] {1});
        try {
            return remote.modifiedMillis(probe);
        } finally {
            quietly(() -> remote.delete(probe));
        }
    }

    /** Sous le verrou, tout autre fichier temporaire vient d'un envoi interrompu. */
    private void deleteLeftovers() throws IOException {
        List<String> leftovers = new ArrayList<>();
        for (RemoteFile file : remote.list("")) {
            if (file.getName().startsWith(vaultName + ".tmp-")
                    || file.getName().startsWith(vaultName + ".probe-")) {
                leftovers.add(file.getName());
            }
        }
        for (String name : leftovers) quietly(() -> remote.delete(name));
    }

    private boolean exists(String name) throws IOException {
        try {
            remote.modifiedMillis(name);
            return true;
        } catch (RemoteException e) {
            if (e.getKind() == Kind.NOT_FOUND) return false;
            throw e;
        }
    }

    private interface RemoteAction {
        void run() throws IOException;
    }

    /** Nettoyage au mieux : un échec ici laisse au pire un verrou qui expirera. */
    private static void quietly(RemoteAction action) {
        try {
            action.run();
        } catch (IOException ignored) {
            // sans conséquence
        }
    }
}
