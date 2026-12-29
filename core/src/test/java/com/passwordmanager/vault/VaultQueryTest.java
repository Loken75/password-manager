package com.passwordmanager.vault;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength;
import com.passwordmanager.sync.EntryType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class VaultQueryTest {
    private Vault vault;

    @BeforeEach
    void setUp() {
        vault = new Vault("test");
        password("Énergie", "C-55", "", "abc", "Maison", "2026-01-10");
        password("banque", "", "camille@example.com", "Vx4#pluie_Noire81!Long", "Banque", "2026-03-01")
            .setFavorite(true);
        password("Zéphyr", "camille", "", "Tr0ub4dour&3xpl0it!Zq", "Travail", "2026-02-01");
        AppEntry app = new AppEntry("Alarme", "entrée", "7351".toCharArray(), "");
        app.setUpdatedAt("2025-01-01T00:00:00Z");
        vault.addAppEntry(app);
        SshKeyEntry key = new SshKeyEntry("Bureau", "privé-secret".toCharArray(), "ssh-ed25519 AAAA", "ED25519", "SHA256:x");
        key.setUpdatedAt("2024-01-01T00:00:00Z");
        vault.addSshKeyEntry(key);
        password("Supprimée", "camille", "", "abc", "Maison", "2026-01-01").markDeleted();
    }

    private PasswordEntry password(String title, String username, String email, String secret, String category, String day) {
        PasswordEntry entry = new PasswordEntry(title, username, email, secret.toCharArray(), "", "", category, List.of("étiquette"));
        entry.setCreatedAt(day + "T12:00:00Z");
        entry.setUpdatedAt(day + "T12:00:00Z");
        vault.addEntry(entry);
        entry.setUpdatedAt(day + "T12:00:00Z");
        return entry;
    }

    private List<String> titles(VaultQuery query) {
        return query.run(vault).stream().map(VaultItem::getTitle).collect(Collectors.toList());
    }

    @Test
    void allTypesTogetherFavoritesFirstAccentsIgnored() {
        assertEquals(List.of("banque", "Alarme", "Bureau", "Énergie", "Zéphyr"), titles(new VaultQuery()));
        assertEquals(List.of("Alarme", "banque", "Bureau", "Énergie", "Zéphyr"),
            titles(new VaultQuery().favoritesFirst(false)));
        assertEquals(List.of("banque", "Zéphyr", "Énergie", "Bureau", "Alarme"),
            titles(new VaultQuery().sort(SortField.TITLE, true)));
    }

    @Test
    void searchCoversEveryTypeButNeverSecrets() {
        assertEquals(List.of("Énergie"), titles(new VaultQuery().text(" ENERGIE ")));
        assertEquals(List.of("banque", "Zéphyr"), titles(new VaultQuery().text("camille")));
        assertEquals(List.of("Alarme"), titles(new VaultQuery().text("entree")));
        assertEquals(List.of("Bureau"), titles(new VaultQuery().text("ed25519")));
        assertEquals(3, titles(new VaultQuery().text("etiquette")).size());
        for (String secret : List.of("7351", "privé-secret", "Tr0ub4dour")) {
            assertEquals(List.of(), titles(new VaultQuery().text(secret)));
        }
    }

    @Test
    void filtersAddUp() {
        assertEquals(List.of("Alarme", "Bureau"),
            titles(new VaultQuery().types(List.of(EntryType.APP, EntryType.SSH_KEY))));
        assertEquals(5, titles(new VaultQuery().types(List.of())).size());
        assertEquals(List.of("banque"), titles(new VaultQuery().favoritesOnly(true)));
        assertEquals(List.of("Énergie"), titles(new VaultQuery().categories(List.of("Maison"))));
        assertEquals(List.of("Énergie"), titles(new VaultQuery().strengths(List.of(Strength.WEAK))));
        assertEquals(List.of("banque"), titles(new VaultQuery().modifiedSince(LocalDate.of(2026, 2, 2))));
        assertEquals(List.of("Zéphyr"), titles(new VaultQuery().createdOn(LocalDate.of(2026, 2, 1))));
        assertEquals(List.of(), titles(new VaultQuery().categories(List.of("Maison")).favoritesOnly(true)));
    }

    @Test
    void datesGoFromTheMostRecent() {
        VaultQuery query = new VaultQuery().favoritesFirst(false).sort(SortField.DATE, false);
        assertEquals(List.of("banque", "Zéphyr", "Énergie", "Alarme", "Bureau"), titles(query));
        assertEquals("Énergie", titles(new VaultQuery().favoritesFirst(false).sort(SortField.STRENGTH, false)).get(0));
    }

    @Test
    void theEmailReplacesAnEmptyUsername() {
        assertEquals(List.of("camille@example.com", "entrée", "ED25519", "C-55", "camille"),
            new VaultQuery().run(vault).stream().map(VaultItem::getSubtitle).collect(Collectors.toList()));
    }

    /** Témoin du défaut : le filtre lisait le jour en UTC, l'écran montre celui de l'appareil. */
    @Test
    void aDateFilterUsesTheDayShownOnScreen() {
        java.util.TimeZone before = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Paris"));
            password("Nuit", "", "", "abc", "Maison", "2026-07-01").setCreatedAt("2026-07-09T22:30:00Z");
            assertEquals(List.of("Nuit"), titles(new VaultQuery().createdOn(LocalDate.of(2026, 7, 10))));
            assertEquals(List.of(), titles(new VaultQuery().createdOn(LocalDate.of(2026, 7, 9))));
        } finally {
            java.util.TimeZone.setDefault(before);
        }
    }
}
