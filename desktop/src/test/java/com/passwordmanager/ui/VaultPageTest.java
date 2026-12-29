package com.passwordmanager.ui;

import com.passwordmanager.config.EntryDisplay;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.sync.SshKeys;
import com.passwordmanager.ui.VaultBrowser.Section;
import com.passwordmanager.ui.components.SecretFieldPanel;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SortField;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultItem;
import com.passwordmanager.vault.VaultService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import javax.swing.Action;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import java.awt.event.InputEvent;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Page du coffre : mêmes actions et même sélection dans les deux affichages, et le détail d'une entrée. */
class VaultPageTest {
    private final LanguageManager lang = LanguageManager.getInstance();
    private final Vault vault = new Vault("camille", List.of());
    private final VaultService service = new VaultService(vault);
    private int saves;
    private String question;
    private boolean confirm = true;
    private String chosenCategory;
    private Runnable whileAsking = () -> { };
    private VaultPage page;
    private VaultBrowser browser;
    private EntryActions actions;

    @BeforeEach
    void setUp() throws Exception {
        service.addCategory("Travail");
        service.addCategory("Loisirs");
        service.addEntry(new PasswordEntry("Atelier", "camille", "c@example.com", "fjord-Lampe8!-cuivre".toCharArray(),
            "atelier.example", "<html><b>note</b>", "Travail", List.of("client", "2026")));
        service.addEntry(new PasswordEntry("Banque", "", "c@example.com", "1234".toCharArray(), "", "", "Travail", List.of()));
        service.getAppService().addEntry(new AppEntry("Porte", "", "7351".toCharArray(), "au fond"));
        SshKeyEntry key = SshKeys.generate("Serveur", "ED25519");
        key.setNotes("clé du bureau");
        service.getSshKeyService().addEntry(key);
        page = new VaultPage(service, new Favicons(null, false), EntryDisplay.LIST, () -> saves++, () -> { }, text -> { },
            new EntryActions.Prompts() {
                @Override public boolean confirmDeletion(String message) {
                    question = message;
                    whileAsking.run();
                    return confirm;
                }
                @Override public String chooseCategory(String message, List<String> categories) {
                    question = message;
                    whileAsking.run();
                    return chosenCategory;
                }
            });
        browser = page.getBrowser();
        actions = page.getActions();
    }

    private void select(String... titles) {
        browser.getSelectionModel().clearSelection();
        for (int i = 0; i < browser.getRows().size(); i++) {
            if (List.of(titles).contains(browser.getRows().get(i).item().getTitle())) {
                browser.getSelectionModel().addSelectionInterval(i, i);
            }
        }
        assertEquals(titles.length, browser.getSelectedItems().size());
    }

    private List<String> titles() {
        return browser.getRows().stream().map(row -> row.item().getTitle()).collect(Collectors.toList());
    }

    private EntryDetailPanel detail() { return page.getView().detail; }

    // ------------------------------------------------------------------
    // Affichages
    // ------------------------------------------------------------------

    @Test
    void changingTheDisplayKeepsSearchSortAndSelection() {
        page.getSearchField().setText("example");
        browser.sort(SortField.TITLE, true);
        select("Atelier");
        page.setDisplay(EntryDisplay.TABLE);
        assertInstanceOf(EntryTableView.class, page.getView());
        assertEquals("example", page.getSearchField().getText());
        assertEquals(List.of("Banque", "Atelier"), titles());
        assertEquals("Atelier", browser.getSelected().getTitle());
        JTable table = Screens.all(page, JTable.class).get(0);
        assertEquals(1, table.getSelectedRow());
        page.setDisplay(EntryDisplay.LIST);
        assertEquals("Atelier", browser.getSelected().getTitle());
        assertEquals(1, Screens.all(page, JList.class).get(0).getSelectedIndex());
    }

    @Test
    void theTableFollowsItsSortedColumnAndTheListShowsFavoritesFirst() {
        select("Serveur");
        actions.toggleFavorite();
        assertEquals(List.of("Serveur", "Atelier", "Banque", "Porte"), titles());
        page.setDisplay(EntryDisplay.TABLE);
        assertEquals(List.of("Atelier", "Banque", "Porte", "Serveur"), titles());
        ((EntryTableView) page.getView()).headerClicked(EntryTableView.Column.TITLE);
        assertEquals(List.of("Serveur", "Porte", "Banque", "Atelier"), titles());
    }

