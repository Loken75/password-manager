package com.passwordmanager.ui.theme;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.swing.UIManager;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tout texte de l'appli garde un contraste d'au moins 4,5 sur son fond, en clair et en sombre. */
class ContrastTest {
    private static final double MINIMUM = 4.5;
    private final List<String> tooWeak = new ArrayList<>();

    @AfterEach
    void restoreLightTheme() { FlatLightLaf.setup(); }

    @Test
    void everyTextPairIsReadableInBothThemes() {
        FlatLaf.registerCustomDefaultsSource("com.passwordmanager.ui.theme");
        FlatLightLaf.setup();
        checkAll("light");
        FlatDarkLaf.setup();
        checkAll("dark");
        assertEquals(List.of(), tooWeak);
    }

    private void checkAll(String theme) {
        Color[] surfaces = {DesignTokens.background(), DesignTokens.surface(), DesignTokens.surfaceSubtle(),
            DesignTokens.accentContainer()};
        for (Color surface : surfaces) {
            check(theme + " text", DesignTokens.onSurface(), surface);
            check(theme + " faint", DesignTokens.onSurfaceFaint(), surface);
            check(theme + " active", DesignTokens.onAccentContainer(), surface);
            check(theme + " weak", DesignTokens.statusWeak(), surface);
            check(theme + " medium", DesignTokens.statusMedium(), surface);
            check(theme + " strong", DesignTokens.statusStrong(), surface);
            check(theme + " veryStrong", DesignTokens.statusVeryStrong(), surface);
        }
        check(theme + " primary button", DesignTokens.onAccent(), DesignTokens.accent());
        check(theme + " weak badge", DesignTokens.statusWeak(), DesignTokens.weakContainer());
        for (String component : new String[] {"Label", "TextField", "PasswordField", "ComboBox", "Button",
            "Button.default", "MenuItem", "ToolTip", "TableHeader"}) {
            check(theme + " " + component, UIManager.getColor(component + ".foreground"),
                UIManager.getColor(component + ".background"));
        }
        for (String component : new String[] {"List", "Table", "MenuItem", "ToggleButton"}) {
            String selected = component.equals("ToggleButton") ? ".selected" : ".selection";
            check(theme + " " + component + selected, UIManager.getColor(component + selected + "Foreground"),
                UIManager.getColor(component + selected + "Background"));
        }
    }

    private void check(String name, Color text, Color background) {
        double ratio = ratio(text, background);
        if (ratio < MINIMUM) tooWeak.add(String.format("%s %06x/%06x %.2f", name,
            text.getRGB() & 0xffffff, background.getRGB() & 0xffffff, ratio));
    }

    private static double ratio(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
