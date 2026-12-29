package com.passwordmanager.ui.components;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.ui.FlatButtonBorder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.JLabel;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

class ComponentsTest {

    @BeforeAll
    static void theme() {
        FlatLaf.registerCustomDefaultsSource("com.passwordmanager.ui.theme");
        FlatLightLaf.setup();
    }

    /** Témoin du défaut : une bordure posée à la main rendait les boutons principaux carrés. */
    @Test
    void mainButtonsKeepTheRoundedBorderOfTheTheme() {
        assertInstanceOf(FlatButtonBorder.class, Buttons.primary("Ajouter").getBorder());
    }

    @Test
    void aCopyButtonKeepsItsWidthWhenItSaysCopied() {
        int[] copies = {0};
        var button = Buttons.copyButton("Copier", "Copié, c'est fait", "Copier : identifiant", () -> copies[0]++);
        int before = button.getPreferredSize().width;
        button.doClick();
        assertEquals(1, copies[0]);
        assertEquals("Copié, c'est fait", button.getText());
        assertEquals(before, button.getPreferredSize().width);
        assertEquals("Copier : identifiant", button.getAccessibleContext().getAccessibleName());
    }

    @Test
    void everyIconDrawsSomethingInsideItsBounds() {
        for (LineIcon.Glyph glyph : LineIcon.Glyph.values()) {
            BufferedImage image = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            new LineIcon(glyph, 20).paintIcon(new JLabel(), g, 10, 10);
            g.dispose();
            int inside = 0;
            int outside = 0;
            for (int y = 0; y < 40; y++) {
                for (int x = 0; x < 40; x++) {
                    if ((image.getRGB(x, y) >>> 24) == 0) continue;
                    if (x >= 10 && x < 30 && y >= 10 && y < 30) inside++; else outside++;
                }
            }
            assertTrue(inside > 10, glyph.name());
            assertEquals(0, outside, glyph.name());
        }
    }
}
