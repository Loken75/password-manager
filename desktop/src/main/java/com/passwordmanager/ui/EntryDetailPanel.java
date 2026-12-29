package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.ui.components.Avatar;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.CappedColumn;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.RowGroup;
import com.passwordmanager.ui.components.SecretFieldPanel;
import com.passwordmanager.ui.components.StrengthMeter;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.AppFonts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.VaultItem;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

/**
 * L'entrée choisie : à droite de la liste, ou sous le tableau sur deux colonnes. Reconstruit à chaque
 * changement d'entrée ou de contenu, donc un secret montré est toujours remasqué.
 */
final class EntryDetailPanel extends JPanel {
    private static final int MAX_WIDTH = 720;
    private static final int MAX_WIDTH_IN_COLUMNS = 1100;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final VaultBrowser browser;
    private final EntryActions actions;
    private final Favicons favicons;
    private final boolean inColumns;
    private SecretFieldPanel secret;

    EntryDetailPanel(VaultBrowser browser, EntryActions actions, Favicons favicons, boolean inColumns) {
        super(new BorderLayout());
        this.browser = browser;
        this.actions = actions;
        this.favicons = favicons;
        this.inColumns = inColumns;
        setBackground(DesignTokens.surface());
        refresh();
    }

    void hideSecret() {
        if (secret != null) secret.hideSecret();
    }

    void refresh() {
        hideSecret();
        secret = null;
        removeAll();
        VaultItem item = browser.getSelected();
        if (item != null) show(item);
        else if (browser.getSelectedItems().size() > 1) showSelectionCount();
        revalidate();
        repaint();
    }

    /** Dans la liste, les actions en lot sont ici ; dans le tableau, elles sont dans sa barre d'outils. */
    private void showSelectionCount() {
        CappedColumn column = new CappedColumn(MAX_WIDTH, DesignTokens.SPACE_XL);
        column.setBackground(DesignTokens.surface());
        column.row(Texts.heading(lang.getString("vault.bulk.selected")
            .replace("{0}", String.valueOf(browser.getSelectedItems().size())), 18f));
        if (!inColumns) {
            for (JButton button : bulkButtons(browser, actions)) {
                column.gap(DesignTokens.SPACE_SM);
                column.row(button);
            }
            column.gap(DesignTokens.SPACE_SM);
            column.row(button(lang.getString("vault.bulk.clear"), LineIcon.Glyph.CLOSE, () -> browser.markAll(false)));
        }
        add(column, BorderLayout.CENTER);
    }

    static List<JButton> bulkButtons(VaultBrowser browser, EntryActions actions) {
        LanguageManager lang = LanguageManager.getInstance();
        List<JButton> buttons = new ArrayList<>();
        buttons.add(button(lang.getString(actions.allFavorites() ? "favorite.remove" : "favorite.add"),
            LineIcon.Glyph.STAR, actions::toggleFavorite));
        JButton category = button(lang.getString("vault.bulk.changeCategory"), LineIcon.Glyph.TAG, actions::changeCategory);
        category.setEnabled(actions.canChangeCategory());
        buttons.add(category);
        JButton delete = button(lang.getString("detail.delete"), LineIcon.Glyph.TRASH, actions::delete);
        delete.setForeground(DesignTokens.statusWeak());
        buttons.add(delete);
        return buttons;
    }

    static JButton button(String text, LineIcon.Glyph glyph, Runnable action) {
        JButton button = new JButton(text, new LineIcon(glyph, 16));
        button.addActionListener(e -> action.run());
        return button;
    }

    private void show(VaultItem item) {
        CappedColumn column = new CappedColumn(inColumns ? MAX_WIDTH_IN_COLUMNS : MAX_WIDTH, DesignTokens.SPACE_LG);
        column.setBackground(DesignTokens.surface());
        column.row(header(item)).gap(DesignTokens.SPACE_MD);
        RowGroup fields = new RowGroup(inColumns ? 2 : 1);
        if (item instanceof PasswordEntry) addFields(fields, (PasswordEntry) item);
        else if (item instanceof AppEntry) addFields(fields, (AppEntry) item);
        else addFields(fields, (SshKeyEntry) item);
        if (!isBlank(item.getNotes())) fields.row(textField("entry.notes", item.getNotes(), null, false), true);
        column.row(fields).gap(DesignTokens.SPACE_MD);
        column.row(Texts.help(lang.getString("entry.dates").replace("{0}", SyncDates.day(item.getCreatedAt()))
            .replace("{1}", SyncDates.day(item.getUpdatedAt()))));
        JScrollPane scroll = column.scrolling();
        scroll.getViewport().setBackground(DesignTokens.surface());
        add(scroll, BorderLayout.CENTER);
    }

