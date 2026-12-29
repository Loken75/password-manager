package com.passwordmanager.ui.components;

import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;

/** Cadre arrondi qui réunit des lignes séparées d'un trait : champs d'une entrée, réglages. */
public class RowGroup extends RoundedPanel {
    private final int columns;
    private int cell;

    public RowGroup() { this(1); }

    /** @param columns lignes côte à côte, pour un espace plus large que haut */
    public RowGroup(int columns) {
        this.columns = columns;
        setFillColor(DesignTokens.surface());
        setLayout(new GridBagLayout());
        setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
        setAlignmentX(LEFT_ALIGNMENT);
    }

    public RowGroup row(JComponent content) { return row(content, false); }

    /** @param wide la ligne occupe toute la largeur, quel que soit le nombre de colonnes */
    public RowGroup row(JComponent content, boolean wide) {
        if (wide && cell % columns != 0) cell += columns - cell % columns;
        JPanel row = new JPanel(new BorderLayout()) {
            /** Largeurs égales : sinon une longue adresse écrase sa voisine. */
            @Override public Dimension getPreferredSize() {
                return new Dimension(columns > 1 ? 10 : super.getPreferredSize().width, super.getPreferredSize().height);
            }
        };
        row.setOpaque(false);
        row.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(cell >= columns ? 1 : 0, 0, 0, 0, DesignTokens.outline()),
            BorderFactory.createEmptyBorder(DesignTokens.SPACE_SM, 14, DesignTokens.SPACE_SM, 10)));
        row.add(content);
        GridBagConstraints at = new GridBagConstraints();
        at.gridx = cell % columns;
        at.gridy = cell / columns;
        at.gridwidth = wide ? columns : 1;
        at.weightx = 1;
        at.fill = GridBagConstraints.BOTH;
        add(row, at);
        cell += wide ? columns : 1;
        return this;
    }

    public boolean isEmpty() { return cell == 0; }

    @Override
    public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
}
