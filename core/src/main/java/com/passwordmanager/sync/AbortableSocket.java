package com.passwordmanager.sync;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;

/**
 * Socket d'une connexion, qu'un autre thread peut fermer même pendant qu'elle s'ouvre : l'appel en
 * attente échoue alors aussitôt. Seule la résolution du nom ne s'interrompt pas. Sert à
 * {@link RemoteVaultRepository#abort()}.
 */
public final class AbortableSocket {
    private Socket socket;
    private boolean aborted;

    public Socket open(String host, int port, int timeoutMillis) throws IOException {
        InetSocketAddress address = new InetSocketAddress(host, port);
        if (address.isUnresolved()) throw new UnknownHostException(host);
        Socket opened = new Socket();
        synchronized (this) {
            if (aborted) throw new SocketException("Connection aborted");
            socket = opened;
        }
        try {
            opened.connect(address, timeoutMillis);
            return opened;
        } catch (IOException | RuntimeException e) {
            opened.close();
            throw e;
        }
    }

    /** Ferme la socket, ou empêche qu'elle s'ouvre. */
    public void abort() {
        Socket opened;
        synchronized (this) {
            aborted = true;
            opened = socket;
        }
        if (opened == null) return;
        try {
            opened.close();
        } catch (IOException e) {
            // Déjà perdue : c'est ce qu'on voulait.
        }
    }
}
