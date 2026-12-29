package com.passwordmanager.util;

import java.text.ParseException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;

/**
 * Centralized date/time utilities using java.time (thread-safe, no allocation per call).
 */
public class DateUtils {

    private static final DateTimeFormatter FORMATTER =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
            .withZone(ZoneOffset.UTC);

    public static String getCurrentTimestamp() {
        return FORMATTER.format(Instant.now());
    }

    /** Le plus récent de deux horodatages ISO-8601 ; {@code null} est le plus ancien. */
    public static String laterOf(String a, String b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.compareTo(b) >= 0 ? a : b;
    }

    /**
     * Horodatage d'une modification qui suit {@code previous} : l'heure courante, sans jamais
     * reculer si l'horloge de cet appareil est en retard sur celle du précédent. La synchro
     * s'appuie dessus pour distinguer une vraie modification d'un retour à une version ancienne.
     */
    public static String nextTimestamp(String previous) {
        return laterOf(getCurrentTimestamp(), previous);
    }

    /** Jour d'un horodatage à l'heure de cet appareil, comme à l'écran ; {@code null} s'il est illisible. */
    public static LocalDate localDay(String timestamp) {
        if (timestamp == null || timestamp.length() < 10) return null;
        try {
            return Instant.parse(timestamp).atZone(ZoneId.systemDefault()).toLocalDate();
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(timestamp.substring(0, 10));
            } catch (DateTimeParseException unreadable) {
                return null;
            }
        }
    }

    public static Date parseTimestamp(String timestamp) throws ParseException {
        try {
            Instant instant = Instant.from(FORMATTER.parse(timestamp));
            return Date.from(instant);
        } catch (DateTimeParseException e) {
            throw new ParseException(e.getMessage(), 0);
        }
    }
}
