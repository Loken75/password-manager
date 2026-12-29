package com.passwordmanager.ui.components;

import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.ui.SecureClipboard;
import com.passwordmanager.ui.theme.AppFonts;
import com.passwordmanager.ui.theme.DesignTokens;
import com.passwordmanager.util.SecureWiper;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Un secret : masqué, montré sur demande et remasqué après 30 s, copié par {@link SecureClipboard}.
 *
 * <p>Il est relu à sa source quand il le faut, et n'est gardé que le temps d'être montré, en
 * {@code char[]} effacé ensuite. Il est dessiné et non placé dans un champ de texte : rien à
 * sélectionner, et aucune copie laissée dans un document Swing.
 */
public class SecretFieldPanel extends JPanel {
    private static final int AUTO_HIDE_MILLIS = 30_000;

    private final LanguageManager lang = LanguageManager.getInstance();
    private final Supplier<char[]> source;
    private final Value value = new Value();
    private final JPanel named = new JPanel(new BorderLayout(0, 2));
    private final JToggleButton reveal;
    private final Timer autoHide = new Timer(AUTO_HIDE_MILLIS, e -> hideSecret());

    /**
     * @param name   nom du champ
     * @param source renvoie une copie du secret, que ce composant effacera ; ou {@code null}
     */
    public SecretFieldPanel(String name, Supplier<char[]> source) {
        super(new BorderLayout(DesignTokens.SPACE_SM, 0));
        this.source = source;
        setOpaque(false);
        autoHide.setRepeats(false);

        reveal = Buttons.iconToggle(new LineIcon(LineIcon.Glyph.EYE), "");
        reveal.setSelectedIcon(new LineIcon(LineIcon.Glyph.EYE_OFF));
        reveal.addActionListener(e -> {
            if (reveal.isSelected()) showSecret(); else hideSecret();
        });
        updateReveal();
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        actions.setOpaque(false);
        actions.add(reveal);
        actions.add(Buttons.copyButton(lang.getString("entry.copy"), lang.getString("common.copied"),
            lang.getString("entry.copy") + " : " + name, this::copy));
        JPanel side = new JPanel(new BorderLayout());
        side.setOpaque(false);
        side.add(actions, BorderLayout.NORTH);

        named.setOpaque(false);
        named.add(Texts.caption(name), BorderLayout.NORTH);
        named.add(value, BorderLayout.CENTER);
        add(named, BorderLayout.CENTER);
        add(side, BorderLayout.EAST);
    }

    /** Sous le secret, par exemple sa force. */
    public void addBelow(JComponent component) { named.add(component, BorderLayout.SOUTH); }

    public boolean isShown() { return value.shown != null; }

    private void showSecret() {
        value.set(source.get());
        autoHide.restart();
        updateReveal();
    }

    public void hideSecret() {
        autoHide.stop();
        value.set(null);
        updateReveal();
    }

    private void updateReveal() {
        reveal.setSelected(isShown());
        Buttons.name(reveal, lang.getString(isShown() ? "entry.hide" : "entry.show_password"));
    }

    private void copy() {
        char[] secret = source.get();
        SecureClipboard.copyPassword(secret);
        SecureWiper.wipe(secret);
    }

    /** L'écran disparaît (autre entrée, verrouillage) : rien ne reste en mémoire. */
    @Override
    public void removeNotify() {
        hideSecret();
        super.removeNotify();
    }

    private final class Value extends JComponent {
        private static final String MASK = "••••••••••••";
        private char[] shown;

        Value() {
            setFont(AppFonts.mono());
            setForeground(DesignTokens.onSurface());
        }

        void set(char[] secret) {
            SecureWiper.wipe(shown);
            shown = secret;
            revalidate();
            repaint();
        }

        /** Début de chaque ligne à l'écran, puis la fin du texte. */
        private List<int[]> lines(FontMetrics metrics, int width) {
            List<int[]> lines = new ArrayList<>();
            int start = 0;
            int used = 0;
            for (int i = 0; i < shown.length; i++) {
                if (shown[i] == '\n') {
                    lines.add(new int[] {start, i - start});
                    start = i + 1;
                    used = 0;
                    continue;
                }
                int advance = metrics.charWidth(shown[i]);
                if (used + advance > width && i > start && !Character.isLowSurrogate(shown[i])) {
                    lines.add(new int[] {start, i - start});
                    start = i;
                    used = 0;
                }
                used += advance;
            }
            if (start < shown.length || lines.isEmpty()) lines.add(new int[] {start, shown.length - start});
            return lines;
        }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            boolean widthChanged = width != getWidth();
            super.setBounds(x, y, width, height);
            if (widthChanged && shown != null) revalidate(); // le nombre de lignes en dépend
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics metrics = getFontMetrics(getFont());
            int count = shown == null ? 1 : lines(metrics, Math.max(120, getWidth())).size();
            return new Dimension(120, count * metrics.getHeight() + 6);
        }

        @Override public Dimension getMinimumSize() { return getPreferredSize(); }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics copy = getComponentGraphics(g).create();
            FontMetrics metrics = copy.getFontMetrics();
            ((java.awt.Graphics2D) copy).setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int y = metrics.getAscent() + 3;
            if (shown == null) {
                copy.drawString(MASK, 0, y);
            } else {
                for (int[] line : lines(metrics, getWidth())) {
                    copy.drawChars(shown, line[0], line[1], 0, y);
                    y += metrics.getHeight();
                }
            }
            copy.dispose();
        }
    }
}
