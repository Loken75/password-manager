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
import com.passwordmanager.util.PasswordValidator;
import com.passwordmanager.update.DesktopUpdateManager;
import com.passwordmanager.util.FaviconService;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.RoundedPanel;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.*;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.util.Arrays;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Main application window with menu bar, vault panel, and status bar.
 * Holds the VaultSession (DEK) instead of the master password.
 * Delegates import/export, security audit, and auto-lock to dedicated controllers.
 */
public class MainFrame extends JFrame {
    private static final Logger LOGGER = Logger.getLogger(MainFrame.class.getName());
    private final LanguageManager lang = LanguageManager.getInstance();
    /** Temps laissé, fenêtre fermée, à l'envoi des dernières modifications. */
    private static final long QUIT_SYNC_MILLIS = 10_000;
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
    /** Un enregistrement a échoué : le coffre en mémoire est en avance sur le fichier. */
    private boolean unsaved;
    /** Verrouillage ou fermeture en cours : plus rien ne touche au coffre. */
    private boolean closed;
    private static final String VIEW_PASSWORDS = "passwords";
    private static final String VIEW_APPS = "apps";
    private static final String VIEW_AUDIT = "audit";
    private static final String VIEW_SETTINGS = "settings";

    private CoffrePasswordsPanel coffrePasswordsPanel;
    private CoffreAppsPanel appPanel;
    private CoffreSshPanel sshKeyPanel;
    private CoffreSettingsPanel settingsPanel;
    private String lastVaultView = VIEW_PASSWORDS;
    private JPanel contentCards;
    private CardLayout contentLayout;
    private String currentView = VIEW_PASSWORDS;
    private final java.util.Map<String, JToggleButton> typeButtons = new java.util.LinkedHashMap<>();
    private JPanel auditHost;
    private JLabel statusLabel;
    private Thread shutdownHook;
    // Applied language/theme, to detect changes when (re)applying settings.
    private String appliedLang;
    private ThemeMode appliedTheme;

    // Extracted controllers
    private ImportExportController importExportController;
    private SecurityAuditController securityAuditController;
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

        // Initialize controllers
        this.importExportController = new ImportExportController(
            this, vault, username, session, vaultManager,
            this::saveVault, this::refreshAllPanels);
        this.securityAuditController = new SecurityAuditController(this, vault, vaultService);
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
            @Override public void statusChanged(SyncStatus status, boolean answersUser) {
                syncController.statusChanged(status, answersUser);
            }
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

        // Content panels (one per entry type)
        coffrePasswordsPanel = new CoffrePasswordsPanel(vaultService, appConfig.getClipboardClearSeconds(),
            () -> { saveVault(); refreshTypeCounts(); });
        try {
            String cacheDir = System.getProperty("user.home") + "/.password-manager/data/favicons";
            coffrePasswordsPanel.setFaviconService(new FaviconService(cacheDir));
            coffrePasswordsPanel.setFaviconsEnabled(appConfig.isFaviconsEnabled());
        } catch (Exception ignored) {}

        appPanel = new CoffreAppsPanel(vaultService.getAppService(), appConfig.getClipboardClearSeconds(),
            () -> { saveVault(); refreshTypeCounts(); });

        sshKeyPanel = new CoffreSshPanel(vaultService.getSshKeyService(), appConfig.getClipboardClearSeconds(),
            () -> { saveVault(); refreshTypeCounts(); });

        // SSH keys are no longer a top-level page — they live in a Settings tab (after Sync).
        settingsPanel = new CoffreSettingsPanel(appConfig, configManager,
            vaultService.getSshKeyService().getActiveList(), vaultService,
            this::applySettings, this::doLock,
            () -> { saveVault(); coffrePasswordsPanel.refresh(); }, sshKeyPanel, sync);

        // Audit is now a first-class page (rebuilt on each visit so its metrics stay current).
        auditHost = new JPanel(new BorderLayout());

        contentLayout = new CardLayout();
        contentCards = new JPanel(contentLayout);
        contentCards.add(coffrePasswordsPanel, VIEW_PASSWORDS);
        contentCards.add(appPanel, VIEW_APPS);
        contentCards.add(auditHost, VIEW_AUDIT);
        contentCards.add(settingsPanel, VIEW_SETTINGS);

        // Window menu bar: global actions (file/edit/tools/help) including logout.
        setJMenuBar(createMenuBar());

        // North: update notification bar only (the old top toolbar is gone — search, sort, filter
        // and "new entry" now live inside each content panel; global actions are in the menu bar).
        updateManager = new DesktopUpdateManager();
        add(updateManager.createNotificationBar(), BorderLayout.NORTH);
        updateManager.startPeriodicCheck();

        // West: sidebar (page navigation + "more" menu with logout)
        add(createSidebar(), BorderLayout.WEST);

