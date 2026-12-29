package com.passwordmanager.sync;

import com.passwordmanager.sync.RemoteException.Kind;
import com.passwordmanager.sync.SyncBench.Hook;
import com.passwordmanager.sync.SyncBench.MemoryRemote;
import com.passwordmanager.sync.SyncBench.MemoryServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.*;

class ConnectionTestTest {
    private final MemoryServer server = new MemoryServer();

    private ConnectionTest failingAt(String step, Kind kind) {
        return ConnectionTest.run(new MemoryRemote(server, new Hook() {
            @Override public void before(String op, String name) throws IOException {
                if (op.equals(step)) throw new RemoteException(kind, step);
            }
        }));
    }

    @Test
    void checksTheFolderAndTheAtomicReplace() {
        assertTrue(failingAt("rien", Kind.OTHER).ok());
        assertEquals(Kind.AUTHENTICATION, failingAt("connect", Kind.AUTHENTICATION).failure());
        assertEquals(Kind.NOT_FOUND, failingAt("list", Kind.NOT_FOUND).failure());
        ConnectionTest simple = failingAt("atomic", Kind.UNSUPPORTED);
        assertEquals(Kind.UNSUPPORTED, simple.failure());
        assertNotNull(simple.error());
        assertEquals(4, server.disconnections, "toujours refermée");
        assertTrue(server.files.isEmpty(), "rien n'est écrit");
    }

    @Test
    void aSocketCanBeCutFromAnotherThread() throws Exception {
        try (ServerSocket silent = new ServerSocket(0)) {
            AbortableSocket cut = new AbortableSocket();
            Socket socket = cut.open("127.0.0.1", silent.getLocalPort(), 5_000);
            Thread cutter = new Thread(() -> {
                try { Thread.sleep(100); } catch (InterruptedException e) { return; }
                cut.abort();
            });
            cutter.start();
            assertThrows(SocketException.class, () -> socket.getInputStream().read());
            cutter.join();
            assertThrows(SocketException.class, () -> cut.open("127.0.0.1", silent.getLocalPort(), 5_000));
        }
        assertThrows(UnknownHostException.class, () -> new AbortableSocket().open("inconnu.invalid", 22, 100));
    }
}
