package com.passwordmanager.sync;

import com.passwordmanager.crypto.CachedKeyCrypto;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.sync.RemoteException.Kind;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.PasswordService;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultLoadResult;
import com.passwordmanager.vault.VaultManager;
import com.passwordmanager.vault.store.VaultStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Banc d'essai : un serveur en mémoire et des appareils complets, avec de vrais fichiers chiffrés. */
final class SyncBench {
    static final String USER = "alice";
    static final String FILE = "vault_alice.enc";
    static final String PASSWORD = "MotDePasse!Factice1";

    private SyncBench() {}

    /** Intercepte les opérations d'un appareil sur le serveur : coupure, course, contrôle. */
    interface Hook {
        default void before(String op, String name) throws IOException {}
        default void after(String op, String name) throws IOException {}
    }

    /** Dossier local en mémoire ; peut simuler un disque plein. */
    static final class MemoryStore implements VaultStore {
        final Map<String, byte[]> files = Collections.synchronizedMap(new TreeMap<>());
        volatile boolean full;

        @Override public List<String> list() { return new ArrayList<>(files.keySet()); }
        @Override public boolean exists(String name) { return files.containsKey(name); }
        @Override public long size(String name) throws IOException { return read(name).length; }
        @Override public byte[] read(String name) throws IOException {
            byte[] data = files.get(name);
            if (data == null) throw new IOException("missing " + name);
            return data.clone();
        }
        @Override public void writeAtomic(String name, byte[] data) throws IOException {
            if (full) throw new IOException("disk full");
            files.put(name, data.clone());
        }
        @Override public void copy(String from, String to) throws IOException { writeAtomic(to, read(from)); }
        @Override public void delete(String name) { files.remove(name); }
        @Override public long lastModified(String name) { return 0; }
        @Override public String pathOf(String name) { throw new UnsupportedOperationException(); }
        @Override public String describe() { return "memory"; }
    }

    /** Dossier du serveur. Son horloge est volontairement très loin de celle des appareils. */
    static final class MemoryServer {
        final Map<String, byte[]> files = new TreeMap<>();
        final Map<String, Long> times = new TreeMap<>();
        long clock = 1_000_000L;
        int connections;
        int disconnections;
        final AtomicInteger aborts = new AtomicInteger();

        void put(String name, byte[] data) {
            files.put(name, data);
            times.put(name, clock);
        }

        /** Un dossier est une entrée sans contenu. */
        void mkdir(String name) {
            files.put(name, null);
            times.put(name, clock);
        }

        byte[] vault() { return files.get(FILE); }
    }

    static final class MemoryRemote implements RemoteVaultRepository {
        private final MemoryServer server;
        private final Hook hook;

        MemoryRemote(MemoryServer server, Hook hook) {
            this.server = server;
            this.hook = hook;
        }

        private interface Op<T> { T run() throws IOException; }

        private <T> T op(String op, String name, Op<T> action) throws IOException {
            hook.before(op, name);
            T result = action.run();
            hook.after(op, name);
            return result;
        }

        private void require(String name) throws IOException {
            if (!server.files.containsKey(name)) throw new RemoteException(Kind.NOT_FOUND, name);
        }

        private static String parent(String name) {
            return name.contains("/") ? name.substring(0, name.indexOf('/')) : null;
        }

        private void touchParent(String name) throws IOException {
            String parent = parent(name);
            if (parent == null) return;
            require(parent);
            server.times.put(parent, server.clock);
        }

        @Override public void connect() throws Exception {
            server.connections++;
            op("connect", "", () -> null);
        }
        @Override public Kind classifyConnectError(Exception error) {
            return error instanceof RemoteException ? ((RemoteException) error).getKind() : Kind.OFFLINE;
        }
        @Override public void disconnect() { server.disconnections++; }
        @Override public byte[] read(String name, long maxBytes) throws IOException {
            return op("read", name, () -> {
                require(name);
                byte[] data = server.files.get(name);
                if (data.length > maxBytes) throw new RemoteException(Kind.TOO_LARGE, name);
                return data.clone();
            });
        }
        @Override public void write(String name, byte[] data) throws IOException {
            RemoteVaultRepository.validateName(name);
            op("write", name, () -> {
                touchParent(name);
                server.put(name, data.clone());
                return null;
            });
        }
        @Override public long modifiedMillis(String name) throws IOException {
            return op("stat", name, () -> {
                require(name);
                return server.times.get(name);
            });
        }
        @Override public List<RemoteFile> list(String directory) throws IOException {
            return op("list", directory, () -> {
                if (!directory.isEmpty()) require(directory);
                List<RemoteFile> files = new ArrayList<>();
                String prefix = directory.isEmpty() ? "" : directory + "/";
                for (String name : server.files.keySet()) {
                    String rest = name.startsWith(prefix) ? name.substring(prefix.length()) : "/";
                    if (!rest.contains("/")) files.add(new RemoteFile(rest, server.times.get(name)));
                }
                return files;
            });
        }
        @Override public boolean createDirectory(String name) throws IOException {
            RemoteVaultRepository.validateName(name);
            return op("mkdir", name, () -> {
                if (server.files.containsKey(name)) return false;
                server.mkdir(name);
                return true;
            });
        }
        @Override public void removeDirectory(String name) throws IOException {
            op("rmdir", name, () -> {
                require(name);
                for (String other : server.files.keySet()) {
                    if (other.startsWith(name + "/")) throw new RemoteException(Kind.OTHER, "not empty");
                }
                server.files.remove(name);
                return null;
            });
        }
        @Override public void delete(String name) throws IOException {
            op("delete", name, () -> {
                require(name);
                server.files.remove(name);
                touchParent(name);
                return null;
            });
        }
        @Override public void requireAtomicReplace() throws IOException {
            op("atomic", "", () -> null);
        }
        @Override public void abort() { server.aborts.incrementAndGet(); }
        @Override public void replace(String from, String to) throws IOException {
            op("replace", to, () -> {
                require(from);
                server.put(to, server.files.remove(from));
                return null;
            });
        }
    }

