package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.EntryEdit;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.BaseVaultService;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.VaultItem;
import com.passwordmanager.vault.VaultService;

import javax.swing.Icon;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import java.awt.Component;
import java.awt.Desktop;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Ce qu'on peut faire des entrées choisies, que ce soit depuis la liste, le tableau, un menu ou le
 * clavier. Toute question posée laisse le temps à une synchro ou au verrouillage de passer : la cible
 * est retenue par identifiant avant, et le coffre revérifié après.
 */
final class EntryActions {

    /** Questions posées à l'utilisateur. */
    interface Prompts {
        boolean confirmDeletion(String message);

        /** @return la catégorie choisie, vide pour aucune, ou {@code null} si l'utilisateur renonce */
        String chooseCategory(String message, List<String> categories);
    }

    private final LanguageManager lang = LanguageManager.getInstance();
    private final Component parent;
    private final VaultBrowser browser;
    private final VaultService service;
    private final Favicons favicons;
    private final Runnable onChanged;
    private final Consumer<String> notice;
    private final Prompts prompts;

    /**
     * @param onChanged enregistre le coffre
     * @param notice    montre brièvement qu'une valeur est copiée
     */
    EntryActions(Component parent, VaultBrowser browser, VaultService service, Favicons favicons,
                 Runnable onChanged, Consumer<String> notice, Prompts prompts) {
        this.parent = parent;
        this.browser = browser;
        this.service = service;
        this.favicons = favicons;
        this.onChanged = onChanged;
        this.notice = notice;
        this.prompts = prompts;
    }

    static Prompts dialogs(Component parent) {
        LanguageManager lang = LanguageManager.getInstance();
        return new Prompts() {
            @Override public boolean confirmDeletion(String message) {
                Object[] options = {lang.getString("detail.delete"), lang.getString("common.cancel")};
                return JOptionPane.showOptionDialog(parent, SafeMessage.of(message), lang.getString("vault.delete_entry"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1]) == 0;
            }

            @Override public String chooseCategory(String message, List<String> categories) {
                List<String> options = new ArrayList<>(categories);
                options.add(lang.getString("category.none"));
                Object chosen = JOptionPane.showInputDialog(parent, message, lang.getString("vault.bulk.changeCategory"),
                    JOptionPane.PLAIN_MESSAGE, null, options.toArray(), options.get(0));
                if (chosen == null) return null;
                int index = options.indexOf(chosen);
                return index == options.size() - 1 ? "" : categories.get(index);
            }
        };
    }

    // ------------------------------------------------------------------
    // Une entrée
    // ------------------------------------------------------------------

    void add(EntryType type) {
        VaultItem added = EntryDialogs.create(parent, type, service, categoryShown());
        if (added == null || browser.getVault().isWiped()) return;
        favicons.fetch(added, browser::refresh);
        saved(added);
    }

    void addKey(SshKeyForm.Source source) {
        SshKeyEntry added = EntryDialogs.createKey(parent, service, source);
        if (added != null && !browser.getVault().isWiped()) saved(added);
    }

    private String categoryShown() {
        return browser.getSection().kind() == VaultBrowser.Section.Kind.CATEGORY ? browser.getSection().category() : "";
    }

    void edit() {
        VaultItem item = browser.getSelected();
        if (item != null) edit(serviceOf(item), item);
    }

    private <T extends VaultItem> void edit(BaseVaultService<T> service, VaultItem item) {
        try (EntryEdit<T> edit = EntryEdit.open(service, item.getId())) {
            if (edit == null || !EntryDialogs.edit(parent, edit.getDraft(), this.service)) return;
            T saved = EntrySaver.save(parent, service, edit);
            if (browser.getVault().isWiped()) return;
            if (saved == null) {
                browser.refresh();
                return;
            }
            favicons.fetch(saved, browser::refresh);
            saved(saved);
        }
    }

    private void saved(VaultItem item) {
        browser.refresh();
        browser.reveal(item.getId());
        onChanged.run();
    }

    void duplicate() {
        VaultItem item = browser.getSelected();
        if (item == null) return;
        VaultItem copy = copyOf(item, lang.getString("menu.duplicate.prefix") + " " + item.getTitle());
        serviceOf(copy).addEntry(copy);
        saved(copy);
    }

    private static VaultItem copyOf(VaultItem item, String title) {
        char[] secret = EntryType.of(item).copySecret(item);
        try {
            if (item instanceof PasswordEntry) {
                PasswordEntry p = (PasswordEntry) item;
                return new PasswordEntry(title, p.getUsername(), p.getEmail(), secret, p.getUrl(), p.getNotes(),
                    p.getCategory(), p.getTags() == null ? null : new ArrayList<>(p.getTags()));
            }
            if (item instanceof AppEntry) return new AppEntry(title, ((AppEntry) item).getUsername(), secret, item.getNotes());
            SshKeyEntry key = (SshKeyEntry) item;
            SshKeyEntry copy = new SshKeyEntry(title, secret, key.getPublicKey(), key.getKeyType(), key.getFingerprint());
            copy.setNotes(key.getNotes());
            return copy;
        } finally {
            SecureWiper.wipe(secret);
        }
    }

