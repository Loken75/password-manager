package com.passwordmanager.sync;

import com.passwordmanager.sync.RemoteException.Kind;
import com.passwordmanager.sync.SyncBench.Device;
import com.passwordmanager.sync.SyncBench.Hook;
import com.passwordmanager.sync.SyncBench.MemoryServer;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.VaultItem;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Trois appareils, des actions et des pannes tirées au hasard (graine fixe), puis réseau rétabli.
 * Vérifie que tous finissent identiques et qu'aucune valeur n'a disparu sans que quelqu'un l'ait
 * remplacée en la voyant, ou écartée en tranchant un conflit.
 */
class SyncConvergenceTest {

    private static byte[] vaultFile;
    private static int totalConflicts;

    /** Valeurs que quelqu'un a sciemment remplacées ou écartées. */
    private final Set<String> discarded = new HashSet<>();
    private final Map<String, Set<String>> written = new HashMap<>();
    private int counter;

    @BeforeAll
    static void createVault() throws Exception {
        vaultFile = SyncBench.newVaultFile(SyncBench.PASSWORD);
    }

    @AfterAll
    static void scenariosProducedConflicts() {
        assertTrue(totalConflicts > 20, "scénarios trop calmes : " + totalConflicts + " conflits");
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30})
    void devicesConvergeWithoutSilentLoss(long seed) throws Exception {
        Random random = new Random(seed);
        MemoryServer server = new MemoryServer();
        List<Device> devices = new ArrayList<>();
        for (int i = 0; i < 3; i++) devices.add(new Device(server, vaultFile));
        // Premier envoi commun, comme à la mise en service.
        for (Device d : devices) d.sync();

        int conflictsSeen = 0;
        for (int step = 0; step < 120; step++) {
            Device d = devices.get(random.nextInt(devices.size()));
            switch (random.nextInt(10)) {
                case 0: case 1:
                    create(d);
                    break;
                case 2: case 3: case 4:
                    editOrDelete(d, random);
                    break;
                case 5:
                    d.lock();
                    d.unlock(SyncBench.PASSWORD);
                    break;
                case 6:
                    conflictsSeen += resolveAll(d, random);
                    break;
                default:
                    d.hook = randomFailure(server, random);
                    SyncReport report = d.sync();
                    assertNotEquals(SyncState.ERROR, report.getState(), report.toString());
                    d.hook = new Hook() {};
            }
        }

        // Réseau rétabli : quelques passages suffisent, l'utilisateur répondant aux questions.
        for (int pass = 0; pass < 6; pass++) {
            server.clock += RemoteVaultWriter.LOCK_TTL_MILLIS;
            for (Device d : devices) {
                d.sync();
                conflictsSeen += resolveAll(d, random);
                d.sync();
            }
        }
        for (Device d : devices) assertEquals(SyncState.UP_TO_DATE, d.sync().getState());

        for (Map.Entry<String, Set<String>> entry : written.entrySet()) {
            String id = entry.getKey();
            String value = devices.get(0).value(id);
            for (Device d : devices) {
                assertEquals(value, d.value(id));
                assertEquals(value, Device.value(d.diskVault(), id));
            }
            assertFalse(discarded.contains(value), "une valeur remplacée est revenue : " + value);
            for (String v : entry.getValue()) {
                assertTrue(v.equals(value) || discarded.contains(v), "perdue sans question : " + v);
            }
        }
        assertEquals(1, server.files.size(), server.files.keySet().toString());
        totalConflicts += conflictsSeen;
    }

    private void create(Device d) throws Exception {
        String value = "v" + counter++;
        String id = d.add("Entrée", value);
        written.computeIfAbsent(id, k -> new HashSet<>()).add(value);
    }

    private void editOrDelete(Device d, Random random) throws Exception {
        List<PasswordEntry> alive = d.passwords.getActiveList();
        if (alive.isEmpty()) return;
        String id = alive.get(random.nextInt(alive.size())).getId();
        discarded.add(d.value(id));
        if (random.nextInt(4) == 0) {
            d.delete(id);
        } else {
            String value = "v" + counter++;
            d.edit(id, value);
            written.get(id).add(value);
        }
    }

    private int resolveAll(Device d, Random random) throws Exception {
        List<SyncConflict> conflicts = d.engine.getConflicts();
        for (SyncConflict c : conflicts) {
            boolean keepLocal = random.nextBoolean();
            VaultItem loser = keepLocal ? c.getRemote() : c.getLocal();
            if (!loser.isDeleted()) discarded.add(new String(((PasswordEntry) loser).getPassword()));
            assertTrue(d.engine.resolve(c, keepLocal ? ConflictStrategy.KEEP_LOCAL : ConflictStrategy.KEEP_REMOTE));
        }
        return conflicts.size();
    }

    /** Une fois sur deux, coupe la liaison à une étape quelconque, avant ou après son effet. */
    private static Hook randomFailure(MemoryServer server, Random random) {
        if (random.nextBoolean()) return new Hook() {};
        int at = random.nextInt(18);
        boolean afterEffect = random.nextBoolean();
        if (random.nextInt(3) == 0) server.clock += RemoteVaultWriter.LOCK_TTL_MILLIS;
        return new Hook() {
            private int count;
            private void cut(boolean now) throws IOException {
                if (count > at || (count == at && now)) {
                    count = at + 1;
                    throw new RemoteException(Kind.OFFLINE, "coupure");
                }
            }
            @Override public void before(String op, String name) throws IOException { cut(!afterEffect); }
            @Override public void after(String op, String name) throws IOException {
                cut(true);
                count++;
            }
        };
    }
}
