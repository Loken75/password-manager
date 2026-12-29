package com.passwordmanager.ui;

import com.passwordmanager.ui.VaultBrowser.Row;
import com.passwordmanager.ui.components.Avatar;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.AppFonts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SortField;
import com.passwordmanager.vault.VaultItem;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/** Affichage « Tableau » : une ligne par entrée, des cases pour agir en lot, un aperçu dessous. */
final class EntryTableView extends EntryView {
    private static final int ROW_HEIGHT = 38;
    private static final int HEADER_HEIGHT = 34;
    private static final int PREVIEW_HEIGHT = 250;
    private static final int COPY_ZONE = 34;

    enum Column {
        MARK(null, 38), FAVORITE(null, 38), TITLE(SortField.TITLE, 210), USERNAME(SortField.USERNAME, 180),
        SECRET(null, 120), CATEGORY(SortField.CATEGORY, 120), STRENGTH(SortField.STRENGTH, 95), MODIFIED(SortField.DATE, 104);

        final SortField sort;
        final int width;

        Column(SortField sort, int width) {
            this.sort = sort;
            this.width = width;
        }
    }

    private final Rows model = new Rows();
    private final JTable table = new Table(model);
    private final JScrollPane scroll = new JScrollPane(table);
    private final JPanel toolbar = new JPanel();
    private final FilterControls filters;
    private final Favicons favicons;