    // ------------------------------------------------------------------
    // En-tête
    // ------------------------------------------------------------------

    private JComponent header(VaultItem item) {
        Font font = UIManager.getFont("Label.font");
        JTextArea title = Texts.wrapping(item.getTitle(), font.deriveFont(Font.BOLD, 18f), DesignTokens.onSurface());
        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        names.add(title);
        String category = item instanceof PasswordEntry ? ((PasswordEntry) item).getCategory() : null;
        names.add(Texts.caption(Labels.of(EntryType.of(item)) + (isBlank(category) ? "" : " · " + category)));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        buttons.setOpaque(false);
        JButton favorite = Buttons.icon(LineIcon.star(18, item.isFavorite()),
            lang.getString(item.isFavorite() ? "favorite.remove" : "favorite.add"));
        favorite.addActionListener(e -> actions.toggleFavorite());
        JButton duplicate = Buttons.icon(new LineIcon(LineIcon.Glyph.DUPLICATE), lang.getString("detail.duplicate"));
        duplicate.addActionListener(e -> actions.duplicate());
        JButton delete = Buttons.icon(new LineIcon(LineIcon.Glyph.TRASH),
            Shortcuts.tooltip(lang.getString("detail.delete"), Shortcuts.DELETE));
        delete.addActionListener(e -> actions.delete());
        JButton edit = new JButton(lang.getString("detail.modify"), new LineIcon(LineIcon.Glyph.EDIT, 16));
        edit.setToolTipText(Shortcuts.tooltip(lang.getString("detail.modify"), Shortcuts.EDIT));
        edit.addActionListener(e -> actions.edit());
        buttons.add(favorite);
        buttons.add(duplicate);
        buttons.add(delete);
        buttons.add(Box.createHorizontalStrut(DesignTokens.SPACE_XS));
        buttons.add(edit);

        JPanel identity = new JPanel(new BorderLayout(DesignTokens.SPACE_MD, 0));
        identity.setOpaque(false);
        identity.add(top(new Avatar(44).set(item.getTitle(), favicons.of(item))), BorderLayout.WEST);
        identity.add(names, BorderLayout.CENTER);
        return new Header(identity, buttons);
    }

    /** Les actions à droite du titre, ou dessous s'il ne reste pas assez de place pour lui. */
    private static final class Header extends JPanel {
        private static final int MIN_TITLE_WIDTH = 300;
        private final JComponent identity;
        private final JComponent buttons;

        Header(JComponent identity, JComponent buttons) {
            super(null);
            this.identity = identity;
            this.buttons = buttons;
            setOpaque(false);
            add(identity);
            add(buttons);
        }

