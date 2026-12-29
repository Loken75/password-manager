package com.passwordmanager.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.security.AuditReport;
import com.passwordmanager.security.HibpChecker;
import com.passwordmanager.ui.components.Avatar;
import com.passwordmanager.ui.components.CappedColumn;
import com.passwordmanager.ui.components.LineIcon;
import com.passwordmanager.ui.components.RowGroup;
import com.passwordmanager.ui.components.Texts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.VaultQuery;
import com.passwordmanager.vault.VaultService;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Audit : ce qu'il faut corriger d'abord, puis quelques chiffres. Un mot de passe signalé s'ouvre d'un clic. */
final class AuditPage extends JPanel {
    private static final int WIDTH = 680;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final VaultService service;
    private final Favicons favicons;
    private final Consumer<String> open;
    private final CappedColumn column = new CappedColumn(WIDTH, DesignTokens.SPACE_XL);
    /** Groupes dépliés, gardés quand l'audit est refait. */
    private final Set<String> unfolded = new HashSet<>(Set.of("audit.weak_passwords"));
    /** Gardé quand l'audit est refait : la vérification est lente, et peut être en cours. */
    private final BreachCheck breachCheck = new BreachCheck();

    /** @param open montre dans le coffre l'entrée de cet identifiant */
    AuditPage(VaultService service, Favicons favicons, Consumer<String> open) {
        super(new BorderLayout());
        this.service = service;
        this.favicons = favicons;
        this.open = open;
        add(column.scrolling(), BorderLayout.CENTER);
    }

    /** Refait l'audit : les chiffres suivent le coffre. */
    void refresh() {
        AuditReport report = new AuditReport(service.getVault(), service, LocalDate.now());
        column.clear();
        column.row(Texts.heading(report.toFix == 0 ? lang.getString("audit.nothing_to_fix")
            : report.toFix == 1 ? lang.getString("audit.one_to_fix")
            : lang.getString("audit.many_to_fix").replace("{0}", String.valueOf(report.toFix)), 20f));
        column.gap(DesignTokens.SPACE_XS);
        column.row(Texts.help(lang.getString("audit.examined").replace("{0}", String.valueOf(report.all.size()))));
        column.gap(DesignTokens.SPACE_LG);
        column.row(foldable("audit.weak_passwords", lang.getString("audit.weak_passwords"), report.weak));
        column.gap(DesignTokens.SPACE_SM);
        column.row(foldable("audit.duplicate_passwords", lang.getString("audit.duplicate_passwords"), report.reused));
        column.gap(DesignTokens.SPACE_SM);
        column.row(foldable("audit.old_passwords", lang.getString("audit.old_passwords")
            .replace("{0}", String.valueOf(report.expiryDays)), report.old));
        column.gap(DesignTokens.SPACE_SM);
        breachCheck.show(report.all);
        column.row(breachCheck);
        column.gap(DesignTokens.SPACE_SM);
        column.row(foldable("audit.strong_passwords", lang.getString("audit.strong_passwords"), report.strong));
        column.gap(DesignTokens.SPACE_XL);
        column.row(Texts.heading(lang.getString("audit.figures"), 15f)).gap(DesignTokens.SPACE_SM);
        column.row(figures(report));
        column.revalidate();
        column.repaint();
    }

    private JComponent figures(AuditReport report) {
        RowGroup group = new RowGroup(2);
        figure(group, "audit.stat_score", Math.round(report.score / 5f) + "/20", scoreColor(report.score));
        figure(group, "audit.stat_unique", report.uniquePercent + " %", scoreColor(report.uniquePercent));
        figure(group, "audit.stat_categories", String.valueOf(report.categories), null);
        figure(group, "audit.stat_favorites", String.valueOf(report.favorites), null);
        figure(group, "audit.stat_no_url", String.valueOf(report.withoutUrl), null);
        figure(group, "audit.stat_no_email", String.valueOf(report.withoutEmail), null);
        figure(group, "audit.stat_added", String.valueOf(report.recentlyAdded), null);
        figure(group, "audit.stat_modified", String.valueOf(report.recentlyModified), null);
        figure(group, "audit.stat_oldest", ageLabel(report.oldestDays), null);
        return group;
    }

