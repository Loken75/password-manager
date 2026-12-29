package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.ConflictStrategy;
import com.passwordmanager.sync.DesktopSync;
import com.passwordmanager.sync.HostKeyException;
import com.passwordmanager.sync.KnownHosts;
import com.passwordmanager.sync.SyncConflict;
import com.passwordmanager.sync.SyncReport;
import com.passwordmanager.sync.SyncStatus;
import com.passwordmanager.ui.theme.AppFonts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.util.SecureWiper;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Synchro vue par l'utilisateur : l'état dans la barre de statut, et les fenêtres qui demandent
 * une réponse. Aucune ne s'ouvre d'elle-même : seulement après un clic sur l'état, ou au terme
 * d'une synchro lancée à la main.
 */
final class SyncController {
    private final LanguageManager lang = LanguageManager.getInstance();
    private final JFrame owner;
    private final DesktopSync sync;
    private final Runnable openSettings;
    private final JButton indicator = new JButton();
    /** Une réponse est en cours : un second clic n'en ouvre pas une autre. */
    private boolean busy;

    SyncController(JFrame owner, DesktopSync sync, Runnable openSettings) {
        this.owner = owner;
        this.sync = sync;
        this.openSettings = openSettings;
        indicator.setBorder(BorderFactory.createEmptyBorder(0, DesignTokens.SPACE_SM, 0, DesignTokens.SPACE_SM));
        indicator.setContentAreaFilled(false);
        indicator.setFocusPainted(false);
        indicator.setIconTextGap(DesignTokens.SPACE_SM);
        indicator.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        indicator.addActionListener(e -> respond(sync.getStatus(), true));
        show(sync.getStatus());
    }

    JComponent getIndicator() { return indicator; }

    void statusChanged(SyncStatus status) {
        show(status);
        // Pas par-dessus une fenêtre ouverte entre-temps : l'état reste cliquable.
        if (status.answersUser() && !isDialogOpen()) respond(status, false);
    }

    private void show(SyncStatus status) {
        SyncStatusView view = viewOf(status);
        indicator.setText(view.text);
        indicator.setToolTipText(view.tooltip);
        indicator.setForeground(DesignTokens.onSurfaceFaint());
        indicator.setIcon(new Dot(colorOf(view.tone)));
        indicator.getAccessibleContext().setAccessibleName(lang.getString("sync.indicator") + " : " + view.text);
    }

    private SyncStatusView viewOf(SyncStatus status) {
        return SyncStatusView.of(status, lang::getString, ZonedDateTime.now());
    }

    private static Color colorOf(SyncStatusView.Tone tone) {
        switch (tone) {
            case OK:      return DesignTokens.statusStrong();
            case BUSY:    return DesignTokens.accent();
            case WARNING: return DesignTokens.statusMedium();
            case ERROR:   return DesignTokens.statusWeak();
            default:      return DesignTokens.onSurfaceFaint();
        }
    }

    private boolean isDialogOpen() {
        for (Window window : Window.getWindows()) {
            if (window instanceof Dialog && window.isShowing() && ((Dialog) window).isModal()) return true;
        }
        return false;
    }

    /** @param clicked faux si c'est la fin d'une synchro : ne pas en relancer une */
    private void respond(SyncStatus status, boolean clicked) {
        if (busy || sync.isStopped()) return;
        SyncStatusView view = viewOf(status);
        switch (view.action) {
            case SETTINGS:
                if (clicked) openSettings.run();
                break;
            case SYNC:
                if (clicked) sync.syncNow();
                break;
            case REMOTE_PASSWORD:
                askRemotePassword(false);
                break;
            case CONFLICTS:
                openConflicts(false);
                break;
            case HOST_KEY:
                askHostKey(status.getLastReport(), clicked);
                break;
            case RECREATE_REMOTE:
                if (ask(view.detail, "sync.recreate", "sync.later") == 0) sync.recreateRemote();
                break;
            default:
                explain(status, view.detail);
        }
    }

