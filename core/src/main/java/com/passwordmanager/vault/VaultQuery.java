package com.passwordmanager.vault;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer;
import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength;
import com.passwordmanager.sync.EntryField;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.util.SecureWiper;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Recherche, filtres et tri sur tout le coffre, quel que soit le type d'entrée : une seule règle pour
 * les listes et tableaux des deux applis. Tous les critères se cumulent ; un critère vide ne filtre pas.
 * La recherche ignore la casse et les accents. Les suppressions ne sortent jamais.
 */
public final class VaultQuery {
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

    private String text = "";
    private Set<EntryType> types = EnumSet.allOf(EntryType.class);
    private boolean favoritesOnly;
    private Set<String> categories = Set.of();
    private Set<Strength> strengths = Set.of();
    private LocalDate createdSince;
    private LocalDate modifiedSince;
    private LocalDate createdOn;
    private LocalDate modifiedOn;
    private SortField sort = SortField.TITLE;
    private boolean descending;
    private boolean favoritesFirst = true;

    public VaultQuery text(String text) { this.text = normalize(text).trim(); return this; }
    /** Types à garder ; vide : tous. */
    public VaultQuery types(Collection<EntryType> types) {
        this.types = types.isEmpty() ? EnumSet.allOf(EntryType.class) : EnumSet.copyOf(types);
        return this;
    }
    public VaultQuery favoritesOnly(boolean favoritesOnly) { this.favoritesOnly = favoritesOnly; return this; }
    /** Seuls les mots de passe ont une catégorie : les autres types sortent du résultat. */
    public VaultQuery categories(Collection<String> categories) { this.categories = new HashSet<>(categories); return this; }
    /** Seuls les mots de passe ont une force : les autres types sortent du résultat. */
    public VaultQuery strengths(Collection<Strength> strengths) { this.strengths = new HashSet<>(strengths); return this; }
    public VaultQuery createdSince(LocalDate date) { this.createdSince = date; return this; }
    public VaultQuery modifiedSince(LocalDate date) { this.modifiedSince = date; return this; }
    public VaultQuery createdOn(LocalDate date) { this.createdOn = date; return this; }
    public VaultQuery modifiedOn(LocalDate date) { this.modifiedOn = date; return this; }
    /** Les dates vont de la plus récente à la plus ancienne ; {@code descending} inverse l'ordre du champ. */
    public VaultQuery sort(SortField field, boolean descending) {
        this.sort = field;
        this.descending = descending;
        return this;
    }
    /** Vrai par défaut : les favoris restent en tête, quel que soit le tri. */
    public VaultQuery favoritesFirst(boolean favoritesFirst) { this.favoritesFirst = favoritesFirst; return this; }

    /** Entrées du coffre qui répondent à tous les critères, triées. */
    public List<VaultItem> run(Vault vault) {
        List<VaultItem> found = runUnsorted(vault);
        // Clés calculées une fois par entrée, pas à chaque comparaison.
        List<Keyed> keyed = new ArrayList<>(found.size());
        for (VaultItem item : found) keyed.add(new Keyed(item, sort));
        keyed.sort(order());
        found.clear();
        for (Keyed key : keyed) found.add(key.item);
        return found;
    }

    /** Comme {@link #run}, dans l'ordre du coffre : pour compter. */
    public List<VaultItem> runUnsorted(Vault vault) {
        List<VaultItem> found = new ArrayList<>();
        synchronized (vault) {
            if (types.contains(EntryType.PASSWORD)) collect(vault.getEntries(), found);
            if (types.contains(EntryType.APP)) collect(vault.getAppEntries(), found);
            if (types.contains(EntryType.SSH_KEY)) collect(vault.getSshKeyEntries(), found);
        }
        return found;
    }

    private void collect(List<? extends VaultItem> items, List<VaultItem> found) {
        for (VaultItem item : items) {
            if (matches(item)) found.add(item);
        }
    }

