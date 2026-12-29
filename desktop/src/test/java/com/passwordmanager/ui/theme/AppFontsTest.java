package com.passwordmanager.ui.theme;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.util.SystemInfo;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Les caractères proches se distinguent dans la police réellement installée par le thème. */
class AppFontsTest {
    private static final String ACCENTS = "àâäæçéèêëîïôöœùûüÿÀÂÄÆÇÉÈÊËÎÏÔÖŒÙÛÜŸ«»’…–—€";

    @BeforeAll
    static void install() {
        AppFonts.install();
        FlatLaf.registerCustomDefaultsSource("com.passwordmanager.ui.theme");
        FlatLightLaf.setup();
    }

    private static List<Font> fonts() {
        Font text = UIManager.getFont("Label.font");
        return List.of(text, text.deriveFont(Font.BOLD), UIManager.getFont("semibold.font"),
            AppFonts.mono(), UIManager.getFont("TextField.font"));
    }

    @Test
    void theThemeUsesTheEmbeddedFonts() {
        if (SystemInfo.isMacOS) { // polices du système, voir AppFonts
            for (Font font : fonts()) assertFalse(font.getFamily().startsWith("Atkinson"), font.getFontName());
            return;
        }
        FlatDarkLaf.setup();
        assertEquals(AppFonts.TEXT, UIManager.getFont("Label.font").getFamily());
        FlatLightLaf.setup();
        assertEquals(AppFonts.TEXT, UIManager.getFont("Label.font").getFamily());
        assertEquals(AppFonts.TEXT_SEMIBOLD, UIManager.getFont("semibold.font").getFamily());
        assertEquals(AppFonts.MONO, AppFonts.mono().getFamily());
    }

    @Test
    void similarCharactersHaveClearlyDifferentShapes() {
        List<String> tooClose = new ArrayList<>();
        // Sous macOS, les textes sont dans la police d'Apple : seuls les secrets et identifiants comptent.
        for (Font font : SystemInfo.isMacOS ? List.of(AppFonts.mono()) : fonts()) {
            for (String group : List.of("O0oQD", "Il1L|i!")) {
                for (int i = 0; i < group.length(); i++) {
                    for (int j = i + 1; j < group.length(); j++) {
                        double difference = difference(font, group.charAt(i), group.charAt(j));
                        if (!(difference > 0.12)) tooClose.add(font.getFontName() + " : " + group.charAt(i) + " et "
                            + group.charAt(j) + " (" + difference + ")");
                    }
                }
            }
        }
        assertEquals(List.of(), tooClose);
    }

    @Test
    void frenchAccentsAreInTheEmbeddedFonts() {
        for (String family : List.of(AppFonts.TEXT, AppFonts.TEXT_SEMIBOLD, AppFonts.MONO)) {
            assertEquals(-1, new Font(family, Font.PLAIN, 14).canDisplayUpTo(ACCENTS), family);
        }
    }

    /** Un titre en cyrillique ou en japonais ne doit pas devenir une suite de carrés. */
    @Test
    void missingCharactersComeFromTheSystem() {
        Font system = new Font(Font.DIALOG, Font.PLAIN, 14);
        for (char c : "→★Жあ".toCharArray()) {
            if (!system.canDisplay(c)) continue; // machine sans cette police
            for (Font font : fonts()) assertTrue(font.canDisplay(c), font.getFontName() + " : " + c);
        }
    }

    /** Part de l'encre qui diffère entre deux dessins calés sur la ligne de base et le bord gauche. */
    private static double difference(Font font, char a, char b) {
        BufferedImage first = draw(font, a);
        BufferedImage second = draw(font, b);
        int union = 0;
        int different = 0;
        for (int y = 0; y < first.getHeight(); y++) {
            for (int x = 0; x < first.getWidth(); x++) {
                boolean inFirst = first.getRGB(x, y) != 0;
                boolean inSecond = second.getRGB(x, y) != 0;
                if (inFirst || inSecond) union++;
                if (inFirst != inSecond) different++;
            }
        }
        return (double) different / union;
    }

    private static BufferedImage draw(Font font, char c) {
        BufferedImage image = new BufferedImage(260, 320, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        Shape outline = font.deriveFont(200f)
            .createGlyphVector(new FontRenderContext(null, true, true), String.valueOf(c)).getOutline();
        g.translate(-outline.getBounds2D().getX(), 220);
        g.setColor(Color.BLACK);
        g.fill(outline);
        g.dispose();
        return image;
    }
}
