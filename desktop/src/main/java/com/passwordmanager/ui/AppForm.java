package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.FormField;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.SecretInput;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.AppEntry;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.security.SecureRandom;

/** Saisie du code PIN d'une application. */
final class AppForm implements FormDialog.Form {
    private static final int WIDTH = 460;
    private static final int MIN_PIN = 4;
    private static final int MAX_PIN = 6;

    private final LanguageManager lang = LanguageManager.getInstance();
    final JTextField title = new JTextField();
    final JTextField username = new JTextField();
    final SecretInput pin = new SecretInput();
    final JTextArea notes = new JTextArea(4, 20);
    final FormField titleField;
    private final FormGrid view = new FormGrid(WIDTH);
    private AppEntry entry;

    /** @param draft copie à modifier, ou {@code null} pour une entrée neuve */
    AppForm(AppEntry draft) {
        entry = draft;
        JButton generate = new JButton(lang.getString("entry.generate"), new LineIcon(LineIcon.Glyph.DICE, 16));
        generate.addActionListener(e -> {
            char[] generated = randomPin();
            SecretText.set(pin, generated);
            SecureWiper.wipe(generated);
        });
        JPanel pinRow = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        pinRow.setOpaque(false);
        pinRow.add(pin, BorderLayout.CENTER);
        pinRow.add(generate, BorderLayout.EAST);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);

        titleField = new FormField(lang.getString("entry.title"), title);
        view.row(titleField);
        view.row(new FormField(lang.getString("entry.username"), username));
        view.row(new FormField(lang.getString("entry.pin"), pin, pinRow));
        view.growing(new FormField(lang.getString("entry.notes"), notes, new JScrollPane(notes)));
        if (draft == null) return;
        title.setText(draft.getTitle());
        username.setText(draft.getUsername());
        notes.setText(draft.getNotes());
        notes.setCaretPosition(0);
        char[] secret = draft.getPin();
        if (secret != null) SecretText.set(pin, secret);
        SecureWiper.wipe(secret);
    }

    static char[] randomPin() {
        SecureRandom random = new SecureRandom();
        char[] digits = new char[MIN_PIN + random.nextInt(MAX_PIN - MIN_PIN + 1)];
        for (int i = 0; i < digits.length; i++) digits[i] = (char) ('0' + random.nextInt(10));
        return digits;
    }

    /** L'entrée saisie, une fois {@link #submit} passé. */
    AppEntry getEntry() { return entry; }

    @Override public JComponent view() { return view; }
    @Override public JComponent firstField() { return title; }

    @Override
    public void submit(Runnable done) {
        if (title.getText().isBlank()) {
            titleField.refuse(lang.getString("entry.title_required"));
            return;
        }
        if (entry == null) entry = new AppEntry();
        entry.setTitle(title.getText().trim());
        entry.setUsername(username.getText().trim());
        entry.setNotes(notes.getText());
        char[] secret = pin.getPassword();
        entry.setPin(secret);
        SecureWiper.wipe(secret);
        done.run();
    }

    @Override public void wipe() { SecretText.clear(pin); }
}