        // Center: content
        add(contentCards, BorderLayout.CENTER);

        // South: status bar
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, DesignTokens.outline()),
            BorderFactory.createEmptyBorder(5, 12, 5, 12)));
        statusLabel = new JLabel(getStatusText());
        statusLabel.setForeground(DesignTokens.onSurfaceFaint());
        statusBar.add(statusLabel, BorderLayout.WEST);
        syncController = new SyncController(this, sync, () -> {
            settingsPanel.showSync();
            switchView(VIEW_SETTINGS);
        });
        statusBar.add(syncController.getIndicator(), BorderLayout.EAST);
        add(statusBar, BorderLayout.SOUTH);

        installKeyBindings();
        String startView = System.getProperty("pm.view");
        switchView("apps".equals(startView) ? VIEW_APPS
            : "settings".equals(startView) ? VIEW_SETTINGS : VIEW_PASSWORDS);

        // Size the window to fit all components (pack) so nothing is clipped and there is
        // no horizontal scroll; also avoids the blank-first-paint issue on XWayland.
        pack();
        setLocationRelativeTo(null);
    }

    private JComponent createSidebar() {
        // Clean, modern navigation: pages only (no categories — those moved to Settings).
        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 0, 1, DesignTokens.outline()),
            BorderFactory.createEmptyBorder(DesignTokens.SPACE_LG, DesignTokens.SPACE_MD, DesignTokens.SPACE_LG, DesignTokens.SPACE_MD)));
        side.setPreferredSize(new Dimension(220, 0));

        side.add(navTitle(lang.getString("nav.title")));
        side.add(typeNav(VIEW_PASSWORDS, lang.getString("tab.passwords")));
        side.add(Box.createVerticalStrut(DesignTokens.SPACE_XS));
        side.add(typeNav(VIEW_APPS, lang.getString("tab.applications")));
        side.add(Box.createVerticalStrut(DesignTokens.SPACE_XS));
        side.add(typeNav(VIEW_AUDIT, lang.getString("nav.audit")));
        side.add(Box.createVerticalStrut(DesignTokens.SPACE_XS));
        side.add(typeNav(VIEW_SETTINGS, lang.getString("menu.file.settings")));
        side.add(Box.createVerticalGlue());

        refreshTypeCounts();
        return side;
    }

    private JComponent navTitle(String text) {
        JLabel l = new JLabel(text.toUpperCase());
        l.setFont(l.getFont().deriveFont(Font.BOLD, 11f));
        l.setForeground(DesignTokens.onSurfaceFaint());
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(BorderFactory.createEmptyBorder(0, 6, 8, 6));
        return l;
    }

    private JToggleButton typeNav(String view, String label) {
        JToggleButton b = new JToggleButton(label);
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createEmptyBorder(9, 10, 9, 10));
        b.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        b.setAlignmentX(Component.LEFT_ALIGNMENT);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.putClientProperty("baseLabel", label);
        b.addActionListener(e -> switchView(view));
        typeButtons.put(view, b);
        return b;
    }

    private void styleNav(JToggleButton b, boolean active) {
        b.setSelected(active);
        b.setContentAreaFilled(active);
        b.setOpaque(active);
        b.setBackground(active ? DesignTokens.accentContainer() : null);
        b.setForeground(active ? DesignTokens.accent() : DesignTokens.onSurfaceFaint());
    }

    private void switchView(String view) {
        currentView = view;
        if (VIEW_PASSWORDS.equals(view) || VIEW_APPS.equals(view)) {
            lastVaultView = view;
        }
        if (VIEW_AUDIT.equals(view)) rebuildAuditView();
        contentLayout.show(contentCards, view);
        typeButtons.forEach((k, b) -> styleNav(b, k.equals(view)));
        revalidate();
        repaint();
    }

    /** Rebuilds the audit page content (title header + freshly computed audit view). */
    private void rebuildAuditView() {
        auditHost.removeAll();
        JPanel header = new JPanel(new BorderLayout(DesignTokens.SPACE_MD, 0));
        header.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, DesignTokens.outline()),
            BorderFactory.createEmptyBorder(DesignTokens.SPACE_MD, DesignTokens.SPACE_LG, DesignTokens.SPACE_MD, DesignTokens.SPACE_LG)));
        JLabel title = new JLabel(lang.getString("nav.audit"));
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        header.add(title, BorderLayout.WEST);
        auditHost.add(header, BorderLayout.NORTH);
        auditHost.add(securityAuditController.buildAuditView(), BorderLayout.CENTER);
        auditHost.revalidate();
        auditHost.repaint();
    }

    private void refreshTypeCounts() {
        setNavCount(VIEW_PASSWORDS, vaultService.getPasswordService().getActiveList().size());
        setNavCount(VIEW_APPS, vaultService.getAppService().getActiveList().size());
        if (statusLabel != null) statusLabel.setText(getStatusText());
        if (settingsPanel != null) settingsPanel.refreshFromVault();
    }

    private void setNavCount(String view, int count) {
        JToggleButton b = typeButtons.get(view);
        if (b != null) {
            Object base = b.getClientProperty("baseLabel");
            b.setText((base != null ? base.toString() : "") + "   " + count);
        }
    }

    /** Window menu bar: File (import/export/logout/quit), Edit, Tools (sync/generator), Help. */
    private JMenuBar createMenuBar() {
        JMenuBar bar = new JMenuBar();

        JMenu file = new JMenu(lang.getString("menu.file"));
        JMenuItem imp = new JMenuItem(lang.getString("menu.file.import"));
        imp.addActionListener(e -> importExportController.doImport());
        JMenuItem exp = new JMenuItem(lang.getString("menu.file.export"));
        exp.addActionListener(e -> importExportController.doExport());
        JMenuItem lock = new JMenuItem(lang.getString("menu.file.lock"));
        lock.addActionListener(e -> doLock());
        JMenuItem quit = new JMenuItem(lang.getString("menu.file.quit"));
        quit.addActionListener(e -> doQuit());
        file.add(imp);
        file.add(exp);
        file.addSeparator();
        file.add(lock);
        file.add(quit);
        bar.add(file);

        JMenu edit = new JMenu(lang.getString("menu.edit"));
        JMenuItem cm = new JMenuItem(lang.getString("menu.edit.change_master"));
        cm.addActionListener(e -> doChangeMasterPassword());
        edit.add(cm);
        bar.add(edit);

        JMenu tools = new JMenu(lang.getString("menu.tools"));
        syncMenuItem = new JMenuItem(lang.getString("menu.tools.sync_now"));
        syncMenuItem.setEnabled(appConfig.getStorageMode() == StorageMode.REMOTE);
        syncMenuItem.addActionListener(e -> sync.syncNow());
        JMenuItem gen = new JMenuItem(lang.getString("menu.tools.generator"));
        gen.addActionListener(e -> new PasswordGeneratorDialog(MainFrame.this).setVisible(true));
        tools.add(syncMenuItem);
        tools.add(gen);
        bar.add(tools);

        JMenu help = new JMenu(lang.getString("menu.help"));
        JMenuItem about = new JMenuItem(lang.getString("menu.help.about"));
        about.addActionListener(e -> JOptionPane.showMessageDialog(MainFrame.this,
            lang.getString("about.description").replace("{0}", AppVersion.get()),
            lang.getString("about.title"), JOptionPane.INFORMATION_MESSAGE));
        help.add(about);
        bar.add(help);

        return bar;
    }

    private void installKeyBindings() {
        JComponent root = getRootPane();
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .put(KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK), "newEntry");
        root.getActionMap().put("newEntry", new AbstractAction() {
            public void actionPerformed(ActionEvent e) { addNewEntryForActiveView(); }
        });
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .put(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), "refresh");
        root.getActionMap().put("refresh", new AbstractAction() {
            public void actionPerformed(ActionEvent e) { refreshAllPanels(); }
        });
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .put(KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK), "focusSearch");
        root.getActionMap().put("focusSearch", new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
                JTextField sf = activeSearchField();
                if (sf != null) sf.requestFocusInWindow();
            }
        });
    }

    private JTextField activeSearchField() {
        switch (currentView) {
            case VIEW_PASSWORDS: return coffrePasswordsPanel.getSearchField();
            case VIEW_APPS: return appPanel.getSearchField();
            default: return null;
        }
    }

    private void addNewEntryForActiveView() {
        switch (currentView) {
            case VIEW_APPS: appPanel.addNewEntry(); break;
            default: coffrePasswordsPanel.addNewEntry(); break;
        }
    }

    /** Enregistre une modification de l'utilisateur et prévient la synchro. */
    private void saveVault() {
        if (closed) return;
        try {
            vaultManager.saveVault(vault, username, session);
            unsaved = false;
            sync.userSaved();
        } catch (Exception ex) {
            unsaved = true;
            showError(lang.getString("common.error") + ": " + ex.getMessage());
        }
    }

    /** Tout est enregistré au fil de l'eau ; ne reste à écrire que ce qui avait échoué. */
    private void retryFailedSave() {
        if (!unsaved) return;
        try {
            vaultManager.saveVault(vault, username, session);
            sync.userSaved();
        } catch (Exception ex) {
            LOGGER.log(Level.SEVERE, "Vault could not be saved before closing", ex);
        }
    }

    /** La synchro a modifié le coffre (et l'enregistre elle-même). */
    private void onSyncedVault() {
        if (closed) return;
        // Un menu ouvert vise peut-être une entrée remplacée.
        MenuSelectionManager.defaultManager().clearSelectedPath();
        refreshAllPanels();
        if (VIEW_AUDIT.equals(currentView)) rebuildAuditView();
    }

    /**
     * Applies the (already-saved) settings to the running app, called by the Settings panel's
     * Apply. A language or theme change rebuilds the whole window so every component is
     * reconstructed with fresh colors/strings (Swing's updateComponentTreeUI does not refresh
     * explicitly-set foreground colors); the rebuilt window reopens on the Settings view so the
     * user stays where they were. Other changes apply live without a rebuild.
     */
    private void applySettings() {
        sync.settingsApplied(appConfig);
        boolean langChanged = !appliedLang.equals(appConfig.getLanguage());
        boolean themeChanged = appliedTheme != appConfig.getTheme();
        if (langChanged || themeChanged) {
            lang.setLanguage(appConfig.getLanguage());
            applyTheme();
            rebuildMainFrame(VIEW_SETTINGS); // stay on Settings after the rebuild
            return;
        }
        syncMenuItem.setEnabled(appConfig.getStorageMode() == StorageMode.REMOTE);
        statusLabel.setText(getStatusText());
        coffrePasswordsPanel.setClipboardClearSeconds(appConfig.getClipboardClearSeconds());
        appPanel.setClipboardClearSeconds(appConfig.getClipboardClearSeconds());
        sshKeyPanel.setClipboardClearSeconds(appConfig.getClipboardClearSeconds());
        coffrePasswordsPanel.setFaviconsEnabled(appConfig.isFaviconsEnabled());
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

    private void rebuildMainFrame(String startView) {
        Runtime.getRuntime().removeShutdownHook(shutdownHook);
        cleanup();
        dispose();
        MainFrame f = new MainFrame(vault, username, session, vaultManager, appConfig, configManager, sync);
        f.unsaved = unsaved;
        f.setVisible(true);
        f.switchView(startView);
    }

    private void doChangeMasterPassword() {
        JPanel panel = new JPanel(new GridLayout(0, 1, 5, 5));
        JPasswordField oldPass = new JPasswordField();
        JPasswordField newPass = new JPasswordField();
        JPasswordField confirmPass = new JPasswordField();

        panel.add(new JLabel(lang.getString("security.old_password")));
        panel.add(oldPass);
        panel.add(new JLabel(lang.getString("security.new_password")));
        panel.add(newPass);
        panel.add(new JLabel(lang.getString("security.confirm_password")));
        panel.add(confirmPass);
        panel.add(new JLabel("<html><i>" + lang.getString("security.password_requirements") + "</i></html>"));

        int result = JOptionPane.showConfirmDialog(this, panel,
            lang.getString("settings.change_master"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);

        if (result != JOptionPane.OK_OPTION) return;

        char[] op = oldPass.getPassword();
        char[] np = newPass.getPassword();
        char[] cp = confirmPass.getPassword();

        // Cheap validation on the EDT first (fail fast, before any PBKDF2). cp is only
        // needed for the equality check, so wipe it now; op/np are used in the background.
        boolean valid = false;
        try {
            if (!Arrays.equals(np, cp)) {
                showError(lang.getString("security.password_mismatch"));
            } else if (!PasswordValidator.validate(np)) {
                showError(lang.getString("security.password_requirements"));
            } else {
                valid = true;
            }
        } finally {
            Arrays.fill(cp, '\0');
            if (!valid) {
                Arrays.fill(op, '\0');
                Arrays.fill(np, '\0');
            }
        }
        if (!valid) return;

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
        coffrePasswordsPanel.cancelClipboardTimer();
        appPanel.cancelClipboardTimer();
        sshKeyPanel.cancelClipboardTimer();
        if (updateManager != null) updateManager.stop();
    }

    private void clearClipboard() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(""), null);
        } catch (Exception ignored) {
            // Clipboard may not be accessible
        }
    }

    /** Verrouille tout de suite : la synchro en cours s'arrête d'elle-même, sans plus toucher au coffre. */
    private void doLock() {
        if (closed) return;
        closed = true;
        sync.stop();
        retryFailedSave();
        wipeSession();
        cleanup();
        clearClipboard();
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
        clearClipboard();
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

    private void refreshAllPanels() {
        coffrePasswordsPanel.refresh();
        appPanel.refresh();
        sshKeyPanel.refresh();
        refreshTypeCounts();
    }

    private String getStatusText() {
        int total = vaultService.getPasswordService().getActiveList().size()
            + vaultService.getAppService().getActiveList().size()
            + vaultService.getSshKeyService().getActiveList().size();
        return username + "  |  " + total + " " + lang.getString("vault.entries");
    }

    private void showError(String msg) {
        JOptionPane.showMessageDialog(this, msg, lang.getString("common.error"), JOptionPane.ERROR_MESSAGE);
    }
}
