package com.passwordmanager.ui;

import com.passwordmanager.crypto.PasswordGenerator;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.RoundedPanel;
import com.passwordmanager.ui.components.StrengthMeter;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.AppFonts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.util.SecureWiper;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;

/** Générateur de mots de passe. */
final class PasswordGeneratorForm implements FormDialog.Form {
    private static final int WIDTH = 500;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final FormGrid view = new FormGrid(WIDTH);
    /** Un JPasswordField, même en clair, refuse la copie par Ctrl+C : elle doit passer par SecureClipboard. */
    final JPasswordField result = new JPasswordField();
    final JSpinner length = new JSpinner(new SpinnerNumberModel(16, 8, 128, 1));
    final JCheckBox upper = new JCheckBox(lang.getString("generator.uppercase"), true);
    final JCheckBox lower = new JCheckBox(lang.getString("generator.lowercase"), true);
    final JCheckBox digits = new JCheckBox(lang.getString("generator.digits"), true);
    final JCheckBox special = new JCheckBox(lang.getString("generator.special"), true);
    final JCheckBox unambiguous = new JCheckBox(lang.getString("generator.exclude_ambiguous"));
    private final StrengthMeter strength = new StrengthMeter();
    private final boolean copyOnSubmit;
    private char[] chosen;

    /** @param copyOnSubmit vrai hors d'un formulaire : valider copie le mot de passe */
    PasswordGeneratorForm(boolean copyOnSubmit) {
        this.copyOnSubmit = copyOnSubmit;
        result.setEchoChar((char) 0);
        result.setEditable(false);
        result.setBorder(null);
        result.setOpaque(false);
        result.setFont(AppFonts.mono().deriveFont(17f));
        result.getAccessibleContext().setAccessibleName(lang.getString("entry.password"));
        JButton again = Buttons.icon(new LineIcon(LineIcon.Glyph.SYNC), lang.getString("generator.generate"));
        again.addActionListener(e -> generate());
        RoundedPanel card = new RoundedPanel();
        card.setFillColor(DesignTokens.surfaceSubtle()).setDrawBorder(false);
        card.setLayout(new BorderLayout(DesignTokens.SPACE_SM, 0));
        card.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_SM, 14, DesignTokens.SPACE_SM, DesignTokens.SPACE_SM));
        card.add(result, BorderLayout.CENTER);
        card.add(again, BorderLayout.EAST);

        JPanel lengthRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        lengthRow.add(Texts.plain(lang.getString("generator.length")));
        lengthRow.add(javax.swing.Box.createHorizontalStrut(DesignTokens.SPACE_MD));
        lengthRow.add(length);
        length.getAccessibleContext().setAccessibleName(lang.getString("generator.length"));

        view.row(card);
        view.row(strength);
        view.row(lengthRow);
        JPanel options = new JPanel(new java.awt.GridLayout(0, 1, 0, DesignTokens.SPACE_XS));
        for (JCheckBox option : new JCheckBox[] {upper, lower, digits, special, unambiguous}) {
            option.addActionListener(e -> generate());
            options.add(option);
        }
        view.row(options);
        length.addChangeListener(e -> generate());
        generate();
    }

    private void generate() {
        boolean possible = upper.isSelected() || lower.isSelected() || digits.isSelected() || special.isSelected();
        if (!possible) lower.setSelected(true);
        char[] made = PasswordGenerator.generate((Integer) length.getValue(), upper.isSelected(), lower.isSelected(),
            digits.isSelected(), special.isSelected(), unambiguous.isSelected());
        SecretText.set(result, made);
        result.setCaretPosition(0);
        strength.update(made);
        SecureWiper.wipe(made);
    }

    /** Ouvre le générateur ; renvoie le mot de passe retenu, à effacer, ou {@code null}. */
    static char[] choose(Component parent) {
        PasswordGeneratorForm form = new PasswordGeneratorForm(false);
        LanguageManager lang = LanguageManager.getInstance();
        return FormDialog.show(parent, lang.getString("generator.title"), form, lang.getString("generator.use"))
            ? form.chosen : null;
    }

    /** Ouvre le générateur seul : le mot de passe retenu est copié. */
    static void open(Component parent) {
        LanguageManager lang = LanguageManager.getInstance();
        FormDialog.show(parent, lang.getString("generator.title"), new PasswordGeneratorForm(true),
            lang.getString("generator.copy"));
    }

    @Override public JComponent view() { return view; }
    @Override public JComponent firstField() { return length; }

    @Override
    public void submit(Runnable done) {
        char[] made = result.getPassword();
        if (copyOnSubmit) {
            SecureClipboard.copyPassword(made);
            SecureWiper.wipe(made);
        } else {
            chosen = made;
        }
        done.run();
    }

    @Override public void wipe() { SecretText.clear(result); }
}
