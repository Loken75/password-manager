package com.passwordmanager.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.passwordmanager.config.EntryDisplay;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.VaultService;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.function.Consumer;

/**
 * Page du coffre, dans l'un ou l'autre affichage. {@link VaultBrowser} et {@link EntryActions} restent
 * les mêmes quand on en change : recherche, tri, filtres et sélection sont gardés.
 */
final class VaultPage extends JPanel {
    private final VaultBrowser browser;
    private final EntryActions actions;
    private final Favicons favicons;
    private final Runnable onRowsChanged;
    private final JTextField search = new JTextField();
    private EntryDisplay display;
    private EntryView view;
    private Runnable onSearch = () -> { };

    /**
     * @param onChanged     enregistre le coffre après une action de l'utilisateur
     * @param onRowsChanged prévenu quand les lignes ou les compteurs ont pu changer
     */
    VaultPage(VaultService service, Favicons favicons, EntryDisplay display, Runnable onChanged,
              Runnable onRowsChanged, Consumer<String> notice, EntryActions.Prompts prompts) {
        super(new BorderLayout());
        this.browser = new VaultBrowser(service.getVault());
        this.favicons = favicons;
        this.onRowsChanged = onRowsChanged;
        this.actions = new EntryActions(this, browser, service, favicons, onChanged, notice,
            prompts != null ? prompts : EntryActions.dialogs(this));
        browser.setListener(new VaultBrowser.Listener() {
            @Override public void rowsChanged() {
                if (!search.getText().equals(browser.getText())) search.setText(browser.getText());
                if (view != null) view.rowsChanged();
                VaultPage.this.onRowsChanged.run();
            }
            @Override public void selectionChanged() {
                if (view != null) view.selectionChanged();
            }
        });
        initSearch();
        setDisplay(display);
    }

    private void initSearch() {
        LanguageManager lang = LanguageManager.getInstance();
        String prompt = lang.getString("search.everywhere");
        search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, prompt);
        search.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON,
            new LineIcon(LineIcon.Glyph.SEARCH, 16).colored(DesignTokens.onSurfaceFaint()));
        search.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        search.setToolTipText(Shortcuts.tooltip(prompt, Shortcuts.SEARCH));
        search.getAccessibleContext().setAccessibleName(prompt);
        search.setPreferredSize(new Dimension(440, search.getPreferredSize().height));
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { searchChanged(); }
            @Override public void removeUpdate(DocumentEvent e) { searchChanged(); }
            @Override public void changedUpdate(DocumentEvent e) { searchChanged(); }
        });
        bind(search, KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), () -> view.focusRows());
        bind(search, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), () -> view.focusRows());
        bind(search, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), () -> search.setText(""));
    }

    private static void bind(JComponent component, KeyStroke key, Runnable action) {
        component.getInputMap().put(key, key);
        component.getActionMap().put(key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { action.run(); }
        });
    }

    private void searchChanged() {
        if (search.getText().equals(browser.getText())) return;
        browser.search(search.getText());
        onSearch.run();
    }

    /** Appelé quand l'utilisateur tape une recherche, pour montrer cette page. */
    void setOnSearch(Runnable onSearch) { this.onSearch = onSearch; }

    void setDisplay(EntryDisplay display) {
        if (display == this.display) return;
        if (view != null) {
            view.detail.hideSecret();
            view.detach();
        }
        this.display = display;
        boolean list = display == EntryDisplay.LIST;
        view = null;
        browser.setFavoritesFirst(list); // un tableau suit exactement la colonne triée
        EntryDetailPanel detail = new EntryDetailPanel(browser, actions, favicons, !list);
        view = list ? new EntryListView(browser, actions, detail, favicons)
            : new EntryTableView(browser, actions, detail, favicons);
        removeAll();
        add(view, BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    VaultBrowser getBrowser() { return browser; }
    EntryActions getActions() { return actions; }
    JTextField getSearchField() { return search; }
    EntryView getView() { return view; }

    void hideSecret() { view.detail.hideSecret(); }
}