    /** Un appareil : dossier de travail, état privé, coffre ouvert et moteur. */
    static final class Device {
        final MemoryServer server;
        final MemoryStore folder = new MemoryStore();
        final MemoryStore privateStore = new MemoryStore();
        final VaultManager manager = new VaultManager(folder, new CachedKeyCrypto());
        final SyncStateStore state = new SyncStateStore(privateStore, USER, "folder");
        Vault vault;
        VaultSession session;
        PasswordService passwords;
        SyncEngine engine;
        Hook hook = new Hook() {};
        VaultThread vaultThread = VaultThread.DIRECT;
        long clock = 5_000_000_000L;
        int refreshes;

        Device(MemoryServer server, byte[] vaultFile) throws Exception {
            this(server, vaultFile, PASSWORD);
        }

        Device(MemoryServer server, byte[] vaultFile, String password) throws Exception {
            this.server = server;
            folder.writeAtomic(FILE, vaultFile);
            unlock(password);
        }

        void unlock(String password) throws Exception {
            open(manager.loadVault(USER, password.toCharArray()));
        }

        void open(VaultLoadResult opened) {
            vault = opened.getVault();
            session = opened.getSession();
            passwords = new PasswordService(vault);
            engine = new SyncEngine(vault, USER, session, manager, state,
                () -> new MemoryRemote(server, new Hook() {
                    @Override public void before(String op, String name) throws IOException { hook.before(op, name); }
                    @Override public void after(String op, String name) throws IOException { hook.after(op, name); }
                }),
                action -> vaultThread.runAndWait(action), () -> refreshes++, () -> clock);
        }

        /** @return faux si l'une des versions a changé depuis l'affichage */
        boolean resolve(SyncConflict conflict, ConflictStrategy choice) throws Exception {
            return engine.resolveAll(Map.of(conflict, choice)).isEmpty();
        }

        void lock() {
            engine.close();
            vault.wipe();
            session.destroy();
        }

        void save() throws Exception { manager.saveVault(vault, USER, session); }

        SyncReport sync() { return engine.synchronize(SyncTrigger.AUTOMATIC); }

        String add(String title, String password) throws Exception {
            PasswordEntry entry = new PasswordEntry(title, "u", password.toCharArray(), "", "", "", null);
            passwords.addEntry(entry);
            save();
            return entry.getId();
        }

        void edit(String id, String password) throws Exception {
            PasswordEntry updated = (PasswordEntry) EntryType.PASSWORD.copy(entry(id));
            updated.setPassword(password.toCharArray());
            passwords.updateEntry(updated);
            save();
        }

        void delete(String id) throws Exception {
            passwords.deleteEntry(id);
            save();
        }

        PasswordEntry entry(String id) { return entry(vault, id); }

        static PasswordEntry entry(Vault vault, String id) {
            return (PasswordEntry) EntryType.PASSWORD.find(vault, id);
        }

        /** Mot de passe de l'entrée, « deleted » ou « absent ». */
        String value(String id) { return value(vault, id); }

        static String value(Vault vault, String id) {
            PasswordEntry entry = entry(vault, id);
            if (entry == null) return "absent";
            return entry.isDeleted() ? "deleted" : new String(entry.getPassword());
        }

        /** Coffre actuellement sur le serveur, déchiffré. */
        Vault remoteVault() throws Exception { return manager.getCipher().decrypt(server.vault(), session); }

        /** Coffre actuellement sur le disque, déchiffré. */
        Vault diskVault() throws Exception { return manager.getCipher().decrypt(folder.read(FILE), session); }
    }

    /** Fichier d'un coffre neuf. Lent (PBKDF2) : à partager entre les tests d'une classe. */
    static byte[] newVaultFile(String password) throws Exception {
        MemoryStore store = new MemoryStore();
        VaultLoadResult created = new VaultManager(store).createVault(USER, password.toCharArray(),
            new ArrayList<>(List.of("Mail", "Banque")));
        created.getSession().destroy();
        return store.read(FILE);
    }
}
