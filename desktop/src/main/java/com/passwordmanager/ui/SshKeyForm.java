package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.SshKeys;
import com.passwordmanager.ui.components.FormField;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.SegmentedControl;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.AppFonts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.util.SecureCharsets;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.SshKeyEntry;

import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.text.BadLocationException;
import javax.swing.text.Segment;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.FlowLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;

/**
 * Ajout d'une clé SSH, de trois façons. Son type, son empreinte et sa clé publique sont toujours
 * déduits de la clé privée, jamais saisis.
 */
final class SshKeyForm implements FormDialog.Form {
    enum Source { CREATE, FILE, PASTE }

    private static final int WIDTH = 560;
    /** Une clé privée ne dépasse pas quelques kilo-octets : refuser d'avaler un gros fichier choisi par erreur. */
    private static final long MAX_FILE_BYTES = 64 * 1024;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final FormGrid view = new FormGrid(WIDTH);
    private final CardLayout cards = new CardLayout();
    private final JPanel sources = new JPanel(cards);
    final JTextField name = new JTextField();
    final JRadioButton ed25519 = new JRadioButton(lang.getString("ssh.type.ed25519"), true);
    final JRadioButton rsa = new JRadioButton(lang.getString("ssh.type.rsa"));
    final JTextField path = new JTextField();
    final JTextArea pasted = new JTextArea(8, 40);
    final FormField nameField;
    final FormField fileField;
    final FormField pasteField;
    private Source source;
    private SshKeyEntry entry;
    private boolean busy;
    private boolean closed;

    SshKeyForm(Source initial) {
        SegmentedControl choice = new SegmentedControl(lang.getString("ssh.source.create"),
            lang.getString("ssh.source.file"), lang.getString("ssh.source.paste"));
        choice.onSelect(index -> show(Source.values()[index]));

        ButtonGroup types = new ButtonGroup();
        types.add(ed25519);
        types.add(rsa);
        JPanel typeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        typeRow.add(ed25519);
        typeRow.add(rsa);
        JPanel create = new JPanel(new BorderLayout(0, DesignTokens.SPACE_SM));
        create.add(new FormField(lang.getString("ssh.key_type"), ed25519, typeRow), BorderLayout.NORTH);
        create.add(Texts.help(lang.getString("ssh.create_help")), BorderLayout.CENTER);

        JButton browse = new JButton(lang.getString("common.browse"), new LineIcon(LineIcon.Glyph.FOLDER, 16));
        browse.addActionListener(e -> browse());
        JPanel fileRow = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        fileRow.add(path, BorderLayout.CENTER);
        fileRow.add(browse, BorderLayout.EAST);
        fileField = new FormField(lang.getString("ssh.private_key_file"), path, fileRow);
        JPanel file = new JPanel(new BorderLayout(0, DesignTokens.SPACE_SM));
        file.add(fileField, BorderLayout.NORTH);
        file.add(Texts.help(lang.getString("ssh.derived_help")), BorderLayout.CENTER);

        pasted.setFont(AppFonts.mono());
        pasted.setLineWrap(true);
        pasteField = new FormField(lang.getString("ssh.private_key"), pasted, new JScrollPane(pasted));
        JPanel paste = new JPanel(new BorderLayout(0, DesignTokens.SPACE_SM));
        paste.add(pasteField, BorderLayout.CENTER);
        paste.add(Texts.help(lang.getString("ssh.derived_help")), BorderLayout.SOUTH);

        sources.add(create, Source.CREATE.name());
        sources.add(file, Source.FILE.name());
        sources.add(paste, Source.PASTE.name());
        nameField = new FormField(lang.getString("ssh.key_name"), name);
        view.row(choice);
        view.row(nameField);
        view.growing(sources);
        choice.setSelectedIndex(initial.ordinal());
        show(initial);
    }

    private void show(Source source) {
        this.source = source;
        cards.show(sources, source.name());
    }

