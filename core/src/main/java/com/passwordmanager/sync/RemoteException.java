package com.passwordmanager.sync;

import java.io.IOException;

/**
 * Échec d'une opération sur le serveur, avec sa nature. Seule {@link Kind#NOT_FOUND} permet de
 * conclure qu'un fichier est absent ; toute autre erreur arrête la synchro.
 */
public class RemoteException extends IOException {
    private static final long serialVersionUID = 1L;

    public enum Kind {
        /** Serveur injoignable ou connexion coupée. */
        OFFLINE,
        /** Le serveur a répondu que le fichier ou le dossier n'existe pas. */
        NOT_FOUND,
        /** Clé SSH refusée ou inutilisable. */
        AUTHENTICATION,
        /** La clé choisie n'est plus dans le coffre : rien n'a été envoyé au serveur. */
        KEY_MISSING,
        /** Clé d'hôte inconnue ou changée. */
        HOST_KEY,
        /** Droits insuffisants sur le serveur. */
        ACCESS_DENIED,
        /** Fichier plus gros que la limite acceptée. */
        TOO_LARGE,
        /** Le serveur n'offre pas le renommage atomique avec remplacement. */
        UNSUPPORTED,
        /** Autre refus du serveur. */
        OTHER
    }

    private final Kind kind;

    public RemoteException(Kind kind, String message) {
        this(kind, message, null);
    }

    public RemoteException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind getKind() { return kind; }
}
