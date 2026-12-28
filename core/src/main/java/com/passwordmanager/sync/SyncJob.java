package com.passwordmanager.sync;

import java.io.IOException;

/** Ce que {@link SyncScheduler} sait lancer. Réalisé par {@link SyncEngine}. */
public interface SyncJob {

    /** Fait une synchro complète sur le thread appelant (réseau). Ne lève pas d'exception. */
    SyncReport synchronize(SyncTrigger trigger);

    /** Réautorise les essais automatiques après un changement de réglages. */
    void clearBlock() throws IOException;

    /** Interdit tout accès ultérieur au coffre et à la session. Rend la main aussitôt. */
    void close();
}
