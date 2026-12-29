package com.passwordmanager.ui.theme;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer;

import javax.swing.UIManager;
import java.awt.Color;

/**
 * Design tokens for the desktop client, resolved for the active light or dark theme. Source of truth:
 * the {@code desktop} section of docs/design-system/tokens.json. FlatLaf takes the same values from
 * {@code resources/com/passwordmanager/ui/theme/}. {@code ContrastTest} checks every text pair.
 */
public final class DesignTokens {
    private DesignTokens() {}

    private static Color color(int light, int dark) { return new Color(isDark() ? dark : light); }

    /** True when the active FlatLaf theme is dark. */
    public static boolean isDark() {
        return UIManager.getBoolean("laf.dark");
    }

    // Surfaces
    /** Window background: sidebar, list, pages. */
    public static Color background() { return color(0xF3F4F7, 0x1D1F25); }
    public static Color surfaceContainer() { return background(); }
    /** Raised surface: detail pane, cards, forms, table. */
    public static Color surface() { return color(0xFFFFFF, 0x282B33); }
    /** Hover, avatars, tracks. */
    public static Color surfaceSubtle() { return color(0xECEEF3, 0x333741); }
    /** Hairline outline for cards/dividers. */
    public static Color outline() { return color(0xDCDEE5, 0x3E424D); }

    // Text
    public static Color onSurface() { return color(0x1B1C20, 0xECEEF3); }
    /** Captions and secondary text. */
    public static Color onSurfaceFaint() { return color(0x595C66, 0xB0B4C0); }

    // Accent
    public static Color accent() { return color(0x3B66C9, 0x8FABF0); }
    /** Readable foreground on {@link #accent()}. */
    public static Color onAccent() { return color(0xFFFFFF, 0x10131C); }
    /** Selected row, active navigation item. */
    public static Color accentContainer() { return color(0xE6EDFB, 0x33415F); }
    public static Color onAccentContainer() { return color(0x234A9F, 0xD3DEFA); }

    // Security status: readable as text as well as in bars, on every surface above.
    public static Color statusWeak() { return color(0xB3282D, 0xFF9D9D); }
    public static Color statusMedium() { return color(0x855800, 0xE6AD4A); }
    public static Color statusStrong() { return color(0x1B7147, 0x5CC894); }
    public static Color statusVeryStrong() { return color(0x2A5F9B, 0x8DBDF0); }
    /** Badge background behind {@link #statusWeak()}. */
    public static Color weakContainer() { return color(0xFBE9E9, 0x4A2A2E); }

    /** Fixed security-status color for a strength level. */
    public static Color forStrength(PasswordStrengthAnalyzer.Strength strength) {
        switch (strength) {
            case WEAK:        return statusWeak();
            case STRONG:      return statusStrong();
            case VERY_STRONG: return statusVeryStrong();
            default:          return statusMedium();
        }
    }

    /** Favorite accent (gold), distinct from status colors. */
    public static Color favorite() { return color(0x946B00, 0xE6C25D); }

    /** Soft badge background: the status color at low opacity (tint over the card surface). */
    public static Color softTint(Color color) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), isDark() ? 46 : 34);
    }

    // Neutral avatar (color reserved for security signals)
    public static Color avatarBackground() { return surfaceSubtle(); }
    public static Color avatarForeground() { return onSurfaceFaint(); }

    // Category palette (source: tokens.json primitive.color.category) — deterministic by name.
    private static final Color[] CATEGORY = {
        new Color(0x6366F1), // indigo
        new Color(0x14B8A6), // teal
        new Color(0xF43F5E), // rose
        new Color(0xF59E0B), // amber
        new Color(0xA855F7), // violet
        new Color(0x06B6D4), // cyan
        new Color(0x84CC16), // lime
        new Color(0xF97316), // orange
        new Color(0x0EA5E9), // sky
        new Color(0x64748B), // slate
    };

    public static Color categoryColor(String category) {
        if (category == null || category.isBlank()) {
            return CATEGORY[CATEGORY.length - 1];
        }
        return CATEGORY[Math.abs(category.hashCode()) % CATEGORY.length];
    }

    // Spacing (px) — 8px grid (source: tokens.json primitive.space / semantic.shared.space)
    public static final int SPACE_XS = 4;
    public static final int SPACE_SM = 8;
    public static final int SPACE_MD = 12;
    public static final int SPACE_LG = 16;
    public static final int SPACE_XL = 24;
    public static final int SPACE_XXL = 32;

    /** Corner diameter, as FlatLaf and {@code fillRoundRect} count it (6 px radius for controls). */
    public static final int ARC_CONTROL = 12;
    public static final int ARC_CARD = 16;
    public static final int RADIUS_BUTTON = ARC_CONTROL;
    public static final int RADIUS_CARD = ARC_CARD;
}
