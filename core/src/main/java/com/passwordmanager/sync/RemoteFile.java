package com.passwordmanager.sync;

/** Un élément d'un dossier distant. La date est celle de l'horloge du serveur. */
public final class RemoteFile {
    private final String name;
    private final long modifiedMillis;

    public RemoteFile(String name, long modifiedMillis) {
        this.name = name;
        this.modifiedMillis = modifiedMillis;
    }

    public String getName() { return name; }
    public long getModifiedMillis() { return modifiedMillis; }
}
