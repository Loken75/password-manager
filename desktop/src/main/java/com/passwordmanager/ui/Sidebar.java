package com.passwordmanager.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.VaultBrowser.Section;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.ScrollPaneConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Colonne de gauche : rubriques et catégories avec leurs compteurs, puis les pages et la synchro. */
final class Sidebar extends JPanel {
    static final int WIDTH = 212;

    /** Ce que la colonne ouvre. */
    interface Navigation {
        void openSection(Section section);

        void openAudit();

        void openSettings();
    }

    /** Page ouverte, si ce n'est pas le coffre. */
    enum Page { VAULT, AUDIT, SETTINGS }

    private final LanguageManager lang = LanguageManager.getInstance();
    private final VaultBrowser browser;
    private final Navigation navigation;
    private final JPanel categories = column();
    private final List<Item> items = new ArrayList<>();
    private final Item audit;
    private final Item settings;
    private Page page = Page.VAULT;

    /** @param syncState état de la synchro, toujours visible en bas */
    Sidebar(VaultBrowser browser, Navigation navigation, JComponent syncState) {
        super(new BorderLayout());
        this.browser = browser;
        this.navigation = navigation;
        setPreferredSize(new Dimension(WIDTH, 0));
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 0, 1, DesignTokens.outline()),
            BorderFactory.createEmptyBorder(DesignTokens.SPACE_MD, DesignTokens.SPACE_SM,
                DesignTokens.SPACE_SM, DesignTokens.SPACE_SM)));

        JPanel top = column();
        top.add(section(Section.ALL, LineIcon.Glyph.ALL));
        top.add(section(Section.FAVORITES, LineIcon.Glyph.STAR));
        top.add(section(Section.PASSWORDS, LineIcon.Glyph.KEY));
        top.add(section(Section.APPS, LineIcon.Glyph.DEVICE));
        top.add(section(Section.SSH_KEYS, LineIcon.Glyph.TERMINAL));
        JLabel heading = Texts.caption(lang.getString("settings.categories"));
        heading.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_LG, 10, DesignTokens.SPACE_XS, 0));
        top.add(heading);

        // Les catégories défilent ; rubriques, pages et synchro restent à portée.
        JPanel pinnedToTop = new JPanel(new BorderLayout());
        pinnedToTop.add(categories, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(pinnedToTop, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(24);

        audit = new Item(lang.getString("nav.audit"), new LineIcon(LineIcon.Glyph.SHIELD), null);
        audit.addActionListener(e -> navigation.openAudit());
        settings = new Item(lang.getString("settings.title"), new LineIcon(LineIcon.Glyph.SETTINGS), null);
        settings.addActionListener(e -> navigation.openSettings());
        JPanel bottom = column();
        bottom.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_SM, 0, 0, 0));
        bottom.add(audit);
        bottom.add(settings);
        bottom.add(Box.createVerticalStrut(DesignTokens.SPACE_XS));
        syncState.setAlignmentX(LEFT_ALIGNMENT);
        syncState.setMaximumSize(new Dimension(Integer.MAX_VALUE, syncState.getPreferredSize().height));
        bottom.add(syncState);

        add(top, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        refresh();
    }

    private static JPanel column() {
        JPanel column = new JPanel();
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        return column;
    }

    private Item section(Section section, LineIcon.Glyph glyph) {
        Item item = new Item(Labels.of(section), glyph == null ? null : new LineIcon(glyph), section);
        item.addActionListener(e -> navigation.openSection(section));
        items.add(item);
        return item;
    }

    void show(Page page) {
        this.page = page;
        refresh();
    }

    /** Compteurs, catégories et rubrique ouverte. */
    void refresh() {
        List<String> known = new ArrayList<>();
        for (Component each : categories.getComponents()) known.add(((Item) each).section.category());
        if (!known.equals(browser.getVault().getCategories())) {
            items.removeIf(item -> item.section.kind() == Section.Kind.CATEGORY);
            categories.removeAll();
            for (String name : browser.getVault().getCategories()) categories.add(section(Section.category(name), null));
            categories.revalidate();
            categories.repaint();
        }
        for (Item item : items) {
            item.setCount(browser.count(item.section));
            item.setSelected(page == Page.VAULT && Objects.equals(item.section, browser.getSection()));
        }
        audit.setSelected(page == Page.AUDIT);
        settings.setSelected(page == Page.SETTINGS);
    }

    List<Item> getItems() { return items; }

    /** Une destination, avec son compteur à droite. */
    static final class Item extends JToggleButton {
        private static final int HEIGHT = 34;
        private final String name;
        private final Section section;
        private int count = -1;

        Item(String name, Icon icon, Section section) {
            this.name = name;
            this.section = section;
            putClientProperty("html.disable", Boolean.TRUE);
            setText(name);
            setIcon(icon);
            setIconTextGap(10);
            setHorizontalAlignment(LEFT);
            setAlignmentX(LEFT_ALIGNMENT);
            putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            putClientProperty(FlatClientProperties.STYLE, Map.of(
                "toolbar.selectedBackground", DesignTokens.accentContainer(),
                "selectedForeground", DesignTokens.onAccentContainer(),
                "toolbar.margin", new Insets(6, 10, 6, 10)));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, HEIGHT));
            setPreferredSize(new Dimension(10, HEIGHT));
        }

        Section getSection() { return section; }
        int getCount() { return count; }

        void setCount(int count) {
            this.count = count;
            getAccessibleContext().setAccessibleName(name + ", " + count);
            repaint();
        }

        /** Un nom trop long s'arrête avant le compteur. */
        @Override
        public void setBounds(int x, int y, int width, int height) {
            super.setBounds(x, y, width, height);
            int icon = getIcon() == null ? 0 : getIcon().getIconWidth() + getIconTextGap();
            setText(Texts.clip(name, getFontMetrics(getFont()), width - 30 - icon - (count < 0 ? 0 : 30)));
        }

        /** La sélection suit la page ouverte, pas le clic : recliquer ne la défait pas. */
        @Override
        protected void fireActionPerformed(java.awt.event.ActionEvent event) {
            setSelected(true);
            super.fireActionPerformed(event);
        }

        @Override
        protected void paintComponent(Graphics g) {
            String number = count < 0 ? "" : String.valueOf(count);
            Font small = getFont().deriveFont(getFont().getSize2D() - 1.5f);
            FontMetrics metrics = getFontMetrics(small);
            super.paintComponent(g);
            Graphics copy = getComponentGraphics(g).create();
            ((java.awt.Graphics2D) copy).setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            copy.setFont(small);
            copy.setColor(isSelected() ? DesignTokens.onAccentContainer() : DesignTokens.onSurfaceFaint());
            copy.drawString(number, getWidth() - 12 - metrics.stringWidth(number),
                (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
            copy.dispose();
        }
    }
}