    /** Une erreur n'empêche pas de prendre les décisions déjà en attente. */
    private void explain(SyncStatus status, String detail) {
        boolean password = status.getLastReport().isPasswordChangePending();
        boolean conflicts = status.getLastReport().getConflictCount() > 0;
        String decide = password ? "sync.enter_password" : "sync.resolve";
        int answer = password || conflicts
            ? ask(detail, "sync.retry", "sync.open_settings", "common.close", decide)
            : ask(detail, "sync.retry", "sync.open_settings", "common.close");
        if (answer == 0) sync.syncNow();
        if (answer == 1) openSettings.run();
        if (answer != 3) return;
        if (password) askRemotePassword(false);
        else openConflicts(false);
    }

    // ------------------------------------------------------------------
    // Conflits
    // ------------------------------------------------------------------

    private void openConflicts(boolean changedMeanwhile) {
        inBackground(() -> sync.getEngine().getConflicts(), conflicts -> {
            if (sync.isStopped()) {
                wipe(conflicts);
            } else if (conflicts.isEmpty()) {
                if (!changedMeanwhile) sync.syncNow();
            } else {
                askConflicts(conflicts, changedMeanwhile);
            }
        });
    }

    private static void wipe(List<SyncConflict> conflicts) {
        for (SyncConflict conflict : conflicts) conflict.wipe();
    }

    private void askConflicts(List<SyncConflict> conflicts, boolean changedMeanwhile) {
        busy = true;
        Map<SyncConflict, ConflictStrategy> choices;
        try {
            ConflictResolutionDialog dialog = new ConflictResolutionDialog(owner, conflicts, changedMeanwhile);
            dialog.setVisible(true);
            choices = dialog.getChoices();
        } finally {
            busy = false;
        }
        if (choices.isEmpty() || sync.isStopped()) {
            wipe(conflicts);
            return;
        }
        inBackground(() -> {
            try {
                return sync.getEngine().resolveAll(choices).isEmpty();
            } finally {
                wipe(conflicts);
            }
        }, allApplied -> {
            sync.decisionTaken();
            if (!allApplied) openConflicts(true);
        });
    }

    // ------------------------------------------------------------------
    // Mot de passe maître changé sur un autre appareil
    // ------------------------------------------------------------------

    private void askRemotePassword(boolean wrongBefore) {
        JPasswordField field = new JPasswordField(24);
        JPanel panel = new JPanel(new BorderLayout(0, DesignTokens.SPACE_SM));
        panel.add(new JLabel(wrapped(lang.getString("sync.password.message"))), BorderLayout.NORTH);
        panel.add(field, BorderLayout.CENTER);
        if (wrongBefore) {
            JLabel error = new JLabel(lang.getString("error.invalid_password"));
            error.setForeground(DesignTokens.statusWeak());
            panel.add(error, BorderLayout.SOUTH);
        }
        field.addAncestorListener(new FocusOnShow());
        int answer = showOptions(panel, "sync.password.confirm", "sync.password.keep", "sync.later");
        char[] password = field.getPassword();
        SecretText.clear(field);
        if (sync.isStopped() || (answer != 0 && answer != 1)) {
            SecureWiper.wipe(password);
        } else if (answer == 0) {
            inBackground(() -> {
                try {
                    return sync.getEngine().confirmRemotePassword(password);
                } finally {
                    SecureWiper.wipe(password);
                }
            }, accepted -> {
                if (accepted) {
                    settled();
                } else {
                    askRemotePassword(true);
                }
            });
        } else {
            SecureWiper.wipe(password);
            if (ask(lang.getString("sync.password.keep_warning"), "sync.password.keep", "common.cancel") != 0) return;
            inBackground(() -> {
                sync.getEngine().keepLocalPassword();
                return null;
            }, ignored -> settled());
        }
    }

    /** L'enveloppe choisie reste à envoyer ou à noter ; les conflits éventuels suivent. */
    private void settled() {
        sync.decisionTaken();
        SyncReport last = sync.getStatus().getLastReport();
        if (last != null && last.getConflictCount() > 0) openConflicts(false);
    }

    // ------------------------------------------------------------------
    // Identité du serveur
    // ------------------------------------------------------------------

    private void askHostKey(SyncReport report, boolean clicked) {
        if (report.getError() instanceof HostKeyException) {
            if (confirmHostKey(owner, (HostKeyException) report.getError())) sync.hostKeyTrusted();
        } else if (clicked) {
            // Blocage retrouvé au démarrage : il faut revoir le serveur pour connaître sa clé.
            sync.syncNow();
        } else {
            ask(lang.getString("sync.cause.host_key"), "common.close");
        }
    }

