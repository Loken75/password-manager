package com.passwordmanager.security;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultQuery;
import com.passwordmanager.vault.VaultService;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Ce que l'audit trouve dans le coffre, sans rien envoyer sur le réseau. Même calcul sur PC et Android. */
public final class AuditReport {
    private static final int DEFAULT_EXPIRY_DAYS = 180;
    private static final int RECENT_DAYS = 30;

    public final List<PasswordEntry> all;
    /** Faibles ou moyens. */
    public final List<PasswordEntry> weak = new ArrayList<>();
    public final List<PasswordEntry> strong = new ArrayList<>();
    public final List<PasswordEntry> reused = new ArrayList<>();
    public final List<PasswordEntry> old;
    public final int expiryDays;
    /** Sur 100. */
    public final int score;
    /** Entrées à corriger ; une entrée faible et réutilisée ne compte qu'une fois. */
    public final int toFix;
    public final int uniquePercent;
    public final int categories;
    public final int favorites;
    public final int withoutUrl;
    public final int withoutEmail;
    public final int recentlyAdded;
    public final int recentlyModified;
    /** Âge du mot de passe modifié il y a le plus longtemps, ou -1. */
    public final long oldestDays;

    public AuditReport(Vault vault, VaultService service, LocalDate today) {
        all = service.getPasswordService().getActiveList();
        int points = 0;
        int rated = 0;
        for (PasswordEntry entry : all) {
            Strength strength = VaultQuery.strengthOf(entry);
            if (strength == null) continue;
            rated++;
            (strength == Strength.WEAK || strength == Strength.MEDIUM ? weak : strong).add(entry);
            points += strength == Strength.WEAK ? 25 : strength == Strength.MEDIUM ? 55 : strength == Strength.STRONG ? 85 : 100;
        }
        score = rated == 0 ? 100 : Math.round(points / (float) rated);
        service.findDuplicatePasswords().values().forEach(reused::addAll);
        Object expiry = vault.getSettings().get("password_expiry_days");
        expiryDays = expiry instanceof Number ? ((Number) expiry).intValue() : DEFAULT_EXPIRY_DAYS;
        old = service.findOldPasswords(expiryDays);

        Set<PasswordEntry> distinct = new HashSet<>(weak);
        distinct.addAll(reused);
        distinct.addAll(old);
        toFix = distinct.size();
        uniquePercent = all.isEmpty() ? 100 : Math.round((all.size() - reused.size()) * 100f / all.size());

        categories = (int) all.stream().map(PasswordEntry::getCategory).filter(c -> !isBlank(c)).distinct().count();
        favorites = (int) all.stream().filter(PasswordEntry::isFavorite).count();
        withoutUrl = (int) all.stream().filter(e -> isBlank(e.getUrl())).count();
        withoutEmail = (int) all.stream().filter(e -> isBlank(e.getEmail())).count();
        recentlyAdded = (int) all.stream().filter(e -> age(e.getCreatedAt(), today) < RECENT_DAYS).count();
        recentlyModified = (int) all.stream().filter(e -> age(e.getUpdatedAt(), today) < RECENT_DAYS).count();
        oldestDays = all.stream().mapToLong(e -> age(e.getUpdatedAt(), today)).filter(d -> d != Long.MAX_VALUE).max().orElse(-1);
    }

    /** En jours ; {@link Long#MAX_VALUE} si la date est illisible. */
    private static long age(String timestamp, LocalDate today) {
        if (timestamp == null || timestamp.length() < 10) return Long.MAX_VALUE;
        try {
            return ChronoUnit.DAYS.between(LocalDate.parse(timestamp.substring(0, 10)), today);
        } catch (DateTimeParseException e) {
            return Long.MAX_VALUE;
        }
    }

    private static boolean isBlank(String text) { return text == null || text.isBlank(); }
}
