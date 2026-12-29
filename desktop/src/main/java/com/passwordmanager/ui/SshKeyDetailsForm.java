package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.FormField;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.vault.SshKeyEntry;

import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** Modification d'une clé SSH : son nom et ses notes. Le reste vient de la clé elle-même. */
final class SshKeyDetailsForm implements FormDialog.Form {
    private static final int WIDTH = 460;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final SshKeyEntry draft;
    private final FormGrid view = new FormGrid(WIDTH);
    final JTextField name = new JTextField();
    final JTextArea notes = new JTextArea(5, 20);
    final FormField nameField;

    SshKeyDetailsForm(SshKeyEntry draft) {
        this.draft = draft;
        name.setText(draft.getTitle());
        notes.setText(draft.getNotes());
        notes.setCaretPosition(0);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        nameField = new FormField(lang.getString("ssh.key_name"), name);
        view.row(nameField);
        view.growing(new FormField(lang.getString("entry.notes"), notes, new JScrollPane(notes)));
        view.row(Texts.help(lang.getString("ssh.edit_help")));
    }

    @Override public JComponent view() { return view; }
    @Override public JComponent firstField() { return name; }

    @Override
    public void submit(Runnable done) {
        if (name.getText().isBlank()) {
            nameField.refuse(lang.getString("ssh.name_required"));
            return;
        }
        draft.setTitle(name.getText().trim());
        draft.setNotes(notes.getText());
        done.run();
    }

    @Override public void wipe() { }
}