    private void figure(RowGroup group, String key, String value, Color color) {
        JPanel row = new JPanel(new BorderLayout(DesignTokens.SPACE_SM, 0));
        row.setOpaque(false);
        row.add(Texts.plain(lang.getString(key)), BorderLayout.CENTER);
        JLabel number = Texts.plain(value);
        number.setFont(number.getFont().deriveFont(Font.BOLD));
        if (color != null) number.setForeground(color);
        row.add(number, BorderLayout.EAST);
        group.row(row);
    }

    private static Color scoreColor(int score) {
        return score >= 80 ? DesignTokens.statusStrong() : score >= 50 ? DesignTokens.statusMedium() : DesignTokens.statusWeak();
    }

    private String ageLabel(long days) {
        if (days < 0) return lang.getString("audit.age_none");
        if (days < 60) return lang.getString("audit.age_days").replace("{0}", String.valueOf(days));
        if (days < 730) return lang.getString("audit.age_months").replace("{0}", String.valueOf(days / 30));
        return lang.getString("audit.age_years").replace("{0}", String.valueOf(days / 365));
    }

    // ------------------------------------------------------------------
    // Groupes d'entrées
    // ------------------------------------------------------------------

    private JComponent foldable(String id, String title, List<PasswordEntry> entries) {
        RowGroup group = new RowGroup();
        JButton header = new JButton(entries.size() + "  " + title);
        header.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
        header.setFont(header.getFont().deriveFont(Font.BOLD));
        header.setHorizontalAlignment(JButton.LEFT);
        header.setIconTextGap(DesignTokens.SPACE_SM);
        header.setBackground(DesignTokens.surface());
        header.setMargin(new Insets(4, 6, 4, 6));
        JPanel body = new JPanel(new java.awt.GridLayout(0, 1, 0, 0));
        body.setOpaque(false);
        // Les lignes d'un groupe replié ne sont construites qu'à sa première ouverture.
        Runnable fill = () -> {
            if (body.getComponentCount() == 0) for (PasswordEntry entry : entries) body.add(entryRow(entry));
        };
        boolean folded = !unfolded.contains(id) || entries.isEmpty();
        if (!folded) fill.run();
        JPanel content = new JPanel(new BorderLayout(0, DesignTokens.SPACE_XS));
        content.setOpaque(false);
        content.add(header, BorderLayout.NORTH);
        content.add(body, BorderLayout.CENTER);
        fold(header, body, folded);
        header.setEnabled(!entries.isEmpty());
        header.addActionListener(e -> {
            boolean fold = body.isVisible();
            if (fold) unfolded.remove(id); else unfolded.add(id);
            if (!fold) fill.run();
            fold(header, body, fold);
            column.revalidate();
        });
        return group.row(content);
    }

    private static void fold(JButton header, JComponent body, boolean folded) {
        body.setVisible(!folded);
        header.setIcon(new LineIcon(folded ? LineIcon.Glyph.CHEVRON_RIGHT : LineIcon.Glyph.CHEVRON_DOWN, 16));
    }

    private JComponent entryRow(PasswordEntry entry) {
        JPanel names = new JPanel(new BorderLayout());
        names.setOpaque(false);
        names.add(Texts.plain(entry.getTitle()), BorderLayout.CENTER);
        names.add(Texts.caption(Labels.of(VaultQuery.strengthOf(entry)) + " · "
            + lang.getString("audit.modified_on").replace("{0}", SyncDates.day(entry.getUpdatedAt()))), BorderLayout.SOUTH);
        JButton fix = new JButton(lang.getString("audit.open"));
        fix.getAccessibleContext().setAccessibleName(lang.getString("audit.open") + " : " + entry.getTitle());
        fix.addActionListener(e -> open.accept(entry.getId()));
        JPanel holder = new JPanel(new java.awt.GridBagLayout());
        holder.setOpaque(false);
        holder.add(fix);
        JPanel row = new JPanel(new BorderLayout(DesignTokens.SPACE_MD, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_XS, DesignTokens.SPACE_SM, DesignTokens.SPACE_XS, 0));
        row.add(new Avatar(32).set(entry.getTitle(), favicons.of(entry)), BorderLayout.WEST);
        row.add(names, BorderLayout.CENTER);
        row.add(holder, BorderLayout.EAST);
        return row;
    }

