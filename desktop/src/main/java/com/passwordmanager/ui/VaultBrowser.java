package com.passwordmanager.ui;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SortField;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultItem;
import com.passwordmanager.vault.VaultQuery;

import javax.swing.DefaultListSelectionModel;
import javax.swing.ListSelectionModel;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ce que l'utilisateur regarde dans le coffre : rubrique, recherche, filtres, tri et sélection. Un seul
 * modèle pour la liste et pour le tableau, donc changer d'affichage ne perd rien. À n'utiliser que sur
 * l'EDT, comme tout accès au coffre ouvert.
 */
final class VaultBrowser {

    /** Rubrique de la colonne de gauche ; {@code category} n'est rempli que pour {@link Kind#CATEGORY}. */
    record Section(Kind kind, String category) {
        enum Kind { ALL, FAVORITES, PASSWORDS, APPS, SSH_KEYS, CATEGORY }

        static final Section ALL = new Section(Kind.ALL, null);
        static final Section FAVORITES = new Section(Kind.FAVORITES, null);
        static final Section PASSWORDS = new Section(Kind.PASSWORDS, null);
        static final Section APPS = new Section(Kind.APPS, null);
        static final Section SSH_KEYS = new Section(Kind.SSH_KEYS, null);

        static Section category(String name) { return new Section(Kind.CATEGORY, name); }

        static Section of(EntryType type) {
            return type == EntryType.PASSWORD ? PASSWORDS : type == EntryType.APP ? APPS : SSH_KEYS;
        }

        /** Type d'une entrée ajoutée depuis cette rubrique. */
        EntryType newEntryType() {
            return kind == Kind.APPS ? EntryType.APP : kind == Kind.SSH_KEYS ? EntryType.SSH_KEY : EntryType.PASSWORD;
        }

        private boolean contains(VaultItem item) {
            switch (kind) {
                case FAVORITES: return item.isFavorite();
                case PASSWORDS: return EntryType.of(item) == EntryType.PASSWORD;
                case APPS:      return EntryType.of(item) == EntryType.APP;
                case SSH_KEYS:  return EntryType.of(item) == EntryType.SSH_KEY;
                case CATEGORY:  return item instanceof PasswordEntry
                    && category.equals(((PasswordEntry) item).getCategory());
                default:        return true;
            }
        }
    }

    /** Une ligne ; la force est calculée une fois, le mot de passe n'est pas relu à chaque dessin. */
    record Row(VaultItem item, Strength strength) {}

    /** Filtres en plus de la rubrique. Un critère vide ne filtre pas. */
    static final class Filters {
        final Set<String> categories = new LinkedHashSet<>();
        final Set<Strength> strengths = new LinkedHashSet<>();
        boolean favorites;
        LocalDate createdSince;
        LocalDate modifiedSince;
        LocalDate createdOn;
        LocalDate modifiedOn;

        int count() {
            int count = categories.size() + strengths.size() + (favorites ? 1 : 0);
            for (LocalDate date : new LocalDate[] {createdSince, modifiedSince, createdOn, modifiedOn}) {
                if (date != null) count++;
            }
            return count;
        }

        void clear() {
            categories.clear();
            strengths.clear();
            favorites = false;
            createdSince = modifiedSince = createdOn = modifiedOn = null;
        }
    }

    interface Listener {
        /** Les lignes ont changé. La sélection est rétablie juste après. */
        void rowsChanged();

        void selectionChanged();
    }

    private final Vault vault;
    private final DefaultListSelectionModel selection = new DefaultListSelectionModel();
    private final Filters filters = new Filters();
    private Listener listener = new Listener() {
        @Override public void rowsChanged() { }
        @Override public void selectionChanged() { }
    };

