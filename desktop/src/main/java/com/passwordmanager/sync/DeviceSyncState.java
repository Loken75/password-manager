package com.passwordmanager.sync;

import com.passwordmanager.util.FileSecurityUtils;
import com.passwordmanager.vault.store.FileVaultStore;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Emplacement de l'état de synchro de ce PC : {@code ~/.password-manager/sync}, sous le profil de
 * l'utilisateur. Jamais dans le dossier de travail, qui peut être partagé entre appareils.
 */
public final class DeviceSyncState {
    private static final Logger LOGGER = Logger.getLogger(DeviceSyncState.class.getName());

    private DeviceSyncState() {}

    static Path directory() {
        return Path.of(System.getProperty("user.home"), ".password-manager", "sync");
    }

    /**
     * État de cet utilisateur dans ce dossier de travail. Un dossier impossible à créer n'empêche
     * pas d'ouvrir le coffre : c'est la synchro qui signalera l'erreur.
     */
    public static SyncStateStore open(String username, String workspace) {
        Path directory = directory();
        try {
            Files.createDirectories(directory);
            FileSecurityUtils.setOwnerOnlyPermissions(directory);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Cannot create sync state folder", e);
        }
        return new SyncStateStore(new FileVaultStore(directory.toString()), username, canonical(workspace));
    }

    /** Un même dossier, écrit de plusieurs façons, doit garder le même état. */
    static String canonical(String workspace) {
        try {
            return new File(workspace).getCanonicalPath();
        } catch (IOException e) {
            return new File(workspace).getAbsolutePath();
        }
    }
}
