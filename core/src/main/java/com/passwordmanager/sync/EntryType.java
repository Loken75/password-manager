package com.passwordmanager.sync;

import com.passwordmanager.util.DateUtils;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.Vault;
import com.passwordmanager.vault.VaultItem;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Les trois types d'entrées, avec ce que la fusion doit savoir faire de chacun. */
public enum EntryType {
    PASSWORD(EntryField.TITLE, EntryField.USERNAME, EntryField.EMAIL, EntryField.PASSWORD, EntryField.URL,
        EntryField.CATEGORY, EntryField.TAGS, EntryField.NOTES, EntryField.FAVORITE) {
        @Override List<? extends VaultItem> rawList(Vault vault) { return vault.getEntriesMutable(); }

        @Override VaultItem copyFields(VaultItem item) {
            PasswordEntry e = (PasswordEntry) item;
            char[] secret = e.getPassword();
            PasswordEntry copy = new PasswordEntry(e.getTitle(), e.getUsername(), e.getEmail(), secret,
                e.getUrl(), e.getNotes(), e.getCategory(), e.getTags());
            SecureWiper.wipe(secret);
            return copy;
        }

        @Override String ownText(VaultItem item, EntryField field) {
            PasswordEntry e = (PasswordEntry) item;
            switch (field) {
                case USERNAME: return e.getUsername();
                case EMAIL:    return e.getEmail();
                case URL:      return e.getUrl();
                case CATEGORY: return e.getCategory();
                case TAGS:     return String.join(", ", e.getTags());
                default:       throw new IllegalArgumentException(field.name());
            }
        }

        @Override public char[] copySecret(VaultItem item) { return ((PasswordEntry) item).getPassword(); }

        @Override void wipeSecret(VaultItem item) { ((PasswordEntry) item).setPassword(null); }
    },
    APP(EntryField.TITLE, EntryField.USERNAME, EntryField.PIN, EntryField.NOTES, EntryField.FAVORITE) {
        @Override List<? extends VaultItem> rawList(Vault vault) { return vault.getAppEntriesMutable(); }

        @Override VaultItem copyFields(VaultItem item) {
            AppEntry e = (AppEntry) item;
            char[] secret = e.getPin();
            AppEntry copy = new AppEntry(e.getTitle(), e.getUsername(), secret, e.getNotes());
            SecureWiper.wipe(secret);
            return copy;
        }

        @Override String ownText(VaultItem item, EntryField field) {
            if (field == EntryField.USERNAME) return ((AppEntry) item).getUsername();
            throw new IllegalArgumentException(field.name());
        }

        @Override public char[] copySecret(VaultItem item) { return ((AppEntry) item).getPin(); }

        @Override void wipeSecret(VaultItem item) { ((AppEntry) item).setPin(null); }
    },
    SSH_KEY(EntryField.TITLE, EntryField.KEY_TYPE, EntryField.FINGERPRINT, EntryField.PUBLIC_KEY,
        EntryField.PRIVATE_KEY, EntryField.NOTES, EntryField.FAVORITE) {
        @Override List<? extends VaultItem> rawList(Vault vault) { return vault.getSshKeyEntriesMutable(); }

        @Override VaultItem copyFields(VaultItem item) {
            SshKeyEntry e = (SshKeyEntry) item;
            char[] secret = e.getPrivateKey();
            SshKeyEntry copy = new SshKeyEntry(e.getTitle(), secret, e.getPublicKey(),
                e.getKeyType(), e.getFingerprint());
            SecureWiper.wipe(secret);
            copy.setNotes(e.getNotes());
            return copy;
        }

        @Override String ownText(VaultItem item, EntryField field) {
            SshKeyEntry e = (SshKeyEntry) item;
            switch (field) {
                case KEY_TYPE:    return e.getKeyType();
                case FINGERPRINT: return e.getFingerprint();
                case PUBLIC_KEY:  return e.getPublicKey();
                default:          throw new IllegalArgumentException(field.name());
            }
        }

        @Override public char[] copySecret(VaultItem item) { return ((SshKeyEntry) item).getPrivateKey(); }

        @Override void wipeSecret(VaultItem item) { ((SshKeyEntry) item).setPrivateKey(null); }
    };

    private final List<EntryField> fields;

    EntryType(EntryField... fields) {
        this.fields = List.of(fields);
    }

    public static EntryType of(VaultItem item) {
        if (item instanceof PasswordEntry) return PASSWORD;
        return item instanceof AppEntry ? APP : SSH_KEY;
    }

