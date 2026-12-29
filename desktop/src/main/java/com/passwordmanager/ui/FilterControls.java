package com.passwordmanager.ui;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.VaultBrowser.Filters;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.SortField;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.ScrollPaneConstants;
import javax.swing.SpinnerDateModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Tri et filtres, les mêmes pour la liste et le tableau. */
final class FilterControls extends JPanel {
    private static final Map<SortField, String> SORTS = new LinkedHashMap<>();
    static {
        SORTS.put(SortField.TITLE, "entry.title");
        SORTS.put(SortField.USERNAME, "entry.username");
        SORTS.put(SortField.EMAIL, "entry.email");
        SORTS.put(SortField.URL, "entry.url");
        SORTS.put(SortField.CATEGORY, "entry.category");
        SORTS.put(SortField.STRENGTH, "filter.strength");
        SORTS.put(SortField.CREATED, "sort.created");
        SORTS.put(SortField.DATE, "sort.modified");
    }

    private final LanguageManager lang = LanguageManager.getInstance();
    private final VaultBrowser browser;
    private final JButton filter;

    FilterControls(VaultBrowser browser) {
        super(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        this.browser = browser;
        setOpaque(false);
        JButton sort = Buttons.icon(new LineIcon(LineIcon.Glyph.SORT), lang.getString("filter.sort"));
        sort.addActionListener(e -> sortMenu().show(sort, 0, sort.getHeight()));
        filter = Buttons.icon(new LineIcon(LineIcon.Glyph.FILTER), lang.getString("filter.filters"));
        filter.addActionListener(e -> filterMenu().show(filter, 0, filter.getHeight()));
        add(sort);
        add(filter);
    }

    /** Les filtres en cours se voient sur le bouton. */
    void refresh() {
        int count = browser.getFilters().count();
        filter.setText(count == 0 ? null : String.valueOf(count));
        filter.setForeground(count == 0 ? null : DesignTokens.onAccentContainer());
    }

    static boolean isDate(SortField field) { return field == SortField.DATE || field == SortField.CREATED; }

    JPopupMenu sortMenu() {
        JPopupMenu menu = new JPopupMenu();
        ButtonGroup fields = new ButtonGroup();
        SORTS.forEach((field, key) -> {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(lang.getString(key), browser.getSort() == field);
            item.addActionListener(e -> browser.sort(field, isDate(field))); // dates : les plus récentes d'abord
            fields.add(item);
            menu.add(item);
        });
        menu.addSeparator();
        ButtonGroup directions = new ButtonGroup();
        for (boolean descending : new boolean[] {false, true}) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(
                lang.getString(descending ? "sort.descending" : "sort.ascending"), browser.isDescending() == descending);
            item.addActionListener(e -> browser.sort(browser.getSort(), descending));
            directions.add(item);
            menu.add(item);
        }
        return menu;
    }

    private JPopupMenu filterMenu() {
        JPopupMenu menu = new JPopupMenu();
        menu.add(filterPanel(menu));
        return menu;
    }

    JComponent filterPanel(JPopupMenu menu) {
        Filters filters = browser.getFilters();
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(DesignTokens.surface());
        panel.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_SM, DesignTokens.SPACE_LG,
            DesignTokens.SPACE_SM, DesignTokens.SPACE_LG));
        if (browser.getSection().kind() != VaultBrowser.Section.Kind.FAVORITES) {
            panel.add(check(lang.getString("filter.favorites_only"), filters.favorites, on -> filters.favorites = on));
        }
        panel.add(heading("filter.strength"));
        for (Strength strength : Strength.values()) {
            panel.add(check(Labels.of(strength), filters.strengths.contains(strength), on -> toggle(filters.strengths, strength, on)));
        }
        if (browser.getSection().kind() != VaultBrowser.Section.Kind.CATEGORY && !browser.getVault().getCategories().isEmpty()) {
            panel.add(heading("settings.categories"));
            JPanel categories = new JPanel();
            categories.setBackground(DesignTokens.surface());
            categories.setLayout(new BoxLayout(categories, BoxLayout.Y_AXIS));
            for (String name : browser.getVault().getCategories()) {
                categories.add(check(name, filters.categories.contains(name), on -> toggle(filters.categories, name, on)));
            }
            JScrollPane scroll = new JScrollPane(categories, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.setBorder(null);
            scroll.setAlignmentX(LEFT_ALIGNMENT);
            Dimension size = categories.getPreferredSize();
            scroll.setPreferredSize(new Dimension(Math.min(280, size.width + 20), Math.min(170, size.height)));
            panel.add(scroll);
        }
        panel.add(heading("filter.dates"));
        panel.add(date("filter.created_since", filters.createdSince, value -> filters.createdSince = value));
        panel.add(date("filter.modified_since", filters.modifiedSince, value -> filters.modifiedSince = value));
        panel.add(date("filter.created_on", filters.createdOn, value -> filters.createdOn = value));
        panel.add(date("filter.modified_on", filters.modifiedOn, value -> filters.modifiedOn = value));
        panel.add(Box.createVerticalStrut(DesignTokens.SPACE_SM));
        JButton clear = new JButton(lang.getString("filter.clear"));
        clear.setAlignmentX(LEFT_ALIGNMENT);
        clear.addActionListener(e -> {
            menu.setVisible(false);
            filters.clear();
            browser.filtersChanged();
        });
        panel.add(clear);
        return panel;
    }

    private JComponent heading(String key) {
        JComponent heading = Texts.caption(lang.getString(key));
        heading.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_SM, 0, 2, 0));
        return heading;
    }

    private JCheckBox check(String name, boolean selected, Consumer<Boolean> change) {
        JCheckBox box = new JCheckBox();
        box.putClientProperty("html.disable", Boolean.TRUE);
        box.setText(name);
        box.setSelected(selected);
        box.setOpaque(false);
        box.setAlignmentX(LEFT_ALIGNMENT);
        box.addActionListener(e -> {
            change.accept(box.isSelected());
            browser.filtersChanged();
        });
        return box;
    }

    private static <T> void toggle(Collection<T> values, T value, boolean on) {
        if (on) values.add(value); else values.remove(value);
    }

    private JComponent date(String key, LocalDate current, Consumer<LocalDate> change) {
        JCheckBox box = new JCheckBox(lang.getString(key), current != null);
        box.setOpaque(false);
        Date shown = Date.from((current == null ? LocalDate.now() : current).atStartOfDay(ZoneId.systemDefault()).toInstant());
        JSpinner day = new JSpinner(new SpinnerDateModel(shown, null, null, Calendar.DAY_OF_MONTH));
        day.setEditor(new JSpinner.DateEditor(day, lang.getString("date.day")));
        day.getAccessibleContext().setAccessibleName(lang.getString(key));
        day.setEnabled(box.isSelected());
        Runnable apply = () -> {
            change.accept(box.isSelected()
                ? ((Date) day.getValue()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate() : null);
            browser.filtersChanged();
        };
        box.addActionListener(e -> {
            day.setEnabled(box.isSelected());
            apply.run();
        });
        day.addChangeListener(e -> apply.run());
        JPanel row = new JPanel(new BorderLayout(DesignTokens.SPACE_MD, 0));
        row.setOpaque(false);
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        row.add(box, BorderLayout.CENTER);
        row.add(day, BorderLayout.EAST);
        return row;
    }
}
