package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** Dates du coffre (UTC) à l'heure de ce PC. */
final class SyncDates {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private SyncDates() {}

    /** Jour seul, dans l'ordre habituel de la langue de l'appli. */
    static String day(String utc) {
        DateTimeFormatter format = DateTimeFormatter.ofPattern(LanguageManager.getInstance().getString("date.day"));
        try {
            return format.format(Instant.parse(utc).atZone(ZoneId.systemDefault()));
        } catch (DateTimeParseException | NullPointerException e) {
            return utc == null ? "" : utc;
        }
    }

    static String local(String utc) {
        try {
            return FORMAT.format(Instant.parse(utc).atZone(ZoneId.systemDefault()));
        } catch (DateTimeParseException e) {
            return utc;
        }
    }
}
