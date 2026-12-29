package com.passwordmanager.ui.components;

import com.formdev.flatlaf.FlatClientProperties;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.theme.AppFonts;

import javax.swing.JPasswordField;
import javax.swing.JToggleButton;

/** Saisie d'un secret, avec l'œil qui le montre. */
public class SecretInput extends JPasswordField {

    public SecretInput() {
        LanguageManager lang = LanguageManager.getInstance();
        char mask = getEchoChar() == 0 ? '•' : getEchoChar();
        JToggleButton reveal = Buttons.iconToggle(new LineIcon(LineIcon.Glyph.EYE, 16), lang.getString("entry.show_password"));
        reveal.setSelectedIcon(new LineIcon(LineIcon.Glyph.EYE_OFF, 16));
        reveal.addActionListener(e -> {
            setEchoChar(reveal.isSelected() ? (char) 0 : mask);
            Buttons.name(reveal, lang.getString(reveal.isSelected() ? "entry.hide" : "entry.show_password"));
        });
        putClientProperty(FlatClientProperties.TEXT_FIELD_TRAILING_COMPONENT, reveal);
        setFont(AppFonts.mono());
        setColumns(20);
    }
}
