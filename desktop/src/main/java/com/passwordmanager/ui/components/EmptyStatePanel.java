package com.passwordmanager.ui.components;

import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;

/** Ce que montre une liste vide : pourquoi, et quoi faire. */
public class EmptyStatePanel extends JPanel {
    private static final int WIDTH = 270;

    public EmptyStatePanel(LineIcon.Glyph glyph, String title, String subtitle, JButton action) {
        setLayout(new GridBagLayout());
        setOpaque(false);
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        JLabel icon = new JLabel(new LineIcon(glyph, 40));
        icon.setForeground(DesignTokens.onSurfaceFaint());
        add(column, icon);
        column.add(Box.createVerticalStrut(DesignTokens.SPACE_MD));
        JLabel heading = Texts.heading("", 16f);
        heading.setText(Texts.clip(title, heading.getFontMetrics(heading.getFont()), WIDTH));
        add(column, heading);
        column.add(Box.createVerticalStrut(DesignTokens.SPACE_SM));
        JTextPane explanation = new JTextPane();
        explanation.setText(subtitle);
        SimpleAttributeSet centered = new SimpleAttributeSet();
        StyleConstants.setAlignment(centered, StyleConstants.ALIGN_CENTER);
        explanation.getStyledDocument().setParagraphAttributes(0, subtitle.length(), centered, false);
        explanation.setFont(heading.getFont().deriveFont(Font.PLAIN, 13f));
        explanation.setForeground(DesignTokens.onSurfaceFaint());
        explanation.setEditable(false);
        explanation.setFocusable(false);
        explanation.setOpaque(false);
        explanation.setBorder(null);
        explanation.setMargin(null);
        explanation.setSize(WIDTH, 1000); // fixe le nombre de lignes
        explanation.setPreferredSize(new Dimension(WIDTH, explanation.getPreferredSize().height));
        explanation.setMaximumSize(explanation.getPreferredSize());
        add(column, explanation);
        if (action != null) {
            column.add(Box.createVerticalStrut(DesignTokens.SPACE_LG));
            add(column, action);
        }
        add(column);
    }

    private static void add(JPanel column, JComponent component) {
        component.setAlignmentX(Component.CENTER_ALIGNMENT);
        column.add(component);
    }
}
