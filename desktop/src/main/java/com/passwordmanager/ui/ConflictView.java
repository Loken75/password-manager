package com.passwordmanager.ui;

import com.passwordmanager.sync.ConflictStrategy;
import com.passwordmanager.sync.SyncConflict;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import com.passwordmanager.vault.VaultItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Un conflit, champ par champ, tel que l'écran le montre. Sans Swing. */
final class ConflictView {

    /** Un champ qui diffère. Un secret est en {@code char[]}, les autres valeurs en texte. */
    static final class Row {
        final String labelKey;
        final String local;
        final String remote;
        final char[] localSecret;
        final char[] remoteSecret;

        private Row(String labelKey, String local, String remote, char[] localSecret, char[] remoteSecret) {
            this.labelKey = labelKey;
            this.local = local;
            this.remote = remote;
            this.localSecret = localSecret;
            this.remoteSecret = remoteSecret;
        }

        boolean isSecret() { return localSecret != null || remoteSecret != null; }
    }

    private final SyncConflict conflict;
    private final List<Row> rows = new ArrayList<>();

    ConflictView(SyncConflict conflict) {
        this.conflict = conflict;
        VaultItem local = conflict.getLocal();
        VaultItem remote = conflict.getRemote();
        text("entry.title", local.getTitle(), remote.getTitle());
        switch (conflict.getType()) {
            case PASSWORD: {
                PasswordEntry a = (PasswordEntry) local;
                PasswordEntry b = (PasswordEntry) remote;
                text("entry.username", a.getUsername(), b.getUsername());
                text("entry.email", a.getEmail(), b.getEmail());
                secret("entry.password", a.getPassword(), b.getPassword());
                text("entry.url", a.getUrl(), b.getUrl());
                text("entry.category", a.getCategory(), b.getCategory());
                text("entry.tags", String.join(", ", a.getTags()), String.join(", ", b.getTags()));
                break;
            }
            case APP: {
                AppEntry a = (AppEntry) local;
                AppEntry b = (AppEntry) remote;
                text("entry.username", a.getUsername(), b.getUsername());
                secret("entry.pin", a.getPin(), b.getPin());
                break;
            }
            default: {
                SshKeyEntry a = (SshKeyEntry) local;
                SshKeyEntry b = (SshKeyEntry) remote;
                text("ssh.key_type", a.getKeyType(), b.getKeyType());
                text("ssh.fingerprint", a.getFingerprint(), b.getFingerprint());
                text("ssh.public_key", a.getPublicKey(), b.getPublicKey());
                secret("ssh.private_key", a.getPrivateKey(), b.getPrivateKey());
            }
        }
        text("entry.notes", local.getNotes(), remote.getNotes());
        text("entry.favorite", local.isFavorite() ? "★" : "", remote.isFavorite() ? "★" : "");
    }

    /** Titre connu : une version supprimée n'a plus le sien. */
    String title() {
        VaultItem alive = conflict.getLocal().isDeleted() ? conflict.getRemote() : conflict.getLocal();
        return alive.getTitle() == null ? "" : alive.getTitle();
    }

    String typeKey() {
        switch (conflict.getType()) {
            case PASSWORD: return "entry.password";
            case APP:      return "entry.pin";
            default:       return "ssh.private_key";
        }
    }

    boolean isLocalDeleted() { return conflict.getLocal().isDeleted(); }
    boolean isRemoteDeleted() { return conflict.getRemote().isDeleted(); }
    String localDate() { return dateOf(conflict.getLocal()); }
    String remoteDate() { return dateOf(conflict.getRemote()); }

    private static String dateOf(VaultItem item) {
        String date = item.isDeleted() && item.getDeletedAt() != null ? item.getDeletedAt() : item.getUpdatedAt();
        return date == null ? "" : date;
    }

    /** Champs qui diffèrent ; pour une suppression, ceux de la version restante. */
    List<Row> rows() { return rows; }

    /** Avec une suppression, « garder les deux » n'aurait pas de sens. */
    List<ConflictStrategy> choices() {
        return isLocalDeleted() || isRemoteDeleted()
            ? List.of(ConflictStrategy.KEEP_LOCAL, ConflictStrategy.KEEP_REMOTE)
            : List.of(ConflictStrategy.KEEP_LOCAL, ConflictStrategy.KEEP_REMOTE, ConflictStrategy.KEEP_BOTH);
    }

    String choiceKey(ConflictStrategy choice) {
        switch (choice) {
            case KEEP_LOCAL:  return isLocalDeleted() ? "sync.choice.delete" : "sync.choice.local";
            case KEEP_REMOTE: return isRemoteDeleted() ? "sync.choice.delete" : "sync.choice.remote";
            default:          return "sync.choice.both";
        }
    }

    private void text(String labelKey, String local, String remote) {
        String a = isLocalDeleted() || local == null ? "" : local;
        String b = isRemoteDeleted() || remote == null ? "" : remote;
        if (!Objects.equals(a, b)) rows.add(new Row(labelKey, a, b, null, null));
    }

    /** Prend possession des deux tableaux. */
    private void secret(String labelKey, char[] local, char[] remote) {
        char[] a = local == null ? new char[0] : local;
        char[] b = remote == null ? new char[0] : remote;
        if (Arrays.equals(a, b)) {
            SecureWiper.wipe(a);
            SecureWiper.wipe(b);
        } else {
            rows.add(new Row(labelKey, null, null, a, b));
        }
    }

    void wipe() {
        for (Row row : rows) {
            SecureWiper.wipe(row.localSecret);
            SecureWiper.wipe(row.remoteSecret);
        }
    }
}
