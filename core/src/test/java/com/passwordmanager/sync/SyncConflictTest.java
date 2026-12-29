package com.passwordmanager.sync;

import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.VaultItem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Ce que l'écran doit montrer d'un conflit, commun au PC et à Android. */
class SyncConflictTest {

    private static List<EntryField> differing(VaultItem local, VaultItem remote) {
        return new SyncConflict(EntryType.of(local), local, remote).getDifferingFields();
    }

    private static PasswordEntry password(String secret, String notes) {
        return new PasswordEntry("Banque", "u", secret.toCharArray(), "", notes, "", null);
    }

    private static SshKeyEntry key(String secret, String publicKey) {
        return new SshKeyEntry("PC", secret.toCharArray(), publicKey, "ED25519", "f");
    }

    @Test
    void onlyDifferingFieldsAreShown() {
        PasswordEntry other = password("s", "b");
        assertEquals(List.of(EntryField.NOTES), differing(password("s", "a"), other));
        other.setPassword("autre".toCharArray());
        other.setFavorite(true);
        assertEquals(List.of(EntryField.PASSWORD, EntryField.NOTES, EntryField.FAVORITE),
            differing(password("s", "a"), other));
        assertEquals(List.of(EntryField.PIN), differing(
            new AppEntry("T", "u", "12".toCharArray(), ""), new AppEntry("T", "u", "34".toCharArray(), "")));
    }

    @Test
    void aConflictOnThePublicKeyAloneIsVisible() {
        assertEquals(List.of(EntryField.PUBLIC_KEY), differing(key("a", "pub1"), key("a", "pub2")));
        assertEquals(List.of(EntryField.PRIVATE_KEY), differing(key("a", "pub"), key("b", "pub")));
    }

    /** Un champ oublié dans la liste donnerait un conflit sans différence visible, ou une perte silencieuse. */
    @Test
    void everyFieldCountsForEveryType() {
        for (EntryType type : EntryType.values()) {
            for (EntryField field : type.getFields()) {
                VaultItem before = sample(type);
                VaultItem after = type.copy(before);
                assertTrue(type.sameContent(before, after));
                change(after, field);
                assertFalse(type.sameContent(before, after), type + "/" + field);
                assertEquals(List.of(field), differing(before, after));
            }
        }
    }

    @Test
    void againstADeletionTheRemainingVersionIsShown() {
        SshKeyEntry deleted = key("a", "pub");
        deleted.wipe();
        deleted.markDeleted();
        SshKeyEntry kept = key("a", "pub");
        assertEquals(List.of(EntryField.TITLE, EntryField.KEY_TYPE, EntryField.FINGERPRINT,
            EntryField.PUBLIC_KEY, EntryField.PRIVATE_KEY), differing(deleted, kept));
        assertEquals(differing(deleted, kept), differing(kept, deleted));
    }

    private static VaultItem sample(EntryType type) {
        switch (type) {
            case PASSWORD: return password("s", "n");
            case APP:      return new AppEntry("T", "u", "12".toCharArray(), "");
            default:       return key("a", "pub");
        }
    }

    private static void change(VaultItem item, EntryField field) {
        String value = "autre";
        switch (field) {
            case TITLE:       item.setTitle(value); break;
            case NOTES:       item.setNotes(value); break;
            case FAVORITE:    item.setFavorite(true); break;
            case USERNAME:
                if (item instanceof PasswordEntry) ((PasswordEntry) item).setUsername(value);
                else ((AppEntry) item).setUsername(value);
                break;
            case EMAIL:       ((PasswordEntry) item).setEmail(value); break;
            case PASSWORD:    ((PasswordEntry) item).setPassword(value.toCharArray()); break;
            case URL:         ((PasswordEntry) item).setUrl(value); break;
            case CATEGORY:    ((PasswordEntry) item).setCategory(value); break;
            case TAGS:        ((PasswordEntry) item).setTags(List.of(value)); break;
            case PIN:         ((AppEntry) item).setPin(value.toCharArray()); break;
            case KEY_TYPE:    ((SshKeyEntry) item).setKeyType(value); break;
            case FINGERPRINT: ((SshKeyEntry) item).setFingerprint(value); break;
            case PUBLIC_KEY:  ((SshKeyEntry) item).setPublicKey(value); break;
            default:          ((SshKeyEntry) item).setPrivateKey(value.toCharArray());
        }
    }

    @Test
    void theSameChoiceForAllAnnouncesItsDeletions() {
        PasswordEntry deletedHere = password("s", "");
        deletedHere.markDeleted();
        PasswordEntry deletedThere = password("s", "");
        deletedThere.markDeleted();
        List<SyncConflict> conflicts = List.of(
            new SyncConflict(EntryType.PASSWORD, password("a", ""), password("b", "")),
            new SyncConflict(EntryType.PASSWORD, deletedHere, password("b", "")),
            new SyncConflict(EntryType.PASSWORD, password("a", ""), deletedThere),
            new SyncConflict(EntryType.PASSWORD, password("c", ""), deletedThere));

        Map<SyncConflict, ConflictStrategy> choices = SyncConflict.chooseAll(conflicts, ConflictStrategy.KEEP_LOCAL);
        assertEquals(conflicts, List.copyOf(choices.keySet()));
        assertEquals(1, SyncConflict.countDeletions(choices));
        assertEquals(2, SyncConflict.countDeletions(SyncConflict.chooseAll(conflicts, ConflictStrategy.KEEP_REMOTE)));

        choices.put(conflicts.get(1), ConflictStrategy.KEEP_REMOTE); // chacun reste modifiable
        assertEquals(0, SyncConflict.countDeletions(choices));
        assertEquals(0, SyncConflict.countDeletions(SyncConflict.chooseAll(conflicts, ConflictStrategy.KEEP_BOTH)));
    }
}