    public boolean matches(VaultItem item) {
        if (item.isDeleted() || (favoritesOnly && !item.isFavorite())) return false;
        if (!types.contains(EntryType.of(item))) return false;
        if (!categories.isEmpty() && !(item instanceof PasswordEntry
            && categories.contains(((PasswordEntry) item).getCategory()))) return false;
        if (!matchesDates(item) || !matchesText(item)) return false;
        return strengths.isEmpty() || strengths.contains(strengthOf(item));
    }

    private boolean matchesText(VaultItem item) {
        if (text.isEmpty()) return true;
        EntryType type = EntryType.of(item);
        for (EntryField field : type.getFields()) {
            if (field.isSecret() || field == EntryField.FAVORITE || field == EntryField.PUBLIC_KEY) continue;
            if (normalize(type.text(item, field)).contains(text)) return true;
        }
        return false;
    }

    private boolean matchesDates(VaultItem item) {
        LocalDate created = dateOf(item.getCreatedAt());
        LocalDate modified = dateOf(item.getUpdatedAt());
        return (createdSince == null || (created != null && !created.isBefore(createdSince)))
            && (modifiedSince == null || (modified != null && !modified.isBefore(modifiedSince)))
            && (createdOn == null || createdOn.equals(created))
            && (modifiedOn == null || modifiedOn.equals(modified));
    }

    private static LocalDate dateOf(String timestamp) {
        if (timestamp == null || timestamp.length() < 10) return null;
        try {
            return LocalDate.parse(timestamp.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private Comparator<Keyed> order() {
        Comparator<Keyed> field = sort == SortField.STRENGTH
            ? Comparator.comparingInt((Keyed key) -> key.rank) : Comparator.comparing((Keyed key) -> key.text);
        boolean byDate = sort == SortField.DATE || sort == SortField.CREATED;
        Comparator<Keyed> order = (byDate != descending ? field.reversed() : field).thenComparing(key -> key.title);
        return favoritesFirst
            ? Comparator.comparing((Keyed key) -> key.item.isFavorite()).reversed().thenComparing(order) : order;
    }

    /** Une entrée avec ce qui la classe. */
    private static final class Keyed {
        final VaultItem item;
        final String title;
        final String text;
        final int rank;

        Keyed(VaultItem item, SortField sort) {
            this.item = item;
            this.title = normalize(item.getTitle());
            this.rank = sort == SortField.STRENGTH ? strengthRank(item) : 0;
            switch (sort) {
                case USERNAME: text = normalize(item.getSubtitle()); break;
                case EMAIL:    text = textOf(item, EntryField.EMAIL); break;
                case URL:      text = textOf(item, EntryField.URL); break;
                case CATEGORY: text = textOf(item, EntryField.CATEGORY); break;
                case DATE:     text = orEmpty(item.getUpdatedAt()); break;
                case CREATED:  text = orEmpty(item.getCreatedAt()); break;
                default:       text = title;
            }
        }
    }

    private static String textOf(VaultItem item, EntryField field) {
        EntryType type = EntryType.of(item);
        return type.getFields().contains(field) ? normalize(type.text(item, field)) : "";
    }

    /** Force d'un mot de passe, ou {@code null} pour un autre type ou un mot de passe vide. */
    public static Strength strengthOf(VaultItem item) {
        if (!(item instanceof PasswordEntry)) return null;
        char[] password = ((PasswordEntry) item).getPassword();
        try {
            return password == null || password.length == 0 ? null : PasswordStrengthAnalyzer.analyze(password);
        } finally {
            SecureWiper.wipe(password);
        }
    }

    private static int strengthRank(VaultItem item) {
        Strength strength = strengthOf(item);
        return strength == null ? Strength.values().length : strength.ordinal();
    }

    private static String orEmpty(String value) { return value == null ? "" : value; }

    /** Minuscules, sans accents. */
    static String normalize(String value) {
        if (value == null) return "";
        return ACCENTS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }
}
