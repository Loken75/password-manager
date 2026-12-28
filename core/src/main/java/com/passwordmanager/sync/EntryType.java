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
    PASSWORD {
        @Override List<? extends VaultItem> rawList(Vault vault) { return vault.getEntriesMutable(); }

        @Override VaultItem copyFields(VaultItem item) {
            PasswordEntry e = (PasswordEntry) item;
            char[] secret = e.getPassword();
            PasswordEntry copy = new PasswordEntry(e.getTitle(), e.getUsername(), e.getEmail(), secret,
                e.getUrl(), e.getNotes(), e.getCategory(), e.getTags());
            SecureWiper.wipe(secret);
            return copy;
        }

        @Override boolean sameFields(VaultItem left, VaultItem right) {
            PasswordEntry a = (PasswordEntry) left;
            PasswordEntry b = (PasswordEntry) right;
            return sameText(a.getUsername(), b.getUsername()) && sameText(a.getEmail(), b.getEmail())
                && sameText(a.getUrl(), b.getUrl()) && sameText(a.getCategory(), b.getCategory())
                && a.getTags().equals(b.getTags()) && sameSecret(a.getPassword(), b.getPassword());
        }

        @Override void wipeSecret(VaultItem item) { ((PasswordEntry) item).setPassword(null); }
    },
    APP {
        @Override List<? extends VaultItem> rawList(Vault vault) { return vault.getAppEntriesMutable(); }

        @Override VaultItem copyFields(VaultItem item) {
            AppEntry e = (AppEntry) item;
            char[] secret = e.getPin();
            AppEntry copy = new AppEntry(e.getTitle(), e.getUsername(), secret, e.getNotes());
            SecureWiper.wipe(secret);
            return copy;
        }

        @Override boolean sameFields(VaultItem left, VaultItem right) {
            AppEntry a = (AppEntry) left;
            AppEntry b = (AppEntry) right;
            return sameText(a.getUsername(), b.getUsername()) && sameSecret(a.getPin(), b.getPin());
        }

        @Override void wipeSecret(VaultItem item) { ((AppEntry) item).setPin(null); }
    },
    SSH_KEY {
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

        @Override boolean sameFields(VaultItem left, VaultItem right) {
            SshKeyEntry a = (SshKeyEntry) left;
            SshKeyEntry b = (SshKeyEntry) right;
            return sameText(a.getPublicKey(), b.getPublicKey()) && sameText(a.getKeyType(), b.getKeyType())
                && sameText(a.getFingerprint(), b.getFingerprint())
                && sameSecret(a.getPrivateKey(), b.getPrivateKey());
        }

        @Override void wipeSecret(VaultItem item) { ((SshKeyEntry) item).setPrivateKey(null); }
    };

    abstract List<? extends VaultItem> rawList(Vault vault);
    abstract VaultItem copyFields(VaultItem item);
    abstract boolean sameFields(VaultItem left, VaultItem right);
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
        return sameText(a.getTitle(), b.getTitle()) && sameText(a.getNotes(), b.getNotes())
            && a.isFavorite() == b.isFavorite() && sameFields(a, b);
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

    private static boolean sameText(String a, String b) {
        return (a == null ? "" : a).equals(b == null ? "" : b);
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
