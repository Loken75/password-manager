package com.passwordmanager.ui;

import com.passwordmanager.crypto.PasswordStrengthAnalyzer.Strength;
import com.passwordmanager.i18n.LanguageManager;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.ui.VaultBrowser.Section;

/** Noms affichés des rubriques, types et forces. */
final class Labels {
    private Labels() {}

    static String of(Strength strength) {
        if (strength == null) return "";
        switch (strength) {
            case WEAK:   return text("strength.weak");
            case MEDIUM: return text("strength.medium");
            case STRONG: return text("strength.strong");
            default:     return text("strength.very_strong");
        }
    }

    /** Au singulier. */
    static String of(EntryType type) {
        return text(type == EntryType.PASSWORD ? "type.password" : type == EntryType.APP ? "type.app" : "type.ssh_key");
    }

    static String of(Section section) {
        switch (section.kind()) {
            case ALL:       return text("nav.all");
            case FAVORITES: return text("nav.favorites");
            case PASSWORDS: return text("tab.passwords");
            case APPS:      return text("tab.applications");
            case SSH_KEYS:  return text("tab.ssh_keys");
            default:        return section.category();
        }
    }

    private static String text(String key) { return LanguageManager.getInstance().getString(key); }
}
