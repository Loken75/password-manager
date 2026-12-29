package com.passwordmanager.ui;

import com.passwordmanager.util.SecureWiper;

import javax.swing.Timer;
import java.awt.Toolkit;
import java.awt.datatransfer.*;
import java.io.IOException;
import java.util.function.Supplier;

/**
 * Seul chemin pour copier une valeur du coffre : le presse-papiers se vide toujours après le délai
 * réglé. Le compte à rebours appartient à l'appli et non à l'écran qui copie : fermer une fenêtre ou
 * changer de thème ne l'annule pas. Les secrets restent en {@code char[]}, effacés dès que le
 * presse-papiers change de contenu.
 */
public final class SecureClipboard {
    private static final int DEFAULT_CLEAR_SECONDS = 30;
    private static final SecureClipboard SYSTEM =
        new SecureClipboard(() -> Toolkit.getDefaultToolkit().getSystemClipboard());

    private final Supplier<Clipboard> clipboard;
    /** Sous Windows, une autre appli peut tenir le presse-papiers au moment de l'effacer. */
    private final Timer retrying = new Timer(500, e -> clearNow());
    private WipingTransferable copied;
    private final Timer clearing = new Timer(DEFAULT_CLEAR_SECONDS * 1000, e -> clearNow());

    SecureClipboard(Supplier<Clipboard> clipboard) {
        this.clipboard = clipboard;
        clearing.setRepeats(false);
        retrying.setRepeats(false);
    }

    /** Délai avant effacement ; vaut pour la prochaine copie. */
    public static void setClearSeconds(int seconds) { SYSTEM.setClearMillis(seconds * 1000); }

    /**
     * Copie un secret sans passer par une {@code String}.
     *
     * @param data le secret ; la copie de l'appelant n'est pas effacée
     */
    public static void copyPassword(char[] data) { SYSTEM.copy(data); }

    /** Copie une valeur qui n'est pas secrète (identifiant, adresse), effacée elle aussi après le délai. */
    public static void copyText(String text) {
        if (text != null) SYSTEM.copy(text.toCharArray());
    }

    /** Copie une valeur faite pour être donnée, comme une clé publique : elle reste jusqu'au verrouillage. */
    public static void copyPublic(String text) { SYSTEM.copyKept(text); }

    /** Vide le presse-papiers tout de suite, et annule l'effacement prévu. */
    public static void clear() { SYSTEM.clearNow(); }

    void setClearMillis(int millis) { clearing.setInitialDelay(millis); }

    void copy(char[] data) {
        if (data == null || data.length == 0) return;
        WipingTransferable contents = new WipingTransferable(data.clone());
        clipboard.get().setContents(contents, contents);
        copied = contents;
        retrying.stop();
        clearing.restart();
    }

    void copyKept(String text) {
        clearing.stop();
        retrying.stop();
        clipboard.get().setContents(new StringSelection(text), null);
        copied = null;
    }

    void clearNow() {
        clearing.stop();
        try {
            clipboard.get().setContents(new StringSelection(""), null);
            copied = null;
        } catch (Exception e) {
            // Occupé : réessayer tant que notre copie y est encore.
            if (copied != null && !copied.isWiped()) retrying.restart();
        }
    }

    /**
     * Vide le presse-papiers pendant l'arrêt de la JVM. AWT s'arrête en parallèle et l'appel natif
     * peut alors ne jamais revenir : on ne l'attend qu'un instant, pour ne pas laisser un processus.
     */
    static void clearAtShutdown() {
        Thread clearing = new Thread(SecureClipboard::clear, "clipboard-clear");
        clearing.setDaemon(true);
        clearing.start();
        try {
            clearing.join(1_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * A Transferable that holds sensitive char[] data and wipes it
     * when the clipboard is overwritten by another owner.
     */
    private static class WipingTransferable implements Transferable, ClipboardOwner {
        private char[] data;

        WipingTransferable(char[] data) {
            this.data = data;
        }

        synchronized boolean isWiped() { return data == null; }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.stringFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.stringFlavor.equals(flavor);
        }

        @Override
        public synchronized Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException, IOException {
            if (!isDataFlavorSupported(flavor)) {
                throw new UnsupportedFlavorException(flavor);
            }
            // String creation is unavoidable here — the clipboard consumer requests it.
            // But our char[] source is wiped when ownership is lost.
            return data != null ? new String(data) : "";
        }

        @Override
        public synchronized void lostOwnership(Clipboard clipboard, Transferable contents) {
            // Wipe the char[] when another app overwrites the clipboard
            SecureWiper.wipe(data);
            data = null;
        }
    }
}
