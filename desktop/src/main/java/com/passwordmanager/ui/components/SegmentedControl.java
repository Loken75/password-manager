package com.passwordmanager.ui.components;

import com.formdev.flatlaf.FlatClientProperties;
import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.ButtonGroup;
import javax.swing.JToggleButton;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/** Quelques choix exclusifs côte à côte. Ils se parcourent au clavier comme des boutons radio. */
public class SegmentedControl extends RoundedPanel {
    private final List<JToggleButton> segments = new ArrayList<>();
    private IntConsumer onSelect = index -> { };

    public SegmentedControl(String... names) {
        setArc(DesignTokens.ARC_CONTROL + 4);
        setFillColor(DesignTokens.surfaceSubtle());
        setDrawBorder(false);
        setLayout(new FlowLayout(FlowLayout.LEFT, 2, 2));
        ButtonGroup group = new ButtonGroup();
        for (String name : names) {
            int index = segments.size();
            JToggleButton segment = Buttons.flat(new JToggleButton(name));
            segment.setMargin(new java.awt.Insets(4, 12, 4, 12));
            segment.putClientProperty(FlatClientProperties.STYLE, Map.of(
                "toolbar.selectedBackground", DesignTokens.accentContainer()));
            segment.setForeground(DesignTokens.onSurfaceFaint());
            segment.addItemListener(e -> segment.setForeground(
                segment.isSelected() ? DesignTokens.onAccentContainer() : DesignTokens.onSurfaceFaint()));
            segment.addActionListener(e -> onSelect.accept(index));
            group.add(segment);
            segments.add(segment);
            add(segment);
        }
        segments.get(0).setSelected(true);
    }

    /** Prévenu d'un choix de l'utilisateur, pas de {@link #setSelectedIndex}. */
    public SegmentedControl onSelect(IntConsumer listener) {
        this.onSelect = listener;
        return this;
    }

    public void setSelectedIndex(int index) { segments.get(index).setSelected(true); }

    public int getSelectedIndex() {
        for (int i = 0; i < segments.size(); i++) {
            if (segments.get(i).isSelected()) return i;
        }
        return -1;
    }

    /** Le clic de l'utilisateur sur ce choix. */
    public void click(int index) { segments.get(index).doClick(0); }

    @Override
    public Dimension getMaximumSize() { return getPreferredSize(); }
}