    /** Une catégorie choisie dans le détail vaut tout de suite. */
    void setCategory(VaultItem item, String category) {
        if (service.bulkChangeCategory(List.of(item.getId()), category) > 0) changed();
    }

    // ------------------------------------------------------------------
    // Copie : une seule entrée à la fois
    // ------------------------------------------------------------------

    /** Clé publique d'une clé SSH, sinon identifiant ou, à défaut, e-mail. */
    void copyIdentifier() {
        VaultItem item = browser.getSelected();
        if (item == null) return;
        String value = identifierOf(item);
        if (value.isBlank()) return;
        if (item instanceof SshKeyEntry) SecureClipboard.copyPublic(value);
        else SecureClipboard.copyText(value);
        notice.accept(lang.getString(item instanceof SshKeyEntry ? "copied.public_key" : "copied.username"));
    }

    static String identifierOf(VaultItem item) {
        if (!(item instanceof SshKeyEntry)) return item.getSubtitle();
        String key = ((SshKeyEntry) item).getPublicKey();
        return key == null ? "" : key.trim();
    }

    void copySecret() {
        VaultItem item = browser.getSelected();
        if (item != null) copySecret(item);
    }

    void copySecret(VaultItem item) {
        EntryType type = EntryType.of(item);
        char[] secret = type.copySecret(item);
        try {
            if (secret == null || secret.length == 0) return;
            SecureClipboard.copyPassword(secret);
            notice.accept(lang.getString(type == EntryType.PASSWORD ? "copied.password"
                : type == EntryType.APP ? "copied.pin" : "copied.private_key"));
        } finally {
            SecureWiper.wipe(secret);
        }
    }

    void openUrl() {
        VaultItem item = browser.getSelected();
        if (!(item instanceof PasswordEntry)) return;
        String url = urlOf(((PasswordEntry) item).getUrl());
        if (url == null) return;
        try {
            Desktop.getDesktop().browse(new URI(url));
        } catch (Exception e) {
            notice.accept(lang.getString("error.open_url"));
        }
    }

    /** Adresse à ouvrir : seulement du web, un coffre importé peut contenir n'importe quoi. */
    static String urlOf(String url) {
        if (url == null || url.isBlank()) return null;
        String text = url.trim();
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") ? text : "https://" + text;
    }

    // ------------------------------------------------------------------
    // Une ou plusieurs entrées
    // ------------------------------------------------------------------

    void delete() {
        List<VaultItem> items = browser.getSelectedItems();
        if (items.isEmpty()) return;
        List<String> ids = ids(items);
        String message = items.size() == 1
            ? lang.getString("vault.delete_named").replace("{0}", items.get(0).getTitle())
            : lang.getString("vault.bulk.confirm.delete").replace("{0}", String.valueOf(items.size()));
        if (!prompts.confirmDeletion(message) || browser.getVault().isWiped()) return;
        for (BaseVaultService<?> each : services()) each.bulkDelete(ids);
        changed();
    }

    /** Tout mettre en favori, ou tout en retirer si toutes le sont déjà. */
    void toggleFavorite() { toggleFavorite(browser.getSelectedItems()); }

    void toggleFavorite(List<VaultItem> items) {
        if (items.isEmpty()) return;
        boolean favorite = !items.stream().allMatch(VaultItem::isFavorite);
        for (BaseVaultService<?> each : services()) each.bulkSetFavorite(ids(items), favorite);
        changed();
    }

    /** Seuls les mots de passe ont une catégorie. */
    boolean canChangeCategory() {
        return browser.getSelectedItems().stream().anyMatch(PasswordEntry.class::isInstance);
    }

    void changeCategory() {
        List<VaultItem> items = browser.getSelectedItems();
        List<VaultItem> passwords = items.stream().filter(PasswordEntry.class::isInstance).collect(Collectors.toList());
        if (passwords.isEmpty()) return;
        List<String> ids = ids(passwords);
        String message = lang.getString(passwords.size() == items.size() ? "category.choose" : "category.choose_partial")
            .replace("{0}", String.valueOf(passwords.size()));
        String category = prompts.chooseCategory(message, List.copyOf(browser.getVault().getCategories()));
        if (category == null || browser.getVault().isWiped()) return;
        service.bulkChangeCategory(ids, category);
        changed();
    }

    private void changed() {
        browser.refresh();
        onChanged.run();
    }

    private static List<String> ids(List<VaultItem> items) {
        return items.stream().map(VaultItem::getId).collect(Collectors.toList());
    }

    private List<BaseVaultService<?>> services() {
        return List.of(service.getPasswordService(), service.getAppService(), service.getSshKeyService());
    }

    @SuppressWarnings("unchecked")
    private BaseVaultService<VaultItem> serviceOf(VaultItem item) {
        BaseVaultService<?> found = item instanceof PasswordEntry ? service.getPasswordService()
            : item instanceof AppEntry ? service.getAppService() : service.getSshKeyService();
        return (BaseVaultService<VaultItem>) found;
    }