    /** Champs comparables, dans l'ordre d'affichage : ce qui fait « le même contenu » pour l'utilisateur. */
    public List<EntryField> getFields() { return fields; }

    /** Valeur d'un champ non secret, vide s'il n'est pas rempli ; un favori vaut « ★ ». */
    public String text(VaultItem item, EntryField field) {
        String value;
        switch (field) {
            case TITLE:    value = item.getTitle(); break;
            case NOTES:    value = item.getNotes(); break;
            case FAVORITE: value = item.isFavorite() ? "★" : ""; break;
            default:       value = ownText(item, field);
        }
        return value == null ? "" : value;
    }

    /** Copie du secret, à effacer par l'appelant, ou {@code null}. */
    public abstract char[] copySecret(VaultItem item);

    abstract String ownText(VaultItem item, EntryField field);
    abstract List<? extends VaultItem> rawList(Vault vault);
    abstract VaultItem copyFields(VaultItem item);
    /** Efface le secret seulement : l'écran peut encore tenir l'objet remplacé et lire son titre. */
    abstract void wipeSecret(VaultItem item);

    /** Liste modifiable du coffre pour ce type ; l'appelant n'y met que des entrées de ce type. */
    @SuppressWarnings("unchecked")
    List<VaultItem> list(Vault vault) {
        return (List<VaultItem>) rawList(vault);
    }

    VaultItem find(Vault vault, String id) {
        for (VaultItem item : list(vault)) {
            if (Objects.equals(item.getId(), id)) return item;
        }
        return null;
    }

    /** Remplace l'entrée de même identifiant, ou l'ajoute. */
    void put(Vault vault, VaultItem item) {
        List<VaultItem> items = list(vault);
        for (int i = 0; i < items.size(); i++) {
            if (Objects.equals(items.get(i).getId(), item.getId())) {
                VaultItem old = items.set(i, item);
                if (old != item) wipeSecret(old);
                return;
            }
        }
        items.add(item);
    }

    /** Nouvelle entrée au même contenu, sous un autre titre ; ni favori ni dates ne suivent. */
    public VaultItem duplicate(VaultItem item, String title) {
        VaultItem copy = copyFields(item);
        copy.setTitle(title);
        return copy;
    }

    /** Copie indépendante, dates et marque de suppression comprises. */
    VaultItem copy(VaultItem item) {
        VaultItem copy = copyFields(item);
        copy.setId(item.getId());
        copy.setFavorite(item.isFavorite());
        copy.setCreatedAt(item.getCreatedAt());
        copy.setUpdatedAt(item.getUpdatedAt());
        copy.setDeleted(item.isDeleted());
        copy.setDeletedAt(item.getDeletedAt());
        return copy;
    }

    /** Même contenu pour l'utilisateur : les dates ne comptent pas, deux suppressions se valent. */
    boolean sameContent(VaultItem a, VaultItem b) {
        if (a.isDeleted() || b.isDeleted()) return a.isDeleted() && b.isDeleted();
        for (EntryField field : fields) {
            if (!sameField(a, b, field)) return false;
        }
        return true;
    }

    boolean sameField(VaultItem a, VaultItem b, EntryField field) {
        if (field.isSecret()) return sameSecret(copySecret(a), copySecret(b));
        // Comparées en liste : une étiquette peut contenir une virgule.
        if (field == EntryField.TAGS) return ((PasswordEntry) a).getTags().equals(((PasswordEntry) b).getTags());
        return text(a, field).equals(text(b, field));
    }

    boolean identical(VaultItem a, VaultItem b) {
        return sameContent(a, b) && Objects.equals(stamp(a), stamp(b));
    }

    /** Date de la dernière action sur l'entrée, suppression comprise. */
    static String stamp(VaultItem item) {
        return DateUtils.laterOf(item.getUpdatedAt(), item.getDeletedAt());
    }

    /** Vrai si {@code item} porte une date antérieure à {@code reference}. */
    static boolean isOlder(VaultItem item, VaultItem reference) {
        String a = stamp(item);
        String b = stamp(reference);
        return b != null && (a == null || a.compareTo(b) < 0);
    }

    private static boolean sameSecret(char[] a, char[] b) {
        try {
            return Arrays.equals(a == null ? new char[0] : a, b == null ? new char[0] : b);
        } finally {
            SecureWiper.wipe(a);
            SecureWiper.wipe(b);
        }
    }
}
