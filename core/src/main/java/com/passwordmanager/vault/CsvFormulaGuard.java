package com.passwordmanager.vault;

/**
 * Protection contre les formules : un tableur exécuterait une valeur qui commence par {@code =},
 * {@code +}, {@code -} ou {@code @}. L'export la fait précéder d'une apostrophe, l'import la retire.
 * Une valeur qui avait déjà ses propres apostrophes en reçoit une de plus : l'aller-retour est exact.
 */
final class CsvFormulaGuard {
    private static final String RISKY = "=+-@\t\r";

    private CsvFormulaGuard() {}

    /** Vrai si la valeur, ses apostrophes de tête mises à part, commence comme une formule. */
    static boolean applies(CharSequence value) {
        int i = 0;
        while (i < value.length() && value.charAt(i) == '\'') i++;
        return i < value.length() && RISKY.indexOf(value.charAt(i)) >= 0;
    }

    /** Retire la protection d'une valeur lue dans un de nos exports. */
    static String remove(String field) {
        return field.startsWith("'") && applies(field) ? field.substring(1) : field;
    }
}
