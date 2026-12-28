package com.passwordmanager.ui;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** Dates du coffre (UTC) à l'heure de ce PC. */
final class SyncDates {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private SyncDates() {}

    static String local(String utc) {
        try {
            return FORMAT.format(Instant.parse(utc).atZone(ZoneId.systemDefault()));
        } catch (DateTimeParseException e) {
            return utc;
        }
    }
}
