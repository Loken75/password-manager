package com.passwordmanager.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.passwordmanager.Main;
import com.passwordmanager.config.AppConfig;
import com.passwordmanager.config.AppVersion;
import com.passwordmanager.config.ConfigManager;
import com.passwordmanager.config.StorageMode;
import com.passwordmanager.config.ThemeMode;
import com.passwordmanager.crypto.VaultSession;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.DesktopSync;
import com.passwordmanager.sync.SwingVaultThread;
import com.passwordmanager.sync.SyncStatus;
import com.passwordmanager.update.DesktopUpdateManager;
import com.passwordmanager.util.FaviconService;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.*;

import javax.swing.*;
import javax.swing.Timer;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Fenêtre principale : colonne de gauche, recherche en haut, et la page ouverte (coffre, audit ou
 * réglages). Tient la session (DEK) et jamais le mot de passe maître ; enregistre, verrouille, quitte.
 */
public class MainFrame extends JFrame {
    private static final Logger LOGGER = Logger.getLogger(MainFrame.class.getName());
    private final LanguageManager lang = LanguageManager.getInstance();
    /** Temps laissé, fenêtre fermée, à l'envoi des dernières modifications. */
    private static final long QUIT_SYNC_MILLIS = 10_000;
    /** Durée de « Identifiant copié ». */
    private static final int NOTICE_MILLIS = 2_500;
    private final Vault vault;
    private final String username;
    private final VaultSession session;
    private VaultManager vaultManager;
    private VaultService vaultService;
    private AppConfig appConfig;
    private ConfigManager configManager;
    private final DesktopSync sync;
    private SyncController syncController;
    private JMenuItem syncMenuItem;
    /** Actions des menus et du clavier sur l'entrée choisie ; sans effet hors de la page du coffre. */
    private final List<JMenuItem> entryItems = new ArrayList<>();
    /** Un enregistrement a échoué : le coffre en mémoire est en avance sur le fichier. */
    private boolean unsaved;
    /** Verrouillage ou fermeture en cours : plus rien ne touche au coffre. */
    private boolean closed;
    private final Favicons favicons;
    private VaultPage vaultPage;
    private AuditPage auditPage;
    private SettingsPage settingsPage;
    private Sidebar sidebar;
    private final CardLayout pages = new CardLayout();
    private final JPanel content = new JPanel(pages);
    private Sidebar.Page page = Sidebar.Page.VAULT;
    private final JLabel notice = Texts.plain("");
    private final Timer noticeTimer = new Timer(NOTICE_MILLIS, e -> notice.setText(""));
    private Thread shutdownHook;
    // Applied language/theme, to detect changes when (re)applying settings.
    private String appliedLang;
    private ThemeMode appliedTheme;

    // Extracted controllers
    private ImportExportController importExportController;
    private AutoLockManager autoLockManager;
    private DesktopUpdateManager updateManager;


    public MainFrame(Vault vault, String username, VaultSession session,
                     VaultManager vaultManager, AppConfig appConfig, ConfigManager configManager) {
        this(vault, username, session, vaultManager, appConfig, configManager,
            new DesktopSync(vault, username, session, vaultManager, appConfig,
                new SwingVaultThread(), SwingUtilities::invokeLater));
        sync.start();
    }

    /** Reconstruit la fenêtre (langue, thème) autour d'une synchro déjà lancée. */
    private MainFrame(Vault vault, String username, VaultSession session, VaultManager vaultManager,
                      AppConfig appConfig, ConfigManager configManager, DesktopSync sync) {
        this.sync = sync;
        this.vault = vault;
        this.username = username;
        this.session = session;
        this.vaultManager = vaultManager;
        this.appConfig = appConfig;
        this.configManager = configManager;
        this.vaultService = new VaultService(vault);
        this.appliedLang = appConfig.getLanguage();
        this.appliedTheme = appConfig.getTheme();

        this.favicons = new Favicons(
            new FaviconService(System.getProperty("user.home") + "/.password-manager/data/favicons"),
            appConfig.isFaviconsEnabled());
        noticeTimer.setRepeats(false);

        SecureClipboard.setClearSeconds(appConfig.getClipboardClearSeconds());

        // Initialize controllers
        this.importExportController = new ImportExportController(
            this, vault, username, session, vaultManager,
            this::saveVault, this::refreshVault);
        this.autoLockManager = new AutoLockManager(appConfig, this::doLock);

        initComponents();
        autoLockManager.startAutoLock();
        shutdownHook = new Thread(() -> {
            wipeSession();
            SecureClipboard.clearAtShutdown();
        });
        Runtime.getRuntime().addShutdownHook(shutdownHook);
        sync.setScreen(new DesktopSync.Screen() {
            @Override public void vaultChanged() { onSyncedVault(); }
            @Override public void statusChanged(SyncStatus status) { syncController.statusChanged(status); }
        });
    }

