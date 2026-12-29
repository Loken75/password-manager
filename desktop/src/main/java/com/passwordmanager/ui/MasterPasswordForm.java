package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.FormField;
import com.passwordmanager.ui.components.SecretInput;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.util.PasswordValidator;
import com.passwordmanager.util.SecureWiper;

import javax.swing.JComponent;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.util.Arrays;
import java.util.function.Predicate;

/** Choix d'un mot de passe maître, à la création d'un coffre ou pour en changer. */
final class MasterPasswordForm implements FormDialog.Form {
    private static final int WIDTH = 460;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final FormGrid view = new FormGrid(WIDTH);
    private final Predicate<String> nameTaken;
    final JTextField name = new JTextField();
    final SecretInput current = new SecretInput();
    final SecretInput password = new SecretInput();
    final SecretInput confirmation = new SecretInput();
    final FormField nameField = new FormField(lang.getString("login.new_username"), name);
    final FormField currentField = new FormField(lang.getString("security.old_password"), current);
    final FormField passwordField = new FormField(lang.getString("security.new_password"), password);
    final FormField confirmationField = new FormField(lang.getString("security.confirm_password"), confirmation);
    private char[] acceptedCurrent;
    private char[] accepted;

    private MasterPasswordForm(Predicate<String> nameTaken) {
        this.nameTaken = nameTaken;
        view.row(nameTaken == null ? currentField : nameField);
        view.row(passwordField);
        view.row(confirmationField);
        view.row(Texts.help(lang.getString("security.password_requirements")));
        JTextArea warning = Texts.help(lang.getString("security.no_recovery"));
        warning.setForeground(DesignTokens.statusWeak());
        view.row(warning);
    }

    static MasterPasswordForm change() { return new MasterPasswordForm(null); }

    /** @param nameTaken dit si un coffre porte déjà ce nom */
    static MasterPasswordForm create(Predicate<String> nameTaken) { return new MasterPasswordForm(nameTaken); }

    String getName() { return name.getText().trim(); }

    /** Le mot de passe actuel saisi. L'appelant l'efface. */
    char[] takeCurrent() { return acceptedCurrent; }

    /** Le nouveau mot de passe. L'appelant l'efface. */
    char[] takePassword() { return accepted; }

    @Override public JComponent view() { return view; }
    @Override public JComponent firstField() { return nameTaken == null ? current : name; }

    @Override
    public void submit(Runnable done) {
        for (FormField field : new FormField[] {nameField, currentField, passwordField, confirmationField}) field.setError(null);
        if (nameTaken != null && !checkName()) return;
        if (nameTaken == null && isEmpty(current)) {
            currentField.refuse(lang.getString("error.empty_password"));
            return;
        }
        char[] first = password.getPassword();
        char[] second = confirmation.getPassword();
        boolean kept = false;
        try {
            if (!PasswordValidator.validate(first)) {
                passwordField.refuse(lang.getString("security.too_weak"));
            } else if (!Arrays.equals(first, second)) {
                confirmationField.refuse(lang.getString("security.password_mismatch"));
            } else {
                kept = true;
                accepted = first;
                if (nameTaken == null) acceptedCurrent = current.getPassword();
            }
        } finally {
            SecureWiper.wipe(second);
            if (!kept) SecureWiper.wipe(first);
        }
        if (kept) done.run();
    }

    private boolean checkName() {
        String key = getName().isEmpty() ? "error.empty_username"
            : !getName().matches("[a-zA-Z0-9_]+") ? "error.invalid_username"
            : nameTaken.test(getName()) ? "error.user_exists" : null;
        if (key != null) nameField.refuse(lang.getString(key));
        return key == null;
    }

    private static boolean isEmpty(JPasswordField field) { return field.getDocument().getLength() == 0; }

    @Override
    public void wipe() {
        SecretText.clear(current);
        SecretText.clear(password);
        SecretText.clear(confirmation);
    }
}
