package com.passwordmanager.ui;

import com.passwordmanager.sync.SyncCause;
import com.passwordmanager.sync.SyncReport;
import com.passwordmanager.sync.SyncState;
import com.passwordmanager.sync.SyncStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.UnaryOperator;

/** Ce que la barre de statut montre d'un état de synchro, et ce qu'un clic doit faire. Sans Swing. */
final class SyncStatusView {

    enum Tone { NEUTRAL, OK, BUSY, WARNING, ERROR }

    /** Réponse à un clic, ou à la fin d'une synchro que l'utilisateur a lancée. */
    enum Action {
        /** Rien n'attend l'utilisateur : un clic lance une synchro. */
        SYNC,
        /** Aucun serveur : un clic mène aux réglages. */
        SETTINGS,
        REMOTE_PASSWORD,
        CONFLICTS,
        HOST_KEY,
        RECREATE_REMOTE,
        /** Erreur à expliquer, avec un nouvel essai proposé. */
        EXPLAIN
    }

    final String text;
    /** Cause en clair, ou {@code null} s'il n'y a rien à expliquer. */
    final String detail;
    final String tooltip;
    final Tone tone;
    final Action action;

    private SyncStatusView(String text, String detail, String tooltip, Tone tone, Action action) {
        this.text = text;
        this.detail = detail;
        this.tooltip = tooltip;
        this.tone = tone;
        this.action = action;
    }

    /**
     * @param messages traduit une clé
     * @param now      heure courante, pour n'afficher la date que si elle n'est pas du jour
     */
    static SyncStatusView of(SyncStatus status, UnaryOperator<String> messages, ZonedDateTime now) {
        SyncState state = status.getState();
        if (state == SyncState.DISABLED) {
            return new SyncStatusView(messages.apply("sync.state.disabled"), null,
                html(messages.apply("sync.hint.settings")), Tone.NEUTRAL, Action.SETTINGS);
        }
        SyncReport report = status.getLastReport();
        boolean passwordPending = report != null && report.isPasswordChangePending();
        Action action = report == null ? Action.SYNC : actionFor(report);

        String text = messages.apply("sync.state." + state.name().toLowerCase(Locale.ROOT));
        Tone tone = toneOf(state);
        int conflicts = report == null ? 0 : report.getConflictCount();
        if (state == SyncState.CONFLICTS) {
            text = conflictText(conflicts, messages);
        } else if (conflicts > 0 && state != SyncState.RUNNING) {
            text += " · " + conflictText(conflicts, messages);
            if (tone != Tone.ERROR) tone = Tone.WARNING;
        } else if (state == SyncState.UP_TO_DATE && passwordPending) {
            text = messages.apply("sync.state.password");
            tone = Tone.WARNING;
        }

        String detail = report == null ? null : detailOf(report, messages);
        long last = status.getLastSuccessMillis();
        String lastLine = last == 0 ? messages.apply("sync.last_none")
            : messages.apply("sync.last").replace("{0}", format(last, now));
        String hint = messages.apply(action == Action.SYNC ? "sync.hint.sync" : "sync.hint.act");
        return new SyncStatusView(text, detail,
            detail == null ? html(lastLine, hint) : html(detail, lastLine, hint), tone, action);
    }

    private static String conflictText(int count, UnaryOperator<String> messages) {
        return count == 1 ? messages.apply("sync.state.conflict_one")
            : messages.apply("sync.state.conflicts").replace("{0}", String.valueOf(count));
    }

    private static Tone toneOf(SyncState state) {
        switch (state) {
            case UP_TO_DATE: return Tone.OK;
            case RUNNING:
            case PENDING:    return Tone.BUSY;
            case CONFLICTS:  return Tone.WARNING;
            case OFFLINE:    return Tone.NEUTRAL;
            default:         return Tone.ERROR;
        }
    }

    private static Action actionFor(SyncReport report) {
        // Une erreur d'abord, sinon une décision en attente cacherait sa cause.
        switch (report.getState()) {
            case ERROR:
                return report.getCause() == SyncCause.HOST_KEY ? Action.HOST_KEY : Action.EXPLAIN;
            case REMOTE_SUSPECT:
                return report.getCause() == SyncCause.REMOTE_VAULT_MISSING ? Action.RECREATE_REMOTE : Action.EXPLAIN;
            case KEY_MISMATCH:
                return Action.EXPLAIN;
            default:
                if (report.isPasswordChangePending()) return Action.REMOTE_PASSWORD;
                return report.getConflictCount() > 0 ? Action.CONFLICTS : Action.SYNC;
        }
    }

    /** Explication du dernier résultat, ou {@code null} si tout va bien. */
    static String detailOf(SyncReport report, UnaryOperator<String> messages) {
        String detail = null;
        if (report.getState() == SyncState.KEY_MISMATCH) {
            detail = messages.apply("sync.cause.key_mismatch");
        } else if (report.getState() == SyncState.CONFLICTS) {
            detail = messages.apply("sync.cause.conflicts");
        } else if (report.getCause() != SyncCause.NONE && report.getCause() != SyncCause.CANCELLED) {
            detail = messages.apply("sync.cause." + report.getCause().name().toLowerCase(Locale.ROOT));
        }
        if (!report.isPasswordChangePending()) return detail;
        String password = messages.apply("sync.cause.password_changed");
        return detail == null ? password : password + " " + detail;
    }

    private static String format(long millis, ZonedDateTime now) {
        ZoneId zone = now.getZone();
        ZonedDateTime time = Instant.ofEpochMilli(millis).atZone(zone);
        LocalDate today = now.toLocalDate();
        return time.format(DateTimeFormatter.ofPattern(
            time.toLocalDate().equals(today) ? "HH:mm" : "yyyy-MM-dd HH:mm"));
    }

    private static String html(String... lines) {
        return "<html><body style='width:280px'>" + String.join("<br>", lines) + "</body></html>";
    }
}