        private boolean isStacked() {
            return getWidth() > 0 && getWidth() - buttons.getPreferredSize().width < MIN_TITLE_WIDTH;
        }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            boolean resized = width != getWidth();
            super.setBounds(x, y, width, height);
            if (resized) revalidate(); // la hauteur dépend de la largeur
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension title = identity.getPreferredSize();
            Dimension side = buttons.getPreferredSize();
            return isStacked() ? new Dimension(title.width, title.height + DesignTokens.SPACE_SM + side.height)
                : new Dimension(title.width + side.width, Math.max(title.height, side.height));
        }

        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }

        @Override
        public void doLayout() {
            Dimension side = buttons.getPreferredSize();
            if (isStacked()) {
                identity.setBounds(0, 0, getWidth(), getHeight() - side.height - DesignTokens.SPACE_SM);
                buttons.setBounds(getWidth() - side.width, getHeight() - side.height, side.width, side.height);
            } else {
                identity.setBounds(0, 0, getWidth() - side.width - DesignTokens.SPACE_SM, getHeight());
                buttons.setBounds(getWidth() - side.width, 0, side.width, side.height);
            }
        }
    }

    /** Garde un composant en haut quand le titre prend plusieurs lignes. */
    private static JComponent top(JComponent component) {
        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.add(component, BorderLayout.NORTH);
        return holder;
    }

    // ------------------------------------------------------------------
    // Champs
    // ------------------------------------------------------------------

    private void addFields(RowGroup fields, PasswordEntry entry) {
        addText(fields, "entry.username", entry.getUsername());
        addText(fields, "entry.email", entry.getEmail());
        StrengthMeter strength = new StrengthMeter();
        char[] value = entry.getPassword();
        strength.update(value);
        SecureWiper.wipe(value);
        SecretFieldPanel password = secretField("entry.password", entry);
        password.addBelow(strength);
        fields.row(password);
        if (!isBlank(entry.getUrl())) {
            JButton open = Buttons.icon(new LineIcon(LineIcon.Glyph.GLOBE), lang.getString("menu.open.url"));
            open.addActionListener(e -> actions.openUrl());
            fields.row(textField("entry.url", entry.getUrl(),
                beside(open, copyButton("entry.url", () -> SecureClipboard.copyText(entry.getUrl()))), true));
        }
        fields.row(categoryField(entry));
        if (entry.getTags() != null && !entry.getTags().isEmpty()) {
            fields.row(textField("entry.tags_short", String.join(", ", entry.getTags()), null, false));
        }
    }

    private void addFields(RowGroup fields, AppEntry entry) {
        addText(fields, "entry.username", entry.getUsername());
        fields.row(secretField("entry.pin", entry));
    }

    private void addFields(RowGroup fields, SshKeyEntry entry) {
        if (!isBlank(entry.getKeyType())) fields.row(textField("ssh.key_type", entry.getKeyType(), null, false));
        if (!isBlank(entry.getFingerprint())) {
            fields.row(textField("ssh.fingerprint", entry.getFingerprint(),
                copyButton("ssh.fingerprint", () -> SecureClipboard.copyPublic(entry.getFingerprint())), true));
        }
        if (!isBlank(entry.getPublicKey())) {
            fields.row(textField("ssh.public_key", entry.getPublicKey().trim(),
                copyButton("ssh.public_key", () -> SecureClipboard.copyPublic(entry.getPublicKey().trim())), true), true);
        }
        fields.row(secretField("ssh.private_key", entry), true);
    }

    private void addText(RowGroup fields, String key, String value) {
        if (isBlank(value)) return;
        fields.row(textField(key, value, copyButton(key, () -> SecureClipboard.copyText(value)), true));
    }

    private JButton copyButton(String nameKey, Runnable copy) {
        return Buttons.copyButton(lang.getString("entry.copy"), lang.getString("common.copied"),
            lang.getString("entry.copy") + " : " + lang.getString(nameKey), copy);
    }

    private static JComponent beside(JButton left, JButton right) {
        JPanel both = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        both.setOpaque(false);
        both.add(left);
        both.add(right);
        return both;
    }

    /** @param exact valeur à recopier au caractère près : en police à chasse fixe */
    private JPanel textField(String key, String value, JComponent action, boolean exact) {
        JTextArea text = exact ? Texts.wrapping(value, AppFonts.mono(), DesignTokens.onSurface()) : Texts.wrapping(value);
        text.setWrapStyleWord(!exact);
        return field(key, text, action);
    }

    private SecretFieldPanel secretField(String key, VaultItem item) {
        EntryType type = EntryType.of(item);
        secret = new SecretFieldPanel(lang.getString(key), () -> type.copySecret(item));
        return secret;
    }

    private JPanel categoryField(PasswordEntry entry) {
        List<String> values = new ArrayList<>(browser.getVault().getCategories());
        String current = entry.getCategory() == null ? "" : entry.getCategory();
        if (!current.isEmpty() && !values.contains(current)) values.add(current);
        JComboBox<String> category = new JComboBox<>();
        category.putClientProperty("html.disable", Boolean.TRUE);
        category.addItem(lang.getString("category.none"));
        values.forEach(category::addItem);
        category.setSelectedIndex(values.indexOf(current) + 1);
        category.getAccessibleContext().setAccessibleName(lang.getString("entry.category"));
        category.addActionListener(e -> {
            int index = category.getSelectedIndex();
            String chosen = index <= 0 ? "" : values.get(index - 1);
            if (!chosen.equals(current)) actions.setCategory(entry, chosen);
        });
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.add(category);
        return field("entry.category", left, null);
    }

    private JPanel field(String key, JComponent value, JComponent action) {
        JPanel named = new JPanel(new BorderLayout(0, 2));
        named.setOpaque(false);
        named.add(Texts.caption(lang.getString(key)), BorderLayout.NORTH);
        named.add(value, BorderLayout.CENTER);
        JPanel field = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        field.setOpaque(false);
        field.add(named, BorderLayout.CENTER);
        if (action != null) {
            field.add(top(action), BorderLayout.EAST);
        }
        return field;
    }

    private static boolean isBlank(String text) { return text == null || text.isBlank(); }
}
