package com.passwordmanager.ui.theme;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.util.SystemInfo;

import javax.swing.UIManager;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Atkinson Hyperlegible, dessinée pour que O et 0, ou I, l, 1 et | ne se confondent pas : Next pour
 * les textes, Mono pour les secrets et les identifiants. Un caractère absent de ces polices vient de
 * celles du système. Fichiers et licence (OFL) sous {@code resources/fonts/}.
 * <p>macOS garde ses propres polices : Java n'y complète pas une police embarquée, et un titre en
 * cyrillique ou en japonais deviendrait une suite de carrés.
 */
public final class AppFonts {
    public static final String TEXT = "Atkinson Hyperlegible Next";
    public static final String TEXT_SEMIBOLD = "Atkinson Hyperlegible Next SemiBold";
    public static final String MONO = "Atkinson Hyperlegible Mono";

    private static final String MAC_MONO = "PT Mono";
    private static final Logger LOGGER = Logger.getLogger(AppFonts.class.getName());
    private static final String[] FILES = {
        "atkinson-hyperlegible-next/AtkinsonHyperlegibleNext-Regular.ttf",
        "atkinson-hyperlegible-next/AtkinsonHyperlegibleNext-SemiBold.ttf",
        "atkinson-hyperlegible-next/AtkinsonHyperlegibleNext-Bold.ttf",
        "atkinson-hyperlegible-mono/AtkinsonHyperlegibleMono-Regular.ttf",
        "atkinson-hyperlegible-mono/AtkinsonHyperlegibleMono-SemiBold.ttf",
    };

    private AppFonts() {}

    /** À appeler avant d'installer le thème. Si une police manque, celle du système reste. */
    public static void install() {
        if (SystemInfo.isMacOS) {
            // Fournie avec macOS. Dans Menlo, choisie sinon, O et Q se ressemblent trop.
            if (MAC_MONO.equals(new Font(MAC_MONO, Font.PLAIN, 14).getFamily())) {
                FlatLaf.setPreferredMonospacedFontFamily(MAC_MONO);
            }
            return;
        }
        GraphicsEnvironment environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
        for (String file : FILES) {
            try (InputStream in = AppFonts.class.getResourceAsStream("/fonts/" + file)) {
                if (in == null) throw new IOException("missing font: " + file);
                environment.registerFont(Font.createFont(Font.TRUETYPE_FONT, in));
            } catch (IOException | FontFormatException e) {
                LOGGER.log(Level.WARNING, "Font could not be loaded", e);
                return;
            }
        }
        FlatLaf.setPreferredFontFamily(TEXT);
        FlatLaf.setPreferredSemiboldFontFamily(TEXT_SEMIBOLD);
        FlatLaf.setPreferredMonospacedFontFamily(MONO);
    }

    /** Police des secrets, identifiants et empreintes, à la taille du texte courant. */
    public static Font mono() {
        Font font = UIManager.getFont("monospaced.font");
        return font != null ? font : new Font(Font.MONOSPACED, Font.PLAIN, 14);
    }
}
