package com.passwordmanager.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Tout texte existe dans les deux langues, et aucune clé ne s'affiche telle quelle. */
class MessagesTest {
    private static final Pattern KEY = Pattern.compile("\"([a-z]+(?:\\.[a-zA-Z0-9_]+)+)\"");

    private static Properties messages(String language) throws IOException {
        Properties messages = new Properties();
        try (Reader in = new InputStreamReader(
            MessagesTest.class.getResourceAsStream("/i18n/messages_" + language + ".properties"), StandardCharsets.UTF_8)) {
            messages.load(in);
        }
        return messages;
    }

    @Test
    void bothLanguagesHaveTheSameNonEmptyTexts() throws IOException {
        Properties french = messages("fr");
        Properties english = messages("en");
        assertEquals(new TreeSet<>(french.stringPropertyNames()), new TreeSet<>(english.stringPropertyNames()));
        for (String key : french.stringPropertyNames()) {
            assertFalse(french.getProperty(key).isBlank(), key);
            assertFalse(english.getProperty(key).isBlank(), key);
        }
    }

    /** Témoin du défaut : le bouton « common.close » des messages de synchro n'avait pas de texte. */
    @Test
    void everyKeyWrittenInTheScreensExists() throws IOException {
        Properties french = messages("fr");
        List<String> families = french.stringPropertyNames().stream()
            .map(key -> key.substring(0, key.indexOf('.'))).distinct().collect(Collectors.toList());
        TreeSet<String> missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java/com/passwordmanager/ui"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).collect(Collectors.toList())) {
                Matcher keys = KEY.matcher(Files.readString(file));
                while (keys.find()) {
                    String key = keys.group(1);
                    if (families.contains(key.substring(0, key.indexOf('.'))) && !french.containsKey(key)
                        && System.getProperty(key) == null && !key.equals("app.home")) missing.add(key);
                }
            }
        }
        assertEquals(new TreeSet<String>(), missing);
    }
}