    // ------------------------------------------------------------------
    // Fuites connues
    // ------------------------------------------------------------------

    /** @param incomplete une réponse manque, par exemple hors ligne : ne pas annoncer « aucune fuite » */
    static String breachResultKey(int breached, boolean incomplete) {
        return breached > 0 ? "audit.breach_count" : incomplete ? "audit.breach_error" : "audit.no_breach";
    }

    /** Seule partie qui va sur le réseau, et seulement à la demande. */
    private final class BreachCheck extends RowGroup {
        private final JTextArea status = Texts.help(lang.getString("audit.breach_hint"));
        private final JProgressBar progress = new JProgressBar();
        private final JPanel found = new JPanel(new java.awt.GridLayout(0, 1));
        private final JButton check = new JButton(lang.getString("audit.check_now"));
        private Set<String> breached = Set.of();

        BreachCheck() {
            JPanel names = new JPanel(new BorderLayout());
            names.setOpaque(false);
            names.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_XS, DesignTokens.SPACE_SM, DesignTokens.SPACE_XS, 0));
            JLabel title = Texts.plain(lang.getString("audit.breached_passwords"));
            title.setFont(title.getFont().deriveFont(Font.BOLD));
            names.add(title, BorderLayout.NORTH);
            names.add(status, BorderLayout.CENTER);
            JPanel action = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            action.setOpaque(false);
            action.add(check);
            JPanel top = new JPanel(new BorderLayout(DesignTokens.SPACE_MD, 0));
            top.setOpaque(false);
            top.add(names, BorderLayout.CENTER);
            top.add(action, BorderLayout.EAST);
            progress.setVisible(false);
            progress.setPreferredSize(new Dimension(100, 6));
            found.setOpaque(false);
            JPanel content = new JPanel(new BorderLayout(0, DesignTokens.SPACE_XS));
            content.setOpaque(false);
            content.add(top, BorderLayout.NORTH);
            content.add(progress, BorderLayout.CENTER);
            content.add(found, BorderLayout.SOUTH);
            row(content);
            check.addActionListener(e -> run());
        }

        private void say(String message, Color color) {
            status.setText(message);
            status.setForeground(color);
            column.revalidate();
        }

        /** Lignes des fuites trouvées, sans les entrées supprimées depuis. */
        void show(List<PasswordEntry> entries) {
            found.removeAll();
            for (PasswordEntry entry : entries) {
                if (breached.contains(entry.getId())) found.add(entryRow(entry));
            }
        }

        private void run() {
            // Copie prise sur l'EDT : la liste du coffre peut changer pendant la vérification, qui est lente.
            List<PasswordEntry> entries = new ArrayList<>(service.getPasswordService().getActiveList());
            check.setEnabled(false);
            breached = Set.of();
            found.removeAll();
            progress.setMaximum(Math.max(1, entries.size()));
            progress.setValue(0);
            progress.setVisible(true);
            say(lang.getString("audit.breach_checking"), DesignTokens.onSurfaceFaint());
            new SwingWorker<HibpChecker.Scan, Integer>() {
                @Override protected HibpChecker.Scan doInBackground() { return HibpChecker.checkAll(entries, this::publish); }

                @Override protected void process(List<Integer> steps) { progress.setValue(steps.get(steps.size() - 1)); }

                @Override protected void done() {
                    progress.setVisible(false);
                    check.setEnabled(true);
                    if (service.getVault().isWiped()) return;
                    try {
                        HibpChecker.Scan scan = get();
                        breached = scan.getBreached().stream().map(PasswordEntry::getId).collect(Collectors.toSet());
                        show(service.getPasswordService().getActiveList());
                        int count = found.getComponentCount();
                        String result = breachResultKey(count, scan.isIncomplete());
                        say(lang.getString(result).replace("{0}", String.valueOf(count)),
                            result.equals("audit.no_breach") ? DesignTokens.statusStrong() : DesignTokens.statusWeak());
                    } catch (Exception e) {
                        say(lang.getString("audit.breach_error"), DesignTokens.statusWeak());
                    }
                }
            }.execute();
        }
    }
}