    private Section section = Section.ALL;
    private String text = "";
    private SortField sort = SortField.TITLE;
    private boolean descending;
    private boolean favoritesFirst = true;
    private List<Row> rows = List.of();
    private Map<Section, Integer> counts = Map.of();
    /** Vrai si la sélection a été cochée, et ne suit pas seulement la ligne regardée. */
    private boolean marking;
    private boolean restoring;

    VaultBrowser(Vault vault) {
        this.vault = vault;
        selection.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        selection.addListSelectionListener(e -> {
            if (restoring) return;
            marking = selection.getSelectedItemsCount() > 1;
            listener.selectionChanged();
        });
        refresh();
    }

    /** Un seul écran à la fois regarde ce modèle ; le suivant remplace le précédent. */
    void setListener(Listener listener) { this.listener = listener; }

    Vault getVault() { return vault; }
    Section getSection() { return section; }
    String getText() { return text; }
    Filters getFilters() { return filters; }
    SortField getSort() { return sort; }
    boolean isDescending() { return descending; }
    List<Row> getRows() { return rows; }
    int count(Section of) { return counts.getOrDefault(of, 0); }
    /** À donner tel quel à la liste et au tableau : c'est la même sélection. */
    ListSelectionModel getSelectionModel() { return selection; }
    boolean isNarrowed() { return !text.isBlank() || filters.count() > 0; }

    // ------------------------------------------------------------------
    // Ce qui est montré
    // ------------------------------------------------------------------

    void show(Section section) {
        this.section = section;
        filters.categories.clear();
        refreshFromTop();
    }

    void search(String text) {
        this.text = text;
        refreshFromTop();
    }

    /** À appeler après avoir changé {@link #getFilters()}. */
    void filtersChanged() { refreshFromTop(); }

    void clearSearchAndFilters() {
        text = "";
        filters.clear();
        refreshFromTop();
    }

    void sort(SortField field, boolean descending) {
        this.sort = field;
        this.descending = descending;
        refresh();
    }

    /** Favoris en tête, quel que soit le tri. Un tableau, lui, suit exactement sa colonne. */
    void setFavoritesFirst(boolean favoritesFirst) {
        if (this.favoritesFirst == favoritesFirst) return;
        this.favoritesFirst = favoritesFirst;
        refresh();
    }

    /** Relit le coffre. La sélection suit les entrées ; si elles ont disparu, elle passe à leur voisine. */
    void refresh() { refresh(Math.max(0, selection.getMinSelectionIndex())); }

    private void refreshFromTop() { refresh(0); }

    private void refresh(int fallback) {
        Set<String> selected = new HashSet<>();
        boolean wasMarking = marking;
        for (VaultItem item : getSelectedItems()) selected.add(item.getId());
        String lead = idAt(selection.getLeadSelectionIndex());

        // Une catégorie supprimée depuis, ici ou par la synchro, laisserait une liste vide sans raison visible.
        List<String> categories = vault.getCategories();
        if (section.kind() == Section.Kind.CATEGORY && !categories.contains(section.category())) section = Section.ALL;
        filters.categories.retainAll(categories);

        List<VaultItem> found = query().run(vault);
        List<Row> next = new ArrayList<>(found.size());
        for (VaultItem item : found) next.add(new Row(item, VaultQuery.strengthOf(item)));
        rows = next;
        counts = countAll();

        restoring = true;
        try {
            listener.rowsChanged();
            selection.clearSelection();
            for (int i = 0; i < rows.size(); i++) {
                if (selected.contains(rows.get(i).item().getId())) selection.addSelectionInterval(i, i);
            }
            int leadIndex = indexOf(lead);
            if (leadIndex >= 0 && selection.isSelectedIndex(leadIndex)) selection.addSelectionInterval(leadIndex, leadIndex);
            if (selection.isSelectionEmpty() && !rows.isEmpty()) {
                int index = Math.min(fallback, rows.size() - 1);
                selection.setSelectionInterval(index, index);
                wasMarking = false;
            }
        } finally {
            restoring = false;
        }
        marking = wasMarking && !selection.isSelectionEmpty();
        listener.selectionChanged();
    }

