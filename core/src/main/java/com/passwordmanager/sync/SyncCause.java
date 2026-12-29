package com.passwordmanager.sync;

/** Précision sur un {@link SyncState}. */
public enum SyncCause {
    NONE,
    NETWORK,
    /** Clé SSH refusée : bloque les essais automatiques. */
    AUTHENTICATION,
    /**
     * La clé SSH choisie n'est plus dans le coffre. Sans danger à réessayer : la connexion échoue
     * avant de joindre le serveur.
     */
    KEY_MISSING,
    /** Clé d'hôte inconnue ou changée : bloque les essais automatiques. */
    HOST_KEY,
    REMOTE_ACCESS_DENIED,
    /** Le dossier distant configuré n'existe pas. */
    REMOTE_PATH_MISSING,
    /** Serveur sans renommage atomique, ou autre refus. */
    REMOTE_REFUSED,
    /** Un autre appareil tient le verrou. */
    LOCKED_BY_OTHER,
    /** Le coffre distant a changé à chaque tour. */
    CONTENTION,
    REMOTE_VAULT_MISSING,
    REMOTE_VAULT_EMPTY,
    REMOTE_VAULT_TOO_LARGE,
    REMOTE_VAULT_UNREADABLE,
    /** Lecture ou écriture locale impossible. */
    LOCAL_STORAGE,
    /** Coffre verrouillé pendant la synchro. */
    CANCELLED,
    INTERNAL;

    /**
     * Vrai si réessayer sans l'utilisateur serait nuisible : le serveur bannit l'adresse après
     * quelques refus. Seul un essai manuel ou un changement de réglages relance alors la synchro.
     */
    public boolean blocksAutomaticSync() {
        return this == AUTHENTICATION || this == HOST_KEY;
    }
}
