package com.passwordmanager.ui;

import org.junit.jupiter.api.Test;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Une copie s'efface d'elle-même, quel que soit l'écran d'où elle part. */
class SecureClipboardTest {
    private final Clipboard clipboard = new Clipboard("test");
    private final SecureClipboard secure = new SecureClipboard(() -> clipboard);

    private String content() throws Exception {
        return (String) clipboard.getData(DataFlavor.stringFlavor);
    }

    @Test
    void aCopyIsClearedAfterTheDelay() throws Exception {
        secure.setClearMillis(150);
        secure.copy("s3cret".toCharArray());
        assertEquals("s3cret", content());
        for (int i = 0; i < 100 && !content().isEmpty(); i++) Thread.sleep(50);
        assertEquals("", content());
    }

    @Test
    void theSecretIsWipedOnceReplaced() throws Exception {
        secure.copy("premier".toCharArray());
        Transferable first = clipboard.getContents(null);
        secure.copy("second".toCharArray());
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals("", first.getTransferData(DataFlavor.stringFlavor));
        assertEquals("second", content());
    }

    /** Témoin du défaut : des copies partaient par un autre chemin, sans effacement. */
    @Test
    void nothingElseWritesToTheSystemClipboard() throws Exception {
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            List<String> direct = files.filter(p -> p.toString().endsWith(".java"))
                .filter(p -> !p.endsWith("SecureClipboard.java"))
                .filter(p -> {
                    try {
                        return Files.readString(p).contains("getSystemClipboard");
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                })
                .map(p -> p.getFileName().toString()).collect(Collectors.toList());
            assertEquals(List.of(), direct);
        }
    }

    @Test
    void aPublicValueIsKeptEvenAfterASecret() throws Exception {
        secure.setClearMillis(100);
        secure.copy("s3cret".toCharArray());
        secure.copyKept("ssh-ed25519 AAAA");
        Thread.sleep(400);
        assertEquals("ssh-ed25519 AAAA", content());
    }
}
