package com.passwordmanager.ui;

import com.passwordmanager.util.FaviconService;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.VaultItem;

import javax.swing.ImageIcon;
import javax.swing.SwingWorker;
import java.awt.Image;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Icônes des sites. Afficher ne lit que le cache ; seul un enregistrement va les chercher sur le réseau. */
final class Favicons {
    private final FaviconService service;
    /** Par adresse ; vide si aucune icône n'est connue. Évite de relire le disque à chaque dessin. */
    private final Map<String, Optional<Image>> images = new HashMap<>();
    private boolean enabled;

    /** @param service {@code null} pour s'en passer */
    Favicons(FaviconService service, boolean enabled) {
        this.service = service;
        this.enabled = enabled;
    }

    void setEnabled(boolean enabled) { this.enabled = enabled; }

    /** @return l'icône en cache, ou {@code null} */
    Image of(VaultItem item) {
        if (service == null || !enabled || !(item instanceof PasswordEntry)) return null;
        String url = ((PasswordEntry) item).getUrl();
        if (url == null || url.isBlank()) return null;
        return images.computeIfAbsent(url, this::cached).orElse(null);
    }

    private Optional<Image> cached(String url) {
        byte[] data = service.getCachedFavicon(url);
        if (data == null || data.length == 0) return Optional.empty();
        Image image = new ImageIcon(data).getImage();
        return image.getWidth(null) > 0 ? Optional.of(image) : Optional.empty();
    }

    /** Va chercher l'icône d'une entrée qui vient d'être enregistrée, puis appelle {@code done}. */
    void fetch(VaultItem item, Runnable done) {
        if (service == null || !enabled || !(item instanceof PasswordEntry)) return;
        String url = ((PasswordEntry) item).getUrl();
        if (url == null || url.isBlank()) return;
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() {
                service.getFavicon(url);
                return null;
            }
            @Override protected void done() {
                images.remove(url);
                done.run();
            }
        }.execute();
    }
}