    private VaultQuery query() {
        boolean byDate = sort == SortField.DATE || sort == SortField.CREATED;
        VaultQuery query = new VaultQuery().text(text).favoritesFirst(favoritesFirst)
            .sort(sort, byDate != descending) // VaultQuery met d'office les dates récentes en tête
            .favoritesOnly(filters.favorites || section.kind() == Section.Kind.FAVORITES)
            .categories(section.kind() == Section.Kind.CATEGORY ? List.of(section.category()) : filters.categories)
            .strengths(filters.strengths)
            .createdSince(filters.createdSince).modifiedSince(filters.modifiedSince)
            .createdOn(filters.createdOn).modifiedOn(filters.modifiedOn);
        switch (section.kind()) {
            case PASSWORDS: return query.types(List.of(EntryType.PASSWORD));
            case APPS:      return query.types(List.of(EntryType.APP));
            case SSH_KEYS:  return query.types(List.of(EntryType.SSH_KEY));
            default:        return query;
        }
    }

    private Map<Section, Integer> countAll() {
        List<Section> sections = new ArrayList<>(List.of(Section.ALL, Section.FAVORITES, Section.PASSWORDS,
            Section.APPS, Section.SSH_KEYS));
        for (String category : vault.getCategories()) sections.add(Section.category(category));
        Map<Section, Integer> result = new HashMap<>();
        for (VaultItem item : new VaultQuery().runUnsorted(vault)) {
            for (Section candidate : sections) {
                if (candidate.contains(item)) result.merge(candidate, 1, Integer::sum);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Sélection
    // ------------------------------------------------------------------

    private String idAt(int index) {
        return index >= 0 && index < rows.size() ? rows.get(index).item().getId() : null;
    }

    private int indexOf(String id) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).item().getId().equals(id)) return i;
        }
        return -1;
    }

    List<VaultItem> getSelectedItems() {
        List<VaultItem> items = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            if (selection.isSelectedIndex(i)) items.add(rows.get(i).item());
        }
        return items;
    }

    /** L'entrée choisie, ou {@code null} s'il y en a plusieurs ou aucune. */
    VaultItem getSelected() {
        List<VaultItem> items = getSelectedItems();
        return items.size() == 1 ? items.get(0) : null;
    }

    /** Des entrées sont cochées : les actions en lot s'appliquent. */
    boolean isMarking() { return marking; }

    boolean isMarked(int index) { return marking && selection.isSelectedIndex(index); }

    boolean areAllMarked() {
        return marking && !rows.isEmpty() && selection.getSelectedItemsCount() == rows.size();
    }

    /** Coche ou décoche. La ligne simplement regardée jusque-là n'est pas embarquée dans le lot. */
    void toggleMark(int index) {
        boolean removing = isMarked(index);
        restoring = true;
        try {
            if (!marking) selection.clearSelection();
            if (removing) selection.removeSelectionInterval(index, index);
            else selection.addSelectionInterval(index, index);
        } finally {
            restoring = false;
        }
        marking = !selection.isSelectionEmpty();
        listener.selectionChanged();
    }

    void markAll(boolean marked) {
        restoring = true;
        try {
            if (marked && !rows.isEmpty()) selection.setSelectionInterval(0, rows.size() - 1);
            else selection.clearSelection();
        } finally {
            restoring = false;
        }
        marking = marked && !rows.isEmpty();
        if (marked) listener.selectionChanged();
        else refresh();
    }

    /** Choisit cette entrée, quitte à lever recherche, filtres et rubrique qui la cachent. */
    void reveal(String id) {
        if (indexOf(id) < 0) clearSearchAndFilters();
        if (indexOf(id) < 0) show(Section.ALL);
        int index = indexOf(id);
        if (index >= 0) selection.setSelectionInterval(index, index);
    }
}
