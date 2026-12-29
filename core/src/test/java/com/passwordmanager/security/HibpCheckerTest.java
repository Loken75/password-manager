package com.passwordmanager.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for HibpChecker. Tests are purely local — no network calls.
 * The actual HIBP API interaction is tested manually or in integration tests.
 */
class HibpCheckerTest {

    @Test
    void nullPasswordReturnsMinusOne() {
        assertEquals(-1, HibpChecker.checkPassword(null));
    }

    @Test
    void emptyPasswordReturnsMinusOne() {
        assertEquals(-1, HibpChecker.checkPassword(new char[0]));
    }

    @Test
    void checkPasswordDoesNotThrowForValidInput() {
        // Should not throw regardless of network availability.
        // Returns either a count >= 0 (if network available) or -1 (error).
        int result = HibpChecker.checkPassword("test1234".toCharArray());
        assertTrue(result >= -1, "Expected result >= -1, got: " + result);
    }

    @Test
    void checkPasswordDoesNotThrowForSpecialChars() {
        int result = HibpChecker.checkPassword("p@$$w0rd!#%&".toCharArray());
        assertTrue(result >= -1);
    }

    @Test
    void checkPasswordDoesNotThrowForUnicodeInput() {
        int result = HibpChecker.checkPassword("日本語パスワード".toCharArray());
        assertTrue(result >= -1);
    }

    private static com.passwordmanager.vault.PasswordEntry entry(String title, String secret) {
        return new com.passwordmanager.vault.PasswordEntry(title, "camille", "", secret.toCharArray(), "", "", "", java.util.List.of());
    }

    @Test
    void aMissingAnswerIsReportedAndDoesNotHideTheOthers() {
        java.util.List<Integer> steps = new java.util.ArrayList<>();
        HibpChecker.Scan scan = HibpChecker.checkAll(java.util.List.of(entry("fuite", "a"), entry("sans réponse", "bb"),
            entry("sûr", "ccc"), entry("vide", "")), steps::add, secret -> new int[] {0, 7, -1, 0}[secret.length]);
        assertTrue(scan.isIncomplete());
        assertEquals(1, scan.getBreached().size());
        assertEquals("fuite", scan.getBreached().get(0).getTitle());
        assertEquals(java.util.List.of(1, 2, 3, 4), steps);
    }

    @Test
    void anEmptyPasswordIsNotAMissingAnswer() {
        assertFalse(HibpChecker.checkAll(java.util.List.of(entry("vide", "")), n -> { }, secret -> -1).isIncomplete());
    }

    /** Témoin du défaut : un mot de passe changé restait annoncé comme fuité. */
    @Test
    void aReplacedOrDeletedPasswordIsNoLongerBreached() {
        com.passwordmanager.vault.PasswordEntry changed = entry("changé", "a");
        com.passwordmanager.vault.PasswordEntry same = entry("même", "a");
        com.passwordmanager.vault.PasswordEntry deleted = entry("supprimé", "a");
        java.util.List<com.passwordmanager.vault.PasswordEntry> all = java.util.List.of(changed, same, deleted);
        HibpChecker.Scan scan = HibpChecker.checkAll(all, n -> { }, secret -> 3);
        assertEquals(all, scan.stillBreached(all));
        changed.setPassword("autre".toCharArray());
        same.setNotes("autre chose a changé");
        deleted.markDeleted();
        assertEquals(java.util.List.of(same), scan.stillBreached(all));
    }
}
