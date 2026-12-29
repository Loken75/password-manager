package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.SshKeys;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

import static org.junit.jupiter.api.Assertions.*;

/** Contenu des fenêtres de saisie. L'erreur est sous le champ, et rien n'est rendu tant qu'il en reste une. */
class EntryFormsTest {
    private final LanguageManager lang = LanguageManager.getInstance();
    private boolean done;

    private boolean submit(FormDialog.Form form) {
        done = false;
        form.submit(() -> done = true);
        return done;
    }

    // ------------------------------------------------------------------
    // Mots de passe et codes PIN
    // ------------------------------------------------------------------

    @Test
    void aPasswordNeedsATitleAndASecret() {
        PasswordForm form = new PasswordForm(null, List.of("Travail"), "Travail");
        assertFalse(submit(form));
        assertEquals(lang.getString("entry.title_required"), form.titleField.getError());
        assertEquals(lang.getString("entry.password_required"), form.passwordField.getError());
        form.title.setText("Atelier");
        assertNull(form.titleField.getError()); // corrigée, l'erreur s'en va
        SecretText.set(form.password, "fjord".toCharArray());
        form.tags.setText(" client , ,2026,client");
        assertTrue(submit(form));
        PasswordEntry entry = form.getEntry();
        assertEquals("Atelier", entry.getTitle());
        assertEquals("Travail", entry.getCategory());
        assertEquals(List.of("client", "2026"), entry.getTags());
        assertArrayEquals("fjord".toCharArray(), entry.getPassword());
        form.wipe();
        assertEquals(0, form.password.getPassword().length);
    }

    /** Venue d'un autre appareil, une catégorie inconnue ici ne doit pas se perdre en modifiant l'entrée. */
    @Test
    void editingKeepsAnUnknownCategory() {
        PasswordEntry draft = new PasswordEntry("Atelier", "camille", "", "fjord".toCharArray(), "", "", "Ailleurs", List.of("a"));
        PasswordForm form = new PasswordForm(draft, List.of("Travail"), "");
        assertTrue(submit(form));
        assertEquals("Ailleurs", draft.getCategory());
        assertArrayEquals("fjord".toCharArray(), draft.getPassword());
        assertEquals(List.of("a"), draft.getTags());
    }

    @Test
    void anApplicationNeedsATitle() {
        AppForm form = new AppForm(null);
        assertFalse(submit(form));
        assertNotNull(form.titleField.getError());
        form.title.setText("Porte");
        SecretText.set(form.pin, "7351".toCharArray());
        assertTrue(submit(form));
        assertArrayEquals("7351".toCharArray(), form.getEntry().getPin());
        assertTrue(new String(com.passwordmanager.crypto.PasswordGenerator.generatePin()).matches("\\d{4,6}"));
    }

    @Test
    void editingAnApplicationKeepsItsCode() {
        AppEntry draft = new AppEntry("Porte", "", "7351".toCharArray(), "au fond");
        AppForm form = new AppForm(draft);
        form.title.setText("Portail");
        assertTrue(submit(form));
        assertEquals("Portail", draft.getTitle());
        assertArrayEquals("7351".toCharArray(), draft.getPin());
    }

    // ------------------------------------------------------------------
    // Clés SSH : tout ce qui se déduit de la clé en vient
    // ------------------------------------------------------------------

