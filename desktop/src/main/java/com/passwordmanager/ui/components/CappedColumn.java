package com.passwordmanager.ui.components;

import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Container;
import java.awt.Rectangle;

/**
 * Colonne défilante à la verticale seulement : elle suit la largeur disponible, jusqu'à un maximum
 * au-delà duquel les lignes deviennent pénibles à lire.
 */
public class CappedColumn extends JPanel implements Scrollable {
    private final JPanel content = new JPanel();

    public CappedColumn(int maxWidth, int padding) {
        setBorder(javax.swing.BorderFactory.createEmptyBorder(padding, padding, padding, padding));
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        setLayout(new LayoutManager() {
            @Override public void addLayoutComponent(String name, Component c) { }
            @Override public void removeLayoutComponent(Component c) { }
            @Override public Dimension minimumLayoutSize(Container parent) { return preferredLayoutSize(parent); }
            @Override public Dimension preferredLayoutSize(Container parent) {
                Insets in = parent.getInsets();
                Dimension size = content.getPreferredSize();
                return new Dimension(Math.min(size.width, maxWidth) + in.left + in.right,
                    size.height + in.top + in.bottom);
            }
            @Override public void layoutContainer(Container parent) {
                Insets in = parent.getInsets();
                int width = Math.min(maxWidth, parent.getWidth() - in.left - in.right);
                content.setBounds(in.left, in.top, width, parent.getHeight() - in.top - in.bottom);
            }
        });
        super.addImpl(content, null, -1);
    }

    public CappedColumn row(JComponent component) {
        component.setAlignmentX(LEFT_ALIGNMENT);
        content.add(component);
        return this;
    }

    public CappedColumn gap(int height) {
        content.add(Box.createVerticalStrut(height));
        return this;
    }

    public void clear() { content.removeAll(); }

    public JScrollPane scrolling() {
        JScrollPane scroll = new JScrollPane(this, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        setBackground(getBackground() == null ? DesignTokens.background() : getBackground());
        return scroll;
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) { return 24; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) { return r.height - 24; }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() {
        return getParent() != null && getParent().getHeight() > getPreferredSize().height;
    }
}
