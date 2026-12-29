package com.passwordmanager.ui;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.ui.VaultBrowser.Row;
import com.passwordmanager.ui.components.Avatar;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.VaultItem;

import javax.swing.AbstractListModel;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListCellRenderer;
import javax.swing.ScrollPaneConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** Affichage « Liste » : les entrées au milieu, celle qui est choisie à droite. */
final class EntryListView extends EntryView {
    private static final int LIST_WIDTH = 340;
    private static final int LIST_MIN_WIDTH = 260;
    private static final int DETAIL_MIN_WIDTH = 380;

    private final Rows model = new Rows();
    private final JList<Row> list = new JList<>(model);
    private final JScrollPane scroll = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
        ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    private final JLabel title = Texts.heading("", 17f);
    private final JLabel count = Texts.caption("");
    private final JPanel headerEast = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    private final FilterControls filters;

    EntryListView(VaultBrowser browser, EntryActions actions, EntryDetailPanel detail, Favicons favicons) {
        super(browser, actions, detail);
        filters = new FilterControls(browser);
        list.setCellRenderer(new RowRenderer(favicons));
        list.setFixedCellHeight(RowRenderer.HEIGHT);
        list.setFixedCellWidth(1); // sinon mesurée sur toutes les lignes ; la liste suit la largeur du panneau
        list.setSelectionModel(browser.getSelectionModel());
        list.setBackground(DesignTokens.background());
        list.getAccessibleContext().setAccessibleName(lang.getString("vault.entries_name"));
        installKeys(list, JComponent.WHEN_FOCUSED);
        list.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { showMenu(e); }
            @Override public void mouseReleased(MouseEvent e) { showMenu(e); }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && e.getButton() == MouseEvent.BUTTON1 && rowAt(e) >= 0) actions.edit();
            }
        });
        scroll.setBorder(null);

        headerEast.setOpaque(false);
        JPanel names = new JPanel(new BorderLayout());
        names.add(title, BorderLayout.CENTER);
        names.add(count, BorderLayout.SOUTH);
        JPanel header = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        header.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_MD, DesignTokens.SPACE_LG,
            DesignTokens.SPACE_SM, DesignTokens.SPACE_MD));
        header.add(names, BorderLayout.CENTER);
        header.add(headerEast, BorderLayout.EAST);

        JPanel left = new JPanel(new BorderLayout());
        left.add(header, BorderLayout.NORTH);
        left.add(rowsHost, BorderLayout.CENTER);
        left.setMinimumSize(new Dimension(LIST_MIN_WIDTH, 0));
        left.setPreferredSize(new Dimension(LIST_WIDTH, 0));
        detail.setMinimumSize(new Dimension(DETAIL_MIN_WIDTH, 0));
        detail.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, DesignTokens.outline()));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, detail);
        split.setBorder(null);
        split.setDividerSize(4);
        split.setDividerLocation(LIST_WIDTH);
        add(split, BorderLayout.CENTER);
        rowsChanged();
        selectionChanged();
    }

    private int rowAt(MouseEvent e) {
        int index = list.locationToIndex(e.getPoint());
        return index >= 0 && list.getCellBounds(index, index).contains(e.getPoint()) ? index : -1;
    }

    private void showMenu(MouseEvent e) {
        int index = rowAt(e);
        if (!e.isPopupTrigger() || index < 0) return;
        list.requestFocusInWindow();
        if (!list.isSelectedIndex(index)) list.setSelectedIndex(index);
        actions.contextMenu().show(list, e.getX(), e.getY());
    }

    @Override
    void rowsChanged() {
        model.changed();
        title.setText(Labels.of(browser.getSection()));
        count.setText(browser.isNarrowed()
            ? lang.getString("vault.count_filtered").replace("{0}", String.valueOf(browser.getRows().size()))
                .replace("{1}", String.valueOf(browser.count(browser.getSection())))
            : "");
        count.setVisible(browser.isNarrowed());
        headerEast.removeAll();
        headerEast.add(filters);
        headerEast.add(javax.swing.Box.createHorizontalStrut(DesignTokens.SPACE_XS));
        JButton add = addButton();
        headerEast.add(add);
        filters.refresh();
        showRows(scroll);
    }

    @Override
    void selectionChanged() {
        super.selectionChanged();
        int lead = browser.getSelectionModel().getLeadSelectionIndex();
        if (lead >= 0 && browser.getSelectionModel().isSelectedIndex(lead)) list.ensureIndexIsVisible(lead);
        list.repaint();
    }

    @Override void detach() { list.setSelectionModel(new javax.swing.DefaultListSelectionModel()); }

    @Override void focusRows() { list.requestFocusInWindow(); }

    private final class Rows extends AbstractListModel<Row> {
        private int size;

        @Override public int getSize() { return browser.getRows().size(); }
        @Override public Row getElementAt(int index) { return browser.getRows().get(index); }

        void changed() {
            // Pas « lignes retirées » : la liste décalerait la sélection que le modèle rétablit lui-même.
            fireContentsChanged(this, 0, Math.max(size, getSize()));
            size = getSize();
        }
    }

    /** Une ligne : pastille, titre, sous-titre, « Faible » s'il y a lieu, étoile. */
    static final class RowRenderer extends JPanel implements ListCellRenderer<Row> {
        static final int HEIGHT = 54;
        private static final int AVATAR = 32;
        private static final int INSET = 8;
        private final Favicons favicons;
        private Row row;
        private boolean selected;
        private boolean focused;

        RowRenderer(Favicons favicons) {
            this.favicons = favicons;
            setOpaque(false);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Row> list, Row row, int index,
                                                      boolean selected, boolean focused) {
            this.row = row;
            this.selected = selected;
            this.focused = focused && list.hasFocus();
            setFont(list.getFont());
            VaultItem item = row.item();
            getAccessibleContext().setAccessibleName(item.getTitle() + ", " + Labels.of(EntryType.of(item))
                + (row.strength() == null ? "" : ", " + Labels.of(row.strength())));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) getComponentGraphics(g).create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Rectangle box = new Rectangle(INSET, 1, getWidth() - 2 * INSET, getHeight() - 2);
            if (selected) {
                g2.setColor(DesignTokens.accentContainer());
                g2.fillRoundRect(box.x, box.y, box.width, box.height, DesignTokens.ARC_CONTROL, DesignTokens.ARC_CONTROL);
            }
            if (focused) {
                g2.setColor(DesignTokens.accent());
                g2.drawRoundRect(box.x, box.y, box.width - 1, box.height - 1, DesignTokens.ARC_CONTROL, DesignTokens.ARC_CONTROL);
            }
            VaultItem item = row.item();
            Avatar.paint(g2, getFont(), box.x + 8, (getHeight() - AVATAR) / 2, AVATAR, item.getTitle(), favicons.of(item));
            int left = box.x + 8 + AVATAR + 10;
            int right = box.x + box.width - 10;
            if (item.isFavorite()) {
                right -= 16;
                LineIcon.star(16, true).paintIcon(this, g2, right, (getHeight() - 16) / 2);
                right -= 8;
            }
            Font small = getFont().deriveFont(getFont().getSize2D() - 1.5f);
            if (row.strength() == Strength.WEAK) {
                String weak = Labels.of(Strength.WEAK);
                g2.setFont(small);
                FontMetrics metrics = g2.getFontMetrics();
                int width = metrics.stringWidth(weak) + 14;
                int height = metrics.getHeight() + 2;
                right -= width;
                g2.setColor(DesignTokens.weakContainer());
                g2.fillRoundRect(right, (getHeight() - height) / 2, width, height, height, height);
                g2.setColor(DesignTokens.statusWeak());
                g2.drawString(weak, right + 7, (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
                right -= 8;
            }
            String subtitle = item.getSubtitle() == null ? "" : item.getSubtitle();
            FontMetrics normal = g2.getFontMetrics(getFont());
            FontMetrics smaller = g2.getFontMetrics(small);
            int height = subtitle.isBlank() ? normal.getHeight() : normal.getHeight() + smaller.getHeight();
            int y = (getHeight() - height) / 2 + normal.getAscent();
            g2.setFont(getFont());
            g2.setColor(selected ? DesignTokens.onAccentContainer() : DesignTokens.onSurface());
            g2.drawString(Texts.clip(oneLine(item.getTitle()), normal, right - left), left, y);
            if (!subtitle.isBlank()) {
                g2.setFont(small);
                g2.setColor(selected ? DesignTokens.onAccentContainer() : DesignTokens.onSurfaceFaint());
                g2.drawString(Texts.clip(oneLine(subtitle), smaller, right - left), left,
                    y - normal.getAscent() + normal.getHeight() + smaller.getAscent());
            }
            g2.dispose();
        }

        private static String oneLine(String text) { return text == null ? "" : text.replace('\n', ' '); }
    }
}