    /** La clé est lue ou créée hors de l'EDT ; rend la main une fois le formulaire accepté ou refusé. */
    private SshKeyEntry await(SshKeyForm form) throws Exception {
        CountDownLatch accepted = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> form.submit(accepted::countDown));
        for (int i = 0; i < 400 && accepted.getCount() > 0; i++) {
            boolean[] refused = new boolean[1];
            SwingUtilities.invokeAndWait(() -> refused[0] = form.nameField.getError() != null
                || form.fileField.getError() != null || form.pasteField.getError() != null);
            if (refused[0]) return null;
            accepted.await(50, TimeUnit.MILLISECONDS);
        }
        return form.getEntry();
    }

    @Test
    void aNewKeyIsCreatedWithItsPublicPart() throws Exception {
        SshKeyForm form = new SshKeyForm(SshKeyForm.Source.CREATE);
        assertNull(await(form));
        assertEquals(lang.getString("ssh.name_required"), form.nameField.getError());
        form.name.setText("Bureau");
        SshKeyEntry key = await(form);
        assertEquals("Bureau", key.getTitle());
        assertEquals("ED25519", key.getKeyType());
        assertTrue(key.getPublicKey().startsWith("ssh-ed25519 "));
        assertTrue(key.getFingerprint().startsWith("SHA256:"));
    }

    @Test
    void aPastedKeyGivesItsTypeFingerprintAndPublicKey() throws Exception {
        SshKeyEntry original = SshKeys.generate("Bureau", "ED25519");
        SshKeyForm form = new SshKeyForm(SshKeyForm.Source.PASTE);
        form.name.setText("Collée");
        assertNull(await(form));
        assertEquals(lang.getString("ssh.paste_required"), form.pasteField.getError());
        form.pasted.setText("pas une clé");
        assertNull(await(form));
        assertEquals(lang.getString("ssh.import_content_error"), form.pasteField.getError());
        // Un copier-coller ajoute des lignes vides et des espaces.
        form.pasted.setText("\n  " + new String(original.getPrivateKey()).replace("\n", " \r\n") + "\n\n");
        SshKeyEntry key = await(form);
        assertNotNull(key, form.pasteField.getError());
        assertEquals(original.getKeyType(), key.getKeyType());
        assertEquals(original.getFingerprint(), key.getFingerprint());
        form.wipe();
        assertEquals("", form.pasted.getText());
    }

    @Test
    void aKeyFileIsRead(@TempDir Path folder) throws Exception {
        SshKeyEntry original = SshKeys.generate("Bureau", "ED25519");
        Path file = Files.writeString(folder.resolve("id_test"), new String(original.getPrivateKey()));
        SshKeyForm form = new SshKeyForm(SshKeyForm.Source.FILE);
        form.name.setText("Lue");
        form.path.setText(folder.resolve("absente").toString());
        assertNull(await(form));
        assertEquals(lang.getString("ssh.import_error"), form.fileField.getError());
        form.path.setText(file.toString());
        assertEquals(original.getFingerprint(), await(form).getFingerprint());
        assertEquals("id_test", SshKeyForm.nameOf("id_test.pem"));
        assertEquals(".cle", SshKeyForm.nameOf(".cle"));
    }

    @Test
    void editingAKeyOnlyTouchesItsNameAndNotes() throws Exception {
        SshKeyEntry draft = SshKeys.generate("Bureau", "ED25519");
        String fingerprint = draft.getFingerprint();
        char[] secret = draft.getPrivateKey();
        SshKeyDetailsForm form = new SshKeyDetailsForm(draft);
        form.name.setText(" ");
        assertFalse(submit(form));
        assertNotNull(form.nameField.getError());
        form.name.setText("Portable");
        form.notes.setText("note");
        assertTrue(submit(form));
        assertEquals("Portable", draft.getTitle());
        assertEquals("note", draft.getNotes());
        assertEquals(fingerprint, draft.getFingerprint());
        assertArrayEquals(secret, draft.getPrivateKey());
    }

    // ------------------------------------------------------------------
    // Mot de passe maître
    // ------------------------------------------------------------------

    @Test
    void aNewVaultNeedsAFreeNameAndAStrongPasswordTypedTwice() {
        MasterPasswordForm form = MasterPasswordForm.create("pris"::equals);
        form.name.setText("é è");
        assertFalse(submit(form));
        assertEquals(lang.getString("error.invalid_username"), form.nameField.getError());
        form.name.setText("pris");
        assertFalse(submit(form));
        assertEquals(lang.getString("error.user_exists"), form.nameField.getError());
        form.name.setText("camille");
        SecretText.set(form.password, "court".toCharArray());
        assertFalse(submit(form));
        assertEquals(lang.getString("security.too_weak"), form.passwordField.getError());
        SecretText.set(form.password, "Exemple!Solide_42".toCharArray());
        assertFalse(submit(form));
        assertEquals(lang.getString("security.password_mismatch"), form.confirmationField.getError());
        SecretText.set(form.confirmation, "Exemple!Solide_42".toCharArray());
        assertTrue(submit(form));
        assertEquals("camille", form.getName());
        assertArrayEquals("Exemple!Solide_42".toCharArray(), form.takePassword());
    }

    @Test
    void changingItAsksForTheCurrentOne() {
        MasterPasswordForm form = MasterPasswordForm.change();
        SecretText.set(form.password, "Exemple!Solide_42".toCharArray());
        SecretText.set(form.confirmation, "Exemple!Solide_42".toCharArray());
        assertFalse(submit(form));
        assertEquals(lang.getString("error.empty_password"), form.currentField.getError());
        SecretText.set(form.current, "ancien".toCharArray());
        assertTrue(submit(form));
        assertArrayEquals("ancien".toCharArray(), form.takeCurrent());
    }

    // ------------------------------------------------------------------
    // Ouverture
    // ------------------------------------------------------------------

    @Test
    void theLoginScreenPutsThePasswordFirst() {
        LoginPanel panel = new LoginPanel();
        panel.setSize(560, 700);
        layOut(panel);
        assertTrue(top(panel.password, panel) < top(panel.login, panel));
        assertTrue(top(panel.login, panel) < top(panel.user, panel));
        assertTrue(top(panel.user, panel) < top(panel.workspace, panel));
        panel.workspace.addItem("C:\\un\\dossier\\de\\travail\\au\\chemin\\vraiment\\tres\\long\\pour\\une\\fenetre");
        int width = panel.getPreferredSize().width;
        assertTrue(width <= 460, "width " + width);
    }

    private static void layOut(java.awt.Container root) {
        root.doLayout();
        for (java.awt.Component child : root.getComponents()) {
            if (child instanceof java.awt.Container) layOut((java.awt.Container) child);
        }
    }

    private static int top(java.awt.Component component, java.awt.Component root) {
        return SwingUtilities.convertPoint(component, 0, 0, root).y;
    }
}
