package com.passwordmanager.sync;

import java.io.IOException;

/** Ce que {@link SyncScheduler} sait lancer. Réalisé par {@link SyncEngine}. */
public interface SyncJob {

    /** Fait une synchro complète sur le thread appelant (réseau). Ne lève pas d'exception. */
    SyncReport synchronize(SyncTrigger trigger);

    /** Réautorise les essais automatiques après un changement de réglages. Disque ; thread de synchro. */
    void clearBlock() throws IOException;

    /** Retient, même après un redémarrage, que le serveur a refusé la clé. Disque ; thread de synchro. */
    void recordRefusal() throws IOException;

    /** Le même résultat, avec ce qui attend l'utilisateur en ce moment. Rapide, sans verrou. */
    SyncReport refresh(SyncReport report);

    /** Interdit tout accès ultérieur au coffre et à la session. Rend la main aussitôt. */
    void close();
}
