package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.security.AuditReport;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class AuditReportTest {
    private final LanguageManager lang = LanguageManager.getInstance();
    private final Vault vault = new Vault("camille", List.of());
    private final VaultService service = new VaultService(vault);

    private PasswordEntry add(String title, String secret, String url) {
        PasswordEntry entry = new PasswordEntry(title, "camille", "", secret.toCharArray(), url, "", "", List.of());
        service.addEntry(entry);
        return entry;
    }

    private static List<String> titles(List<PasswordEntry> entries) {
        return entries.stream().map(PasswordEntry::getTitle).sorted().collect(Collectors.toList());
    }

    @Test
    void anEntryWithSeveralProblemsCountsOnce() {
        add("Atelier", "fjord-Lampe8!-cuivre", "https://a.example");
        add("Banque", "1234", "");
        add("Forum", "1234", "");
        PasswordEntry old = add("Vélo", "Bobine!Rouge-55kZ", "https://v.example");
        old.setUpdatedAt("2020-01-01T00:00:00Z");
        AuditReport report = new AuditReport(vault, service, LocalDate.now());
        assertEquals(List.of("Banque", "Forum"), titles(report.weak));
        assertEquals(List.of("Banque", "Forum"), titles(report.reused));
        assertEquals(List.of("Vélo"), titles(report.old));
        assertEquals(List.of("Atelier", "Vélo"), titles(report.strong));
        assertEquals(3, report.toFix);
        assertEquals(2, report.withoutUrl);
    }

    @Test
    void anEmptyVaultHasNothingToFix() {
        AuditReport report = new AuditReport(vault, service, LocalDate.now());
        assertEquals(0, report.toFix);
        assertTrue(report.score >= 0 && report.score <= 100);
    }

    @Test
    void aReportedPasswordOpensInTheVault() {
        PasswordEntry weak = add("Banque", "1234", "");
        String[] opened = new String[1];
        AuditPage page = new AuditPage(service, new Favicons(null, false), id -> opened[0] = id);
        page.refresh();
        assertTrue(Screens.texts(page).contains(lang.getString("audit.one_to_fix")));
        Screens.button(page, lang.getString("audit.open") + " : Banque").doClick(0);
        assertEquals(weak.getId(), opened[0]);
    }

    /** Témoin : revenir sur l'audit jetait une vérification des fuites, en cours ou terminée. */
    @Test
    void theBreachCheckSurvivesARefresh() {
        AuditPage page = new AuditPage(service, new Favicons(null, false), id -> { });
        page.refresh();
        Object before = Screens.button(page, lang.getString("audit.check_now"));
        page.refresh();
        assertSame(before, Screens.button(page, lang.getString("audit.check_now")));
    }

    /** Témoin du défaut : hors ligne, l'audit répondait qu'il n'y avait aucune fuite. */
    @Test
    void noAnswerIsNotGoodNews() {
        assertEquals("audit.breach_error", AuditPage.breachResultKey(0, true));
        assertEquals("audit.no_breach", AuditPage.breachResultKey(0, false));
        assertEquals("audit.breach_count", AuditPage.breachResultKey(2, true));
    }
}
