package com.passwordmanager.ui;

import com.passwordmanager.config.AppConfig;
import com.passwordmanager.config.ConfigManager;
import com.passwordmanager.config.EntryDisplay;
import com.passwordmanager.config.ThemeMode;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.DesktopSync;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.CappedColumn;
import com.passwordmanager.ui.components.FormField;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.RowGroup;
import com.passwordmanager.ui.components.SegmentedControl;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.VaultService;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Réglages, en quatre groupes. Un réglage vaut dès qu'on le change ; seule la connexion au serveur
 * attend « Appliquer », car une saisie à moitié faite couperait la synchro.
 */
final class SettingsPage extends JPanel {

    /** Ce que les réglages demandent à la fenêtre. */
    interface Host {
        /** Les réglages enregistrés doivent prendre effet. */
        void settingsChanged();

        /** Verrouiller, pour choisir un autre dossier de travail à l'ouverture. */
        void leaveForWorkspace();

        void changeMasterPassword();

        /** Le coffre a changé : l'enregistrer. */
        void categoriesChanged();
    }

    private static final int WIDTH = 680;
    private static final String[] LANGUAGES = {"fr", "en"};
    private static final ThemeMode[] THEMES = {ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK};
    private static final int SYNC_TAB = 3;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final AppConfig config;
    private final ConfigManager configManager;
    private final VaultService service;
    private final Host host;
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    final SegmentedControl tabs;
    final SegmentedControl display;
    final JComboBox<String> language = new JComboBox<>(new String[] {"Français", "English"});
    final JComboBox<String> theme;
    final JCheckBox favicons = new JCheckBox();
    final JSpinner autoLock;
    final JSpinner clipboard;
    final JTextField newCategory = new JTextField();
    final FormField newCategoryField;
    private final JPanel categoryList = new JPanel(new BorderLayout());
    private List<String> shownCategories;
    final SyncSettingsPanel sync;

