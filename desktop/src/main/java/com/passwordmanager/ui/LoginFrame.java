package com.passwordmanager.ui;

import com.passwordmanager.config.AppConfig;
import com.passwordmanager.config.ConfigManager;
import com.passwordmanager.crypto.VaultDecryptionException;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.DeviceSyncState;
import com.passwordmanager.sync.SyncEngine;
import com.passwordmanager.update.DesktopUpdateManager;
import com.passwordmanager.vault.VaultLoadResult;
import com.passwordmanager.vault.VaultManager;
import com.passwordmanager.vault.VaultStoreMigrator;
import com.passwordmanager.vault.store.FileVaultStore;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Login screen: user selection, master password, user creation, language switch.
 */
public class LoginFrame extends JFrame {
    private final LanguageManager lang = LanguageManager.getInstance();
    private final ConfigManager configManager = new ConfigManager();
    private AppConfig appConfig;
    private VaultManager vaultManager;

    private final LoginPanel panel;
    private final JComboBox<String> userCombo;
    private final JComboBox<String> workspaceCombo;
    private boolean updatingWorkspaceCombo = false;
    private final JPasswordField passwordField;
    private final JButton loginButton;
    private final JLabel statusLabel;
    // Static intentionally: persists across LoginFrame instances (lock/unlock cycles).
    // Per-username tracking prevents one user's failures from affecting another.
    private static final Map<String, Integer> failedAttemptsMap = new HashMap<>();
    private Timer rateLimitTimer;
    /** Dernier coffre ouvert depuis le lancement : proposé après un verrouillage. */
    private static String lastUser;

    public LoginFrame() {
        appConfig = configManager.loadConfig();
        lang.setLanguage(appConfig.getLanguage());
        vaultManager = new VaultManager(appConfig.getLocalVaultDirectory());
        vaultManager.getImporter().setDefaultImportCategory(lang.getString("category.default.other"));
        panel = new LoginPanel(); // après le choix de la langue
        userCombo = panel.user;
        workspaceCombo = panel.workspace;
        passwordField = panel.password;
        loginButton = panel.login;
        statusLabel = panel.status;
        initComponents();
    }

