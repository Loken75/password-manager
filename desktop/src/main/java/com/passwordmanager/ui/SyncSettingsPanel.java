package com.passwordmanager.ui;

import com.passwordmanager.config.AppConfig;
import com.passwordmanager.config.StorageMode;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.ConnectionTest;
import com.passwordmanager.sync.DesktopSync;
import com.passwordmanager.sync.HostKeyException;
import com.passwordmanager.sync.RemoteException;
import com.passwordmanager.sync.SyncSettings;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.FormField;
import com.passwordmanager.ui.components.SegmentedControl;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.AppFonts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.VaultService;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;
import java.util.List;
import java.util.Locale;

/** Connexion au serveur de synchro. Ses champs ne se montrent que si on s'en sert. */
final class SyncSettingsPanel extends JPanel {
    private static final String DEFAULT_REMOTE_PATH = "/coffres";
    private static final int LOCAL = 0;
    private static final int REMOTE = 1;
    private static final int FROM_VAULT = 0;
    private static final int FROM_FILE = 1;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final AppConfig config;
    private final VaultService service;
    private final DesktopSync sync;
    private final Runnable onApply;
    final SegmentedControl mode;
    final SegmentedControl keySource;
    final JTextField host = new JTextField();
    final JSpinner port;
    final JTextField user = new JTextField();
    final JTextField remotePath = new JTextField();
    final JTextField keyPath = new JTextField();
    final JComboBox<String> vaultKey = Texts.choices();
    final FormField hostField;
    final FormField userField;
    final FormField remotePathField;
    final FormField keyPathField;
    final FormField vaultKeyField;
    /** Tout ce qui ne sert qu'avec un serveur. */
    final JPanel server = new JPanel();
    private final JButton test;
    private final JLabel applied = Texts.plain("");
    /** Clés proposées, dans l'ordre de {@link #vaultKey}. */
    private List<SshKeyEntry> keys = List.of();