    /**
     * Montre l'empreinte d'un serveur inconnu et l'enregistre si l'utilisateur la confirme. Pour
     * une clé changée, alerte seulement.
     *
     * @return vrai si la clé vient d'être enregistrée
     */
    static boolean confirmHostKey(Component parent, HostKeyException hostKey) {
        LanguageManager lang = LanguageManager.getInstance();
        JTextArea fingerprint = new JTextArea(hostKey.getHostPattern() + "\n" + hostKey.getKeyType() + "\n"
            + hostKey.getFingerprint());
        fingerprint.setEditable(false);
        fingerprint.setFont(AppFonts.mono());
        JPanel panel = new JPanel(new BorderLayout(0, DesignTokens.SPACE_MD));
        panel.add(new JLabel(wrapped(lang.getString(
            hostKey.isChanged() ? "sync.hostkey.changed" : "sync.hostkey.unknown"))), BorderLayout.NORTH);
        panel.add(fingerprint, BorderLayout.CENTER);
        String title = lang.getString("sync.hostkey.title");
        if (hostKey.isChanged()) {
            JOptionPane.showMessageDialog(parent, panel, title, JOptionPane.ERROR_MESSAGE);
            return false;
        }
        Object[] options = {lang.getString("sync.hostkey.trust"), lang.getString("common.cancel")};
        // Annuler par défaut : la touche Entrée ne doit pas suffire à faire confiance.
        int answer = JOptionPane.showOptionDialog(parent, panel, title, JOptionPane.DEFAULT_OPTION,
            JOptionPane.WARNING_MESSAGE, null, options, options[1]);
        if (answer != 0) return false;
        try {
            KnownHosts.trust(hostKey);
            return true;
        } catch (IOException | IllegalArgumentException e) {
            JOptionPane.showMessageDialog(parent, lang.getString("sync.hostkey.failed"), title,
                JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    // ------------------------------------------------------------------

    /** Le moteur attend la synchro en cours : jamais sur l'EDT. La fenêtre reste utilisable. */
    private <T> void inBackground(BackgroundTask.Work<T> work, Consumer<T> onSuccess) {
        busy = true;
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return work.run();
            }

            @Override
            protected void done() {
                busy = false;
                try {
                    onSuccess.accept(get());
                } catch (ExecutionException e) {
                    // Verrouillé entre-temps : il n'y a plus rien à montrer.
                    if (!sync.isStopped()) ask(lang.getString("sync.cause.internal"), "common.close");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private int ask(String message, String... optionKeys) {
        return showOptions(new JLabel(wrapped(message)), optionKeys);
    }

    /** @return rang du bouton, ou -1 si la fenêtre est fermée */
    private int showOptions(JComponent content, String... optionKeys) {
        Object[] options = new Object[optionKeys.length];
        for (int i = 0; i < options.length; i++) options[i] = lang.getString(optionKeys[i]);
        busy = true;
        try {
            return JOptionPane.showOptionDialog(owner, content, lang.getString("settings.sync"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        } finally {
            busy = false;
        }
    }

    private static String wrapped(String text) {
        return "<html><body style='width:360px'>" + text + "</body></html>";
    }

    /** Place le curseur dans le champ plutôt que sur le premier bouton. */
    private static final class FocusOnShow implements javax.swing.event.AncestorListener {
        @Override public void ancestorAdded(javax.swing.event.AncestorEvent event) {
            SwingUtilities.invokeLater(() -> event.getComponent().requestFocusInWindow());
        }
        @Override public void ancestorRemoved(javax.swing.event.AncestorEvent event) {}
        @Override public void ancestorMoved(javax.swing.event.AncestorEvent event) {}
    }

    /** Pastille de couleur ; le texte à côté dit toujours la même chose. */
    private record Dot(Color color) implements Icon {
        private static final int SIZE = 9;

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillOval(x, y, SIZE, SIZE);
            g2.dispose();
        }

        @Override public int getIconWidth() { return SIZE; }
        @Override public int getIconHeight() { return SIZE; }
    }
}
