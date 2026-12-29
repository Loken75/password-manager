package com.passwordmanager.ui;

import com.passwordmanager.config.AppConfig;
import com.passwordmanager.config.ConfigManager;
import com.passwordmanager.config.EntryDisplay;
import com.passwordmanager.config.StorageMode;
import com.passwordmanager.config.ThemeMode;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.SshKeys;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Réglages : enregistrés dès qu'ils changent, sauf la connexion au serveur, qui se valide. */
class SettingsPageTest {
    private static final int LOCAL = 0;
    private static final int SERVER = 1;

    @TempDir Path folder;
    private final LanguageManager lang = LanguageManager.getInstance();
    private final Vault vault = new Vault("camille", List.of());
    private final VaultService service = new VaultService(vault);
    private int applied;
    private int categoryChanges;
    private ConfigManager manager;
    private SettingsPage page;

    @BeforeEach
    void setUp() {
        manager = new ConfigManager(folder.resolve("config.properties").toString());
        page = open();
    }

    private SettingsPage open() {
        return new SettingsPage(manager.loadConfig(), manager, service, null, new SettingsPage.Host() {
            @Override public void settingsChanged() { applied++; }
            @Override public void leaveForWorkspace() { }
            @Override public void changeMasterPassword() { }
            @Override public void categoriesChanged() {
                categoryChanges++;
                page.refreshFromVault();
            }
        });
    }

    @Test
    void aChangeIsSavedAndAppliedAtOnce() {
        page.display.click(EntryDisplay.TABLE.ordinal());
        page.theme.setSelectedIndex(2);
        page.favicons.doClick(0);
        page.autoLock.setValue(5);
        page.clipboard.setValue(60);
        assertEquals(5, applied);
        AppConfig saved = manager.loadConfig();
        assertEquals(EntryDisplay.TABLE, saved.getEntryDisplay());
        assertEquals(ThemeMode.DARK, saved.getTheme());
        assertFalse(saved.isFaviconsEnabled());
        assertEquals(5, saved.getAutoLockMinutes());
        assertEquals(60, saved.getClipboardClearSeconds());
        assertEquals(1, open().display.getSelectedIndex());
    }

    @Test
    void theServerIsHiddenWithoutSync() {
        assertFalse(page.sync.server.isVisible());
        page.sync.mode.click(SERVER);
        assertTrue(page.sync.server.isVisible());
        assertEquals(StorageMode.LOCAL, manager.loadConfig().getStorageMode()); // rien avant « Appliquer »
        page.sync.mode.click(LOCAL);
        assertFalse(page.sync.server.isVisible());
    }

    @Test
    void anIncompleteServerIsRefusedFieldByField() {
        page.sync.mode.click(SERVER);
        assertFalse(page.sync.apply());
        assertEquals(lang.getString("error.field_required"), page.sync.hostField.getError());
        assertEquals(lang.getString("error.field_required"), page.sync.userField.getError());
        assertEquals(lang.getString("settings.no_vault_key"), page.sync.vaultKeyField.getError());
        assertEquals(0, applied);
        page.sync.keySource.click(1);
        page.sync.keyPath.setText(folder.resolve("absente").toString());
        assertFalse(page.sync.apply());
        assertEquals(lang.getString("error.file_not_found"), page.sync.keyPathField.getError());
        assertEquals(StorageMode.LOCAL, manager.loadConfig().getStorageMode());
    }

    @Test
    void theServerIsSavedAndSurvivesAReturnToLocal() throws Exception {
        SshKeyEntry key = SshKeys.generate("Bureau", "ED25519");
        service.getSshKeyService().addEntry(key);
        page.refreshFromVault();
        page.sync.mode.click(SERVER);
        page.sync.host.setText(" coffre.example ");
        page.sync.user.setText("pm");
        page.sync.port.setValue(2222);
        assertTrue(page.sync.apply());
        AppConfig saved = manager.loadConfig();
        assertEquals(StorageMode.REMOTE, saved.getStorageMode());
        assertEquals("coffre.example", saved.getSftpHost());
        assertEquals(2222, saved.getSftpPort());
        assertEquals(key.getId(), saved.getSftpVaultKeyId());
        page.sync.mode.click(LOCAL);
        assertTrue(page.sync.apply());
        assertEquals(StorageMode.LOCAL, manager.loadConfig().getStorageMode());
        assertEquals("coffre.example", manager.loadConfig().getSftpHost());
    }

    @Test
    void aSyncKeepsWhatIsBeingTyped() throws Exception {
        service.getSshKeyService().addEntry(SshKeys.generate("Bureau", "ED25519"));
        SshKeyEntry second = SshKeys.generate("Portable", "ED25519");
        service.getSshKeyService().addEntry(second);
        page.refreshFromVault();
        page.sync.mode.click(SERVER);
        page.sync.host.setText("coffre.example");
        page.sync.vaultKey.setSelectedIndex(1);
        service.getSshKeyService().addEntry(SshKeys.generate("Tablette", "ED25519"));
        page.refreshFromVault();
        assertEquals("coffre.example", page.sync.host.getText());
        assertEquals(second.getId(), page.sync.selectedKey().getId());
        assertEquals(3, page.sync.vaultKey.getItemCount());
    }

    @Test
    void categoriesAreAddedOnceAndRemovedWithoutTheirEntries() {
        page.newCategory.setText("Travail");
        page.newCategory.postActionEvent();
        assertEquals(List.of("Travail"), vault.getCategories());
        assertEquals("", page.newCategory.getText());
        page.newCategory.setText(" Travail ");
        page.newCategory.postActionEvent();
        assertEquals(lang.getString("category.exists"), page.newCategoryField.getError());
        page.newCategory.setText(" ");
        page.newCategory.postActionEvent();
        assertEquals(lang.getString("category.name_required"), page.newCategoryField.getError());
        service.addEntry(new PasswordEntry("Atelier", "", "", "x".toCharArray(), "", "", "Travail", List.of()));
        page.deleteCategory("Travail");
        assertEquals(List.of(), vault.getCategories());
        PasswordEntry entry = service.getPasswordService().getActiveList().get(0);
        assertEquals("", entry.getCategory());
        assertEquals(2, categoryChanges);
    }

    /** Témoin du défaut : changer de thème effaçait la connexion en cours de saisie. */
    @Test
    void anUnfinishedServerSurvivesARebuiltWindow() {
        page.sync.mode.click(SERVER);
        page.sync.host.setText("coffre.example");
        page.sync.port.setValue(2222);
        page.sync.keySource.click(1);
        page.sync.keyPath.setText("cle");
        SettingsPage rebuilt = open();
        rebuilt.sync.keepEntries(page.sync);
        assertTrue(rebuilt.sync.server.isVisible());
        assertEquals("coffre.example", rebuilt.sync.host.getText());
        assertEquals(2222, rebuilt.sync.port.getValue());
        assertEquals("cle", rebuilt.sync.keyPath.getText());
        assertEquals(1, rebuilt.sync.keySource.getSelectedIndex());
        assertEquals(StorageMode.LOCAL, manager.loadConfig().getStorageMode()); // toujours rien d'appliqué
    }
}