    EntryTableView(VaultBrowser browser, EntryActions actions, EntryDetailPanel detail, Favicons favicons) {
        super(browser, actions, detail);
        this.favicons = favicons;
        filters = new FilterControls(browser);
        table.setRowHeight(ROW_HEIGHT);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setFillsViewportHeight(true);
        table.setBackground(DesignTokens.surface());
        table.getAccessibleContext().setAccessibleName(lang.getString("vault.entries_name"));
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setPreferredSize(new Dimension(0, HEADER_HEIGHT));
        table.getTableHeader().setDefaultRenderer(new HeaderRenderer());
        CellRenderer renderer = new CellRenderer();
        for (Column column : Column.values()) {
            TableColumn shown = table.getColumnModel().getColumn(column.ordinal());
            shown.setPreferredWidth(column.width);
            shown.setCellRenderer(renderer);
            if (column == Column.MARK || column == Column.FAVORITE) {
                shown.setMinWidth(column.width);
                shown.setMaxWidth(column.width);
            } else if (column == Column.STRENGTH || column == Column.MODIFIED) {
                shown.setMinWidth(column.width); // jamais coupés
            }
        }
        installKeys(table, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(Shortcuts.DELETE, "none");
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
            .put(javax.swing.KeyStroke.getKeyStroke("SPACE"), "toggleMark");
        table.getActionMap().put("toggleMark", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                int lead = browser.getSelectionModel().getLeadSelectionIndex();
                if (lead >= 0 && lead < browser.getRows().size()) browser.toggleMark(lead);
            }
        });
        installMouse();
        scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, DesignTokens.outline()));

        toolbar.setLayout(new BoxLayout(toolbar, BoxLayout.X_AXIS));
        toolbar.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_SM, DesignTokens.SPACE_MD,
            DesignTokens.SPACE_SM, DesignTokens.SPACE_MD));
        JPanel top = new JPanel(new BorderLayout());
        top.add(toolbar, BorderLayout.NORTH);
        top.add(rowsHost, BorderLayout.CENTER);
        top.setMinimumSize(new Dimension(0, 180));
        top.setPreferredSize(new Dimension(0, 200)); // l'aperçu garde sa hauteur, le tableau prend le reste
        detail.setMinimumSize(new Dimension(0, 120));
        detail.setPreferredSize(new Dimension(0, PREVIEW_HEIGHT));
        detail.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, DesignTokens.outline()));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, detail);
        split.setBorder(null);
        split.setDividerSize(4);
        split.setResizeWeight(1);
        add(split, BorderLayout.CENTER);
        rowsChanged();
        // Après rowsChanged : JTable vide la sélection quand toutes ses lignes changent.
        table.setSelectionModel(browser.getSelectionModel());
        selectionChanged();
    }

    private void installMouse() {
        table.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { showMenu(e); }
            @Override public void mouseReleased(MouseEvent e) { showMenu(e); }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && e.getButton() == MouseEvent.BUTTON1 && table.rowAtPoint(e.getPoint()) >= 0
                    && !isControl(e)) actions.edit();
            }
        });
        table.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int column = table.columnAtPoint(e.getPoint());
                if (e.getButton() == MouseEvent.BUTTON1 && column >= 0) headerClicked(Column.values()[column]);
            }
        });
    }

    void headerClicked(Column column) {
        if (column == Column.MARK) {
            browser.markAll(!browser.areAllMarked());
        } else if (column.sort != null) {
            boolean again = browser.getSort() == column.sort;
            browser.sort(column.sort, again ? !browser.isDescending() : FilterControls.isDate(column.sort));
        }
    }

    private void showMenu(MouseEvent e) {
        int row = table.rowAtPoint(e.getPoint());
        if (!e.isPopupTrigger() || row < 0) return;
        table.requestFocusInWindow();
        if (!table.isRowSelected(row)) table.setRowSelectionInterval(row, row);
        actions.contextMenu().show(table, e.getX(), e.getY());
    }

    /** La case, l'étoile et le bouton de copie agissent sans changer l'entrée regardée. */
    private boolean isControl(MouseEvent e) {
        int column = table.columnAtPoint(e.getPoint());
        if (column == Column.SECRET.ordinal()) {
            java.awt.Rectangle cell = table.getCellRect(table.rowAtPoint(e.getPoint()), column, false);
            return e.getX() >= cell.x + cell.width - COPY_ZONE;
        }
        return column == Column.MARK.ordinal() || column == Column.FAVORITE.ordinal();
    }

    void controlClicked(int row, Column column) {
        VaultItem item = browser.getRows().get(row).item();
        if (column == Column.MARK) browser.toggleMark(row);
        else if (column == Column.FAVORITE) actions.toggleFavorite(List.of(item));
        else if (column == Column.SECRET) actions.copySecret(item);
    }

    // ------------------------------------------------------------------
    // Barre d'outils
    // ------------------------------------------------------------------

    private void rebuildToolbar() {
        toolbar.removeAll();
        if (browser.isMarking()) {
            toolbar.add(Texts.heading(lang.getString("vault.bulk.selected")
                .replace("{0}", String.valueOf(browser.getSelectedItems().size())), 14f));
            for (JButton button : EntryDetailPanel.bulkButtons(browser, actions)) addTool(button);
            JButton clear = Buttons.icon(new LineIcon(LineIcon.Glyph.CLOSE, 16), lang.getString("vault.bulk.clear"));
            clear.addActionListener(e -> browser.markAll(false));
            addTool(clear);
        } else {
            toolbar.add(addButton());
            VaultItem item = browser.getSelected();
            JButton edit = EntryDetailPanel.button(lang.getString("detail.modify"), LineIcon.Glyph.EDIT, actions::edit);
            edit.setToolTipText(Shortcuts.tooltip(lang.getString("detail.modify"), Shortcuts.EDIT));
            edit.setEnabled(item != null);
            addTool(edit);
            addTool(copyTool(item == null ? "entry.copy_username" : EntryActions.copyIdentifierKey(item),
                item == null ? "entry.username" : EntryActions.identifierNameKey(item),
                item != null && !EntryActions.identifierOf(item).isBlank(), Shortcuts.COPY_IDENTIFIER, actions::copyIdentifier));
            addTool(copyTool(item == null ? "entry.copy_password" : EntryActions.copySecretKey(item),
                item == null ? "entry.password" : EntryActions.secretNameKey(item),
                item != null, Shortcuts.COPY_SECRET, actions::copySecret));
        }
        toolbar.add(Box.createHorizontalGlue());
        JLabel count = Texts.caption(browser.isNarrowed()
            ? lang.getString("vault.count_filtered").replace("{0}", String.valueOf(browser.getRows().size()))
                .replace("{1}", String.valueOf(browser.count(browser.getSection())))
            : String.valueOf(browser.getRows().size()) + " " + lang.getString("vault.entries"));
        if (!browser.isMarking()) { // la place revient aux actions en lot
            toolbar.add(count);
            toolbar.add(Box.createHorizontalStrut(DesignTokens.SPACE_SM));
            filters.setMaximumSize(filters.getPreferredSize());
            toolbar.add(filters);
        }
        toolbar.revalidate();
        toolbar.repaint();
    }

    private void addTool(JButton button) {
        toolbar.add(Box.createHorizontalStrut(DesignTokens.SPACE_SM));
        toolbar.add(button);
    }

    /** Seul le nom de ce qui est copié est écrit : l'icône et la bulle disent le reste. */
    private JButton copyTool(String key, String nameKey, boolean enabled, javax.swing.KeyStroke shortcut, Runnable copy) {
        JButton button = EntryDetailPanel.button(lang.getString(nameKey), LineIcon.Glyph.COPY, copy);
        button.getAccessibleContext().setAccessibleName(lang.getString(key));
        button.setToolTipText(Shortcuts.tooltip(lang.getString(key), shortcut));
        button.setEnabled(enabled);
        return button;
    }

    @Override
    void rowsChanged() {
        model.fireTableDataChanged();
        filters.refresh();
        showRows(scroll);
        table.getTableHeader().repaint();
    }

    @Override
    void selectionChanged() {
        super.selectionChanged();
        rebuildToolbar();
        int lead = browser.getSelectionModel().getLeadSelectionIndex();
        if (lead >= 0 && browser.getSelectionModel().isSelectedIndex(lead)) {
            table.scrollRectToVisible(table.getCellRect(lead, Column.TITLE.ordinal(), true));
        }
        table.repaint();
        table.getTableHeader().repaint();
    }

    @Override void detach() { table.setSelectionModel(new javax.swing.DefaultListSelectionModel()); }

    @Override void focusRows() { table.requestFocusInWindow(); }

    // ------------------------------------------------------------------
    // Lignes
    // ------------------------------------------------------------------

    private final class Rows extends AbstractTableModel {
        @Override public int getRowCount() { return browser.getRows().size(); }
        @Override public int getColumnCount() { return Column.values().length; }
        @Override public Object getValueAt(int row, int column) { return textOf(browser.getRows().get(row), Column.values()[column]); }
        @Override public String getColumnName(int column) { return nameOf(Column.values()[column]); }
    }

    private String nameOf(Column column) {
        switch (column) {
            case TITLE:    return lang.getString("entry.title");
            case USERNAME: return lang.getString("entry.username");
            case SECRET:   return lang.getString("entry.secret");
            case CATEGORY: return lang.getString("entry.category");
            case STRENGTH: return lang.getString("filter.strength");
            case MODIFIED: return lang.getString("sort.modified_short");
            default:       return "";
        }
    }

    /** Ce qu'une cellule montre ; jamais le secret. */
    private static String textOf(Row row, Column column) {
        VaultItem item = row.item();
        switch (column) {
            case TITLE:    return item.getTitle();
            case USERNAME: return item.getSubtitle();
            case SECRET:   return "••••••••";
            case CATEGORY: return item instanceof PasswordEntry ? ((PasswordEntry) item).getCategory() : "";
            case STRENGTH: return Labels.of(row.strength());
            case MODIFIED: return SyncDates.day(item.getUpdatedAt());
            default:       return "";
        }
    }

    private final class Table extends JTable {
        Table(Rows model) { super(model); }

        @Override
        public void changeSelection(int row, int column, boolean toggle, boolean extend) {
            AWTEvent event = EventQueue.getCurrentEvent();
            if (event instanceof MouseEvent && !extend && SwingUtilities.isLeftMouseButton((MouseEvent) event)
                && event.getSource() == this && isControl((MouseEvent) event)) {
                if (event.getID() == MouseEvent.MOUSE_PRESSED) controlClicked(row, Column.values()[column]);
                return;
            }
            super.changeSelection(row, column, toggle, extend);
        }
    }

    private final class CellRenderer extends DefaultTableCellRenderer {
        private final JCheckBox mark = new JCheckBox();

        CellRenderer() {
            putClientProperty("html.disable", Boolean.TRUE);
            mark.setHorizontalAlignment(CENTER);
            mark.setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int index, int position) {
            Column column = Column.values()[position];
            Row row = browser.getRows().get(index);
            super.getTableCellRendererComponent(table, value, selected, false, index, position);
            if (column == Column.MARK) {
                mark.setSelected(browser.isMarked(index));
                mark.setBackground(getBackground());
                mark.getAccessibleContext().setAccessibleName(row.item().getTitle());
                return mark;
            }
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 6));
            setIcon(null);
            setIconTextGap(10);
            setHorizontalAlignment(LEFT);
            setHorizontalTextPosition(TRAILING);
            setFont(table.getFont());
            Color ink = selected ? DesignTokens.onAccentContainer() : DesignTokens.onSurface();
            setForeground(ink);
            if (column == Column.TITLE) {
                setIcon(new AvatarIcon(row.item()));
            } else if (column == Column.FAVORITE) {
                boolean favorite = row.item().isFavorite();
                setIcon(LineIcon.star(16, favorite));
                setForeground(selected ? ink : DesignTokens.onSurfaceFaint());
                getAccessibleContext().setAccessibleName(lang.getString(favorite ? "favorite.remove" : "favorite.add"));
            } else if (column == Column.USERNAME) {
                setFont(AppFonts.mono().deriveFont(table.getFont().getSize2D() - 1f));
            } else if (column == Column.STRENGTH && row.strength() != null) {
                setForeground(DesignTokens.forStrength(row.strength()));
            } else if (column == Column.MODIFIED || column == Column.CATEGORY) {
                setForeground(selected ? ink : DesignTokens.onSurfaceFaint());
            }
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!"••••••••".equals(getText())) return;
            new LineIcon(LineIcon.Glyph.COPY, 16).paint(g, getWidth() - COPY_ZONE + 9, (getHeight() - 16) / 2, getForeground());
        }
    }

    private final class AvatarIcon implements Icon {
        private static final int SIZE = 24;
        private final VaultItem item;

        AvatarIcon(VaultItem item) { this.item = item; }

        @Override public int getIconWidth() { return SIZE; }
        @Override public int getIconHeight() { return SIZE; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Avatar.paint((Graphics2D) g, c.getFont(), x, y, SIZE, item.getTitle(), favicons.of(item));
        }
    }

    private final class HeaderRenderer implements TableCellRenderer {
        private final JLabel label = new JLabel();
        private final JCheckBox all = new JCheckBox();

        HeaderRenderer() {
            all.setHorizontalAlignment(JLabel.CENTER);
            all.setOpaque(true);
            all.setBackground(DesignTokens.surfaceSubtle());
            all.getAccessibleContext().setAccessibleName(lang.getString("vault.bulk.all"));
            label.setOpaque(true);
            label.setBackground(DesignTokens.surfaceSubtle());
            label.setForeground(DesignTokens.onSurfaceFaint());
            label.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 6));
            label.setHorizontalTextPosition(JLabel.LEADING);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int position) {
            Column column = Column.values()[position];
            if (column == Column.MARK) {
                all.setSelected(browser.areAllMarked());
                return all;
            }
            label.setText(String.valueOf(value));
            boolean sorted = column.sort != null && browser.getSort() == column.sort;
            label.setIcon(sorted ? new SortArrow(browser.isDescending()) : null);
            return label;
        }
    }

    private static final class SortArrow implements Icon {
        private final boolean down;

        SortArrow(boolean down) { this.down = down; }

        @Override public int getIconWidth() { return 14; }
        @Override public int getIconHeight() { return 14; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            if (!down) g2.rotate(Math.PI, x + 7, y + 7);
            new LineIcon(LineIcon.Glyph.CHEVRON_DOWN, 14).paint(g2, x, y, c.getForeground());
            g2.dispose();
        }
    }
}
