package com.passwordmanager.ui;

import com.passwordmanager.sync.ConflictStrategy;
import com.passwordmanager.sync.EntryField;
import com.passwordmanager.sync.SyncConflict;
import com.passwordmanager.util.SecureWiper;
import com.passwordmanager.vault.VaultItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
        for (EntryField field : conflict.getDifferingFields()) {
            rows.add(field.isSecret()
                ? new Row(labelKey(field), null, null, secret(conflict.getLocal()), secret(conflict.getRemote()))
                : new Row(labelKey(field), text(conflict.getLocal(), field), text(conflict.getRemote(), field),
                    null, null));
        }
    }

    private static String labelKey(EntryField field) {
        switch (field) {
            case KEY_TYPE:
            case FINGERPRINT:
            case PUBLIC_KEY:
            case PRIVATE_KEY: return "ssh." + field.name().toLowerCase(Locale.ROOT);
            default:          return "entry." + field.name().toLowerCase(Locale.ROOT);
        }
    }

    /** Une version supprimée n'a plus de contenu, même si son titre traîne encore. */
    private String text(VaultItem item, EntryField field) {
        return item.isDeleted() ? "" : conflict.getType().text(item, field);
    }

    private char[] secret(VaultItem item) {
        char[] secret = conflict.getType().copySecret(item);
        return secret == null ? new char[0] : secret;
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

    void wipe() {
        for (Row row : rows) {
            SecureWiper.wipe(row.localSecret);
            SecureWiper.wipe(row.remoteSecret);
        }
    }
}
