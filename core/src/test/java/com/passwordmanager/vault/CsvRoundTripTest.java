package com.passwordmanager.vault;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Un coffre exporté en CSV puis réimporté doit retrouver les mêmes valeurs, au caractère près. */
class CsvRoundTripTest {
    private final Gson gson = new GsonBuilder()
        .registerTypeHierarchyAdapter(char[].class, new VaultManager.CharArrayAdapter())
        .create();

    @ParameterizedTest
    @ValueSource(strings = {"=abc123", "+Passw0rd", "-Xy!9", "@home42", "\ttab", "\rretour",
        "'=abc", "''-abc", "'simple", "'", "a\rb", "a\nb", "a\"b", "a,b;c", "-\"a\",\nb"})
    void everyFieldComesBackUnchanged(String value) {
        Vault source = new Vault("source");
        source.addEntry(new PasswordEntry(value, value, value, value.toCharArray(), value, value, value,
            List.of("'=un", "deux")));
        source.addAppEntry(new AppEntry(value, value, value.toCharArray(), value));

        Vault target = new Vault("target");
        String csv = new String(new VaultExporter(gson).exportAsCsv(source));
        assertEquals(2, importer().importFromCsv(target, csv));

        PasswordEntry entry = target.getEntries().get(0);
        assertEquals(value, new String(entry.getPassword()));
        assertEquals(value, entry.getTitle());
        assertEquals(value, entry.getUsername());
        assertEquals(value, entry.getEmail());
        assertEquals(value, entry.getUrl());
        assertEquals(value, entry.getNotes());
        assertEquals(value, entry.getCategory());
        assertEquals(List.of("'=un", "deux"), entry.getTags());
        AppEntry app = target.getAppEntries().get(0);
        assertEquals(value, new String(app.getPin()));
        assertEquals(value, app.getTitle());
    }

    /** L'apostrophe n'est une protection que dans nos propres exports. */
    @Test
    void aFileFromAnotherToolIsNotAltered() {
        Vault target = new Vault("target");
        importer().importFromCsv(target, "name,username,password\nSite,moi,'=abc\n");
        assertEquals("'=abc", new String(target.getEntries().get(0).getPassword()));
    }

    /** Un tableur en français réenregistre le fichier avec des points-virgules. */
    @Test
    void ourExportSavedAgainWithSemicolonsIsStillRecognised() {
        Vault target = new Vault("target");
        importer().importFromCsv(target,
            "type;title;username;email;password;url;notes;category;tags;favorite;pin\nPASSWORD;Site;moi;;'=abc;;;;;false;\n");
        assertEquals("=abc", new String(target.getEntries().get(0).getPassword()));
    }

    private VaultImporter importer() {
        return new VaultImporter(gson);
    }
}
