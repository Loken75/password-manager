package com.passwordmanager.ui;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength;
import com.passwordmanager.ui.VaultBrowser.Section;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SortField;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultItem;
import com.passwordmanager.vault.VaultService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Rubriques, recherche, filtres et sélection communs aux affichages Liste et Tableau. */
class VaultBrowserTest {
    private final Vault vault = new Vault("camille", List.of());
    private final VaultService service = new VaultService(vault);
    private VaultBrowser browser;

    @BeforeEach
    void setUp() {
        service.addCategory("Travail");
        service.addCategory("Loisirs");
        service.addEntry(password("Atelier", "Travail", "fjord-Lampe8!-cuivre"));
        service.addEntry(password("Banque", "Travail", "1234"));
        service.addEntry(password("Cinéma", "Loisirs", "Bobine!Rouge-55kZ"));
        service.getAppService().addEntry(new AppEntry("Alarme", "entrée", "7351".toCharArray(), ""));
        service.getSshKeyService().addEntry(
            new SshKeyEntry("Bureau", "k".toCharArray(), "ssh-ed25519 AAAA", "ED25519", "SHA256:x"));
        browser = new VaultBrowser(vault);
    }

    private static PasswordEntry password(String title, String category, String secret) {
        return new PasswordEntry(title, "camille", "", secret.toCharArray(), "", "", category, List.of());
    }

    private List<String> titles() {
        return browser.getRows().stream().map(row -> row.item().getTitle()).collect(Collectors.toList());
    }

    private List<String> selected() {
        return browser.getSelectedItems().stream().map(VaultItem::getTitle).collect(Collectors.toList());
    }

    private void select(int... indexes) {
        browser.getSelectionModel().clearSelection();
        for (int index : indexes) browser.getSelectionModel().addSelectionInterval(index, index);
    }

    @Test
    void sectionsCountAndFilterTheWholeVault() {
        assertEquals(List.of("Alarme", "Atelier", "Banque", "Bureau", "Cinéma"), titles());
        assertEquals(5, browser.count(Section.ALL));
        assertEquals(3, browser.count(Section.PASSWORDS));
        assertEquals(1, browser.count(Section.APPS));
        assertEquals(1, browser.count(Section.SSH_KEYS));
        assertEquals(0, browser.count(Section.FAVORITES));
        assertEquals(2, browser.count(Section.category("Travail")));
        browser.show(Section.category("Travail"));
        assertEquals(List.of("Atelier", "Banque"), titles());
        browser.show(Section.SSH_KEYS);
        assertEquals(List.of("Bureau"), titles());
    }

    @Test
    void countsIgnoreTheCurrentSearch() {
        browser.search("cinema");
        assertEquals(List.of("Cinéma"), titles());
        assertEquals(5, browser.count(Section.ALL));
    }

    @Test
    void filtersCumulateAndClear() {
        browser.getFilters().strengths.add(Strength.WEAK);
        browser.filtersChanged();
        assertEquals(List.of("Banque"), titles());
        assertTrue(browser.isNarrowed());
        browser.getFilters().categories.add("Loisirs");
        browser.filtersChanged();
        assertEquals(List.of(), titles());
        assertEquals(2, browser.getFilters().count());
        browser.clearSearchAndFilters();
        assertEquals(5, titles().size());
        assertFalse(browser.isNarrowed());
    }

    @Test
    void aSectionReplacesTheCategoryFilter() {
        browser.getFilters().categories.add("Loisirs");
        browser.show(Section.category("Travail"));
        assertEquals(List.of("Atelier", "Banque"), titles());
        assertEquals(0, browser.getFilters().count());
    }

    @Test
    void theSelectionFollowsTheEntryThroughSortAndRefresh() {
        select(2);
        assertEquals(List.of("Banque"), selected());
        browser.sort(SortField.TITLE, true);
        assertEquals(List.of("Banque"), selected());
        service.addEntry(password("Aaa", "", "x"));
        browser.refresh();
        assertEquals(List.of("Banque"), selected());
    }

    @Test
    void aDeletedSelectionMovesToItsNeighbour() {
        select(2);
        service.deleteEntry(browser.getSelected().getId());
        browser.refresh();
        assertEquals(List.of("Bureau"), selected());
        assertFalse(browser.isMarking());
    }

    /** Sans quoi l'entrée regardée, jamais cochée, partirait avec une suppression en lot. */
    @Test
    void tickingDoesNotCarryTheRowBeingViewed() {
        assertEquals(List.of("Alarme"), selected());
        assertFalse(browser.isMarked(0));
        browser.toggleMark(2);
        assertEquals(List.of("Banque"), selected());
        assertTrue(browser.isMarking());
        browser.toggleMark(3);
        assertEquals(List.of("Banque", "Bureau"), selected());
        browser.toggleMark(2);
        browser.toggleMark(3);
        assertEquals(List.of(), selected());
        assertFalse(browser.isMarking());
    }

    @Test
    void severalSelectedRowsAreTickedAndSurviveARefresh() {
        select(0, 2);
        assertTrue(browser.isMarked(0));
        browser.refresh();
        assertEquals(List.of("Alarme", "Banque"), selected());
        assertTrue(browser.isMarking());
        select(1);
        assertFalse(browser.isMarking());
    }

    @Test
    void tickAllThenNone() {
        browser.markAll(true);
        assertTrue(browser.areAllMarked());
        assertEquals(5, selected().size());
        browser.markAll(false);
        assertFalse(browser.isMarking());
        assertEquals(List.of("Alarme"), selected());
    }

    @Test
    void revealLiftsWhateverHidesTheEntry() {
        String id = browser.getRows().get(4).item().getId();
        browser.show(Section.APPS);
        browser.search("alarme");
        browser.reveal(id);
        assertEquals(List.of("Cinéma"), selected());
        assertEquals(Section.ALL, browser.getSection());
        assertEquals("", browser.getText());
    }

    @Test
    void theTableOrderIgnoresFavorites() {
        service.toggleFavorite(browser.getRows().get(4).item().getId());
        browser.refresh();
        assertEquals("Cinéma", titles().get(0));
        browser.setFavoritesFirst(false);
        assertEquals("Alarme", titles().get(0));
    }

    @Test
    void newEntriesTakeTheTypeOfTheSection() {
        assertEquals(com.passwordmanager.sync.EntryType.PASSWORD, Section.ALL.newEntryType());
        assertEquals(com.passwordmanager.sync.EntryType.APP, Section.APPS.newEntryType());
        assertEquals(com.passwordmanager.sync.EntryType.SSH_KEY, Section.SSH_KEYS.newEntryType());
    }

    /** Témoin du défaut : la liste restait vide, filtrée sur une catégorie disparue. */
    @Test
    void aDeletedCategoryNoLongerFilters() {
        browser.show(Section.category("Loisirs"));
        browser.getFilters().categories.add("Loisirs");
        browser.filtersChanged();
        service.removeCategory("Loisirs");
        browser.refresh();
        assertEquals(Section.ALL, browser.getSection());
        assertEquals(5, titles().size());
    }
}
