package com.passwordmanager.sync;

/** État de la synchro, à montrer à l'utilisateur. */
public enum SyncState {
    /** Aucun serveur configuré. */
    DISABLED,
    UP_TO_DATE,
    /** Des modifications ou un nouvel essai attendent leur tour. */
    PENDING,
    RUNNING,
    /** Serveur injoignable : reprise automatique. */
    OFFLINE,
    /** Tout le reste est synchronisé, mais des entrées attendent le choix de l'utilisateur. */
    CONFLICTS,
    ERROR,
    /** Le coffre distant a une autre clé : c'est un coffre créé à part. Rien n'est écrit. */
    KEY_MISMATCH,
    /** Le coffre distant est absent, vide, tronqué ou trop gros. Rien n'est écrit. */
    REMOTE_SUSPECT
}
