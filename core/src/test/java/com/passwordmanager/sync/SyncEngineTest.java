package com.passwordmanager.sync;

import com.passwordmanager.crypto.VaultEnvelope;
import com.passwordmanager.sync.RemoteException.Kind;
import com.passwordmanager.sync.SyncBench.Device;
import com.passwordmanager.sync.SyncBench.Hook;
import com.passwordmanager.sync.SyncBench.MemoryServer;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultCipher;
import com.passwordmanager.vault.VaultLoadResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.passwordmanager.sync.SyncBench.FILE;
import static com.passwordmanager.sync.SyncBench.PASSWORD;
import static com.passwordmanager.sync.SyncBench.USER;
import static org.junit.jupiter.api.Assertions.*;

/** Deux ou trois appareils contre un serveur en mémoire, avec de vrais coffres chiffrés. */
class SyncEngineTest {

    private static byte[] vaultFile;
    private MemoryServer server;
    private Device a;
    private Device b;

    @BeforeAll
    static void createVault() throws Exception {
        vaultFile = SyncBench.newVaultFile(PASSWORD);
    }

    @BeforeEach
    void setUp() throws Exception {
        server = new MemoryServer();
        a = new Device(server, vaultFile);
        b = new Device(server, vaultFile);
    }

    private static void assertState(SyncState state, SyncReport report) {
        assertEquals(state, report.getState(), report.toString());
    }

    private static void assertCause(SyncState state, SyncCause cause, SyncReport report) {
        assertState(state, report);
        assertEquals(cause, report.getCause(), report.toString());
    }

    private void syncAll(Device... devices) {
        for (Device d : devices) assertState(SyncState.UP_TO_DATE, d.sync());
    }

    /** Une entrée connue des deux appareils et du serveur. */
    private String sharedEntry(String value) throws Exception {
        String id = a.add("Partagé", value);
        syncAll(a, b);
        return id;
    }