    /** Arrête la synchro, puis efface coffre et clé. Sans effet la seconde fois. */
    private void wipeSession() {
        sync.stop();
        vault.wipe();
        session.destroy();
    }

    private void initComponents() {
        setTitle(lang.getString("app.title") + " - " + username);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(1180, 760);
        setMinimumSize(new Dimension(960, 640));
        setLocationRelativeTo(null);
        LoginFrame.setFrameIcon(this);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) { doQuit(); }
        });

        // Track activity for auto-lock
        autoLockManager.installActivityListener();

        syncController = new SyncController(this, sync, () -> {
            settingsPage.showSync();
            showPage(Sidebar.Page.SETTINGS);
        });
        settingsPage = new SettingsPage(appConfig, configManager, vaultService, sync, new SettingsPage.Host() {
            @Override public void settingsChanged() { applySettings(); }
            @Override public void leaveForWorkspace() { doLock(); }
            @Override public void changeMasterPassword() { doChangeMasterPassword(); }
            @Override public void categoriesChanged() {
                refreshVault();
                saveVault();
            }
        });
        vaultPage = new VaultPage(vaultService, favicons, appConfig.getEntryDisplay(), this::saveVault,
            this::countsChanged, this::showNotice, null);
        vaultPage.setOnSearch(() -> showPage(Sidebar.Page.VAULT));
        auditPage = new AuditPage(vaultService, favicons, id -> {
            vaultPage.getBrowser().reveal(id);
            showPage(Sidebar.Page.VAULT);
        });
        sidebar = new Sidebar(vaultPage.getBrowser(), new Sidebar.Navigation() {
            @Override public void openSection(VaultBrowser.Section section) {
                vaultPage.getBrowser().show(section);
                showPage(Sidebar.Page.VAULT);
            }
            @Override public void openAudit() { showPage(Sidebar.Page.AUDIT); }
            @Override public void openSettings() { showPage(Sidebar.Page.SETTINGS); }
        }, syncController.getIndicator());
        content.add(vaultPage, Sidebar.Page.VAULT.name());
        content.add(auditPage, Sidebar.Page.AUDIT.name());
        content.add(settingsPage, Sidebar.Page.SETTINGS.name());

        setJMenuBar(createMenuBar());
        updateManager = new DesktopUpdateManager();
        JPanel north = new JPanel(new BorderLayout());
        north.add(updateManager.createNotificationBar(), BorderLayout.NORTH);
        north.add(createTopBar(), BorderLayout.CENTER);
        updateManager.startPeriodicCheck();
        add(north, BorderLayout.NORTH);
        add(sidebar, BorderLayout.WEST);
        add(content, BorderLayout.CENTER);

        String startPage = System.getProperty("pm.view");
        showPage("settings".equals(startPage) ? Sidebar.Page.SETTINGS
            : "audit".equals(startPage) ? Sidebar.Page.AUDIT : Sidebar.Page.VAULT);
        pack(); // sans quoi la première image reste vide sous XWayland
        setSize(1180, 760);
        setLocationRelativeTo(null);
    }

    /** Recherche au milieu ; confirmation de copie et verrouillage à droite. */
    private JComponent createTopBar() {
        JButton lock = Buttons.icon(new LineIcon(LineIcon.Glyph.LOCK),
            Shortcuts.tooltip(lang.getString("menu.file.lock"), Shortcuts.LOCK));
        lock.addActionListener(e -> doLock());
        notice.setForeground(DesignTokens.statusStrong());
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, DesignTokens.SPACE_SM, 0));
        right.add(notice);
        right.add(lock);
        right.setPreferredSize(new Dimension(230, right.getPreferredSize().height));
        JPanel bar = new JPanel(new BorderLayout(DesignTokens.SPACE_MD, 0));
        bar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, DesignTokens.outline()),
            BorderFactory.createEmptyBorder(DesignTokens.SPACE_SM, DesignTokens.SPACE_LG, DesignTokens.SPACE_SM, DesignTokens.SPACE_SM)));
        bar.add(Box.createHorizontalStrut(Sidebar.WIDTH - DesignTokens.SPACE_LG), BorderLayout.WEST);
        JPanel middle = new JPanel(new BorderLayout());
        middle.add(vaultPage.getSearchField(), BorderLayout.CENTER);
        bar.add(middle, BorderLayout.CENTER);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private void showNotice(String message) {
        notice.setText(message);
        noticeTimer.restart();
    }

    private void showPage(Sidebar.Page page) {
        if (this.page != page) vaultPage.hideSecret();
        this.page = page;
        if (page == Sidebar.Page.AUDIT) auditPage.refresh();
        pages.show(content, page.name());
        sidebar.show(page);
        for (JMenuItem item : entryItems) item.setEnabled(page == Sidebar.Page.VAULT);
    }

    /** Relit le coffre ; compteurs, catégories et réglages suivent. */
    private void refreshVault() { vaultPage.getBrowser().refresh(); }

    private void countsChanged() {
        if (sidebar == null) return; // fenêtre en construction
        sidebar.refresh();
        settingsPage.refreshFromVault();
    }

    private JMenuBar createMenuBar() {
        EntryActions actions = vaultPage.getActions();
        JMenu file = menu("menu.file",
            item("menu.file.import", null, importExportController::doImport),
            item("menu.file.export", null, importExportController::doExport),
            null,
            item("menu.file.lock", Shortcuts.LOCK, this::doLock),
            item("menu.file.quit", null, this::doQuit));

        entryItems.add(item("detail.modify", Shortcuts.EDIT, actions::edit));
        entryItems.add(item("detail.duplicate", null, actions::duplicate));
        entryItems.add(item("menu.edit.favorite", null, actions::toggleFavorite));
        entryItems.add(item("detail.delete", Shortcuts.DELETE, actions::delete));
        entryItems.add(item("menu.edit.copy_identifier", Shortcuts.COPY_IDENTIFIER, actions::copyIdentifier));
        entryItems.add(item("menu.edit.copy_secret", Shortcuts.COPY_SECRET, actions::copySecret));
        JMenu edit = menu("menu.edit",
            item("menu.edit.new_entry", Shortcuts.NEW, this::addEntry),
            entryItems.get(0), entryItems.get(1), entryItems.get(2), entryItems.get(3),
            null,
            entryItems.get(4), entryItems.get(5),
            null,
            item("menu.edit.search", Shortcuts.SEARCH, this::focusSearch),
            item("menu.view.refresh", Shortcuts.REFRESH, this::refreshVault));

        syncMenuItem = item("menu.tools.sync_now", null, sync::syncNow);
        syncMenuItem.setEnabled(appConfig.getStorageMode() == StorageMode.REMOTE);
        JMenu tools = menu("menu.tools", syncMenuItem,
            item("menu.tools.generator", null, () -> PasswordGeneratorForm.open(content)),
            item("menu.edit.change_master", null, this::doChangeMasterPassword));

        JMenu help = menu("menu.help", item("menu.help.about", null,
            () -> JOptionPane.showMessageDialog(this, lang.getString("about.description").replace("{0}", AppVersion.get()),
                lang.getString("about.title"), JOptionPane.INFORMATION_MESSAGE)));

        JMenuBar bar = new JMenuBar();
        for (JMenu menu : new JMenu[] {file, edit, tools, help}) bar.add(menu);
        return bar;
    }

    /** @param items {@code null} pour un séparateur */
    private JMenu menu(String key, JMenuItem... items) {
        JMenu menu = new JMenu(lang.getString(key));
        for (JMenuItem item : items) {
            if (item == null) menu.addSeparator(); else menu.add(item);
        }
        return menu;
    }

    private JMenuItem item(String key, KeyStroke shortcut, Runnable action) {
        return EntryActions.menuItem(lang.getString(key), null, shortcut, action);
    }

    private void addEntry() {
        showPage(Sidebar.Page.VAULT);
        vaultPage.getActions().add(vaultPage.getBrowser().getSection().newEntryType());
    }

    private void focusSearch() {
        vaultPage.getSearchField().requestFocusInWindow();
        vaultPage.getSearchField().selectAll();
    }

    /** Enregistre une modification de l'utilisateur et prévient la synchro. */
    private void saveVault() {
        if (closed) return;
        try {
            writeVault();
        } catch (Exception ex) {
            showError(lang.getString("common.error") + ": " + ex.getMessage());
        }
    }

    private void writeVault() throws Exception {
        unsaved = true;
        vaultManager.saveVault(vault, username, session);
        unsaved = false;
        sync.userSaved();
    }

    /** Tout est enregistré au fil de l'eau ; ne reste à écrire que ce qui avait échoué. */
    private void retryFailedSave() {
        if (!unsaved) return;
        try {
            writeVault();
        } catch (Exception ex) {
            LOGGER.log(Level.SEVERE, "Vault could not be saved before closing", ex);
        }
    }

    /** La synchro a modifié le coffre (et l'enregistre elle-même). */
    private void onSyncedVault() {
        if (closed) return;
        // Un menu ouvert vise peut-être une entrée remplacée.
        MenuSelectionManager.defaultManager().clearSelectedPath();
        refreshVault();
        if (page == Sidebar.Page.AUDIT) auditPage.refresh();
    }

    /**
     * Met en service les réglages déjà enregistrés. La langue et le thème reconstruisent la fenêtre,
     * qui se rouvre sur les réglages ; le reste s'applique sur place.
     */
    private void applySettings() {
        sync.settingsApplied(appConfig);
        boolean langChanged = !appliedLang.equals(appConfig.getLanguage());
        boolean themeChanged = appliedTheme != appConfig.getTheme();
        if (langChanged || themeChanged) {
            lang.setLanguage(appConfig.getLanguage());
            applyTheme();
            rebuildMainFrame();
            return;
        }
        syncMenuItem.setEnabled(appConfig.getStorageMode() == StorageMode.REMOTE);
        SecureClipboard.setClearSeconds(appConfig.getClipboardClearSeconds());
        favicons.setEnabled(appConfig.isFaviconsEnabled());
        vaultPage.setDisplay(appConfig.getEntryDisplay());
        refreshVault();
        autoLockManager.startAutoLock();
    }

    private void applyTheme() {
        try {
            boolean dark;
            switch (appConfig.getTheme()) {
                case DARK:
                    dark = true;
                    break;
                case SYSTEM:
                    dark = Main.isSystemDark();
                    break;
                default:
                    dark = false;
                    break;
            }
            if (dark) FlatDarkLaf.setup();
            else FlatLightLaf.setup();
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Failed to apply theme", e);
        }
    }

    private void rebuildMainFrame() {
        Runtime.getRuntime().removeShutdownHook(shutdownHook);
        cleanup();
        dispose();
        MainFrame f = new MainFrame(vault, username, session, vaultManager, appConfig, configManager, sync);
        f.unsaved = unsaved;
        f.settingsPage.sync.keepEntries(settingsPage.sync);
        f.setBounds(getBounds());
        f.setExtendedState(getExtendedState());
        f.showPage(Sidebar.Page.SETTINGS);
        f.setVisible(true);
    }

    private void doChangeMasterPassword() {
        MasterPasswordForm form = MasterPasswordForm.change();
        if (!FormDialog.show(content, lang.getString("settings.change_master"), form) || closed) return;
        char[] op = form.takeCurrent();
        char[] np = form.takePassword();
        // Verify the old password (loadVault) then re-wrap the DEK (changeMasterPassword):
        // two PBKDF2 passes -- run off the EDT so the window does not freeze.
        BackgroundTask.run(this,
            () -> {
                try {
                    VaultLoadResult check = vaultManager.loadVault(username, op);
                    check.getVault().wipe();
                    check.getSession().destroy();
                    return vaultManager.changeMasterPassword(username, vault, session, np);
                } finally {
                    Arrays.fill(op, '\0');
                    Arrays.fill(np, '\0');
                }
            },
            sameSession -> {
                if (closed) return;
                sync.userSaved();
                JOptionPane.showMessageDialog(this, lang.getString("security.password_changed"),
                    lang.getString("common.success"), JOptionPane.INFORMATION_MESSAGE);
            },
            ex -> {
                if (!closed) showError(lang.getString("error.invalid_password"));
            });
    }

    private void cleanup() {
        autoLockManager.cleanup();
        vaultPage.hideSecret();
        noticeTimer.stop();
        if (updateManager != null) updateManager.stop();
    }

    /** Verrouille tout de suite : la synchro en cours s'arrête d'elle-même, sans plus toucher au coffre. */
    private void doLock() {
        if (closed) return;
        closed = true;
        sync.stop();
        retryFailedSave();
        wipeSession();
        cleanup();
        SecureClipboard.clear();
        Runtime.getRuntime().removeShutdownHook(shutdownHook);
        dispose();
        new LoginFrame().setVisible(true);
    }

    /**
     * La fenêtre disparaît aussitôt. Ce qui n'est pas encore envoyé a quelques secondes pour
     * l'être ; dans tous les cas, le coffre est ensuite effacé et l'application s'arrête.
     */
    private void doQuit() {
        if (closed) return;
        closed = true;
        retryFailedSave();
        sync.setScreen(null);
        cleanup();
        SecureClipboard.clear();
        dispose();
        new Thread(() -> {
            try {
                sync.finishThenStop(QUIT_SYNC_MILLIS);
            } finally {
                wipeSession();
                discardShutdownHook(); // tout est déjà effacé
                System.exit(0);
            }
        }, "quit").start();
    }

    private void discardShutdownHook() {
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook);
        } catch (IllegalStateException alreadyExiting) {
            // Arrêt demandé par le système entre-temps : le crochet tourne déjà.
        }
    }

    private void showError(String msg) {
        JOptionPane.showMessageDialog(this, msg, lang.getString("common.error"), JOptionPane.ERROR_MESSAGE);
    }
}