    SyncSettingsPanel(AppConfig config, VaultService service, DesktopSync sync, Runnable onApply) {
        this.config = config;
        this.service = service;
        this.sync = sync;
        this.onApply = onApply;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));

        mode = new SegmentedControl(lang.getString("settings.local_only"), lang.getString("settings.remote_server"));
        mode.setSelectedIndex(config.getStorageMode() == StorageMode.REMOTE ? REMOTE : LOCAL);
        mode.onSelect(index -> showMode());
        add(left(mode));
        add(Box.createVerticalStrut(DesignTokens.SPACE_LG));

        host.setText(config.getSftpHost());
        user.setText(config.getSftpUser());
        port = new JSpinner(new SpinnerNumberModel(config.getSftpPort(), 1, 65535, 1));
        port.setEditor(new JSpinner.NumberEditor(port, "#"));
        // Jamais configuré : proposer le dossier du serveur prévu plutôt que l'ancien défaut.
        remotePath.setText(config.getSftpHost().isEmpty() ? DEFAULT_REMOTE_PATH : config.getSftpRemotePath());
        keyPath.setText(config.getSftpKeyPath());
        for (JTextField exact : new JTextField[] {host, user, remotePath, keyPath}) exact.setFont(AppFonts.mono());

        hostField = new FormField(lang.getString("settings.host"), host);
        userField = new FormField(lang.getString("settings.user"), user);
        remotePathField = new FormField(lang.getString("settings.remote_path"), remotePath);
        FormField portField = new FormField(lang.getString("settings.port"), port);
        portField.setPreferredSize(new Dimension(110, portField.getPreferredSize().height));
        server.setLayout(new BoxLayout(server, BoxLayout.Y_AXIS));
        JPanel address = new JPanel(new BorderLayout(DesignTokens.SPACE_LG, 0)) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        address.add(hostField, BorderLayout.CENTER);
        address.add(portField, BorderLayout.EAST);
        serverRow(address);
        serverRow(userField);

        CardLayout keyCards = new CardLayout();
        JPanel keyInput = new JPanel(keyCards) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        JButton browse = new JButton(lang.getString("common.browse"));
        browse.addActionListener(e -> browse());
        keyPathField = new FormField(lang.getString("settings.key_file"), keyPath, beside(keyPath, browse));
        // La clé publique est à donner au serveur : la copier d'ici évite d'aller la chercher.
        JButton copy = Buttons.copyButton(lang.getString("settings.copy_public_key"), lang.getString("common.copied"),
            lang.getString("settings.copy_public_key"), this::copyPublicKey);
        vaultKeyField = new FormField(lang.getString("settings.vault_key"), vaultKey, beside(vaultKey, copy));
        keyInput.add(vaultKeyField, String.valueOf(FROM_VAULT));
        keyInput.add(keyPathField, String.valueOf(FROM_FILE));
        keySource = new SegmentedControl(lang.getString("settings.ssh_key_source.vault"),
            lang.getString("settings.ssh_key_source.file"));
        keySource.onSelect(index -> keyCards.show(keyInput, String.valueOf(index)));
        int source = config.isUsingVaultKey() || config.getSftpKeyPath().isEmpty() ? FROM_VAULT : FROM_FILE;
        keySource.setSelectedIndex(source);
        keyCards.show(keyInput, String.valueOf(source));
        serverRow(left(keySource));
        serverRow(keyInput);
        serverRow(remotePathField);
        serverRow(Texts.help(lang.getString("settings.sync_help")));

        test = new JButton(lang.getString("settings.test_connection"));
        test.addActionListener(e -> testConnection());
        JButton apply = Buttons.primary(lang.getString("common.apply"));
        apply.addActionListener(e -> apply());
        applied.setForeground(DesignTokens.statusStrong());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actions.add(apply);
        actions.add(Box.createHorizontalStrut(DesignTokens.SPACE_SM));
        actions.add(test);
        actions.add(Box.createHorizontalStrut(DesignTokens.SPACE_MD));
        actions.add(applied);
        add(server);
        add(left(actions));
        refreshKeys();
        showMode();
    }

    /** Reprend une saisie pas encore appliquée, quand la fenêtre est refaite pour un thème ou une langue. */
    void keepEntries(SyncSettingsPanel previous) {
        host.setText(previous.host.getText());
        port.setValue(previous.port.getValue());
        user.setText(previous.user.getText());
        remotePath.setText(previous.remotePath.getText());
        keyPath.setText(previous.keyPath.getText());
        vaultKey.setSelectedIndex(previous.vaultKey.getSelectedIndex() < vaultKey.getItemCount()
            ? previous.vaultKey.getSelectedIndex() : -1);
        keySource.click(previous.keySource.getSelectedIndex());
        mode.click(previous.mode.getSelectedIndex());
    }

    private static JComponent left(JComponent component) {
        component.setAlignmentX(Component.LEFT_ALIGNMENT);
        return component;
    }

    private void serverRow(JComponent row) {
        server.add(left(row));
        server.add(Box.createVerticalStrut(DesignTokens.SPACE_MD));
    }

    private static JComponent beside(JComponent input, JButton button) {
        JPanel row = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        row.setOpaque(false);
        row.add(input, BorderLayout.CENTER);
        row.add(button, BorderLayout.EAST);
        return row;
    }

    private boolean isRemote() { return mode.getSelectedIndex() == REMOTE; }

    private void showMode() {
        server.setVisible(isRemote());
        test.setVisible(isRemote());
        applied.setText("");
        revalidate();
    }

    private void browse() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileHidingEnabled(false); // les clés sont souvent dans .ssh
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            keyPath.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    // ------------------------------------------------------------------
    // Clés du coffre
    // ------------------------------------------------------------------

    /** Relit les clés du coffre. Celle qui est choisie le reste, même pas encore appliquée. */
    void refreshKeys() {
        String chosen = selectedKey() != null ? selectedKey().getId() : config.getSftpVaultKeyId();
        keys = service.getSshKeyService().getActiveList();
        vaultKey.removeAllItems();
        int selected = keys.isEmpty() || !chosen.isEmpty() ? -1 : 0;
        for (int i = 0; i < keys.size(); i++) {
            vaultKey.addItem(keys.get(i).getTitle() + " (" + keys.get(i).getKeyType() + ")");
            if (keys.get(i).getId().equals(chosen)) selected = i;
        }
        vaultKey.setSelectedIndex(selected);
    }

    SshKeyEntry selectedKey() {
        int index = vaultKey.getSelectedIndex();
        return index >= 0 && index < keys.size() ? keys.get(index) : null;
    }

    private void copyPublicKey() {
        SshKeyEntry key = selectedKey();
        if (key != null && key.getPublicKey() != null) SecureClipboard.copyPublic(key.getPublicKey().trim());
    }

    // ------------------------------------------------------------------
    // Essai et application
    // ------------------------------------------------------------------

    private boolean isFromVault() { return keySource.getSelectedIndex() == FROM_VAULT; }

    /** Réglages saisis, pas forcément appliqués. */
    private SyncSettings enteredSettings() {
        SshKeyEntry key = selectedKey();
        String keyId = key != null ? key.getId() : SyncSettings.NO_VAULT_KEY;
        return new SyncSettings(true, host.getText().trim(), (Integer) port.getValue(), user.getText().trim(),
            isFromVault() ? "" : keyPath.getText().trim(), isFromVault() ? keyId : "", remotePath.getText().trim());
    }

    /**
     * Un seul essai par clic : le serveur bannit l'adresse après quelques refus. Si le serveur est
     * inconnu, la clé SSH n'a pas été présentée ; l'essai n'est refait qu'après confirmation.
     */
    private void testConnection() {
        test.setEnabled(false);
        test.setText(lang.getString("settings.testing"));
        SyncSettings entered = enteredSettings();
        new SwingWorker<ConnectionTest, Void>() {
            @Override protected ConnectionTest doInBackground() { return sync.testConnection(entered); }
            @Override protected void done() {
                test.setEnabled(true);
                test.setText(lang.getString("settings.test_connection"));
                if (sync.isStopped()) return; // verrouillé pendant l'essai
                ConnectionTest result;
                try {
                    result = get();
                } catch (Exception ex) {
                    result = ConnectionTest.failed(RemoteException.Kind.OTHER, ex);
                }
                if (result.error() instanceof HostKeyException) {
                    if (SyncController.confirmHostKey(SyncSettingsPanel.this, (HostKeyException) result.error())) {
                        testConnection();
                    }
                    return;
                }
                String key = result.ok() ? "settings.connection_ok"
                    : "settings.connection." + result.failure().name().toLowerCase(Locale.ROOT);
                JOptionPane.showMessageDialog(SyncSettingsPanel.this, SafeMessage.of(lang.getString(key)),
                    lang.getString("settings.test_connection"),
                    result.ok() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE);
            }
        }.execute();
    }

    /** @return faux si un champ manque ; l'erreur est écrite dessous */
    boolean apply() {
        if (isRemote() && !check()) return false;
        config.setStorageMode(isRemote() ? StorageMode.REMOTE : StorageMode.LOCAL);
        // Repasser en local ne vide pas les réglages du serveur : ils resserviront.
        if (isRemote()) {
            config.setSftpHost(host.getText().trim());
            config.setSftpPort((Integer) port.getValue());
            config.setSftpUser(user.getText().trim());
            config.setSftpVaultKeyId(isFromVault() ? selectedKey().getId() : "");
            config.setSftpKeyPath(isFromVault() ? "" : keyPath.getText().trim());
            config.setSftpRemotePath(remotePath.getText().trim());
        }
        applied.setText(lang.getString("settings.applied"));
        onApply.run();
        return true;
    }

    private boolean check() {
        boolean complete = required(remotePathField, remotePath);
        if (isFromVault()) {
            vaultKeyField.setError(null);
            if (selectedKey() == null) {
                vaultKeyField.refuse(lang.getString(keys.isEmpty() ? "settings.no_vault_key" : "settings.choose_vault_key"));
                complete = false;
            }
        } else if (required(keyPathField, keyPath)) {
            File file = new File(keyPath.getText().trim());
            if (!file.isFile() || !file.canRead()) {
                keyPathField.refuse(lang.getString(file.isFile() ? "error.file_not_readable" : "error.file_not_found"));
                complete = false;
            }
        } else {
            complete = false;
        }
        complete &= required(userField, user);
        complete &= required(hostField, host);
        return complete;
    }

    private boolean required(FormField field, JTextField input) {
        field.setError(null);
        if (!input.getText().isBlank()) return true;
        field.refuse(lang.getString("error.field_required"));
        return false;
    }
}
