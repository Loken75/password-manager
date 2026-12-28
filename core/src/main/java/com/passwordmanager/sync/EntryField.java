package com.passwordmanager.sync;

/** Champs d'une entrée que l'utilisateur peut comparer. L'ordre d'affichage est celui de {@link EntryType#getFields()}. */
public enum EntryField {
    TITLE, USERNAME, EMAIL, PASSWORD, PIN, URL, CATEGORY, TAGS,
    KEY_TYPE, FINGERPRINT, PUBLIC_KEY, PRIVATE_KEY, NOTES, FAVORITE;

    /** Vrai pour ce qui se lit par {@link EntryType#copySecret} et ne s'affiche que sur demande. */
    public boolean isSecret() {
        return this == PASSWORD || this == PIN || this == PRIVATE_KEY;
    }
}
