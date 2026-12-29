package com.passwordmanager.sync;

import java.io.IOException;
import java.util.List;

/**
 * Dossier distant qui contient le coffre, vu par {@link SyncEngine}. Tout passe par des octets
 * en mémoire (déjà chiffrés) : aucun fichier local n'est nécessaire.
 *
 * <p>Une instance sert à un seul cycle connexion / opérations / déconnexion, sur un seul thread.
 * Les noms sont relatifs au dossier distant : un nom simple, ou {@code dossier/nom} pour le
 * contenu du verrou (voir {@link #validateName}).
 *
 * <p>Les opérations signalent leurs échecs par {@link RemoteException}.
 * {@link RemoteException.Kind#NOT_FOUND} est réservé à la réponse explicite du serveur
 * ({@code SSH_FX_NO_SUCH_FILE}) : tout doute doit donner une autre nature.
 */
public interface RemoteVaultRepository {

    /**
     * Ouvre la connexion. Un appel ne doit présenter la clé au serveur qu'une seule fois : les
     * refus répétés font bannir l'adresse. Peut lever ses propres exceptions (clé d'hôte à
     * confirmer) : elles sont transmises telles quelles dans {@link SyncReport#getError()}.
     */
    void connect() throws Exception;

    /** Nature d'une exception levée par {@link #connect()}. */
    RemoteException.Kind classifyConnectError(Exception error);

    /** Ferme la connexion et efface la clé ; sans effet si elle n'est pas ouverte. */
    void disconnect();

    /**
     * Coupe la connexion en cours, depuis un autre thread, pour faire échouer au plus vite l'appel
     * qui attend le réseau. {@link #disconnect()} reste à faire par le thread qui l'utilise. Sans
     * effet si la connexion ne sait pas le faire.
     */
    default void abort() {}

    /** Lit tout le fichier ; {@code TOO_LARGE} au-delà de {@code maxBytes}, {@code NOT_FOUND} s'il est absent. */
    byte[] read(String name, long maxBytes) throws IOException;

    /** Écrit (ou remplace, non atomiquement) un fichier. */
    void write(String name, byte[] data) throws IOException;

    /** Date de modification selon le serveur ; {@code NOT_FOUND} si l'élément est absent. */
    long modifiedMillis(String name) throws IOException;

    /** Contenu d'un sous-dossier, ou du dossier distant lui-même si {@code directory} est vide. */
    List<RemoteFile> list(String directory) throws IOException;

    /** Crée un dossier. Renvoie {@code false} s'il existe déjà. */
    boolean createDirectory(String name) throws IOException;

    /** Supprime un dossier vide ; échoue s'il ne l'est pas. */
    void removeDirectory(String name) throws IOException;

    void delete(String name) throws IOException;

    /**
     * Renomme {@code from} en {@code to} en remplaçant {@code to} de façon atomique.
     * {@code UNSUPPORTED} si le serveur ne sait pas le faire : jamais de suppression préalable.
     */
    void replace(String from, String to) throws IOException;

    /** Lève {@code UNSUPPORTED} si {@link #replace} n'est pas possible sur ce serveur. Sans rien écrire. */
    void requireAtomicReplace() throws IOException;

    /** Refuse tout nom qui sortirait du dossier distant. Un seul niveau de sous-dossier est admis. */
    static void validateName(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_][A-Za-z0-9_.-]*(/[A-Za-z0-9_][A-Za-z0-9_.-]*)?")
                || name.contains("..")) {
            throw new IllegalArgumentException("Invalid remote name: path traversal detected");
        }
    }
}