    /** Même entrée modifiée des deux côtés ; a a déjà envoyé la sienne. */
    private String conflictingEntry() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "de-a");
        syncAll(a);
        b.edit(id, "de-b");
        return id;
    }

    private SyncConflict onlyConflict(Device d) throws Exception {
        List<SyncConflict> conflicts = d.engine.getConflicts();
        assertEquals(1, conflicts.size());
        return conflicts.get(0);
    }

    // --- Cas courants ---

    @Test
    void firstSyncCreatesRemoteThenOtherDeviceIsUpToDate() throws Exception {
        String id = a.add("Site", "secret");
        syncAll(a, b);
        assertEquals("secret", b.value(id));
        assertEquals("secret", Device.value(b.diskVault(), id));
        assertEquals(USER, a.remoteVault().getUser());
        assertEquals(List.of(FILE), List.copyOf(server.files.keySet()), "ni verrou ni temporaire oublié");
    }

    @Test
    void secondSyncWithoutChangeWritesNothing() throws Exception {
        sharedEntry("v");
        byte[] before = server.vault();
        int backups = a.state.listBackups().size();
        syncAll(a, b, a);
        assertSame(before, server.vault());
        assertEquals(backups, a.state.listBackups().size());
    }

    @Test
    void independentChangesOfAllTypesMergeWithoutQuestion() throws Exception {
        String edited = sharedEntry("v0");
        String removed = a.add("À supprimer", "x");
        syncAll(a, b);

        a.edit(edited, "v1");
        a.vault.addAppEntry(new AppEntry("Banque", "u", "1234".toCharArray(), ""));
        b.delete(removed);
        b.vault.addSshKeyEntry(new SshKeyEntry("Serveur", "clé".toCharArray(), "pub", "ED25519", "fp"));
        syncAll(a, b, a);

        for (Device d : new Device[] {a, b}) {
            assertEquals("v1", d.value(edited));
            assertEquals("deleted", d.value(removed));
            assertArrayEquals("1234".toCharArray(), d.vault.getAppEntries().get(0).getPin());
            assertArrayEquals("clé".toCharArray(), d.vault.getSshKeyEntries().get(0).getPrivateKey());
        }
    }

    @Test
    void sameChangeOnBothSidesIsNotAConflict() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "pareil");
        b.edit(id, "pareil");
        b.entry(id).setUpdatedAt("2099-01-01T00:00:00Z");
        syncAll(a, b, a);
        assertEquals("pareil", a.value(id));
    }

    @Test
    void categoriesAndSettingsMergeWithoutLoss() throws Exception {
        syncAll(a, b);
        a.passwords.addCategory("Jeux");
        a.passwords.removeCategory("Banque");
        a.vault.getSettingsMutable().put("password_expiry_days", 90);
        b.passwords.addCategory("École");
        b.vault.getSettingsMutable().put("theme", "sombre");
        syncAll(a, b, a);
        for (Device d : new Device[] {a, b}) {
            assertEquals(java.util.Set.of("Mail", "Jeux", "École"), java.util.Set.copyOf(d.vault.getCategories()));
            assertEquals(90, ((Number) d.vault.getSettings().get("password_expiry_days")).intValue());
            assertEquals("sombre", d.vault.getSettings().get("theme"));
        }
    }

    // --- Conflits ---

    @Test
    void realConflictKeepsBothVersionsAndSyncsTheRest() throws Exception {
        String id = conflictingEntry();
        String other = b.add("Autre", "nouveau");

        SyncReport report = b.sync();
        assertState(SyncState.CONFLICTS, report);
        assertEquals(1, report.getConflictCount());
        assertEquals("de-b", b.value(id), "la version locale reste");
        assertEquals("de-a", Device.value(b.remoteVault(), id), "la version distante n'est pas écrasée");
        assertEquals("nouveau", Device.value(b.remoteVault(), other), "le reste est envoyé");

        assertState(SyncState.CONFLICTS, b.sync());
        assertEquals("de-a", Device.value(b.remoteVault(), id));
    }

    @Test
    void pendingConflictSurvivesRestartAndOffline() throws Exception {
        String id = conflictingEntry();
        assertState(SyncState.CONFLICTS, b.sync());
        b.lock();
        b.unlock(PASSWORD);
        SyncConflict conflict = onlyConflict(b);
        assertEquals("de-b", new String(((PasswordEntry) conflict.getLocal()).getPassword()));
        assertEquals("de-a", new String(((PasswordEntry) conflict.getRemote()).getPassword()));
        assertEquals("de-b", b.value(id));
    }

    @Test
    void everyReportTellsWhatAwaitsTheUser() throws Exception {
        conflictingEntry();
        assertState(SyncState.CONFLICTS, b.sync());
        b.hook = new CutAt(0, false);
        SyncReport offline = b.sync();
        assertState(SyncState.OFFLINE, offline);
        assertEquals(1, offline.getConflictCount());
        b.lock();
        b.unlock(PASSWORD);
        assertEquals(1, b.sync().getConflictCount(), "connu aussi après un redémarrage hors ligne");
    }

    @Test
    void manyAnswersKeepTheCopyMadeBeforeTheMerge() throws Exception {
        for (int i = 0; i < 12; i++) a.add("Partagé" + i, "v0");
        syncAll(a, b);
        String received = a.add("Reçue", "x");
        for (int i = 0; i < 12; i++) {
            a.edit(a.vault.getEntries().get(i).getId(), "de-a");
            b.edit(b.vault.getEntries().get(i).getId(), "de-b");
        }
        syncAll(a);
        b.clock += 1000;
        assertEquals(12, b.sync().getConflictCount());
        assertEquals("x", b.value(received));
        String beforeMerge = b.state.listBackups().get(b.state.listBackups().size() - 1);

        b.clock += 1000;
        int backups = b.state.listBackups().size();
        int refreshes = b.refreshes;
        Map<SyncConflict, ConflictStrategy> choices = new LinkedHashMap<>();
        for (SyncConflict c : b.engine.getConflicts()) choices.put(c, ConflictStrategy.KEEP_REMOTE);
        assertTrue(b.engine.resolveAll(choices).isEmpty());
        assertTrue(b.state.listBackups().contains(beforeMerge));
        assertEquals(backups + 1, b.state.listBackups().size(), "une seule copie pour tous les choix");
        assertEquals(refreshes + 1, b.refreshes);
        assertEquals(0, b.engine.refresh(b.sync()).getConflictCount());
    }

    @Test
    void outdatedAnswersAreSetAsideAndTheOthersApplied() throws Exception {
        String first = sharedEntry("v0");
        String second = a.add("Autre", "w0");
        syncAll(a, b);
        a.edit(first, "a1");
        a.edit(second, "a2");
        syncAll(a);
        b.edit(first, "b1");
        b.edit(second, "b2");
        assertEquals(2, b.sync().getConflictCount());

        Map<SyncConflict, ConflictStrategy> choices = new LinkedHashMap<>();
        for (SyncConflict c : b.engine.getConflicts()) choices.put(c, ConflictStrategy.KEEP_REMOTE);
        b.edit(first, "b1-bis");
        List<SyncConflict> outdated = b.engine.resolveAll(choices);
        assertEquals(List.of(first), outdated.stream().map(SyncConflict::getEntryId).toList());
        assertEquals("b1-bis", b.value(first));
        assertEquals("a2", b.value(second));
        assertEquals(first, onlyConflict(b).getEntryId());
        assertEquals(1, b.sync().getConflictCount());
    }

    /** Une coupure après l'enregistrement du coffre, puis après celui de la base. */
    @ParameterizedTest
    @EnumSource(ConflictStrategy.class)
    void interruptedAnswerLosesNothing(ConflictStrategy choice) throws Exception {
        for (String missing : new String[] {".base", ".conflicts"}) {
            server.files.clear();
            setUp();
            String id = conflictingEntry();
            assertState(SyncState.CONFLICTS, b.sync());
            Map<String, byte[]> before = Map.copyOf(b.privateStore.files);
            assertTrue(b.resolve(onlyConflict(b), choice));
            before.forEach((name, data) -> {
                // Écrits dans cet ordre : sans la base, les conflits n'ont pas été effacés non plus.
                if (name.endsWith(".conflicts") || name.endsWith(missing)) b.privateStore.files.put(name, data);
            });
            b.unlock(PASSWORD);
            if (b.sync().getConflictCount() > 0) {
                assertEquals("de-a", Device.value(b.remoteVault(), id), "la version distante est toujours là");
                assertTrue(b.resolve(onlyConflict(b), choice));
            }
            syncAll(b, a, b);
            String expected = choice == ConflictStrategy.KEEP_LOCAL ? "de-b" : "de-a";
            assertEquals(expected, a.value(id), missing);
            assertEquals(choice == ConflictStrategy.KEEP_BOTH ? 2 : 1, a.vault.getEntries().size(), missing);
        }
    }

    // --- Fermeture pendant un appel réseau ---

    @Test
    void closingCutsAReadButNotAnUpload() throws Exception {
        a.add("Site", "x");
        for (String op : new String[] {"connect", "read", "write", "replace"}) {
            Device d = new Device(server, a.folder.read(FILE));
            d.add("Local", op);
            int aborts = server.aborts.get();
            boolean[] closed = {false};
            d.hook = new Hook() {
                @Override public void before(String current, String name) throws IOException {
                    if (closed[0] || !current.equals(op)) return;
                    closed[0] = true;
                    d.engine.close();
                }
            };
            assertCause(SyncState.PENDING, SyncCause.CANCELLED, d.sync());
            boolean cut = op.equals("connect") || op.equals("read");
            for (int i = 0; cut && server.aborts.get() == aborts && i < 200; i++) Thread.sleep(10);
            assertEquals(aborts + (cut ? 1 : 0), server.aborts.get(), op);
        }
    }

    @Test
    void connectionCutByClosingIsNotTakenForARefusal() throws Exception {
        a.hook = new Hook() {
            @Override public void before(String op, String name) throws IOException {
                a.engine.close();
                throw new RemoteException(Kind.AUTHENTICATION, "coupée");
            }
        };
        assertCause(SyncState.PENDING, SyncCause.CANCELLED, a.sync());
        assertNull(a.state.readBlock());
    }

    @ParameterizedTest
    @EnumSource(ConflictStrategy.class)
    void chosenVersionReachesEveryDevice(ConflictStrategy choice) throws Exception {
        String id = conflictingEntry();
        // L'appareil a une horloge en avance : le choix doit l'emporter quand même.
        a.entry(id).setUpdatedAt("2099-01-01T00:00:00Z");
        syncAll(a);
        assertState(SyncState.CONFLICTS, b.sync());

        assertTrue(b.resolve(onlyConflict(b), choice));
        assertTrue(b.engine.getConflicts().isEmpty());
        syncAll(b, a, b);

        String expected = choice == ConflictStrategy.KEEP_LOCAL ? "de-b" : "de-a";
        assertEquals(expected, a.value(id));
        assertEquals(expected, b.value(id));
        assertEquals(choice == ConflictStrategy.KEEP_BOTH ? 2 : 1, a.vault.getEntries().size());
        if (choice == ConflictStrategy.KEEP_BOTH) {
            assertTrue(a.vault.getEntries().stream().anyMatch(e -> "de-b".equals(new String(e.getPassword()))));
        }
    }

    @Test
    void deletionAgainstChangeIsAskedInBothDirections() throws Exception {
        String deletedHere = sharedEntry("v0");
        String deletedThere = a.add("Autre", "w0");
        syncAll(a, b);
        a.edit(deletedHere, "v1");
        a.delete(deletedThere);
        syncAll(a);
        b.delete(deletedHere);
        b.edit(deletedThere, "w1");

        assertEquals(2, b.sync().getConflictCount());
        assertEquals("deleted", b.value(deletedHere));
        assertEquals("w1", b.value(deletedThere));

        for (SyncConflict c : b.engine.getConflicts()) {
            // « Les deux » n'a pas de sens face à une suppression : garde la version vivante.
            assertTrue(b.resolve(c, ConflictStrategy.KEEP_BOTH));
        }
        syncAll(b, a);
        for (Device d : new Device[] {a, b}) {
            assertEquals("v1", d.value(deletedHere));
            assertEquals("w1", d.value(deletedThere));
            assertEquals(2, d.vault.getEntries().size());
        }
    }

    @Test
    void keepingADeletionPropagatesIt() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        syncAll(a);
        b.delete(id);
        assertState(SyncState.CONFLICTS, b.sync());
        assertTrue(b.resolve(onlyConflict(b), ConflictStrategy.KEEP_LOCAL));
        syncAll(b, a);
        assertEquals("deleted", a.value(id));
    }

    @Test
    void deletedOnBothSidesIsNotAConflictAndKeepsTheLatestDate() throws Exception {
        String id = sharedEntry("v0");
        a.delete(id);
        a.entry(id).setDeletedAt("2098-01-01T00:00:00Z");
        syncAll(a);
        b.delete(id);
        b.entry(id).setDeletedAt("2099-01-01T00:00:00Z");
        syncAll(b, a);
        for (Device d : new Device[] {a, b}) {
            assertEquals("deleted", d.value(id));
            assertEquals("2099-01-01T00:00:00Z", d.entry(id).getDeletedAt());
        }
    }

    /** Sans cela, un troisième appareil resté en retard ferait revenir l'entrée. */
    @Test
    void deletionReachesADeviceThatNeverKnewTheEntry() throws Exception {
        String id = a.add("Éphémère", "x");
        a.delete(id);
        syncAll(a, b);
        assertEquals("deleted", b.value(id));
    }

    @Test
    void answerIsRefusedWhenAVersionChangedSinceDisplay() throws Exception {
        String id = conflictingEntry();
        assertState(SyncState.CONFLICTS, b.sync());

        SyncConflict shown = onlyConflict(b);
        b.edit(id, "de-b-bis");
        assertFalse(b.resolve(shown, ConflictStrategy.KEEP_REMOTE));
        assertEquals("de-b-bis", b.value(id));

        shown = onlyConflict(b);
        a.edit(id, "de-a-bis");
        syncAll(a);
        assertState(SyncState.CONFLICTS, b.sync());
        assertFalse(b.resolve(shown, ConflictStrategy.KEEP_LOCAL));
        assertEquals("de-a-bis", new String(((PasswordEntry) onlyConflict(b).getRemote()).getPassword()));
    }

    @Test
    void conflictVanishesWhenBothSidesEndUpEqual() throws Exception {
        String id = conflictingEntry();
        assertState(SyncState.CONFLICTS, b.sync());
        b.edit(id, "de-a");
        syncAll(b);
        assertTrue(b.engine.getConflicts().isEmpty());
        b.edit(id, "suite");
        syncAll(b, a);
        assertEquals("suite", a.value(id));
    }

    @Test
    void firstSyncBetweenDifferentVaultsAsks() throws Exception {
        String id = a.add("Partagé", "ancien");
        Device c = new Device(server, a.folder.read(FILE));
        syncAll(a);
        c.edit(id, "nouveau");
        String own = c.add("Seulement ici", "x");
        assertState(SyncState.CONFLICTS, c.sync());
        assertEquals("nouveau", c.value(id));
        assertEquals("ancien", Device.value(c.remoteVault(), id));
        assertEquals("x", Device.value(c.remoteVault(), own));
    }

    @Test
    void unreadableBaseFallsBackToPrudentMerge() throws Exception {
        String id = sharedEntry("v0");
        String base = b.privateStore.list().stream().filter(n -> n.endsWith(".base")).findFirst().orElseThrow();
        b.privateStore.files.put(base, "abîmé".getBytes(StandardCharsets.UTF_8));
        syncAll(b);
        b.privateStore.files.put(base, "abîmé".getBytes(StandardCharsets.UTF_8));
        a.edit(id, "v1");
        syncAll(a);
        assertState(SyncState.CONFLICTS, b.sync());

        // Illisible ou non, son existence prouve qu'une synchro a eu lieu.
        b.privateStore.files.put(base, "abîmé".getBytes(StandardCharsets.UTF_8));
        server.files.remove(FILE);
        assertCause(SyncState.REMOTE_SUSPECT, SyncCause.REMOTE_VAULT_MISSING, b.sync());
    }

    @Test
    void serverRestoredToAnOlderVersionIsNotAdoptedSilently() throws Exception {
        String id = a.add("Site", "v0");
        a.entry(id).setUpdatedAt("2020-01-01T00:00:00Z");
        a.save();
        syncAll(a);
        byte[] old = server.vault();
        a.edit(id, "v1");
        String recent = a.add("Récent", "r");
        syncAll(a);

        server.put(FILE, old);
        assertState(SyncState.CONFLICTS, a.sync());
        assertEquals("v1", a.value(id));
        assertEquals("r", Device.value(a.remoteVault(), recent), "ce que le serveur a perdu est renvoyé");
    }

    @Test
    void localFileRestoredToAnOlderVersionDoesNotOverwriteTheServer() throws Exception {
        String id = a.add("Site", "v0");
        a.entry(id).setUpdatedAt("2020-01-01T00:00:00Z");
        a.save();
        byte[] old = a.folder.read(FILE);
        syncAll(a);
        a.edit(id, "v1");
        syncAll(a);

        a.folder.writeAtomic(FILE, old);
        a.unlock(PASSWORD);
        assertState(SyncState.CONFLICTS, a.sync());
        assertEquals("v1", Device.value(a.remoteVault(), id));
    }

    // --- Distant douteux ---

    @Test
    void missingRemoteAfterASyncIsSuspectUntilConfirmed() throws Exception {
        String id = conflictingEntry();
        assertState(SyncState.CONFLICTS, b.sync());
        server.files.clear();

        assertCause(SyncState.REMOTE_SUSPECT, SyncCause.REMOTE_VAULT_MISSING, b.sync());
        assertCause(SyncState.REMOTE_SUSPECT, SyncCause.REMOTE_VAULT_MISSING,
            b.engine.synchronize(SyncTrigger.MANUAL));
        assertTrue(server.files.isEmpty());

        assertState(SyncState.CONFLICTS, b.engine.synchronize(SyncTrigger.RECREATE_REMOTE));
        assertEquals("de-a", Device.value(b.remoteVault(), id), "la version en attente de choix revient");
        assertEquals("de-b", b.value(id));
    }

    @Test
    void emptyTruncatedOrOversizedRemoteChangesNothing() throws Exception {
        String id = sharedEntry("v0");
        byte[] good = server.vault();
        byte[] local = b.folder.read(FILE);

        byte[] flipped = new String(good, StandardCharsets.UTF_8)
            .replace("\"encrypted_data\":\"", "\"encrypted_data\":\"AAAA").getBytes(StandardCharsets.UTF_8);
        byte[] slowKdf = new String(good, StandardCharsets.UTF_8)
            .replace("\"kdf_iterations\":600000", "\"kdf_iterations\":2000000000").getBytes(StandardCharsets.UTF_8);
        Object[][] cases = {
            {new byte[0], SyncCause.REMOTE_VAULT_EMPTY},
            {Arrays.copyOf(good, good.length / 2), SyncCause.REMOTE_VAULT_UNREADABLE},
            {"<html>".getBytes(StandardCharsets.UTF_8), SyncCause.REMOTE_VAULT_UNREADABLE},
            {"{\"version\":\"3.0\"}".getBytes(StandardCharsets.UTF_8), SyncCause.REMOTE_VAULT_UNREADABLE},
            {flipped, SyncCause.REMOTE_VAULT_UNREADABLE},
            {slowKdf, SyncCause.REMOTE_VAULT_UNREADABLE},
            {new byte[50 * 1024 * 1024 + 1], SyncCause.REMOTE_VAULT_TOO_LARGE},
        };
        for (Object[] c : cases) {
            byte[] bad = (byte[]) c[0];
            server.put(FILE, bad);
            assertCause(SyncState.REMOTE_SUSPECT, (SyncCause) c[1], b.sync());
            assertSame(bad, server.vault());
            assertArrayEquals(local, b.folder.read(FILE));
        }
        server.put(FILE, good);
        syncAll(b);
        assertEquals("v0", b.value(id));
    }

    @Test
    void onlyNotFoundMeansAbsent() throws Exception {
        a.add("Site", "x");
        for (Kind kind : Kind.values()) {
            if (kind == Kind.NOT_FOUND) continue;
            a.hook = new Hook() {
                @Override public void before(String op, String name) throws IOException {
                    if (op.equals("read")) throw new RemoteException(kind, "refus");
                }
            };
            assertFalse(a.sync().isSynchronized(), kind.name());
            assertTrue(server.files.isEmpty(), kind.name());
        }
    }

    @Test
    void missingRemoteFolderIsReportedAsSuch() throws Exception {
        a.hook = new Hook() {
            @Override public void before(String op, String name) throws IOException {
                if (op.equals("mkdir")) throw new RemoteException(Kind.NOT_FOUND, name);
            }
        };
        assertCause(SyncState.ERROR, SyncCause.REMOTE_PATH_MISSING, a.sync());
    }

    // --- Autre clé et mot de passe maître ---

    @Test
    void vaultCreatedSeparatelyIsRefusedWithoutWriting() throws Exception {
        sharedEntry("v0");
        byte[] remote = server.vault();
        Device stranger = new Device(server, SyncBench.newVaultFile(PASSWORD));
        byte[] local = stranger.folder.read(FILE);
        assertState(SyncState.KEY_MISMATCH, stranger.sync());
        assertSame(remote, server.vault());
        assertArrayEquals(local, stranger.folder.read(FILE));
        assertEquals(0, stranger.state.listBackups().size());
    }

    private void changePassword(Device d, String password) throws Exception {
        d.manager.changeMasterPassword(USER, d.vault, d.session, password.toCharArray());
    }

    private static void assertOpens(Device d, byte[] file, String password) throws Exception {
        Device probe = new Device(new MemoryServer(), file, password);
        assertEquals(d.vault.getEntries().size(), probe.vault.getEntries().size());
        probe.lock();
    }

    @Test
    void passwordChangedElsewhereIsAdoptedOnceProven() throws Exception {
        String id = sharedEntry("v0");
        changePassword(a, "Nouveau!Factice2");
        syncAll(a);

        b.edit(id, "v1");
        SyncReport report = b.sync();
        assertState(SyncState.UP_TO_DATE, report);
        assertTrue(report.isPasswordChangePending());
        assertOpens(b, b.folder.read(FILE), PASSWORD);
        assertOpens(b, server.vault(), "Nouveau!Factice2");

        assertFalse(b.engine.confirmRemotePassword("Faux".toCharArray()));
        assertTrue(b.engine.confirmRemotePassword("Nouveau!Factice2".toCharArray()));
        assertOpens(b, b.folder.read(FILE), "Nouveau!Factice2");
        assertFalse(b.sync().isPasswordChangePending());
        assertFalse(a.sync().isPasswordChangePending());
        assertEquals("v1", a.value(id));
    }

    @Test
    void newPasswordTypedAtUnlockIsRecognized() throws Exception {
        String id = sharedEntry("v0");
        assertNull(SyncEngine.unlockWithRemotePassword(b.manager, b.state, USER, PASSWORD.toCharArray()));
        changePassword(a, "Nouveau!Factice2");
        syncAll(a);
        assertTrue(b.sync().isPasswordChangePending());
        b.lock();

        assertThrows(com.passwordmanager.crypto.VaultDecryptionException.class, () ->
            SyncEngine.unlockWithRemotePassword(b.manager, b.state, USER, "Faux".toCharArray()));
        VaultLoadResult opened = SyncEngine.unlockWithRemotePassword(
            b.manager, b.state, USER, "Nouveau!Factice2".toCharArray());
        b.open(opened);
        assertEquals("v0", b.value(id));
        assertOpens(b, b.folder.read(FILE), "Nouveau!Factice2");
        assertFalse(b.sync().isPasswordChangePending());
    }

    @Test
    void passwordChangedOnBothSidesIsDecidedByTheUser() throws Exception {
        sharedEntry("v0");
        changePassword(a, "Nouveau!DeA2");
        changePassword(b, "Nouveau!DeB2");
        syncAll(a);
        assertTrue(b.sync().isPasswordChangePending());
        assertOpens(b, b.folder.read(FILE), "Nouveau!DeB2");
        assertOpens(a, server.vault(), "Nouveau!DeA2");

        b.engine.keepLocalPassword();
        assertFalse(b.sync().isPasswordChangePending());
        assertOpens(b, server.vault(), "Nouveau!DeB2");
        assertTrue(a.sync().isPasswordChangePending());
        assertTrue(a.engine.confirmRemotePassword("Nouveau!DeB2".toCharArray()));
        assertFalse(a.sync().isPasswordChangePending());
    }

    @Test
    void hostileEnvelopeCannotLockTheUserOut() throws Exception {
        String id = sharedEntry("v0");
        // Données authentiques, enveloppe d'un autre coffre dont l'attaquant connaît le mot de passe.
        com.google.gson.JsonObject forged = com.google.gson.JsonParser.parseString(
            new String(server.vault(), StandardCharsets.UTF_8)).getAsJsonObject();
        com.google.gson.JsonObject other = com.google.gson.JsonParser.parseString(
            new String(SyncBench.newVaultFile("Attaquant!1"), StandardCharsets.UTF_8)).getAsJsonObject();
        for (String f : new String[] {"salt", "kek_iv", "encrypted_dek"}) forged.add(f, other.get(f));
        server.put(FILE, forged.toString().getBytes(StandardCharsets.UTF_8));

        assertTrue(b.sync().isPasswordChangePending());
        assertFalse(b.engine.confirmRemotePassword("Attaquant!1".toCharArray()), "elle n'enveloppe pas notre clé");
        b.edit(id, "v1");
        assertTrue(b.sync().isPasswordChangePending());
        assertOpens(b, b.folder.read(FILE), PASSWORD);

        b.engine.keepLocalPassword();
        assertFalse(b.sync().isPasswordChangePending());
        assertOpens(b, server.vault(), PASSWORD);
    }

    @Test
    void passwordThatCannotBeSavedIsNotAdopted() throws Exception {
        sharedEntry("v0");
        changePassword(a, "Nouveau!Factice2");
        syncAll(a);
        assertTrue(b.sync().isPasswordChangePending());

        b.folder.full = true;
        assertThrows(IOException.class, () -> b.engine.confirmRemotePassword("Nouveau!Factice2".toCharArray()));
        assertTrue(b.sync().isPasswordChangePending());
        b.folder.full = false;
        b.add("Ici", "x");
        assertTrue(b.sync().isPasswordChangePending());
        assertOpens(b, b.folder.read(FILE), PASSWORD);
        assertOpens(b, server.vault(), "Nouveau!Factice2");
        assertTrue(b.engine.confirmRemotePassword("Nouveau!Factice2".toCharArray()));
        assertOpens(b, b.folder.read(FILE), "Nouveau!Factice2");
    }

    @Test
    void failedPasswordChangeHereReachesNobody() throws Exception {
        sharedEntry("v0");
        a.folder.full = true;
        assertThrows(IOException.class, () -> changePassword(a, "Nouveau!Factice2"));
        a.folder.full = false;
        a.add("Ici", "x");
        syncAll(a);
        assertOpens(a, a.folder.read(FILE), PASSWORD);
        assertOpens(a, server.vault(), PASSWORD);
    }

    // --- Ancienne enveloppe renvoyée par le serveur ---

    private static final String SECOND = "Nouveau!Factice2";
    private static final String THIRD = "Nouveau!Factice3";

    private static VaultEnvelope envelopeOf(byte[] file) throws IOException {
        return VaultCipher.readEnvelope(file);
    }

    /** Remet {@code old} sur le serveur : tel quel, puis avec les données du moment. Rien ne doit y revenir. */
    private void assertReplayIsUndone(Device d, VaultEnvelope old, byte[] oldFile, String password) throws Exception {
        byte[] freshDataOldEnvelope = d.manager.getCipher().encrypt(d.remoteVault(), d.session, old);
        for (byte[] replayed : new byte[][] {oldFile, freshDataOldEnvelope}) {
            server.put(FILE, replayed);
            SyncReport report = d.sync();
            assertState(SyncState.UP_TO_DATE, report);
            assertFalse(report.isPasswordChangePending());
            assertNull(d.state.readPendingEnvelope());
            assertFalse(d.engine.confirmRemotePassword(PASSWORD.toCharArray()));
            assertOpens(d, server.vault(), password);
            assertOpens(d, d.folder.read(FILE), password);
        }
    }

    @Test
    void replayedEnvelopeIsRefusedAfterAChangeMadeHere() throws Exception {
        sharedEntry("v0");
        byte[] old = server.vault();
        changePassword(a, SECOND);
        syncAll(a);
        assertReplayIsUndone(a, envelopeOf(old), old, SECOND);
        a.lock();
        a.unlock(SECOND);
        assertReplayIsUndone(a, envelopeOf(old), old, SECOND);
    }

    @Test
    void replayedEnvelopeIsRefusedAfterAnAdoption() throws Exception {
        sharedEntry("v0");
        byte[] old = server.vault();
        changePassword(a, SECOND);
        syncAll(a);
        assertTrue(b.sync().isPasswordChangePending());
        assertTrue(b.engine.confirmRemotePassword(SECOND.toCharArray()));
        // Avant même la synchro suivante.
        assertReplayIsUndone(b, envelopeOf(old), old, SECOND);
    }

    @Test
    void replayedEnvelopeIsRefusedAfterAnAdoptionAtUnlock() throws Exception {
        sharedEntry("v0");
        byte[] old = server.vault();
        changePassword(a, SECOND);
        syncAll(a);
        assertTrue(b.sync().isPasswordChangePending());
        b.lock();
        b.open(SyncEngine.unlockWithRemotePassword(b.manager, b.state, USER, SECOND.toCharArray()));
        assertReplayIsUndone(b, envelopeOf(old), old, SECOND);
    }

    @Test
    void envelopeRefusedByTheUserIsNotOfferedAgain() throws Exception {
        sharedEntry("v0");
        changePassword(a, SECOND);
        syncAll(a);
        byte[] refused = server.vault();
        assertTrue(b.sync().isPasswordChangePending());
        b.engine.keepLocalPassword();
        syncAll(b);
        assertOpens(b, server.vault(), PASSWORD);
        assertReplayIsUndone(b, envelopeOf(refused), refused, PASSWORD);
    }

    @Test
    void everyEarlierEnvelopeIsRefused() throws Exception {
        sharedEntry("v0");
        byte[] first = server.vault();
        changePassword(a, SECOND);
        syncAll(a);
        byte[] second = server.vault();
        changePassword(a, "Jamais!Envoyé4");
        changePassword(a, THIRD);
        syncAll(a);
        assertReplayIsUndone(a, envelopeOf(first), first, THIRD);
        assertReplayIsUndone(a, envelopeOf(second), second, THIRD);
    }

    /** L'envoi a abouti sans que la réponse arrive, et le mot de passe a encore changé depuis. */
    @Test
    void envelopeSentJustBeforeACutIsRefusedToo() throws Exception {
        sharedEntry("v0");
        byte[] first = server.vault();
        changePassword(a, SECOND);
        a.hook = new Hook() {
            @Override public void after(String op, String name) throws IOException {
                if (op.equals("replace")) throw new RemoteException(Kind.OFFLINE, "coupure");
            }
        };
        assertState(SyncState.OFFLINE, a.sync());
        a.hook = new Hook() {};
        byte[] second = server.vault();
        changePassword(a, THIRD);
        server.put(FILE, first);
        syncAll(a);
        assertReplayIsUndone(a, envelopeOf(second), second, THIRD);
    }

    /** État d'une version antérieure : seule l'enveloppe de la base est connue comme ancienne. */
    @Test
    void stateWithoutTheListStillKnowsTheLastEnvelope() throws Exception {
        sharedEntry("v0");
        byte[] old = server.vault();
        a.privateStore.files.keySet().removeIf(name -> name.endsWith(".envelopes"));
        changePassword(a, SECOND);
        syncAll(a);
        assertReplayIsUndone(a, envelopeOf(old), old, SECOND);
    }

    @Test
    void retiredEnvelopeLeftPendingDoesNotOpenTheVault() throws Exception {
        sharedEntry("v0");
        VaultEnvelope old = envelopeOf(server.vault());
        changePassword(a, SECOND);
        syncAll(a);
        a.state.writePendingEnvelope(old);
        assertFalse(a.engine.confirmRemotePassword(PASSWORD.toCharArray()));
        a.state.writePendingEnvelope(old);
        a.lock();
        assertNull(SyncEngine.unlockWithRemotePassword(a.manager, a.state, USER, PASSWORD.toCharArray()));
        assertNull(a.state.readPendingEnvelope());
        assertOpens(b, a.folder.read(FILE), SECOND);
    }

    @Test
    void samePasswordSetAgainIsANewChange() throws Exception {
        sharedEntry("v0");
        changePassword(a, SECOND);
        syncAll(a);
        b.sync();
        assertTrue(b.engine.confirmRemotePassword(SECOND.toCharArray()));
        syncAll(b);
        changePassword(a, PASSWORD);
        syncAll(a);
        assertTrue(b.sync().isPasswordChangePending(), "un retour voulu au premier mot de passe est proposé");
        assertTrue(b.engine.confirmRemotePassword(PASSWORD.toCharArray()));
        assertFalse(b.sync().isPasswordChangePending());
        assertFalse(a.sync().isPasswordChangePending());
        assertOpens(b, server.vault(), PASSWORD);
    }

    /** Un client v1.6.4 en retard réécrit le fichier sous l'ancienne enveloppe. */
    @Test
    void lateDeviceSendingTheOldEnvelopeConverges() throws Exception {
        sharedEntry("v0");
        VaultEnvelope old = envelopeOf(server.vault());
        changePassword(a, SECOND);
        syncAll(a);
        String late = b.add("En retard", "x");
        server.put(FILE, b.manager.getCipher().encrypt(b.vault, b.session, old));

        syncAll(a);
        assertEquals("x", a.value(late), "ses données sont prises");
        assertOpens(a, server.vault(), SECOND);
        assertTrue(b.sync().isPasswordChangePending());
        assertTrue(b.engine.confirmRemotePassword(SECOND.toCharArray()));
        byte[] stable = server.vault();
        syncAll(a, b, a, b);
        assertSame(stable, server.vault());
    }

    /** Chacun a refusé le mot de passe de l'autre : les données passent, sans réécriture sans fin. */
    @Test
    void devicesKeepingTheirOwnPasswordsDoNotFightForever() throws Exception {
        String id = sharedEntry("v0");
        changePassword(a, SECOND);
        changePassword(b, THIRD);
        syncAll(a);
        assertTrue(b.sync().isPasswordChangePending());
        b.engine.keepLocalPassword();
        syncAll(b);
        assertTrue(a.sync().isPasswordChangePending());
        a.engine.keepLocalPassword();
        for (int i = 0; i < 10; i++) syncAll(a, b);
        byte[] stable = server.vault();
        syncAll(a, b, a, b);
        assertSame(stable, server.vault());

        a.edit(id, "v1");
        syncAll(a, b);
        assertEquals("v1", b.value(id));
    }

    @Test
    void cutsDoNotExhaustThePasswordChange() throws Exception {
        sharedEntry("v0");
        changePassword(a, SECOND);
        a.hook = new Hook() {
            @Override public void before(String op, String name) throws IOException {
                if (op.equals("replace")) throw new RemoteException(Kind.OFFLINE, "coupure");
            }
        };
        for (int i = 0; i < 2 * SyncEngine.MAX_ENVELOPE_PUSHES; i++) assertState(SyncState.OFFLINE, a.sync());
        a.hook = new Hook() {};
        syncAll(a);
        assertOpens(a, server.vault(), SECOND);
    }

    /** Un vieux fichier local remis en place ne doit pas imposer son ancien mot de passe à tous. */
    @Test
    void localFileRestoredWithItsOldPasswordAsksForTheCurrentOne() throws Exception {
        sharedEntry("v0");
        byte[] oldLocal = a.folder.read(FILE);
        changePassword(a, SECOND);
        syncAll(a);
        a.lock();
        a.folder.writeAtomic(FILE, oldLocal);
        a.unlock(PASSWORD);

        assertTrue(a.sync().isPasswordChangePending());
        assertOpens(b, server.vault(), SECOND);
        assertTrue(a.engine.confirmRemotePassword(SECOND.toCharArray()));
        assertFalse(a.sync().isPasswordChangePending());
        assertOpens(b, a.folder.read(FILE), SECOND);
    }

    @Test
    void listOfEnvelopesIsBounded() throws Exception {
        java.util.ArrayList<String> known = new java.util.ArrayList<>();
        for (int i = 0; i < 500; i++) known.add(String.format("%064d", i));
        a.state.writeEnvelopes(known, a.manager.getCipher(), a.session);
        List<String> kept = a.state.readEnvelopes(a.manager.getCipher(), a.session);
        assertEquals(SyncStateStore.MAX_ENVELOPES, kept.size());
        assertEquals(known.get(499), kept.get(kept.size() - 1));
        a.privateStore.files.replaceAll((name, data) -> name.endsWith(".envelopes") ? new byte[] {1} : data);
        assertTrue(a.state.readEnvelopes(a.manager.getCipher(), a.session).isEmpty());
        syncAll(a);
    }

    // --- Enregistrement local en échec ---

    /** Sans rattrapage, le tour suivant croyait le coffre à jour et avançait la base sans rien sur le disque. */
    @Test
    void failedLocalSaveIsDoneAgainBeforeAnythingElse() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        a.passwords.addCategory("Jeux");
        a.vault.getSettingsMutable().put("theme", "sombre");
        a.save();
        syncAll(a);
        byte[] remote = server.vault();

        b.folder.full = true;
        assertCause(SyncState.ERROR, SyncCause.LOCAL_STORAGE, b.sync());
        assertCause(SyncState.ERROR, SyncCause.LOCAL_STORAGE, b.sync());
        b.folder.full = false;
        syncAll(b);
        assertEquals("v1", Device.value(b.diskVault(), id));

        b.lock();
        b.unlock(PASSWORD);
        syncAll(b);
        assertSame(remote, server.vault());
        assertTrue(b.vault.getCategories().contains("Jeux"));
        assertEquals("sombre", b.vault.getSettings().get("theme"));
    }

    /** Verrouillé avant d'avoir pu enregistrer : la version reçue est simplement reprise. */
    @Test
    void lockingAfterAFailedLocalSaveLosesNothing() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        a.passwords.addCategory("Jeux");
        a.save();
        syncAll(a);
        b.folder.full = true;
        b.sync();
        b.sync();
        b.lock();
        b.folder.full = false;
        b.unlock(PASSWORD);
        syncAll(b, a);
        assertEquals("v1", b.value(id));
        assertTrue(a.vault.getCategories().contains("Jeux"), "la catégorie reçue n'est pas retirée du serveur");
    }

    @Test
    void userSaveAfterAFailedOneIsEnough() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        syncAll(a);
        b.folder.full = true;
        assertCause(SyncState.ERROR, SyncCause.LOCAL_STORAGE, b.sync());
        b.folder.full = false;
        String own = b.add("Ici", "x");
        assertEquals("v1", Device.value(b.diskVault(), id));
        syncAll(b, a);
        assertEquals("x", a.value(own));
    }

    @Test
    void changeTheUserCouldNotSaveIsNotUploadedFirst() throws Exception {
        String id = sharedEntry("v0");
        byte[] remote = server.vault();
        b.folder.full = true;
        assertThrows(IOException.class, () -> b.edit(id, "v1"));
        assertCause(SyncState.ERROR, SyncCause.LOCAL_STORAGE, b.sync());
        assertSame(remote, server.vault());
        b.folder.full = false;
        syncAll(b, a);
        assertEquals("v1", Device.value(b.diskVault(), id));
        assertEquals("v1", a.value(id));
    }

    // --- Copies de secours ---

    @Test
    void localVaultIsBackedUpBeforeBeingChanged() throws Exception {
        String id = sharedEntry("v0");
        int before = b.state.listBackups().size();
        a.edit(id, "v1");
        syncAll(a, b);
        List<String> backups = b.state.listBackups();
        assertEquals(before + 1, backups.size());
        Vault saved = b.manager.getCipher().decrypt(
            b.privateStore.read(backups.get(backups.size() - 1)), b.session);
        assertEquals("v0", Device.value(saved, id));
        assertEquals("v1", b.value(id));

        for (int i = 0; i < 12; i++) {
            a.edit(id, "suite" + i);
            b.clock += 1000;
            syncAll(a, b);
        }
        assertEquals(SyncStateStore.MAX_BACKUPS, b.state.listBackups().size());
    }

    @Test
    void noMergeWithoutBackup() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        syncAll(a);
        b.privateStore.full = true;
        assertCause(SyncState.ERROR, SyncCause.LOCAL_STORAGE, b.sync());
        assertEquals("v0", b.value(id));
        b.privateStore.full = false;
        syncAll(b);
        assertEquals("v1", b.value(id));
    }

    @Test
    void nothingIsUploadedWhenTheLocalSaveFails() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        syncAll(a);
        String own = b.add("Ici", "x");
        byte[] before = server.vault();
        b.folder.full = true;
        assertCause(SyncState.ERROR, SyncCause.LOCAL_STORAGE, b.sync());
        assertSame(before, server.vault());
        b.folder.full = false;
        syncAll(b, a);
        assertEquals("v1", b.value(id));
        assertEquals("x", a.value(own));
    }

    // --- Pannes et courses ---

    /** Coupe la liaison à la n-ième opération, avant ou après son effet, puis pour toutes les suivantes. */
    private static final class CutAt implements Hook {
        private final int at;
        private final boolean afterEffect;
        private int count;

        CutAt(int at, boolean afterEffect) {
            this.at = at;
            this.afterEffect = afterEffect;
        }

        boolean reached() { return count > at; }

        @Override public void before(String op, String name) throws IOException {
            if (count > at || (count == at && !afterEffect)) {
                count = at + 1;
                throw new RemoteException(Kind.OFFLINE, "coupure");
            }
        }
        @Override public void after(String op, String name) throws IOException {
            if (count++ == at) throw new RemoteException(Kind.OFFLINE, "coupure");
        }
    }

    @Test
    void cutAtEveryStepIsRecoveredWithoutLossOrFalseConflict() throws Exception {
        int steps = 0;
        for (boolean afterEffect : new boolean[] {false, true}) {
            for (int at = 0; ; at++) {
                server.files.clear();
                Device x = reopened(a);
                Device y = reopened(b);
                String fromX = x.add("X", "x0");
                String fromY = x.add("Y", "y0");
                syncAll(x, y);
                y.edit(fromY, "y1");
                syncAll(y);
                x.edit(fromX, "x1");

                CutAt cut = new CutAt(at, afterEffect);
                x.hook = cut;
                SyncReport report = x.sync();
                x.hook = new Hook() {};
                if (!cut.reached()) break;
                steps++;
                assertTrue(report.getState() == SyncState.OFFLINE || report.isSynchronized(), report.toString());

                // L'utilisateur continue pendant la coupure.
                x.edit(fromX, "x2");
                server.clock += RemoteVaultWriter.LOCK_TTL_MILLIS;
                syncAll(x, y);
                for (Device d : new Device[] {x, y}) {
                    assertEquals("x2", d.value(fromX), "étape " + at);
                    assertEquals("y1", d.value(fromY), "étape " + at);
                }
                assertEquals(List.of(FILE), List.copyOf(server.files.keySet()), "étape " + at);
            }
        }
        assertTrue(steps > 20, "trop peu d'étapes parcourues : " + steps);
    }

    @Test
    void editingAJustReceivedVersionAfterACutIsNotAConflict() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        syncAll(a);
        b.add("À envoyer", "x");
        b.hook = new Hook() {
            @Override public void before(String op, String name) throws IOException {
                if (op.equals("mkdir")) throw new RemoteException(Kind.OFFLINE, "coupure");
            }
        };
        assertState(SyncState.OFFLINE, b.sync());
        assertEquals("v1", b.value(id), "reçue malgré la coupure");
        b.edit(id, "v2");
        b.hook = new Hook() {};
        syncAll(b, a);
        assertEquals("v2", a.value(id));
    }

    /** Repart d'un état de synchro vierge en gardant la session (PBKDF2 est lent). */
    private Device reopened(Device d) throws Exception {
        d.privateStore.files.clear();
        d.vault.getEntriesMutable().clear();
        d.save();
        return d;
    }

    @Test
    void remoteChangedDuringUploadIsMergedAgain() throws Exception {
        String id = sharedEntry("v0");
        String other = b.add("B", "b0");
        syncAll(b, a);
        a.edit(id, "de-a");
        b.edit(other, "de-b");
        AtomicInteger uploads = new AtomicInteger();
        a.hook = new Hook() {
            @Override public void after(String op, String name) {
                // Un client v1.6.4 ignore le verrou et écrit par-dessus.
                if (op.equals("write") && name.contains(".tmp-") && uploads.getAndIncrement() == 0) {
                    server.put(FILE, uncheckedRead(b));
                }
            }
        };
        syncAll(a);
        assertEquals(2, uploads.get());
        assertEquals("de-a", Device.value(a.remoteVault(), id));
        assertEquals("de-b", Device.value(a.remoteVault(), other));
        assertEquals("de-b", a.value(other));
    }

    private static byte[] uncheckedRead(Device d) {
        try {
            return d.folder.read(FILE);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void endlessRaceStopsAfterABoundedNumberOfRounds() throws Exception {
        sharedEntry("v0");
        a.add("A", "x");
        AtomicInteger uploads = new AtomicInteger();
        a.hook = new Hook() {
            @Override public void after(String op, String name) throws IOException {
                if (op.equals("write") && name.contains(".tmp-")) {
                    uploads.incrementAndGet();
                    try {
                        b.save(); // autre nonce, donc autre fichier
                    } catch (Exception e) {
                        throw new AssertionError(e);
                    }
                    server.put(FILE, uncheckedRead(b));
                }
            }
        };
        assertCause(SyncState.PENDING, SyncCause.CONTENTION, a.sync());
        assertEquals(SyncEngine.MAX_ROUNDS, uploads.get());
    }

    @Test
    void lockHeldByAnotherDeviceDelaysTheUpload() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        byte[] before = server.vault();
        server.mkdir(FILE + ".lock");
        server.put(FILE + ".lock/autre", new byte[] {1});
        server.clock += RemoteVaultWriter.LOCK_TTL_MILLIS - 1;

        assertCause(SyncState.PENDING, SyncCause.LOCKED_BY_OTHER, a.sync());
        assertSame(before, server.vault());
        assertTrue(server.files.containsKey(FILE + ".lock/autre"));

        // Un envoi en cours prouve que le propriétaire est vivant.
        server.put(FILE + ".tmp-autre", new byte[] {1});
        server.clock += RemoteVaultWriter.LOCK_TTL_MILLIS - 1;
        assertCause(SyncState.PENDING, SyncCause.LOCKED_BY_OTHER, a.sync());

        server.clock += 1;
        syncAll(a);
        assertEquals("v1", Device.value(a.remoteVault(), id));
        assertEquals(List.of(FILE), List.copyOf(server.files.keySet()));
    }

    @Test
    void ownerWhoseLockWasBrokenDoesNotWrite() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        byte[] before = server.vault();
        a.hook = new Hook() {
            @Override public void after(String op, String name) {
                if (op.equals("read") && name.contains(".tmp-")) {
                    server.files.keySet().removeIf(n -> n.startsWith(FILE + ".lock"));
                    server.mkdir(FILE + ".lock");
                    server.put(FILE + ".lock/autre", new byte[] {1});
                }
            }
        };
        assertCause(SyncState.PENDING, SyncCause.LOCKED_BY_OTHER, a.sync());
        assertSame(before, server.vault());
        assertTrue(server.files.containsKey(FILE + ".lock/autre"), "le verrou de l'autre reste");
    }

    @Test
    void twoDevicesInTheSameLockBothStepBack() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        byte[] before = server.vault();
        a.hook = new Hook() {
            @Override public void before(String op, String name) {
                if (op.equals("write") && name.startsWith(FILE + ".lock/")) {
                    server.put(FILE + ".lock/autre", new byte[] {1});
                }
            }
        };
        assertCause(SyncState.PENDING, SyncCause.LOCKED_BY_OTHER, a.sync());
        assertSame(before, server.vault());
    }

    @Test
    void publishedCopyIsNotDeletedAgain() throws Exception {
        List<String> deleted = new java.util.ArrayList<>();
        sharedEntry("v0");
        a.add("A", "x");
        a.hook = new Hook() {
            @Override public void before(String op, String name) {
                if (op.equals("delete")) deleted.add(name);
            }
        };
        syncAll(a);
        assertTrue(deleted.stream().noneMatch(name -> name.contains(".tmp-")), deleted.toString());
    }

    @Test
    void corruptedUploadIsNotPublished() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        byte[] before = server.vault();
        a.hook = new Hook() {
            @Override public void after(String op, String name) {
                if (op.equals("write") && name.contains(".tmp-")) server.put(name, new byte[] {1, 2, 3});
            }
        };
        assertState(SyncState.OFFLINE, a.sync());
        assertSame(before, server.vault());
    }

    @Test
    void changesMadeDuringTheSyncAreKept() throws Exception {
        String id = sharedEntry("v0");
        String other = a.add("Autre", "w0");
        syncAll(a, b);
        a.edit(id, "de-a");
        syncAll(a);
        b.edit(other, "envoyé");
        b.hook = new Hook() {
            private int reads;
            @Override public void after(String op, String name) throws IOException {
                try {
                    if (op.equals("read") && name.equals(FILE) && reads++ == 0) b.edit(other, "pendant-lecture");
                    if (op.equals("replace")) b.edit(id, "pendant-envoi");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        };
        syncAll(b);
        assertEquals("pendant-envoi", b.value(id));
        assertEquals("pendant-lecture", b.value(other));
        b.hook = new Hook() {};
        syncAll(b, a);
        assertEquals("pendant-envoi", a.value(id));
        assertEquals("pendant-lecture", a.value(other));
    }

    @Test
    void lockingAtAnyStepNeverDamagesAnything() throws Exception {
        String id = sharedEntry("v0");
        String own = b.add("À b", "b0");
        syncAll(b, a);
        int steps = 0;
        for (int at = 0; ; at++) {
            a.edit(id, "a" + at);
            syncAll(a);
            b.edit(own, "b" + at);
            int target = at;
            AtomicInteger count = new AtomicInteger();
            Device device = b;
            b.hook = new Hook() {
                @Override public void before(String op, String name) {
                    if (count.getAndIncrement() == target) device.lock();
                }
            };
            SyncReport report = b.sync();
            b.hook = new Hook() {};
            if (count.get() <= at) break;
            steps++;
            assertFalse(report.getState() == SyncState.ERROR, report.toString());
            b.unlock(PASSWORD);
            assertEquals("b" + at, b.value(own), "étape " + at);
            server.clock += RemoteVaultWriter.LOCK_TTL_MILLIS;
            syncAll(b, a);
            assertEquals("a" + at, b.value(id));
            assertEquals("b" + at, a.value(own));
        }
        assertTrue(steps > 10, "trop peu d'étapes parcourues : " + steps);
    }

    /** Dès que close() a rendu la main, l'écran peut effacer le coffre : plus rien n'y touche. */
    @Test
    void nothingLocalChangesAfterClose() throws Exception {
        String id = sharedEntry("v0");
        String own = b.add("À b", "b0");
        syncAll(b, a);
        for (int at = 0; ; at++) {
            a.edit(id, "a" + at);
            syncAll(a);
            b.edit(own, "b" + at);
            int target = at;
            AtomicInteger count = new AtomicInteger();
            java.util.Map<String, byte[]> atClose = new java.util.TreeMap<>();
            String[] live = new String[1];
            b.hook = new Hook() {
                @Override public void before(String op, String name) {
                    if (count.getAndIncrement() != target) return;
                    b.engine.close();
                    atClose.putAll(b.privateStore.files);
                    atClose.putAll(b.folder.files);
                    live[0] = b.value(id) + b.value(own);
                }
            };
            SyncReport report = b.sync();
            b.hook = new Hook() {};
            if (count.get() <= at) break;
            java.util.Map<String, byte[]> after = new java.util.TreeMap<>(b.privateStore.files);
            after.putAll(b.folder.files);
            assertEquals(atClose, after, "étape " + at);
            assertEquals(live[0], b.value(id) + b.value(own), "étape " + at);
            assertFalse(report.getState() == SyncState.ERROR, report.toString());
            b.unlock(PASSWORD);
            server.clock += RemoteVaultWriter.LOCK_TTL_MILLIS;
            syncAll(b, a);
        }
    }

    @Test
    void vaultIsOnlyTouchedOnItsThreadAndNeverDuringNetwork() throws Exception {
        String id = sharedEntry("v0");
        a.edit(id, "v1");
        syncAll(a);
        AtomicInteger depth = new AtomicInteger();
        AtomicInteger calls = new AtomicInteger();
        b.vaultThread = action -> {
            calls.incrementAndGet();
            depth.incrementAndGet();
            try {
                action.run();
            } finally {
                depth.decrementAndGet();
            }
        };
        b.hook = new Hook() {
            @Override public void before(String op, String name) {
                assertFalse(Thread.holdsLock(b.vault), op);
                assertEquals(0, depth.get(), op);
            }
        };
        int refreshes = b.refreshes;
        b.add("B", "x");
        syncAll(b);
        assertTrue(calls.get() >= 2);
        assertEquals(refreshes + 1, b.refreshes);
        syncAll(b);
        assertEquals(refreshes + 1, b.refreshes, "pas de rafraîchissement sans changement");
    }

    // --- Refus d'authentification ---

    @Test
    void refusedKeyStopsAutomaticAttemptsEvenAfterRestart() throws Exception {
        for (Kind kind : new Kind[] {Kind.AUTHENTICATION, Kind.HOST_KEY}) {
            SyncCause cause = kind == Kind.HOST_KEY ? SyncCause.HOST_KEY : SyncCause.AUTHENTICATION;
            a.hook = new Hook() {
                @Override public void before(String op, String name) throws IOException {
                    throw new RemoteException(kind, "refus");
                }
            };
            int before = server.connections;
            assertCause(SyncState.ERROR, cause, a.sync());
            assertCause(SyncState.ERROR, cause, a.sync());
            a.lock();
            a.unlock(PASSWORD);
            assertCause(SyncState.ERROR, cause, a.sync());
            assertEquals(before + 1, server.connections, "une seule connexion pour trois essais automatiques");

            assertCause(SyncState.ERROR, cause, a.engine.synchronize(SyncTrigger.MANUAL));
            assertEquals(before + 2, server.connections);

            a.hook = new Hook() {};
            a.engine.clearBlock();
            syncAll(a);
        }
    }

    @Test
    void successfulManualSyncLiftsTheBlock() throws Exception {
        a.state.writeBlock(SyncCause.AUTHENTICATION);
        assertState(SyncState.ERROR, a.sync());
        assertState(SyncState.UP_TO_DATE, a.engine.synchronize(SyncTrigger.MANUAL));
        syncAll(a);
    }

    /** Le serveur n'a rien vu : rien à suspendre. */
    @Test
    void missingVaultKeyIsReportedWithoutBlocking() throws Exception {
        a.hook = new Hook() {
            @Override public void before(String op, String name) throws IOException {
                if (op.equals("connect")) throw new RemoteException(Kind.KEY_MISSING, "absente");
            }
        };
        assertCause(SyncState.ERROR, SyncCause.KEY_MISSING, a.sync());
        assertNull(a.state.readBlock());
        a.hook = new Hook() {};
        syncAll(a);
    }

    @Test
    void networkFailureDoesNotBlock() throws Exception {
        a.hook = new CutAt(0, false);
        assertCause(SyncState.OFFLINE, SyncCause.NETWORK, a.sync());
        a.hook = new Hook() {};
        syncAll(a);
    }

    @ParameterizedTest
    @ValueSource(strings = {"aucune", "connect", "read", "write"})
    void connectionIsAlwaysClosed(String failingOp) throws Exception {
        a.add("Site", "x");
        a.hook = new Hook() {
            @Override public void before(String op, String name) throws IOException {
                if (op.equals(failingOp)) throw new RemoteException(Kind.OFFLINE, "coupure");
            }
        };
        assertEquals("aucune".equals(failingOp), a.sync().getState() == SyncState.UP_TO_DATE);
        assertEquals(1, server.connections);
        assertEquals(1, server.disconnections);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "../x", "a/../b", "a..b", "/abs", "a/b/c", "a\\b", "~x", ".cache", "a b"})
    void remoteNameNeverLeavesTheFolder(String name) {
        assertThrows(IllegalArgumentException.class, () -> RemoteVaultRepository.validateName(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {FILE, FILE + ".lock", FILE + ".lock/jeton-1"})
    void ordinaryRemoteNamesAreAccepted(String name) {
        assertDoesNotThrow(() -> RemoteVaultRepository.validateName(name));
    }

    @Test
    void noServerConfiguredIsDisabled() throws Exception {
        SyncEngine engine = new SyncEngine(a.vault, USER, a.session, a.manager, a.state,
            () -> null, VaultThread.DIRECT, () -> {}, () -> 0L);
        assertState(SyncState.DISABLED, engine.synchronize(SyncTrigger.AUTOMATIC));
    }

    @Test
    void duplicateIdentifiersDoNotLoseAnEntry() throws Exception {
        String id = sharedEntry("v0");
        PasswordEntry twin = (PasswordEntry) EntryType.PASSWORD.copy(a.entry(id));
        twin.setPassword("jumeau".toCharArray());
        a.vault.getEntriesMutable().add(twin);
        syncAll(a, b, a);
        for (Device d : new Device[] {a, b}) {
            assertEquals(2, d.vault.getEntries().size());
            assertTrue(d.vault.getEntries().stream().anyMatch(e -> "jumeau".equals(new String(e.getPassword()))));
        }
    }

    @Test
    void storedStateNeverContainsPlaintext() throws Exception {
        conflictingEntry();
        assertState(SyncState.CONFLICTS, b.sync());
        for (byte[] file : b.privateStore.files.values()) {
            String text = new String(file, StandardCharsets.UTF_8);
            assertFalse(text.contains("de-a") || text.contains("de-b") || text.contains("Partagé"));
        }
    }
}
