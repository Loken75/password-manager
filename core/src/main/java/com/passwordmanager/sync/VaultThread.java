package com.passwordmanager.sync;

/**
 * Thread sur lequel le coffre vivant est manipulé. Le moteur y passe pour lire et modifier le
 * coffre, afin de ne jamais s'intercaler au milieu d'une saisie de l'utilisateur.
 */
@FunctionalInterface
public interface VaultThread {

    /** Exécute directement sur le thread appelant. */
    VaultThread DIRECT = Runnable::run;

    /**
     * Exécute {@code action} et attend sa fin, en propageant telle quelle toute exception
     * d'exécution. L'action est brève : aucun réseau, aucun disque.
     */
    void runAndWait(Runnable action) throws Exception;
}
