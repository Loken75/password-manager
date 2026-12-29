package com.passwordmanager.sync;

import javax.swing.SwingUtilities;
import java.lang.reflect.InvocationTargetException;

/** Sur PC, le coffre vivant n'est manipulé que sur l'EDT, comme les saisies de l'utilisateur. */
public final class SwingVaultThread implements VaultThread {

    @Override
    public void runAndWait(Runnable action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
            return;
        }
        try {
            SwingUtilities.invokeAndWait(action);
        } catch (InvocationTargetException e) {
            // Le moteur reconnaît un verrouillage à l'exception d'origine.
            if (e.getCause() instanceof RuntimeException) throw (RuntimeException) e.getCause();
            if (e.getCause() instanceof Error) throw (Error) e.getCause();
            throw e;
        }
    }
}
