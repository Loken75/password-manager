package com.passwordmanager.config;

/** Présentation des entrées sur PC : liste avec détail à droite, ou tableau avec aperçu en bas. */
public enum EntryDisplay {
    LIST("list"),
    TABLE("table");

    private final String value;

    EntryDisplay(String value) { this.value = value; }

    public String getValue() { return value; }

    /** Une valeur absente ou inconnue vaut {@link #LIST}. */
    public static EntryDisplay fromValue(String value) {
        return TABLE.value.equals(value) ? TABLE : LIST;
    }
}