    private void browse() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileHidingEnabled(false); // les clés sont souvent dans .ssh
        if (chooser.showOpenDialog(view) != JFileChooser.APPROVE_OPTION) return;
        path.setText(chooser.getSelectedFile().getAbsolutePath());
        if (name.getText().isBlank()) name.setText(nameOf(chooser.getSelectedFile().getName()));
    }

    /** Le nom du fichier sans son extension. */
    static String nameOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    /** La clé ajoutée, une fois {@link #submit} passé. */
    SshKeyEntry getEntry() { return entry; }

    @Override public JComponent view() { return view; }
    @Override public JComponent firstField() { return name; }

    @Override
    public void submit(Runnable done) {
        if (busy) return;
        nameField.setError(null);
        fileField.setError(null);
        pasteField.setError(null);
        if (source == Source.FILE && path.getText().isBlank()) {
            fileField.refuse(lang.getString("ssh.file_required"));
            return;
        }
        if (source == Source.PASTE && pasted.getDocument().getLength() == 0) {
            pasteField.refuse(lang.getString("ssh.paste_required"));
            return;
        }
        if (name.getText().isBlank()) {
            nameField.refuse(lang.getString("ssh.name_required"));
            return;
        }
        String title = name.getText().trim();
        Source from = source;
        String file = path.getText().trim();
        String type = rsa.isSelected() ? "RSA" : "ED25519";
        byte[] pem = from == Source.PASTE ? pastedKey() : null;
        busy = true;
        view.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        // Créer une clé RSA prend quelques secondes.
        new SwingWorker<SshKeyEntry, Void>() {
            @Override protected SshKeyEntry doInBackground() throws Exception {
                return from == Source.CREATE ? SshKeys.generate(title, type)
                    : SshKeys.read(title, from == Source.FILE ? readFile(Path.of(file)) : pem);
            }
            @Override protected void done() {
                busy = false;
                view.setCursor(null);
                try {
                    SshKeyEntry made = get();
                    if (closed) {
                        made.wipe();
                        return;
                    }
                    entry = made;
                    done.run();
                } catch (InterruptedException | ExecutionException e) {
                    if (!closed) refuse(from);
                }
            }
        }.execute();
    }

    private void refuse(Source from) {
        if (from == Source.FILE) fileField.refuse(lang.getString("ssh.import_error"));
        else if (from == Source.PASTE) pasteField.refuse(lang.getString("ssh.import_content_error"));
        else nameField.refuse(lang.getString("ssh.generate_error"));
    }

    private static byte[] readFile(Path file) throws java.io.IOException {
        if (Files.size(file) > MAX_FILE_BYTES) throw new java.io.IOException("not a private key");
        return Files.readAllBytes(file);
    }

    /** Le texte collé, sans les espaces de fin de ligne ajoutés par un courriel ou une page web. */
    private byte[] pastedKey() {
        Segment text = new Segment();
        try {
            pasted.getDocument().getText(0, pasted.getDocument().getLength(), text);
        } catch (BadLocationException impossible) {
            throw new IllegalStateException(impossible);
        }
        char[] clean = cleanKey(text.array, text.offset, text.count);
        try {
            return SecureCharsets.toUtf8Bytes(clean);
        } finally {
            SecureWiper.wipe(clean);
        }
    }

    static char[] cleanKey(char[] text, int offset, int count) {
        char[] kept = new char[count + 1];
        int length = 0;
        for (int i = offset; i < offset + count; i++) {
            char c = text[i];
            if (c == '\n') {
                while (length > 0 && kept[length - 1] != '\n' && Character.isWhitespace(kept[length - 1])) length--;
                if (length > 0) kept[length++] = c; // pas de ligne vide en tête
            } else if (length > 0 || !Character.isWhitespace(c)) {
                kept[length++] = c;
            }
        }
        while (length > 0 && Character.isWhitespace(kept[length - 1])) length--;
        kept[length++] = '\n';
        char[] result = java.util.Arrays.copyOf(kept, length);
        SecureWiper.wipe(kept);
        return result;
    }

    @Override
    public void wipe() {
        closed = entry == null;
        pasted.setText("");
    }
}
