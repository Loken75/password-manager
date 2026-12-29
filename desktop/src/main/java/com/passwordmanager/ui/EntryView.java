package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.EmptyStatePanel;
import com.passwordmanager.ui.components.LineIcon;

import javax.swing.InputMap;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.event.KeyEvent;

/**
 * Une présentation du coffre : la liste ou le tableau. Elle dessine ce que dit {@link VaultBrowser} et
 * délègue tout à {@link EntryActions}.
 */
abstract class EntryView extends JPanel {
    protected final LanguageManager lang = LanguageManager.getInstance();
    protected final VaultBrowser browser;
    protected final EntryActions actions;
    protected final EntryDetailPanel detail;
    /** Les lignes, ou ce qui les remplace s'il n'y en a pas. */
    protected final JPanel rowsHost = new JPanel(new BorderLayout());

    EntryView(VaultBrowser browser, EntryActions actions, EntryDetailPanel detail) {
        super(new BorderLayout());
        this.browser = browser;
        this.actions = actions;
        this.detail = detail;
    }

    /** Les lignes du modèle ont changé ; la sélection suit juste après. */
    abstract void rowsChanged();

    void selectionChanged() { detail.refresh(); }

    /** Quitte la sélection partagée : cet affichage est remplacé par l'autre. */
    abstract void detach();

    /** Donne le clavier aux lignes. */
    abstract void focusRows();

    protected final void showRows(JComponent rows) {
        JComponent shown = browser.getRows().isEmpty() ? emptyState() : rows;
        if (rowsHost.getComponentCount() == 1 && rowsHost.getComponent(0) == shown) return;
        rowsHost.removeAll();
        rowsHost.add(shown, BorderLayout.CENTER);
        rowsHost.revalidate();
        rowsHost.repaint();
    }

    private JComponent emptyState() {
        if (browser.isNarrowed()) {
            JButton clear = new JButton(lang.getString("empty.clear"));
            clear.addActionListener(e -> browser.clearSearchAndFilters());
            String text = browser.getText().trim();
            return new EmptyStatePanel(LineIcon.Glyph.SEARCH,
                text.isEmpty() ? lang.getString("empty.no_match") : lang.getString("empty.no_result").replace("{0}", text),
                lang.getString("empty.no_result_help"), clear);
        }
        boolean favorites = browser.getSection().kind() == VaultBrowser.Section.Kind.FAVORITES;
        return new EmptyStatePanel(favorites ? LineIcon.Glyph.STAR : LineIcon.Glyph.KEY, lang.getString("empty.title"),
            lang.getString(favorites ? "empty.favorites_help" : "empty.help"), favorites ? null : addButton());
    }

    protected final JButton addButton() {
        boolean key = browser.getSection().kind() == VaultBrowser.Section.Kind.SSH_KEYS;
        JButton add = Buttons.primary(lang.getString(key ? "ssh.add" : "entry.add"));
        add.setIcon(new LineIcon(LineIcon.Glyph.PLUS, 16));
        add.setToolTipText(Shortcuts.tooltip(add.getText(), Shortcuts.NEW));
        add.addActionListener(e -> actions.addMenu().show(add, 0, add.getHeight() + 2));
        return add;
    }

    /**
     * Swing copierait la ligne avec son propre Ctrl+C, hors de SecureClipboard. Entrée modifie, au lieu
     * de descendre d'une ligne.
     */
    protected final void installKeys(JComponent rows, int condition) {
        rows.setTransferHandler(null);
        InputMap keys = rows.getInputMap(condition);
        for (KeyStroke key : new KeyStroke[] {Shortcuts.COPY_IDENTIFIER, Shortcuts.COPY_SECRET,
            KeyStroke.getKeyStroke("ctrl X"), KeyStroke.getKeyStroke("ctrl V"), KeyStroke.getKeyStroke("ctrl INSERT")}) {
            keys.put(key, "none");
        }
        keys.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "editEntry");
        rows.getActionMap().put("editEntry", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { actions.edit(); }
        });
    }
}
