package com.passwordmanager.ui;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.ConflictStrategy;
import com.passwordmanager.sync.SyncConflict;
import com.passwordmanager.ui.components.Buttons;
import com.passwordmanager.ui.theme.DesignTokens;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Demande quelle version garder pour chaque entrée changée des deux côtés. Rien n'est choisi
 * d'avance : une entrée laissée sans choix, ou la fenêtre fermée, reste en attente et rien n'est
 * perdu. Les secrets sont masqués tant qu'on ne demande pas à les voir.
 */
class ConflictResolutionDialog extends JDialog {
    private static final char MASK = '•';

    private final LanguageManager lang = LanguageManager.getInstance();
    private final Map<SyncConflict, ConflictStrategy> choices = new LinkedHashMap<>();
    private final List<ConflictView> views = new ArrayList<>();
    private final List<JPasswordField> secretFields = new ArrayList<>();
    private final JButton applyButton = Buttons.primary(lang.getString("sync.conflict.apply"));
    private boolean confirmed;

    /** @param changedMeanwhile vrai si une version a changé pendant que l'utilisateur choisissait */
    ConflictResolutionDialog(Frame owner, List<SyncConflict> conflicts, boolean changedMeanwhile) {
        super(owner, LanguageManager.getInstance().getString("sync.conflict.title"), true);
        setLayout(new BorderLayout());

        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setBorder(BorderFactory.createEmptyBorder(DesignTokens.SPACE_LG, DesignTokens.SPACE_LG,
            DesignTokens.SPACE_LG, DesignTokens.SPACE_LG));
        if (changedMeanwhile) {
            JLabel notice = new JLabel(wrapped(lang.getString("sync.conflict.changed")));
            notice.setForeground(DesignTokens.statusWeak());
            list.add(leftAligned(notice));
            list.add(Box.createVerticalStrut(DesignTokens.SPACE_SM));
        }
        list.add(leftAligned(new JLabel(wrapped(lang.getString("sync.conflict.intro")))));
        for (SyncConflict conflict : conflicts) {
            ConflictView view = new ConflictView(conflict);
            views.add(view);
            list.add(Box.createVerticalStrut(DesignTokens.SPACE_LG));
            list.add(leftAligned(conflictPanel(conflict, view)));
        }
        JPanel top = new JPanel(new BorderLayout());
        top.add(list, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(top);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        JButton later = new JButton(lang.getString("sync.later"));
        later.addActionListener(e -> dispose());
        applyButton.setEnabled(false);
        applyButton.addActionListener(e -> {
            confirmed = true;
            dispose();
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, DesignTokens.SPACE_SM, DesignTokens.SPACE_MD));
        buttons.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, DesignTokens.outline()));
        buttons.add(later);
        buttons.add(applyButton);
        add(buttons, BorderLayout.SOUTH);

        getRootPane().registerKeyboardAction(e -> dispose(),
            KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setPreferredSize(new Dimension(820, 580));
        pack();
        setLocationRelativeTo(owner);
    }

    /** Choix confirmés ; vide si l'utilisateur remet à plus tard. Les conflits sans choix n'y sont pas. */
    Map<SyncConflict, ConflictStrategy> getChoices() {
        return confirmed ? choices : Map.of();
    }

    private JComponent conflictPanel(SyncConflict conflict, ConflictView view) {
        JPanel panel = new JPanel(new BorderLayout(0, DesignTokens.SPACE_SM));
        panel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(DesignTokens.outline()),
            BorderFactory.createEmptyBorder(DesignTokens.SPACE_MD, DesignTokens.SPACE_MD,
                DesignTokens.SPACE_MD, DesignTokens.SPACE_MD)));

        JLabel title = plainLabel(view.title() + "  ·  " + lang.getString(view.typeKey()));
        title.setFont(title.getFont().deriveFont(Font.BOLD, 14f));
        panel.add(title, BorderLayout.NORTH);

        JPanel grid = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 0, 3, DesignTokens.SPACE_MD);
        c.anchor = GridBagConstraints.NORTHWEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        addRow(grid, c, new JLabel(""),
            header("sync.conflict.local", view.isLocalDeleted(), view.localDate()),
            header("sync.conflict.remote", view.isRemoteDeleted(), view.remoteDate()));
        for (ConflictView.Row row : view.rows()) {
            JLabel label = new JLabel(lang.getString(row.labelKey));
            label.setForeground(DesignTokens.onSurfaceFaint());
            if (row.isSecret()) {
                addRow(grid, c, label, secretCell(row.localSecret), secretCell(row.remoteSecret));
            } else {
                addRow(grid, c, label, textCell(row.local), textCell(row.remote));
            }
        }
        panel.add(grid, BorderLayout.CENTER);

        JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT, DesignTokens.SPACE_MD, 0));
        ButtonGroup group = new ButtonGroup();
        for (ConflictStrategy choice : view.choices()) {
            JRadioButton button = new JRadioButton(lang.getString(view.choiceKey(choice)));
            button.addActionListener(e -> {
                choices.put(conflict, choice);
                applyButton.setEnabled(true);
            });
            group.add(button);
            options.add(button);
        }
        panel.add(options, BorderLayout.SOUTH);
        return panel;
    }

    private static void addRow(JPanel grid, GridBagConstraints c, JComponent label, JComponent local, JComponent remote) {
        c.gridy++;
        c.gridx = 0;
        c.weightx = 0;
        grid.add(label, c);
        c.weightx = 1;
        c.gridx = 1;
        grid.add(local, c);
        c.gridx = 2;
        grid.add(remote, c);
    }

    private JLabel header(String key, boolean deleted, String date) {
        String action = lang.getString(deleted ? "sync.conflict.deleted" : "sync.conflict.modified");
        JLabel label = plainLabel(lang.getString(key) + " : " + action + " " + SyncDates.local(date));
        label.setFont(label.getFont().deriveFont(Font.BOLD, 12f));
        if (deleted) label.setForeground(DesignTokens.statusWeak());
        return label;
    }

    private static JComponent textCell(String value) {
        JTextArea area = new JTextArea(value.isEmpty() ? "–" : value);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setColumns(22);
        area.setFont(UIManager.getFont("Label.font"));
        return area;
    }

    private JComponent secretCell(char[] value) {
        if (value.length == 0) return textCell("");
        JPasswordField field = new JPasswordField(18);
        SecretText.set(field, value);
        field.setEditable(false);
        field.setEchoChar(MASK);
        secretFields.add(field);
        JToggleButton reveal = new JToggleButton(lang.getString("entry.show_password"));
        reveal.addActionListener(e -> field.setEchoChar(reveal.isSelected() ? (char) 0 : MASK));
        JPanel cell = new JPanel(new BorderLayout(DesignTokens.SPACE_XS, 0));
        cell.setOpaque(false);
        cell.add(field, BorderLayout.CENTER);
        cell.add(reveal, BorderLayout.EAST);
        return cell;
    }

    /** Une étiquette qui n'interprète pas le contenu du coffre comme du HTML. */
    private static JLabel plainLabel(String text) {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(text);
        return label;
    }

    private static String wrapped(String text) {
        return "<html><body style='width:560px'>" + text + "</body></html>";
    }

    private static JComponent leftAligned(JComponent component) {
        component.setAlignmentX(Component.LEFT_ALIGNMENT);
        return component;
    }

    @Override
    public void dispose() {
        for (JPasswordField field : secretFields) SecretText.clear(field);
        for (ConflictView view : views) view.wipe();
        super.dispose();
    }
}
