package com.passwordmanager.sync;

import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultItem;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Fusion à trois voies d'un coffre : base (dernier état synchronisé), local, distant.
 *
 * <p>Par entrée, dans l'ordre :
 * <ol>
 *   <li>présente d'un seul côté : gardée. Une absence n'est jamais une suppression, seule la
 *       marque de suppression l'est ;</li>
 *   <li>même contenu : la date la plus récente ;</li>
 *   <li>changée d'un seul côté depuis la base : ce côté, sans question ;</li>
 *   <li>sinon (changée des deux côtés, pas de base, ou « changement » plus ancien que la base,
 *       signe d'un retour à une vieille version) : conflit.</li>
 * </ol>
 *
 * <p>Pour un conflit, le résultat local garde la version locale et le résultat distant la version
 * distante ; la base garde l'ancienne valeur, donc le conflit est retrouvé à chaque synchro tant
 * que l'utilisateur n'a pas tranché.
 */
final class ThreeWayMerger {

    private ThreeWayMerger() {}

    /** Résultat d'une fusion. Les coffres sont des copies indépendantes des trois entrées. */
    static final class Result {
        final Vault local = emptyVault();
        final Vault remote = emptyVault();
        /** Base une fois le résultat distant envoyé. */
        final Vault base = emptyVault();
        /**
         * Base dès que le résultat local est enregistré, avant tout envoi : ce que le distant
         * contenait et que le local a pris en compte. Sans elle, une coupure pendant l'envoi
         * ferait passer la modification suivante pour un conflit avec une version déjà reçue.
         */
        final Vault acknowledged = emptyVault();
        /** Version distante de chaque entrée en conflit. */
        final Vault conflicts = emptyVault();
        /** Identifiants des entrées locales à remplacer ou à ajouter, par type. */
        private final Map<EntryType, Set<String>> changedLocally = new LinkedHashMap<>();
        boolean localChanged;
        boolean remoteChanged;
        int conflictCount;

        void wipe() {
            local.wipe();
            remote.wipe();
            base.wipe();
            acknowledged.wipe();
            conflicts.wipe();
        }
    }

    static Vault emptyVault() {
        Vault vault = new Vault("sync", Collections.emptyList());
        vault.getSettingsMutable().clear();
        vault.setUser(null);
        return vault;
    }

    /** Copie complète et indépendante d'un coffre. */
    static Vault copyOf(Vault source) {
        Vault copy = emptyVault();
        copyHeader(source, copy);
        for (EntryType type : EntryType.values()) {
            for (VaultItem item : type.list(source)) type.list(copy).add(type.copy(item));
        }
        copy.setCategories(new ArrayList<>(source.getCategories()));
        copy.setSettings(new LinkedHashMap<>(source.getSettings()));
        return copy;
    }

    private static void copyHeader(Vault from, Vault to) {
        to.setVersion(from.getVersion());
        to.setUser(from.getUser());
        to.setCreatedAt(from.getCreatedAt());
        to.setUpdatedAt(from.getUpdatedAt());
    }

    /** Une base absente se donne sous la forme d'un coffre vide. */
    static Result merge(Vault base, Vault local, Vault remote) {
        Result result = new Result();
        copyHeader(local, result.local);
        Vault remoteHeader = remote.getUser() != null ? remote : local; // premier envoi : rien au distant
        copyHeader(remoteHeader, result.remote);
        copyHeader(remoteHeader, result.base);
        copyHeader(remoteHeader, result.acknowledged);
        for (EntryType type : EntryType.values()) mergeEntries(type, base, local, remote, result);
        mergeCategories(base, local, remote, result);
        mergeSettings(base, local, remote, result);
        return result;
    }

    private static void mergeEntries(EntryType type, Vault base, Vault local, Vault remote, Result result) {
        Map<String, VaultItem> bases = index(type, base);
        Map<String, VaultItem> locals = index(type, local);
        Map<String, VaultItem> remotes = index(type, remote);
        Set<String> changed = new HashSet<>();
        result.changedLocally.put(type, changed);

        Map<String, VaultItem> chosenLocal = new LinkedHashMap<>();
        Map<String, VaultItem> chosenRemote = new LinkedHashMap<>();
        for (String id : union(locals.keySet(), remotes.keySet())) {
            VaultItem b = bases.get(id);
            VaultItem l = locals.get(id);
            VaultItem r = remotes.get(id);
            VaultItem winner = decide(type, b, l, r);
            if (winner == null) {
                result.conflictCount++;
                type.list(result.conflicts).add(copyWithId(type, r, id));
                if (b != null) {
                    type.list(result.base).add(copyWithId(type, b, id));
                    type.list(result.acknowledged).add(copyWithId(type, b, id));
                }
                chosenLocal.put(id, l);
                chosenRemote.put(id, r);
                continue;
            }
            type.list(result.base).add(copyWithId(type, winner, id));
            if (r != null) type.list(result.acknowledged).add(copyWithId(type, r, id));
            chosenLocal.put(id, winner);
            chosenRemote.put(id, winner);
            if (l == null || (winner != l && !type.identical(winner, l))) changed.add(id);
            if (r == null || (winner != r && !type.identical(winner, r))) result.remoteChanged = true;
        }
        // Chaque côté garde son ordre d'affichage ; les nouveautés vont à la fin.
        for (String id : union(locals.keySet(), remotes.keySet())) {
            type.list(result.local).add(copyWithId(type, chosenLocal.get(id), id));
        }
        for (String id : union(remotes.keySet(), locals.keySet())) {
            type.list(result.remote).add(copyWithId(type, chosenRemote.get(id), id));
        }
        // Des identifiants en double ont été renommés : la liste vivante doit suivre.
        for (Map.Entry<String, VaultItem> e : locals.entrySet()) {
            if (!e.getKey().equals(e.getValue().getId())) changed.add(e.getKey());
        }
        for (Map.Entry<String, VaultItem> e : remotes.entrySet()) {
            if (!e.getKey().equals(e.getValue().getId())) result.remoteChanged = true;
        }
        if (!changed.isEmpty()) result.localChanged = true;
    }

    /** Version à garder des deux côtés, ou {@code null} si l'utilisateur doit choisir. */
    private static VaultItem decide(EntryType type, VaultItem base, VaultItem local, VaultItem remote) {
        if (remote == null) return local;
        if (local == null) return remote;
        if (type.sameContent(local, remote)) return EntryType.isOlder(remote, local) ? local : remote;
        if (base == null) return null;
        if (type.sameContent(base, local)) return EntryType.isOlder(remote, base) ? null : remote;
        if (type.sameContent(base, remote)) return EntryType.isOlder(local, base) ? null : local;
        return null;
    }

    private static VaultItem copyWithId(EntryType type, VaultItem item, String id) {
        VaultItem copy = type.copy(item);
        copy.setId(id);
        return copy;
    }

    /**
     * Indexe par identifiant. Un identifiant absent ou en double (fichier abîmé, ancien import)
     * ne doit pas faire perdre d'entrée : il est remplacé par un autre, déduit du rang, donc le
     * même sur tous les appareils qui partent du même fichier.
     */
    private static Map<String, VaultItem> index(EntryType type, Vault vault) {
        Map<String, VaultItem> byId = new LinkedHashMap<>();
        for (VaultItem item : type.list(vault)) {
            String id = item.getId();
            for (int rank = 1; id == null || byId.containsKey(id); rank++) {
                id = UUID.nameUUIDFromBytes((item.getId() + "#" + rank).getBytes(StandardCharsets.UTF_8)).toString();
            }
            byId.put(id, item);
        }
        return byId;
    }

    private static <T> Set<T> union(Set<T> first, Set<T> second) {
        Set<T> all = new LinkedHashSet<>(first);
        all.addAll(second);
        return all;
    }

    /**
     * Fusion d'ensembles : ajouts des deux côtés, retraits des deux côtés. Un retrait ne perd
     * rien, chaque entrée garde le nom de sa catégorie.
     */
    private static void mergeCategories(Vault base, Vault local, Vault remote, Result result) {
        Set<String> bases = new LinkedHashSet<>(base.getCategories());
        Set<String> locals = new LinkedHashSet<>(local.getCategories());
        Set<String> remotes = new LinkedHashSet<>(remote.getCategories());
        List<String> forLocal = new ArrayList<>();
        List<String> forRemote = new ArrayList<>();
        for (String c : union(locals, remotes)) {
            if (keepCategory(c, bases, locals, remotes)) forLocal.add(c);
        }
        for (String c : union(remotes, locals)) {
            if (keepCategory(c, bases, locals, remotes)) forRemote.add(c);
        }
        result.local.setCategories(forLocal);
        result.remote.setCategories(forRemote);
        result.base.setCategories(new ArrayList<>(forRemote));
        result.acknowledged.setCategories(new ArrayList<>(remotes));
        if (!locals.equals(new HashSet<>(forLocal))) result.localChanged = true;
        if (!remotes.equals(new HashSet<>(forRemote))) result.remoteChanged = true;
    }

    private static boolean keepCategory(String c, Set<String> base, Set<String> local, Set<String> remote) {
        return (local.contains(c) && remote.contains(c)) || !base.contains(c);
    }

    /**
     * Réglage par réglage. Changé des deux côtés : la valeur du serveur, que tous les appareils
     * partagent déjà (ce sont des préférences ; l'ancienne reste dans la copie de secours).
     */
    private static void mergeSettings(Vault base, Vault local, Vault remote, Result result) {
        Map<String, Object> bases = base.getSettings();
        Map<String, Object> locals = local.getSettings();
        Map<String, Object> remotes = remote.getSettings();
        Map<String, Object> merged = new LinkedHashMap<>();
        for (String key : union(remotes.keySet(), locals.keySet())) {
            boolean remoteUntouched = remotes.containsKey(key)
                ? bases.containsKey(key) && sameValue(remotes.get(key), bases.get(key))
                : !bases.containsKey(key);
            Map<String, Object> source = remoteUntouched ? locals : remotes;
            if (source.containsKey(key)) merged.put(key, source.get(key));
        }
        result.local.setSettings(merged);
        result.remote.setSettings(new LinkedHashMap<>(merged));
        result.base.setSettings(new LinkedHashMap<>(merged));
        result.acknowledged.setSettings(new LinkedHashMap<>(remotes));
        if (!sameSettings(merged, locals)) result.localChanged = true;
        if (!sameSettings(merged, remotes)) result.remoteChanged = true;
    }

    private static boolean sameSettings(Map<String, Object> a, Map<String, Object> b) {
        if (!a.keySet().equals(b.keySet())) return false;
        for (String key : a.keySet()) {
            if (!sameValue(a.get(key), b.get(key))) return false;
        }
        return true;
    }

    /** Un nombre relu du JSON est un Double : 15 et 15.0 sont la même valeur. */
    private static boolean sameValue(Object a, Object b) {
        if (a instanceof Number && b instanceof Number) {
            return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        }
        return Objects.equals(a, b);
    }

    /** Vrai si deux coffres portent les mêmes entrées (dates comprises), catégories et réglages. */
    static boolean sameVault(Vault a, Vault b) {
        for (EntryType type : EntryType.values()) {
            if (type.list(a).size() != type.list(b).size()) return false;
            Map<String, VaultItem> others = index(type, b);
            for (VaultItem item : type.list(a)) {
                VaultItem other = others.get(item.getId());
                if (other == null || !type.identical(item, other)) return false;
            }
        }
        return new HashSet<>(a.getCategories()).equals(new HashSet<>(b.getCategories()))
            && sameSettings(a.getSettings(), b.getSettings());
    }

    /**
     * Reporte le résultat local dans le coffre vivant, sans toucher aux objets inchangés.
     * L'appelant tient le moniteur du coffre, et le résultat vient de ce même état.
     */
    static void applyTo(Vault live, Result result) {
        for (EntryType type : EntryType.values()) {
            Set<String> changed = result.changedLocally.get(type);
            if (changed.isEmpty()) continue;
            List<VaultItem> items = type.list(live);
            Map<String, VaultItem> current = index(type, live);
            List<VaultItem> next = new ArrayList<>();
            for (VaultItem item : type.list(result.local)) {
                VaultItem kept = changed.contains(item.getId()) ? null : current.remove(item.getId());
                next.add(kept != null ? kept : type.copy(item));
            }
            for (VaultItem replaced : current.values()) type.wipeSecret(replaced);
            items.clear();
            items.addAll(next);
        }
        List<String> categories = live.getCategoriesMutable();
        if (!categories.equals(result.local.getCategories())) {
            categories.clear();
            categories.addAll(result.local.getCategories());
        }
        if (!sameSettings(live.getSettings(), result.local.getSettings())) {
            Map<String, Object> settings = live.getSettingsMutable();
            settings.clear();
            settings.putAll(result.local.getSettings());
        }
    }
}
