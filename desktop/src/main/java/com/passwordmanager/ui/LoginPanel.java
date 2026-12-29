package com.passwordmanager.ui;

import com.passwordmanager.config.AppVersion;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.FormField;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.RoundedPanel;
import com.passwordmanager.ui.components.SecretInput;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.DesignTokens;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.io.IOException;

/**
 * Écran d'ouverture du coffre. Le mot de passe d'abord ; l'utilisateur et le dossier, qui ne changent
 * presque jamais, viennent dessous.
 */
final class LoginPanel extends JPanel {
    private static final int CARD_WIDTH = 440;

    private final LanguageManager lang = LanguageManager.getInstance();
    final SecretInput password = new SecretInput();
    final JButton login = Buttons.primary(lang.getString("login.button"));
    final JLabel status = Texts.plain(" ");
    final JComboBox<String> user = new JComboBox<>();
    final JComboBox<String> workspace = new JComboBox<>();
    final JButton browse = new JButton(new LineIcon(LineIcon.Glyph.FOLDER, 16));
    final JButton create = Buttons.link(lang.getString("login.create_user"), new LineIcon(LineIcon.Glyph.PLUS, 16));
    final JComboBox<String> language = new JComboBox<>(new String[] {"Français", "English"});
    final JButton checkUpdates = Buttons.link(lang.getString("update.check"), null);

    LoginPanel() {
        super(new GridBagLayout());
        RoundedPanel card = new RoundedPanel() {
            @Override public Dimension getPreferredSize() { return new Dimension(CARD_WIDTH, super.getPreferredSize().height); }
        };
        card.setFillColor(DesignTokens.surface());
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(30, 34, 22, 34));

        JLabel logo = logo();
        if (logo != null) add(card, logo, DesignTokens.SPACE_SM);
        JLabel title = Texts.heading(lang.getString("app.title"), 21f);
        title.setHorizontalAlignment(JLabel.CENTER);
        title.setMaximumSize(new Dimension(Integer.MAX_VALUE, title.getPreferredSize().height));
        add(card, title, DesignTokens.SPACE_XL);

        password.setPreferredSize(new Dimension(100, 38));
        add(card, new FormField(lang.getString("login.password"), password), DesignTokens.SPACE_XS);
        status.setForeground(DesignTokens.statusWeak());
        status.setBorder(BorderFactory.createEmptyBorder(0, 3, 0, 0));
        add(card, status, DesignTokens.SPACE_SM);
        login.setPreferredSize(new Dimension(100, 38));
        login.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        add(card, login, DesignTokens.SPACE_XL);

        separate(card);
        user.setMinimumSize(new Dimension(60, 10));
        browse.setToolTipText(lang.getString("settings.change_workspace"));
        browse.getAccessibleContext().setAccessibleName(browse.getToolTipText());
        add(card, quiet("login.username", user, null), DesignTokens.SPACE_SM);
        add(card, quiet("login.workspace", workspace, browse), DesignTokens.SPACE_SM);
        add(card, quiet("settings.language", language, null), DesignTokens.SPACE_LG);
        separate(card);
        JPanel links = new JPanel(new BorderLayout());
        links.setOpaque(false);
        links.add(create, BorderLayout.WEST);
        links.add(checkUpdates, BorderLayout.EAST);
        add(card, links, 0);
        JLabel version = Texts.caption(lang.getString("app.version").replace("{0}", AppVersion.get()));
        version.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_SM, 0, 0, 0));
        version.setHorizontalAlignment(JLabel.CENTER);
        version.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        add(card, version, 0);
        add(card);
    }

    private static void add(JPanel card, JComponent row, int gap) {
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(row);
        if (gap > 0) card.add(Box.createVerticalStrut(gap));
    }

    private static void separate(JPanel card) {
        JSeparator line = new JSeparator();
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        add(card, line, DesignTokens.SPACE_LG);
    }

    /** Nom à gauche, choix à droite, en retrait par rapport au mot de passe. */
    private JComponent quiet(String key, JComboBox<String> choice, JButton button) {
        JLabel name = Texts.caption(lang.getString(key));
        name.setPreferredSize(new Dimension(118, name.getPreferredSize().height));
        name.setLabelFor(choice);
        choice.putClientProperty("html.disable", Boolean.TRUE);
        choice.getAccessibleContext().setAccessibleName(name.getText());
        choice.setPrototypeDisplayValue("0123456789012345"); // un long chemin n'élargit pas la fenêtre
        JPanel row = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        row.setOpaque(false);
        row.add(name, BorderLayout.WEST);
        row.add(choice, BorderLayout.CENTER);
        if (button != null) row.add(button, BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    private JLabel logo() {
        try {
            Image image = ImageIO.read(getClass().getResourceAsStream("/icons/icon.png"));
            JLabel logo = new JLabel(new ImageIcon(image.getScaledInstance(48, 48, Image.SCALE_SMOOTH)));
            logo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
            return logo;
        } catch (IOException | IllegalArgumentException missing) {
            return null;
        }
    }
}