    private void initComponents() {
        setTitle(lang.getString("app.title"));
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setResizable(false);

        setContentPane(panel);
        refreshWorkspaceCombo();
        refreshUserList();
        String previousUser = lastUser;
        if (previousUser != null) userCombo.setSelectedItem(previousUser);

        workspaceCombo.addActionListener(e -> {
            if (updatingWorkspaceCombo) return;
            String selected = (String) workspaceCombo.getSelectedItem();
            if (selected != null && !selected.equals(appConfig.getLocalVaultDirectory())) {
                switchWorkspace(selected);
            }
        });
        panel.browse.addActionListener(e -> doBrowseWorkspace());
        loginButton.addActionListener(e -> doLogin());
        passwordField.addActionListener(e -> doLogin());
        panel.create.addActionListener(e -> doCreateUser());
        panel.checkUpdates.addActionListener(e -> new DesktopUpdateManager().checkManually(this));
        panel.language.setSelectedIndex("en".equals(appConfig.getLanguage()) ? 1 : 0);
        panel.language.addActionListener(e -> {
            String newLang = panel.language.getSelectedIndex() == 0 ? "fr" : "en";
            if (!newLang.equals(appConfig.getLanguage())) {
                appConfig.setLanguage(newLang);
                configManager.saveConfig(appConfig);
                lang.setLanguage(newLang);
                dispose();
                new LoginFrame().setVisible(true);
            }
        });

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) { passwordField.requestFocusInWindow(); }
        });
        pack();
        setSize(Math.max(getWidth(), 540), getHeight() + 40);
        setLocationRelativeTo(null);
        setFrameIcon(this);
    }

    @Override
    public void dispose() {
        if (rateLimitTimer != null) rateLimitTimer.stop();
        SecretText.clear(passwordField);
        super.dispose();
    }

    static void setFrameIcon(java.awt.Window frame) {
        try {
            java.util.List<java.awt.Image> icons = new java.util.ArrayList<>();
            java.awt.Image img = javax.imageio.ImageIO.read(
                frame.getClass().getResourceAsStream("/icons/icon.png"));
            if (img != null) {
                icons.add(img.getScaledInstance(16, 16, java.awt.Image.SCALE_SMOOTH));
                icons.add(img.getScaledInstance(32, 32, java.awt.Image.SCALE_SMOOTH));
                icons.add(img.getScaledInstance(48, 48, java.awt.Image.SCALE_SMOOTH));
                icons.add(img);
                frame.setIconImages(icons);
            }
        } catch (Exception ignored) {}
    }

    private void refreshUserList() {
        userCombo.removeAllItems();
        for (String u : vaultManager.listUsers()) {
            userCombo.addItem(u);
        }
    }

    /** Rebuilds the workspace dropdown: current folder first, then recent folders. */
    private void refreshWorkspaceCombo() {
        updatingWorkspaceCombo = true;
        try {
            workspaceCombo.removeAllItems();
            Set<String> dirs = new LinkedHashSet<>();
            dirs.add(appConfig.getLocalVaultDirectory());
            dirs.addAll(appConfig.getRecentWorkspaces());
            for (String d : dirs) {
                workspaceCombo.addItem(d);
            }
            workspaceCombo.setSelectedItem(appConfig.getLocalVaultDirectory());
            workspaceCombo.setToolTipText(appConfig.getLocalVaultDirectory());
        } finally {
            updatingWorkspaceCombo = false;
        }
    }

    private void doBrowseWorkspace() {
        JFileChooser fc = new JFileChooser();
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle(lang.getString("workspace.choose_title"));
        File current = new File(appConfig.getLocalVaultDirectory());
        if (current.isDirectory()) fc.setCurrentDirectory(current);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            switchWorkspace(fc.getSelectedFile().getAbsolutePath());
        }
    }

    /**
     * Switches the active working folder: validates write access, optionally migrates
     * existing vaults, persists the choice, and rebuilds the VaultManager + user list.
     * On any abort/error the dropdown is reset to the current folder.
     */
    private void switchWorkspace(String newDir) {
        String oldDir = appConfig.getLocalVaultDirectory();
        String canonNew = canonicalize(newDir);
        // Compare canonical paths so "/foo", "/foo/" and relative spellings are the same folder.
        if (canonNew == null || canonNew.equals(canonicalize(oldDir))) {
            refreshWorkspaceCombo();
            return;
        }
        File dir = new File(canonNew);
        if (!dir.exists()) dir.mkdirs();
        if (!dir.isDirectory() || !dir.canWrite()) {
            showError(lang.getString("error.dir_not_writable"));
            refreshWorkspaceCombo();
            return;
        }

        // Offer to migrate existing vaults from the old folder to the new one.
        File[] existing = new File(oldDir).listFiles((d, name) ->
            name.startsWith(VaultManager.VAULT_FILE_PREFIX) && name.endsWith(VaultManager.VAULT_FILE_SUFFIX));
        int vaultCount = existing == null ? 0 : existing.length;
        if (vaultCount > 0) {
            int choice = JOptionPane.showConfirmDialog(this,
                lang.getString("workspace.migrate_prompt").replace("{0}", String.valueOf(vaultCount)),
                lang.getString("workspace.migrate_title"),
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION) {
                refreshWorkspaceCombo();
                return;
            }
            if (choice == JOptionPane.YES_OPTION) {
                try {
                    VaultStoreMigrator.Result r = VaultStoreMigrator.migrate(
                        new FileVaultStore(oldDir), new FileVaultStore(canonNew));
                    if (r.hasFailures()) {
                        showError(lang.getString("workspace.migrate_failed")
                            .replace("{0}", String.valueOf(r.failed)));
                    }
                } catch (IOException ex) {
                    showError(lang.getString("workspace.migrate_failed").replace("{0}", "?"));
                }
            }
        }

        // Keep the folder we are leaving reachable from the dropdown, then switch.
        appConfig.addRecentWorkspace(canonicalize(oldDir));
        appConfig.setLocalVaultDirectory(canonNew);
        appConfig.addRecentWorkspace(canonNew);
        configManager.saveConfig(appConfig);
        vaultManager = new VaultManager(canonNew);
        vaultManager.getImporter().setDefaultImportCategory(lang.getString("category.default.other"));
        refreshUserList();
        refreshWorkspaceCombo();
        statusLabel.setText(" ");
        passwordField.setText("");
    }

    /** Resolves a path to its canonical form (collapses {@code ..}, trailing separators); falls back to absolute. */
    private static String canonicalize(String path) {
        if (path == null) return null;
        try {
            return new File(path).getCanonicalPath();
        } catch (IOException e) {
            return new File(path).getAbsolutePath();
        }
    }

    private void doLogin() {
        String username = (String) userCombo.getSelectedItem();
        char[] password = passwordField.getPassword();
        if (username == null || username.isEmpty()) {
            statusLabel.setText(lang.getString("login.no_user"));
            Arrays.fill(password, '\0');
            return;
        }
        if (password.length == 0) {
            statusLabel.setText(lang.getString("error.empty_password"));
            Arrays.fill(password, '\0');
            return;
        }
        final String user = username;
        // PBKDF2 (600k iters) must not run on the EDT or the window freezes. Run it off
        // the EDT; the password is wiped inside the background task once loadVault is done.
        loginButton.setEnabled(false);
        passwordField.setEnabled(false);
        statusLabel.setText(lang.getString("login.verifying"));
        BackgroundTask.run(this,
            () -> {
                try {
                    return open(user, password);
                } finally {
                    Arrays.fill(password, '\0');
                }
            },
            result -> {
                failedAttemptsMap.remove(user);
                lastUser = user;
                statusLabel.setText(" ");
                dispose();
                new MainFrame(result.getVault(), user, result.getSession(),
                    vaultManager, appConfig, configManager).setVisible(true);
            },
            ex -> {
                loginButton.setEnabled(true);
                passwordField.setEnabled(true);
                if (ex instanceof VaultDecryptionException) {
                    int attempts = failedAttemptsMap.getOrDefault(user, 0) + 1;
                    failedAttemptsMap.put(user, attempts);
                    statusLabel.setText(lang.getString("error.invalid_password"));
                    passwordField.setText("");
                    passwordField.requestFocusInWindow();
                    // Rate-limit after 3 consecutive failures
                    if (attempts >= 3) {
                        loginButton.setEnabled(false);
                        passwordField.setEnabled(false);
                        statusLabel.setText(lang.getString("error.too_many_attempts"));
                        int delay = Math.min(2000 * (1 << Math.min(attempts - 3, 4)), 30000);
                        if (rateLimitTimer != null) rateLimitTimer.stop();
                        rateLimitTimer = new Timer(delay, evt -> {
                            loginButton.setEnabled(true);
                            passwordField.setEnabled(true);
                            statusLabel.setText(lang.getString("error.invalid_password"));
                            passwordField.requestFocusInWindow();
                        });
                        rateLimitTimer.setRepeats(false);
                        rateLimitTimer.start();
                    }
                } else {
                    showError(lang.getString("common.error") + ": " + ex.getMessage());
                }
            });
    }

    /** Ouvre avec le mot de passe local, sinon avec celui changé sur un autre appareil. */
    private VaultLoadResult open(String user, char[] password) throws Exception {
        try {
            return vaultManager.loadVault(user, password);
        } catch (VaultDecryptionException e) {
            VaultLoadResult opened = SyncEngine.unlockWithRemotePassword(vaultManager,
                DeviceSyncState.open(user, vaultManager.getVaultDirectory()), user, password);
            if (opened == null) throw e;
            return opened;
        }
    }

    private void doCreateUser() {
        MasterPasswordForm form = MasterPasswordForm.create(vaultManager::vaultExists);
        if (!FormDialog.show(panel, lang.getString("login.create_user"), form, lang.getString("login.create_user"))) return;
        final String createUser = form.getName();
        final char[] p1 = form.takePassword();
        final List<String> localizedCategories = List.of(
            lang.getString("category.default.email"),
            lang.getString("category.default.banking"),
            lang.getString("category.default.social"),
            lang.getString("category.default.work"),
            lang.getString("category.default.other")
        );
        // createVault runs PBKDF2 -- off the EDT; p1 is wiped in the background task.
        BackgroundTask.run(this,
            () -> {
                try {
                    vaultManager.createVault(createUser, p1, localizedCategories);
                    return null;
                } finally {
                    Arrays.fill(p1, '\0');
                }
            },
            ignored -> {
                refreshUserList();
                userCombo.setSelectedItem(createUser);
                passwordField.requestFocusInWindow();
                JOptionPane.showMessageDialog(this, lang.getString("login.user_created"),
                    lang.getString("common.success"), JOptionPane.INFORMATION_MESSAGE);
            },
            ex -> showError(ex.getMessage()));
    }

    private void showError(String msg) {
        JOptionPane.showMessageDialog(this, msg, lang.getString("common.error"), JOptionPane.ERROR_MESSAGE);
    }
}
