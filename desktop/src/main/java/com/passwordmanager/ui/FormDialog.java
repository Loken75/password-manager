package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/** Fenêtre d'un formulaire : Entrée valide, Échap annule, et ses secrets sont effacés à la fermeture. */
final class FormDialog extends JDialog {

    /** Contenu d'un formulaire, sans fenêtre pour pouvoir être testé sans écran. */
    interface Form {
        JComponent view();

        /** Où placer le curseur à l'ouverture. */
        JComponent firstField();

        /** Vérifie la saisie, montre ses erreurs, et appelle {@code done} si elle est retenue. */
        void submit(Runnable done);

        /** Efface les secrets saisis. Appelé aussi quand le verrouillage ferme la fenêtre. */
        void wipe();
    }

    private final Form form;
    private boolean confirmed;

    private FormDialog(Component parent, String title, Form form, String confirmLabel) {
        super(SwingUtilities.getWindowAncestor(parent), title, ModalityType.APPLICATION_MODAL);
        this.form = form;
        JButton cancel = new JButton(LanguageManager.getInstance().getString("common.cancel"));
        JButton confirm = Buttons.primary(confirmLabel);
        cancel.addActionListener(e -> dispose());
        confirm.addActionListener(e -> form.submit(() -> {
            confirmed = isDisplayable();
            dispose();
        }));
        setContentPane(layout(form.view(), cancel, confirm));
        getRootPane().setDefaultButton(confirm);
        getRootPane().registerKeyboardAction(new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { dispose(); }
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) { form.firstField().requestFocusInWindow(); }
        });
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        setMinimumSize(new Dimension(Math.min(getWidth(), 420), Math.min(getHeight(), 260)));
        setLocationRelativeTo(getOwner());
    }

    static JPanel layout(JComponent view, JButton cancel, JButton confirm) {
        JPanel content = new JPanel(new BorderLayout());
        view.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_LG, DesignTokens.SPACE_XL,
            DesignTokens.SPACE_LG, DesignTokens.SPACE_XL));
        content.add(view, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, DesignTokens.SPACE_SM, 0));
        actions.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, DesignTokens.outline()),
            BorderFactory.createEmptyBorder(DesignTokens.SPACE_MD, DesignTokens.SPACE_LG,
                DesignTokens.SPACE_MD, DesignTokens.SPACE_LG)));
        actions.add(cancel);
        actions.add(confirm);
        content.add(actions, BorderLayout.SOUTH);
        return content;
    }

    /** @return vrai si l'utilisateur a validé ; faux s'il a renoncé, ou si l'appli s'est verrouillée */
    static boolean show(Component parent, String title, Form form, String confirmLabel) {
        FormDialog dialog = new FormDialog(parent, title, form, confirmLabel);
        dialog.setVisible(true);
        return dialog.confirmed;
    }

    static boolean show(Component parent, String title, Form form) {
        return show(parent, title, form, LanguageManager.getInstance().getString("common.save"));
    }

    @Override
    public void dispose() {
        form.wipe();
        super.dispose();
    }
}
