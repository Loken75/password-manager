package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.FormField;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.SecretInput;
import com.passwordmanager.ui.components.StrengthMeter;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.PasswordEntry;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** Saisie d'un mot de passe : une entrée neuve, ou la copie d'une entrée à modifier. */
final class PasswordForm implements FormDialog.Form {
    private static final int WIDTH = 600;

    private final LanguageManager lang = LanguageManager.getInstance();
    final JTextField title = new JTextField();
    final JTextField username = new JTextField();
    final JTextField email = new JTextField();
    final SecretInput password = new SecretInput();
    final JTextField url = new JTextField();
    final JComboBox<String> category = new JComboBox<>();
    final JTextField tags = new JTextField();
    final JTextArea notes = new JTextArea(4, 20);
    final FormField titleField;
    final FormField passwordField;
    private final StrengthMeter strength = new StrengthMeter();
    private final FormGrid view = new FormGrid(WIDTH);
    /** Catégories proposées, après « Sans catégorie » en tête. */
    private final List<String> categories;
    private PasswordEntry entry;

    /** @param draft copie à modifier, ou {@code null} pour une entrée neuve */
    PasswordForm(PasswordEntry draft, List<String> knownCategories, String initialCategory) {
        entry = draft;
        String current = draft == null ? initialCategory : draft.getCategory() == null ? "" : draft.getCategory();
        categories = new ArrayList<>(knownCategories);
        // Venue d'un autre appareil : la proposer, sinon enregistrer la changerait sans le dire.
        if (!current.isEmpty() && !categories.contains(current)) categories.add(current);
        category.addItem(lang.getString("category.none"));
        categories.forEach(category::addItem);
        category.setSelectedIndex(categories.indexOf(current) + 1);
        category.putClientProperty("html.disable", Boolean.TRUE);

        JButton generate = new JButton(lang.getString("entry.generate"), new LineIcon(LineIcon.Glyph.DICE, 16));
        generate.addActionListener(e -> generate());
        JPanel secretRow = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, DesignTokens.SPACE_SM));
        secretRow.setOpaque(false);
        secretRow.add(password, BorderLayout.CENTER);
        secretRow.add(generate, BorderLayout.EAST);
        secretRow.add(strength, BorderLayout.SOUTH);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);

        titleField = new FormField(lang.getString("entry.title"), title);
        passwordField = new FormField(lang.getString("entry.password"), password, secretRow);
        view.row(titleField);
        view.row(new FormField(lang.getString("entry.username"), username), new FormField(lang.getString("entry.email"), email));
        view.row(passwordField);
        view.row(new FormField(lang.getString("entry.url"), url), new FormField(lang.getString("entry.category"), category));
        view.row(new FormField(lang.getString("entry.tags"), tags));
        view.growing(new FormField(lang.getString("entry.notes"), notes, new JScrollPane(notes)));

        password.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { updateStrength(); }
            @Override public void removeUpdate(DocumentEvent e) { updateStrength(); }
            @Override public void changedUpdate(DocumentEvent e) { updateStrength(); }
        });
        if (draft != null) fill(draft);
    }

    private void fill(PasswordEntry draft) {
        title.setText(draft.getTitle());
        username.setText(draft.getUsername());
        email.setText(draft.getEmail());
        url.setText(draft.getUrl());
        notes.setText(draft.getNotes());
        notes.setCaretPosition(0);
        if (draft.getTags() != null) tags.setText(String.join(", ", draft.getTags()));
        char[] secret = draft.getPassword();
        if (secret != null) SecretText.set(password, secret);
        SecureWiper.wipe(secret);
    }

    private void updateStrength() {
        char[] secret = password.getPassword();
        strength.update(secret);
        SecureWiper.wipe(secret);
    }

    private void generate() {
        char[] generated = PasswordGeneratorForm.choose(view);
        if (generated != null) SecretText.set(password, generated);
        SecureWiper.wipe(generated);
    }

    /** L'entrée saisie, une fois {@link #submit} passé. */
    PasswordEntry getEntry() { return entry; }

    @Override public JComponent view() { return view; }
    @Override public JComponent firstField() { return title; }

    @Override
    public void submit(Runnable done) {
        titleField.setError(null);
        passwordField.setError(null);
        boolean noTitle = title.getText().isBlank();
        boolean noPassword = password.getDocument().getLength() == 0;
        if (noPassword) passwordField.refuse(lang.getString("entry.password_required"));
        if (noTitle) titleField.refuse(lang.getString("entry.title_required"));
        if (noTitle || noPassword) return;
        if (entry == null) entry = new PasswordEntry();
        entry.setTitle(title.getText().trim());
        entry.setUsername(username.getText().trim());
        entry.setEmail(email.getText().trim());
        entry.setUrl(url.getText().trim());
        entry.setNotes(notes.getText());
        entry.setCategory(category.getSelectedIndex() <= 0 ? "" : categories.get(category.getSelectedIndex() - 1));
        entry.setTags(Arrays.stream(tags.getText().split(",")).map(String::trim)
            .filter(tag -> !tag.isEmpty()).distinct().collect(Collectors.toList()));
        char[] secret = password.getPassword();
        entry.setPassword(secret);
        SecureWiper.wipe(secret);
        done.run();
    }

    @Override public void wipe() { SecretText.clear(password); }
}
