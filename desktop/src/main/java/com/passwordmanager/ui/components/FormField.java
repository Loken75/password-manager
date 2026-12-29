package com.passwordmanager.ui.components;

import com.formdev.flatlaf.FlatClientProperties;
import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Dimension;

/** Un champ de formulaire : son nom au-dessus, son erreur au-dessous, effacée dès qu'on le corrige. */
public class FormField extends JPanel {
    private final JComponent input;
    private final JLabel error = Texts.plain("");

    public FormField(String name, JComponent input) { this(name, input, input); }

    /** @param row ce qui est affiché : {@code input} et ce qui l'accompagne */
    public FormField(String name, JComponent input, JComponent row) {
        super(new BorderLayout(0, DesignTokens.SPACE_XS));
        this.input = input;
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);
        JLabel caption = Texts.caption(name);
        caption.setLabelFor(input);
        // Aligné sur le contour du champ, en retrait pour laisser place à l'anneau de focus.
        caption.setBorder(BorderFactory.createEmptyBorder(0, 3, 0, 0));
        error.setBorder(caption.getBorder());
        input.getAccessibleContext().setAccessibleName(name);
        error.setFont(caption.getFont());
        error.setVerticalAlignment(JLabel.TOP);
        error.setForeground(DesignTokens.statusWeak());
        error.setVisible(false);
        add(caption, BorderLayout.NORTH);
        // Seule une zone de texte prend la hauteur en trop.
        JPanel below = new JPanel(new BorderLayout(0, DesignTokens.SPACE_XS));
        below.setOpaque(false);
        below.add(row, row instanceof JScrollPane ? BorderLayout.CENTER : BorderLayout.NORTH);
        below.add(error, row instanceof JScrollPane ? BorderLayout.SOUTH : BorderLayout.CENTER);
        add(below, BorderLayout.CENTER);
        if (input instanceof JTextComponent) {
            ((JTextComponent) input).getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { setError(null); }
                @Override public void removeUpdate(DocumentEvent e) { setError(null); }
                @Override public void changedUpdate(DocumentEvent e) { setError(null); }
            });
        }
    }

    /** @param message {@code null} pour effacer l'erreur */
    public void setError(String message) {
        if (message == null && !error.isVisible()) return;
        // Le contour d'une zone de texte est celui de son panneau de défilement.
        JComponent scroll = (JComponent) SwingUtilities.getAncestorOfClass(JScrollPane.class, input);
        JComponent outlined = scroll != null && isAncestorOf(scroll) ? scroll : input;
        outlined.putClientProperty(FlatClientProperties.OUTLINE, message == null ? null : FlatClientProperties.OUTLINE_ERROR);
        input.getAccessibleContext().setAccessibleDescription(message);
        error.setText(message == null ? "" : message);
        error.setVisible(message != null);
        revalidate();
        repaint();
    }

    /** Signale l'erreur et y amène le curseur. */
    public void refuse(String message) {
        setError(message);
        input.requestFocusInWindow();
    }

    public String getError() { return error.isVisible() ? error.getText() : null; }

    @Override
    public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
}
