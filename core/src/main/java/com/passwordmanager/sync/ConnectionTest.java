package com.passwordmanager.sync;

import com.passwordmanager.sync.RemoteException.Kind;

/** Résultat d'un essai de connexion, le même sur PC et Android. */
public final class ConnectionTest {
    private final Kind failure;
    private final Exception error;

    private ConnectionTest(Kind failure, Exception error) {
        this.failure = failure;
        this.error = error;
    }

    /** Nature de l'échec, ou {@code null} si tout va bien. */
    public Kind failure() { return failure; }

    /** Exception d'origine, ou {@code null}. Porte par exemple la clé d'hôte à confirmer. */
    public Exception error() { return error; }

    public boolean ok() { return failure == null; }

    public static ConnectionTest failed(Kind failure, Exception error) {
        return new ConnectionTest(failure, error);
    }

    /**
     * Une seule connexion, donc une seule présentation de la clé. Vérifie aussi que le dossier
     * distant existe et que le serveur sait remplacer un fichier d'un coup. N'écrit rien. Réseau.
     */
    public static ConnectionTest run(RemoteVaultRepository remote) {
        try {
            try {
                remote.connect();
            } catch (Exception e) {
                return failed(remote.classifyConnectError(e), e);
            }
            remote.list("");
            remote.requireAtomicReplace();
            return new ConnectionTest(null, null);
        } catch (RemoteException e) {
            return failed(e.getKind(), e);
        } catch (Exception e) {
            return failed(Kind.OTHER, e);
        } finally {
            remote.disconnect();
        }
    }
}
