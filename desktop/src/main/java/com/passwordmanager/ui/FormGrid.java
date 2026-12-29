package com.passwordmanager.ui;

import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/** Lignes d'un formulaire, d'un ou deux champs de même largeur. */
final class FormGrid extends JPanel {
    private final int width;
    private int line;

    FormGrid(int width) {
        super(new GridBagLayout());
        this.width = width;
    }

    void row(JComponent field) { place(field, 0, 2, 0); }

    /** Ligne qui prend la hauteur en trop. */
    void growing(JComponent field) { place(field, 0, 2, 1); }

    void row(JComponent left, JComponent right) {
        place(left, 0, 1, 0);
        line--;
        place(right, 1, 1, 0);
    }

    private void place(JComponent field, int column, int span, double weighty) {
        GridBagConstraints at = new GridBagConstraints();
        at.gridx = column;
        at.gridy = line++;
        at.gridwidth = span;
        at.weightx = 1;
        at.weighty = weighty;
        at.fill = GridBagConstraints.BOTH;
        at.anchor = GridBagConstraints.NORTH;
        at.insets = new Insets(0, column == 0 ? 0 : DesignTokens.SPACE_SM, DesignTokens.SPACE_MD,
            column == 0 && span == 1 ? DesignTokens.SPACE_SM : 0);
        if (span == 1) field.setPreferredSize(new Dimension(width / 3, field.getPreferredSize().height));
        add(field, at);
    }

    @Override
    public Dimension getPreferredSize() { return new Dimension(width, super.getPreferredSize().height); }
}