    // ------------------------------------------------------------------
    // Menus
    // ------------------------------------------------------------------

    /** Menu du bouton « Ajouter » : selon la rubrique, un type d'entrée ou une façon d'obtenir une clé. */
    JPopupMenu addMenu() {
        JPopupMenu menu = new JPopupMenu();
        if (browser.getSection().kind() == VaultBrowser.Section.Kind.SSH_KEYS) {
            menu.add(item("ssh.create", LineIcon.Glyph.KEY, Shortcuts.NEW, () -> addKey(SshKeyForm.Source.CREATE)));
            menu.add(item("ssh.import", LineIcon.Glyph.FILE, null, () -> addKey(SshKeyForm.Source.FILE)));
            menu.add(item("ssh.paste", LineIcon.Glyph.PASTE, null, () -> addKey(SshKeyForm.Source.PASTE)));
            return menu;
        }
        EntryType byDefault = browser.getSection().newEntryType();
        menu.add(item("type.password", LineIcon.Glyph.KEY, byDefault == EntryType.PASSWORD ? Shortcuts.NEW : null,
            () -> add(EntryType.PASSWORD)));
        menu.add(item("type.app", LineIcon.Glyph.DEVICE, byDefault == EntryType.APP ? Shortcuts.NEW : null,
            () -> add(EntryType.APP)));
        menu.add(item("type.ssh_key", LineIcon.Glyph.TERMINAL, null, () -> add(EntryType.SSH_KEY)));
        return menu;
    }

    /** Menu du clic droit, pour l'entrée choisie ou pour le lot. */
    JPopupMenu contextMenu() {
        JPopupMenu menu = new JPopupMenu();
        VaultItem item = browser.getSelected();
        if (item != null) {
            menu.add(item("detail.modify", LineIcon.Glyph.EDIT, Shortcuts.EDIT, this::edit));
            menu.addSeparator();
            if (!identifierOf(item).isBlank()) {
                menu.add(item(copyIdentifierKey(item), LineIcon.Glyph.COPY, Shortcuts.COPY_IDENTIFIER, this::copyIdentifier));
            }
            menu.add(item(copySecretKey(item), LineIcon.Glyph.COPY, Shortcuts.COPY_SECRET, this::copySecret));
            if (item instanceof PasswordEntry && urlOf(((PasswordEntry) item).getUrl()) != null) {
                menu.add(item("menu.open.url", LineIcon.Glyph.GLOBE, null, this::openUrl));
            }
            menu.addSeparator();
        }
        JMenuItem favorite = item(allFavorites() ? "favorite.remove" : "favorite.add", LineIcon.Glyph.STAR, null, this::toggleFavorite);
        menu.add(favorite);
        if (canChangeCategory()) menu.add(item("vault.bulk.changeCategory", LineIcon.Glyph.TAG, null, this::changeCategory));
        if (item != null) menu.add(item("detail.duplicate", LineIcon.Glyph.DUPLICATE, null, this::duplicate));
        menu.addSeparator();
        menu.add(item("detail.delete", LineIcon.Glyph.TRASH, Shortcuts.DELETE, this::delete));
        return menu;
    }

    boolean allFavorites() { return browser.getSelectedItems().stream().allMatch(VaultItem::isFavorite); }

    static String copyIdentifierKey(VaultItem item) {
        return item instanceof SshKeyEntry ? "settings.copy_public_key"
            : isIdentifiedByEmail(item) ? "entry.copy_email" : "entry.copy_username";
    }

    static String identifierNameKey(VaultItem item) {
        return item instanceof SshKeyEntry ? "ssh.public_key" : isIdentifiedByEmail(item) ? "entry.email" : "entry.username";
    }

    private static boolean isIdentifiedByEmail(VaultItem item) {
        return item instanceof PasswordEntry && isBlank(((PasswordEntry) item).getUsername())
            && !isBlank(((PasswordEntry) item).getEmail());
    }

    static String secretNameKey(VaultItem item) {
        return item instanceof SshKeyEntry ? "ssh.private_key" : item instanceof AppEntry ? "entry.pin" : "entry.password";
    }

    static String copySecretKey(VaultItem item) {
        return item instanceof SshKeyEntry ? "entry.copy_private_key"
            : item instanceof AppEntry ? "entry.copy_pin" : "entry.copy_password";
    }

    private static boolean isBlank(String text) { return text == null || text.isBlank(); }

    private JMenuItem item(String key, LineIcon.Glyph glyph, KeyStroke shortcut, Runnable action) {
        return menuItem(lang.getString(key), new LineIcon(glyph, 16), shortcut, action);
    }

    static JMenuItem menuItem(String text, Icon icon, KeyStroke shortcut, Runnable action) {
        JMenuItem item = new JMenuItem(text, icon);
        // Le raccourci n'est qu'affiché : celui qui agit est dans la barre de menus.
        if (shortcut != null) item.setAccelerator(shortcut);
        item.addActionListener(e -> action.run());
        return item;
    }
}
