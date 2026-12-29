package com.passwordmanager.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileSecurityUtilsTest {

    /**
     * Témoin : sous Windows, un fichier déposé dans un dossier protégé (coffre copié à la main) n'héritait
     * que des droits du système, et son propriétaire ne pouvait pas le lire.
     */
    @Test
    void theOwnerReadsAFileDroppedInAProtectedFolder(@TempDir Path tmp) throws Exception {
        Path folder = Files.createDirectory(tmp.resolve("coffres"));
        FileSecurityUtils.setOwnerOnlyPermissions(folder);
        Path file = Files.writeString(folder.resolve("vault_x.enc"), "contenu");
        assertEquals("contenu", Files.readString(file));
        Path sub = Files.createDirectory(folder.resolve("sous-dossier"));
        assertEquals("autre", Files.readString(Files.writeString(sub.resolve("f"), "autre")));
    }
}