    @Test
    void boxesAndStarsOfTheTableActOnTheirOwnRow() {
        page.setDisplay(EntryDisplay.TABLE);
        EntryTableView table = (EntryTableView) page.getView();
        select("Atelier");
        table.controlClicked(1, EntryTableView.Column.FAVORITE);
        assertTrue(browser.getRows().get(1).item().isFavorite());
        assertEquals("Atelier", browser.getSelected().getTitle());
        table.controlClicked(1, EntryTableView.Column.MARK);
        table.controlClicked(2, EntryTableView.Column.MARK);
        assertEquals(List.of("Banque", "Porte"),
            browser.getSelectedItems().stream().map(VaultItem::getTitle).collect(Collectors.toList()));
        assertTrue(Screens.texts(page).contains(lang.getString("vault.bulk.selected").replace("{0}", "2")));
        table.headerClicked(EntryTableView.Column.MARK);
        assertEquals(4, browser.getSelectedItems().size());
    }

    /** Swing copierait la ligne lui-même, sans l'effacer ensuite. */
    @ParameterizedTest
    @EnumSource(EntryDisplay.class)
    void rowsLeaveCopyAndDeleteToTheMenus(EntryDisplay display) {
        page.setDisplay(display);
        JComponent rows = display == EntryDisplay.LIST ? Screens.all(page, JList.class).get(0) : Screens.all(page, JTable.class).get(0);
        assertNull(rows.getTransferHandler());
        for (KeyStroke key : new KeyStroke[] {Shortcuts.COPY_IDENTIFIER, Shortcuts.COPY_SECRET, Shortcuts.DELETE}) {
            for (int condition : new int[] {JComponent.WHEN_FOCUSED, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT}) {
                Object bound = rows.getInputMap(condition).get(key);
                Action action = bound == null ? null : rows.getActionMap().get(bound);
                assertNull(action, key + " : " + bound);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(EntryDisplay.class)
    void anEmptyListSaysWhetherTheVaultOrTheSearchIsEmpty(EntryDisplay display) {
        page.setDisplay(display);
        page.getSearchField().setText("zzz");
        String nothingFound = lang.getString("empty.no_result").replace("{0}", "zzz");
        assertTrue(Screens.texts(page).contains(nothingFound));
        Screens.button(page, lang.getString("empty.clear")).doClick(0);
        assertEquals("", page.getSearchField().getText());
        assertEquals(4, titles().size());
        assertFalse(Screens.texts(page).contains(nothingFound));
        browser.show(Section.FAVORITES);
        assertTrue(Screens.texts(page).contains(lang.getString("empty.title")));
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    @Test
    void deletingNamesTheEntryAndNeedsAConfirmation() {
        select("Atelier");
        confirm = false;
        actions.delete();
        assertTrue(question.contains("Atelier"));
        assertEquals(4, titles().size());
        assertEquals(0, saves);
        confirm = true;
        actions.delete();
        assertEquals(List.of("Banque", "Porte", "Serveur"), titles());
        assertEquals(1, saves);
        assertEquals(1, vault.getEntries().stream().filter(VaultItem::isDeleted).count());
    }

    @Test
    void aBatchMixesTheThreeTypes() {
        select("Banque", "Porte", "Serveur");
        actions.toggleFavorite();
        assertEquals(3, browser.count(Section.FAVORITES));
        actions.delete();
        assertEquals(List.of("Atelier"), titles());
        assertEquals(2, saves);
    }

    /** Pendant la question, une synchro peut avoir remplacé les objets du coffre. */
    @Test
    void whatIsDeletedIsWhatWasChosenBeforeTheQuestion() {
        select("Atelier");
        whileAsking = () -> select("Banque");
        actions.delete();
        assertEquals(List.of("Banque", "Porte", "Serveur"), titles());
    }

    @Test
    void lockingDuringTheQuestionCancelsTheAction() {
        select("Atelier");
        whileAsking = vault::wipe;
        actions.delete();
        assertEquals(0, saves);
    }

    @Test
    void onlyPasswordsChangeCategory() {
        select("Porte");
        assertFalse(actions.canChangeCategory());
        select("Atelier", "Porte");
        chosenCategory = "Loisirs";
        actions.changeCategory();
        assertEquals(lang.getString("category.choose_partial").replace("{0}", "1"), question);
        assertEquals(1, browser.count(Section.category("Loisirs")));
        chosenCategory = null;
        actions.changeCategory();
        assertEquals(1, saves);
        chosenCategory = "";
        actions.changeCategory();
        assertEquals(0, browser.count(Section.category("Loisirs")));
    }

    @ParameterizedTest
    @EnumSource(EntryType.class)
    void aDuplicateCarriesEverythingButTheTitle(EntryType type) {
        select(type == EntryType.PASSWORD ? "Atelier" : type == EntryType.APP ? "Porte" : "Serveur");
        VaultItem source = browser.getSelected();
        actions.duplicate();
        VaultItem copy = browser.getSelected();
        assertNotEquals(source.getId(), copy.getId());
        assertTrue(copy.getTitle().endsWith(source.getTitle()));
        assertArrayEquals(type.copySecret(source), type.copySecret(copy));
        assertEquals(source.getNotes(), copy.getNotes());
        assertEquals(source.getSubtitle(), copy.getSubtitle());
        if (type == EntryType.PASSWORD) assertEquals(((PasswordEntry) source).getTags(), ((PasswordEntry) copy).getTags());
        assertEquals(1, saves);
    }

    @Test
    void theIdentifierIsTheEmailWithoutAUsernameAndThePublicKeyOfAnSshKey() {
        select("Banque");
        assertEquals("c@example.com", EntryActions.identifierOf(browser.getSelected()));
        assertEquals("entry.copy_email", EntryActions.copyIdentifierKey(browser.getSelected()));
        select("Serveur");
        assertTrue(EntryActions.identifierOf(browser.getSelected()).startsWith("ssh-ed25519 "));
    }

    @Test
    void onlyWebAddressesOpen() {
        assertEquals("https://atelier.example", EntryActions.urlOf(" atelier.example "));
        assertEquals("http://a.example", EntryActions.urlOf("http://a.example"));
        assertEquals("https://file:///C:/x.exe", EntryActions.urlOf("file:///C:/x.exe"));
        assertNull(EntryActions.urlOf("  "));
    }

    // ------------------------------------------------------------------
    // Détail
    // ------------------------------------------------------------------

    @ParameterizedTest
    @EnumSource(EntryDisplay.class)
    void aShownSecretIsMaskedAgainWithTheNextEntry(EntryDisplay display) {
        page.setDisplay(display);
        select("Atelier");
        SecretFieldPanel secret = Screens.all(detail(), SecretFieldPanel.class).get(0);
        assertFalse(secret.isShown());
        Screens.button(detail(), lang.getString("entry.show_password")).doClick(0);
        assertTrue(secret.isShown());
        assertFalse(Screens.texts(detail()).contains("fjord-Lampe8!-cuivre"));
        select("Banque");
        assertFalse(secret.isShown());
        assertFalse(Screens.all(detail(), SecretFieldPanel.class).get(0).isShown());
    }

    /** Une synchro peut remplacer l'entrée regardée. */
    @Test
    void aRefreshShowsTheNewContentAndMasksTheSecret() {
        select("Atelier");
        SecretFieldPanel secret = Screens.all(detail(), SecretFieldPanel.class).get(0);
        Screens.button(detail(), lang.getString("entry.show_password")).doClick(0);
        ((PasswordEntry) browser.getSelected()).setUsername("nouvel identifiant");
        browser.refresh();
        assertFalse(secret.isShown());
        assertTrue(Screens.texts(detail()).contains("nouvel identifiant"));
        service.deleteEntry(browser.getSelected().getId());
        browser.refresh();
        assertEquals("Banque", browser.getSelected().getTitle()); // la suivante prend sa place
        assertFalse(Screens.texts(detail()).contains("nouvel identifiant"));
    }

    @Test
    void theDetailShowsTagsAndOneCopyButtonPerField() {
        select("Atelier");
        List<String> texts = Screens.texts(detail());
        assertTrue(texts.contains("client, 2026"));
        assertEquals(4, texts.stream().filter(lang.getString("entry.copy")::equals).count()); // identifiant, e-mail, secret, adresse
    }

    @Test
    void theVaultContentIsNeverReadAsHtml() {
        service.addEntry(new PasswordEntry("<html><h1>Piège", "<html>x", "", "a".toCharArray(), "", "", "Travail", List.of()));
        browser.refresh();
        select("<html><h1>Piège");
        assertTrue(Screens.texts(detail()).contains("<html><h1>Piège"));
        for (JLabel label : Screens.all(page, JLabel.class)) assertNull(label.getClientProperty("html"), label.getText());
    }

    @Test
    void theCategoryChosenInTheDetailIsSavedAtOnce() {
        select("Atelier");
        JComboBox<?> category = Screens.all(detail(), JComboBox.class).get(0);
        assertEquals("Travail", category.getSelectedItem());
        category.setSelectedItem("Loisirs");
        assertEquals("Loisirs", ((PasswordEntry) browser.getSelected()).getCategory());
        assertEquals(1, saves);
    }

    // ------------------------------------------------------------------
    // Colonne de gauche
    // ------------------------------------------------------------------

    @Test
    void theSidebarCountsAndFollowsTheVault() {
        String[] opened = {""};
        Sidebar sidebar = new Sidebar(browser, new Sidebar.Navigation() {
            @Override public void openSection(Section section) { browser.show(section); }
            @Override public void openAudit() { opened[0] = "audit"; }
            @Override public void openSettings() { opened[0] = "settings"; }
        }, new JLabel("synchro"));
        assertEquals(List.of(4, 0, 2, 1, 1, 2, 0),
            sidebar.getItems().stream().map(Sidebar.Item::getCount).collect(Collectors.toList()));
        service.addCategory("Maison");
        sidebar.refresh();
        assertEquals("Maison", sidebar.getItems().get(7).getText());
        sidebar.getItems().get(4).doClick(0);
        sidebar.refresh();
        assertEquals(Section.SSH_KEYS, browser.getSection());
        assertTrue(sidebar.getItems().get(4).isSelected());
        assertEquals(EntryType.SSH_KEY, browser.getSection().newEntryType());
        Screens.button(sidebar, lang.getString("settings.title")).doClick(0);
        assertEquals("settings", opened[0]);
        assertTrue(Screens.texts(sidebar).contains("synchro"));
    }

    @Test
    void shortcutsAreWrittenInTheMenu() {
        select("Atelier");
        List<KeyStroke> shown = Screens.all(actions.contextMenu(), javax.swing.JMenuItem.class).stream()
            .map(javax.swing.JMenuItem::getAccelerator).filter(java.util.Objects::nonNull).collect(Collectors.toList());
        assertEquals(List.of(Shortcuts.EDIT, Shortcuts.COPY_IDENTIFIER, Shortcuts.COPY_SECRET, Shortcuts.DELETE), shown);
        String ctrl = InputEvent.getModifiersExText(InputEvent.CTRL_DOWN_MASK); // « ⌃ » sous macOS
        assertEquals("Modifier (" + ctrl + "+E)", Shortcuts.tooltip("Modifier", Shortcuts.EDIT));
    }

    /** Témoin du défaut : une catégorie importée était lue comme du HTML, et pouvait charger une image du réseau. */
    @Test
    void anImportedCategoryIsNotReadAsHtml() {
        String trap = "<html><b>Travail</b>";
        PasswordEntry entry = new PasswordEntry("Piège", "", "", "1234".toCharArray(), "", "", trap, List.of());
        service.addEntry(entry);
        browser.refresh();
        select("Piège");
        List<JComboBox> choices = new java.util.ArrayList<>(Screens.all(page, JComboBox.class));
        choices.add(new PasswordForm(entry, List.of("Travail"), "").category);
        assertTrue(choices.stream().filter(combo -> trap.equals(combo.getSelectedItem())).count() >= 2);
        for (JComboBox<Object> combo : choices) {
            JComponent drawn = (JComponent) combo.getRenderer()
                .getListCellRendererComponent(new JList<>(), trap, 0, false, false);
            assertNull(drawn.getClientProperty("html"));
        }
    }
}
