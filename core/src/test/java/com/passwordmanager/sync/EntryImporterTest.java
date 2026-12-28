package com.passwordmanager.sync;

import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Import d'un fichier .enc, commun aux deux clients. */
class EntryImporterTest {
    private static final String OLD = "2020-01-01T00:00:00Z";

    private Vault target;
    private Vault source;

    @BeforeEach
    void setUp() {
        target = new Vault("a");
        source = new Vault("b");
    }

    private static VaultItem item(EntryType type, String id, String secret) {
        char[] chars = secret.toCharArray();
        VaultItem item;
        switch (type) {
            case PASSWORD: item = new PasswordEntry("Titre", "u", chars, "", "", "", null); break;
            case APP:      item = new AppEntry("Titre", "u", chars, ""); break;
            default:       item = new SshKeyEntry("Titre", chars, "pub", "ED25519", "fp");
        }
        item.setId(id);
        item.setUpdatedAt(OLD);
        return item;
    }

    private static String secret(VaultItem item) {
        if (item instanceof PasswordEntry) return new String(((PasswordEntry) item).getPassword());
        if (item instanceof AppEntry) return new String(((AppEntry) item).getPin());
        return new String(((SshKeyEntry) item).getPrivateKey());
    }

    @ParameterizedTest
    @EnumSource(EntryType.class)
    void identicalEntryIsIgnored(EntryType type) {
        VaultItem present = item(type, "id", "s");
        type.put(target, present);
        type.put(source, item(type, "id", "s"));

        assertEquals(0, EntryImporter.importInto(target, source));
        assertSame(present, type.find(target, "id"));
        assertEquals(OLD, present.getUpdatedAt(), "rien à renvoyer aux autres appareils");
        assertEquals("s", secret(present));
    }

    @ParameterizedTest
    @EnumSource(EntryType.class)
    void differentVersionIsAddedBesideTheExistingOne(EntryType type) {
        type.put(target, item(type, "id", "ici"));
        type.put(source, item(type, "id", "ailleurs"));

        assertEquals(1, EntryImporter.importInto(target, source));
        List<VaultItem> items = type.list(target);
        assertEquals(List.of("ici", "ailleurs"), items.stream().map(EntryImporterTest::secret).collect(Collectors.toList()));
        assertEquals("id", items.get(0).getId());
        assertNotEquals("id", items.get(1).getId());
        assertEquals(OLD, items.get(0).getUpdatedAt());
        assertTrue(items.get(1).getUpdatedAt().compareTo(OLD) > 0);
    }

    @ParameterizedTest
    @EnumSource(EntryType.class)
    void newEntryTakesTodaysDate(EntryType type) {
        type.put(source, item(type, "id", "s"));

        assertEquals(1, EntryImporter.importInto(target, source));
        VaultItem added = type.find(target, "id");
        assertEquals("s", secret(added));
        assertTrue(added.getUpdatedAt().compareTo(OLD) > 0);
    }

    /** L'appelant efface la source dans tous les cas : ce qui a été importé ne doit pas partir avec. */
    @ParameterizedTest
    @EnumSource(EntryType.class)
    void sourceCanBeWipedAfterwards(EntryType type) {
        VaultItem mark = item(type, "supprimée", "t");
        mark.markDeleted();
        for (VaultItem item : new VaultItem[] {item(type, "a", "s"), mark, item(type, "b", "s")}) type.put(source, item);
        assertEquals(2, EntryImporter.importInto(target, source));
        source.wipe();
        assertEquals("s", secret(type.find(target, "a")));
        assertEquals("s", secret(type.find(target, "b")));
        assertEquals("Titre", type.find(target, "a").getTitle());
    }

    /** Verrouillé pendant le déchiffrement : rien ne doit rester dans un coffre déjà effacé. */
    @ParameterizedTest
    @EnumSource(EntryType.class)
    void nothingGoesIntoALockedVault(EntryType type) {
        type.put(source, item(type, "a", "s"));
        target.wipe();
        assertThrows(IllegalStateException.class, () -> EntryImporter.importInto(target, source));
        assertTrue(type.list(target).isEmpty());
    }

    @ParameterizedTest
    @EnumSource(EntryType.class)
    void deletionMarksAreNotImported(EntryType type) {
        type.put(target, item(type, "vivante", "s"));
        for (String id : new String[] {"vivante", "inconnue"}) {
            VaultItem mark = item(type, id, "s");
            mark.markDeleted();
            type.put(source, mark);
        }

        assertEquals(0, EntryImporter.importInto(target, source));
        assertEquals(1, type.list(target).size());
        assertFalse(type.find(target, "vivante").isDeleted());
    }

    /** L'entrée restaurée doit l'emporter sur sa marque de suppression, même datée du futur. */
    @ParameterizedTest
    @EnumSource(EntryType.class)
    void entryDeletedHereIsRestored(EntryType type) {
        VaultItem mark = item(type, "id", "s");
        mark.markDeleted();
        mark.setDeletedAt("2099-01-01T00:00:00Z");
        type.put(target, mark);
        type.put(source, item(type, "id", "s"));

        assertEquals(1, EntryImporter.importInto(target, source));
        assertEquals(1, type.list(target).size());
        VaultItem restored = type.find(target, "id");
        assertFalse(restored.isDeleted());
        assertEquals("s", secret(restored));
        assertEquals("2099-01-01T00:00:00Z", restored.getUpdatedAt());
    }
}
