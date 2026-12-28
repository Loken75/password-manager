package com.passwordmanager.sync;

/** Ce qui déclenche une synchro. */
public enum SyncTrigger {
    /** Déverrouillage, enregistrement, minuterie. */
    AUTOMATIC,
    /** Demande explicite de l'utilisateur. */
    MANUAL,
    /** L'utilisateur confirme qu'il faut recréer le coffre absent du serveur. */
    RECREATE_REMOTE
}