    SettingsPage(AppConfig config, ConfigManager configManager, VaultService service, DesktopSync desktopSync, Host host) {
        super(new BorderLayout());
        this.config = config;
        this.configManager = configManager;
        this.service = service;
        this.host = host;

        display = new SegmentedControl(lang.getString("settings.display.list"), lang.getString("settings.display.table"));
        display.setSelectedIndex(config.getEntryDisplay().ordinal());
        display.onSelect(index -> {
            config.setEntryDisplay(EntryDisplay.values()[index]);
            apply();
        });
        language.setSelectedIndex(LANGUAGES[1].equals(config.getLanguage()) ? 1 : 0);
        language.addActionListener(e -> {
            String chosen = LANGUAGES[language.getSelectedIndex()];
            if (chosen.equals(config.getLanguage())) return;
            config.setLanguage(chosen);
            apply();
        });
        theme = new JComboBox<>(new String[] {lang.getString("settings.theme_system"),
            lang.getString("settings.theme_light"), lang.getString("settings.theme_dark")});
        theme.setSelectedIndex(List.of(THEMES).indexOf(config.getTheme()));
        theme.addActionListener(e -> {
            ThemeMode chosen = THEMES[theme.getSelectedIndex()];
            if (chosen == config.getTheme()) return;
            config.setTheme(chosen);
            apply();
        });
        favicons.setSelected(config.isFaviconsEnabled());
        favicons.addActionListener(e -> {
            config.setFaviconsEnabled(favicons.isSelected());
            apply();
        });
        autoLock = spinner(config.getAutoLockMinutes(), 1, 60, 1, config::setAutoLockMinutes);
        clipboard = spinner(config.getClipboardClearSeconds(), 5, 120, 5, config::setClipboardClearSeconds);
        newCategoryField = new FormField(lang.getString("category.new"), newCategory, categoryInput());
        sync = new SyncSettingsPanel(config, service, desktopSync, this::apply);

        content.add(page(general()), "0");
        content.add(page(categories()), "1");
        content.add(page(security()), "2");
        content.add(page(sync), "3");
        tabs = new SegmentedControl(lang.getString("settings.general"), lang.getString("settings.categories"),
            lang.getString("settings.security"), lang.getString("settings.sync"));
        tabs.onSelect(index -> cards.show(content, String.valueOf(index)));
        JPanel tabRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        tabRow.add(tabs);
        JPanel header = new JPanel(new BorderLayout(0, DesignTokens.SPACE_MD));
        header.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_LG, DesignTokens.SPACE_XL, 0, DesignTokens.SPACE_XL));
        header.add(Texts.heading(lang.getString("settings.title"), 20f), BorderLayout.NORTH);
        header.add(tabRow, BorderLayout.CENTER);
        add(header, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);
        refreshFromVault();
    }

    /** Montre la connexion au serveur. */
    void showSync() { tabs.click(SYNC_TAB); }

    private void apply() {
        configManager.saveConfig(config);
        host.settingsChanged();
    }

    private JSpinner spinner(int value, int min, int max, int step, java.util.function.IntConsumer change) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, min, max, step));
        spinner.addChangeListener(e -> {
            change.accept((Integer) spinner.getValue());
            apply();
        });
        return spinner;
    }

    private static JComponent page(JComponent rows) {
        return new CappedColumn(WIDTH, DesignTokens.SPACE_XL).row(rows).scrolling();
    }

    // ------------------------------------------------------------------
    // Groupes
    // ------------------------------------------------------------------

    private JComponent general() {
        JButton workspace = new JButton(lang.getString("settings.change"));
        workspace.addActionListener(e -> {
            int answer = JOptionPane.showConfirmDialog(this, lang.getString("settings.workspace_relogin"),
                lang.getString("settings.change_workspace"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (answer == JOptionPane.YES_OPTION) host.leaveForWorkspace();
        });
        return new RowGroup()
            .row(setting("settings.display", lang.getString("settings.display.help"), display))
            .row(setting("settings.theme", null, theme))
            .row(setting("settings.language", null, language))
            .row(setting("settings.favicons", lang.getString("settings.favicons.help"), favicons))
            .row(setting("settings.workspace", config.getLocalVaultDirectory(), workspace));
    }

    private JComponent security() {
        JButton change = new JButton(lang.getString("settings.change"));
        change.addActionListener(e -> host.changeMasterPassword());
        return new RowGroup()
            .row(setting("settings.master", lang.getString("settings.master.help"), change))
            .row(setting("settings.auto_lock", null, autoLock))
            .row(setting("settings.clipboard_clear", null, clipboard));
    }

    /** Une ligne : ce que c'est à gauche, de quoi le changer à droite. */
    private JComponent setting(String key, String help, JComponent control) {
        JPanel names = new JPanel(new BorderLayout());
        names.setOpaque(false);
        names.add(Texts.plain(lang.getString(key)), BorderLayout.CENTER);
        if (help != null) names.add(Texts.help(help), BorderLayout.SOUTH);
        control.getAccessibleContext().setAccessibleName(lang.getString(key));
        JPanel holder = new JPanel(new java.awt.GridBagLayout()); // centré en hauteur
        holder.setOpaque(false);
        holder.add(control);
        JPanel row = new JPanel(new BorderLayout(DesignTokens.SPACE_LG, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_XS, 0, DesignTokens.SPACE_XS, DesignTokens.SPACE_XS));
        row.add(names, BorderLayout.CENTER);
        row.add(holder, BorderLayout.EAST);
        return row;
    }

    // ------------------------------------------------------------------
    // Catégories
    // ------------------------------------------------------------------

    private JComponent categoryInput() {
        JButton add = Buttons.primary(lang.getString("category.add"));
        add.addActionListener(e -> addCategory());
        newCategory.addActionListener(e -> addCategory());
        JPanel row = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        row.setOpaque(false);
        row.add(newCategory, BorderLayout.CENTER);
        row.add(add, BorderLayout.EAST);
        return row;
    }

    private JComponent categories() {
        JPanel panel = new JPanel(new BorderLayout(0, DesignTokens.SPACE_LG));
        panel.add(newCategoryField, BorderLayout.NORTH);
        panel.add(categoryList, BorderLayout.CENTER);
        return panel;
    }

    /** Catégories et clés SSH ont pu changer, par une saisie ou une synchro. La saisie en cours est gardée. */
    void refreshFromVault() {
        sync.refreshKeys();
        List<String> names = new ArrayList<>(service.getVault().getCategories());
        if (names.equals(shownCategories)) return;
        shownCategories = names;
        categoryList.removeAll();
        if (names.isEmpty()) {
            categoryList.add(Texts.help(lang.getString("category.empty")), BorderLayout.NORTH);
        } else {
            RowGroup group = new RowGroup();
            for (String name : names) group.row(categoryRow(name));
            categoryList.add(group, BorderLayout.NORTH);
        }
        categoryList.revalidate();
        categoryList.repaint();
    }

    private JComponent categoryRow(String name) {
        JPanel row = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        row.setOpaque(false);
        JLabel label = Texts.plain(name);
        row.add(label, BorderLayout.CENTER);
        JButton delete = Buttons.icon(new LineIcon(LineIcon.Glyph.TRASH), lang.getString("category.delete"));
        delete.getAccessibleContext().setAccessibleName(lang.getString("category.delete") + " : " + name);
        delete.addActionListener(e -> confirmDeletion(name));
        row.add(delete, BorderLayout.EAST);
        return row;
    }

    private void addCategory() {
        String name = newCategory.getText().trim();
        if (name.isEmpty()) {
            newCategoryField.refuse(lang.getString("category.name_required"));
        } else if (service.getVault().getCategories().contains(name)) {
            newCategoryField.refuse(lang.getString("category.exists"));
        } else {
            service.addCategory(name);
            newCategory.setText("");
            host.categoriesChanged();
        }
    }

    private void confirmDeletion(String name) {
        Object[] options = {lang.getString("detail.delete"), lang.getString("common.cancel")};
        int answer = JOptionPane.showOptionDialog(this,
            SafeMessage.of(lang.getString("category.delete_confirm").replace("{0}", name)),
            lang.getString("category.delete"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1]);
        if (answer == 0 && !service.getVault().isWiped()) deleteCategory(name);
    }

    /** Ses entrées restent, sans catégorie. */
    void deleteCategory(String name) {
        List<String> ids = new ArrayList<>();
        for (PasswordEntry entry : service.getPasswordService().getActiveList()) {
            if (name.equals(entry.getCategory())) ids.add(entry.getId());
        }
        service.bulkChangeCategory(ids, "");
        service.removeCategory(name);
        host.categoriesChanged();
    }
}
