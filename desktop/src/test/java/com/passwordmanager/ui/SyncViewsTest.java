package com.passwordmanager.ui;

import com.passwordmanager.sync.ConflictStrategy;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.sync.RemoteException;
import com.passwordmanager.sync.SyncCause;
import com.passwordmanager.sync.SyncSamples;
import com.passwordmanager.sync.SyncState;
import com.passwordmanager.ui.SyncStatusView.Action;
import com.passwordmanager.vault.AppEntry;
import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.SshKeyEntry;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Ce que la synchro donne à voir : état, textes, conflits. */
class SyncViewsTest {
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 3, 5, 14, 30, 0, 0, ZoneOffset.UTC);

    private static Properties messages(String language) throws Exception {
        Properties messages = new Properties();
        try (InputStreamReader in = new InputStreamReader(SyncViewsTest.class.getResourceAsStream(
                "/i18n/messages_" + language + ".properties"), StandardCharsets.UTF_8)) {
            messages.load(in);
        }
        return messages;
    }

    private static SyncStatusView view(SyncState state, SyncCause cause, int conflicts, boolean password)
            throws Exception {
        Properties fr = messages("fr");
        return SyncStatusView.of(SyncSamples.status(state,
            SyncSamples.report(state, cause, conflicts, password), 0), key -> fr.getProperty(key, key), NOW);
    }

    @Test
    void bothLanguagesHaveTheSameKeys() throws Exception {
        Set<String> fr = new TreeSet<>(messages("fr").stringPropertyNames());
        Set<String> en = new TreeSet<>(messages("en").stringPropertyNames());
        assertEquals(fr, en);
    }

    @Test
    void everyStateCauseAndTestResultHasAText() throws Exception {
        Set<String> keys = messages("fr").stringPropertyNames();
        for (SyncState state : SyncState.values()) {
            assertTrue(keys.contains("sync.state." + state.name().toLowerCase(Locale.ROOT)), state.name());
        }
        for (SyncCause cause : SyncCause.values()) {
            if (cause == SyncCause.NONE || cause == SyncCause.CANCELLED) continue;
            assertTrue(keys.contains("sync.cause." + cause.name().toLowerCase(Locale.ROOT)), cause.name());
        }
        for (RemoteException.Kind kind : RemoteException.Kind.values()) {
            assertTrue(keys.contains("settings.connection." + kind.name().toLowerCase(Locale.ROOT)), kind.name());
        }
    }

    @Test
    void clickLeadsToWhatIsNeeded() throws Exception {
        assertEquals(Action.SYNC, view(SyncState.UP_TO_DATE, SyncCause.NONE, 0, false).action);
        assertEquals(Action.SYNC, view(SyncState.OFFLINE, SyncCause.NETWORK, 0, false).action);
        assertEquals(Action.CONFLICTS, view(SyncState.CONFLICTS, SyncCause.NONE, 2, false).action);
        assertEquals(Action.REMOTE_PASSWORD, view(SyncState.CONFLICTS, SyncCause.NONE, 2, true).action);
        assertEquals(Action.HOST_KEY, view(SyncState.ERROR, SyncCause.HOST_KEY, 0, false).action);
        assertEquals(Action.EXPLAIN, view(SyncState.ERROR, SyncCause.AUTHENTICATION, 0, false).action);
        assertEquals(Action.EXPLAIN, view(SyncState.KEY_MISMATCH, SyncCause.NONE, 0, false).action);
        assertEquals(Action.RECREATE_REMOTE,
            view(SyncState.REMOTE_SUSPECT, SyncCause.REMOTE_VAULT_MISSING, 0, false).action);
        assertEquals(Action.EXPLAIN, view(SyncState.REMOTE_SUSPECT, SyncCause.REMOTE_VAULT_EMPTY, 0, false).action);
        assertEquals(Action.SETTINGS, view(SyncState.DISABLED, SyncCause.NONE, 0, false).action);
    }

    @Test
    void pendingDecisionsStayReachableOffline() throws Exception {
        SyncStatusView conflicts = view(SyncState.OFFLINE, SyncCause.NETWORK, 2, false);
        assertEquals(Action.CONFLICTS, conflicts.action);
        assertEquals("Hors ligne · 2 conflits", conflicts.text);
        assertEquals(Action.REMOTE_PASSWORD, view(SyncState.OFFLINE, SyncCause.NETWORK, 0, true).action);
        assertEquals(Action.HOST_KEY, view(SyncState.ERROR, SyncCause.HOST_KEY, 2, true).action);
        assertEquals(Action.EXPLAIN, view(SyncState.ERROR, SyncCause.AUTHENTICATION, 2, true).action);
    }

    @Test
    void explanationIsAlwaysReadable() throws Exception {
        assertTrue(view(SyncState.KEY_MISMATCH, SyncCause.NONE, 0, false).detail.contains("Rien n'a été écrasé"));
        assertEquals("2 conflits", view(SyncState.CONFLICTS, SyncCause.NONE, 2, false).text);
        assertEquals("1 conflit", view(SyncState.CONFLICTS, SyncCause.NONE, 1, false).text);
        assertEquals("Mot de passe changé ailleurs", view(SyncState.UP_TO_DATE, SyncCause.NONE, 0, true).text);
    }

    @Test
    void lastSuccessShowsTheDayOnlyWhenNeeded() throws Exception {
        Properties fr = messages("fr");
        long today = NOW.minusHours(1).toInstant().toEpochMilli();
        long before = NOW.minusDays(2).toInstant().toEpochMilli();
        String todayTip = SyncStatusView.of(SyncSamples.status(SyncState.RUNNING, null, today), fr::getProperty, NOW).tooltip;
        String beforeTip = SyncStatusView.of(SyncSamples.status(SyncState.RUNNING, null, before), fr::getProperty, NOW).tooltip;
        assertTrue(todayTip.contains(": 13:30"), todayTip);
        assertTrue(beforeTip.contains(": 2026-03-03 14:30"), beforeTip);
    }

    private static PasswordEntry password(String title, String secret) {
        return new PasswordEntry(title, "u", secret.toCharArray(), "", "", "", null);
    }

    private static List<String> labels(ConflictView view) {
        return view.rows().stream().map(r -> r.labelKey).collect(Collectors.toList());
    }

    @Test
    void onlyDifferingFieldsAreShownAndSecretsStayApart() {
        ConflictView view = new ConflictView(SyncSamples.conflict(EntryType.PASSWORD,
            password("Site", "ici"), password("Site", "ailleurs")));
        assertEquals(List.of("entry.password"), labels(view));
        ConflictView.Row row = view.rows().get(0);
        assertTrue(row.isSecret());
        assertNull(row.local);
        assertArrayEquals("ailleurs".toCharArray(), row.remoteSecret);
        assertEquals(3, view.choices().size());
        view.wipe();
        assertArrayEquals(new char[3], row.localSecret);
    }

    @Test
    void deletionOffersToKeepOrDelete() {
        AppEntry local = new AppEntry("Banque", "u", "1234".toCharArray(), "");
        AppEntry remote = new AppEntry("Banque", "u", "1234".toCharArray(), "");
        remote.markDeleted();
        ConflictView view = new ConflictView(SyncSamples.conflict(EntryType.APP, local, remote));
        assertEquals("Banque", view.title());
        assertTrue(view.isRemoteDeleted());
        assertEquals(List.of(ConflictStrategy.KEEP_LOCAL, ConflictStrategy.KEEP_REMOTE), view.choices());
        assertEquals("sync.choice.local", view.choiceKey(ConflictStrategy.KEEP_LOCAL));
        assertEquals("sync.choice.delete", view.choiceKey(ConflictStrategy.KEEP_REMOTE));
    }

    @Test
    void sshKeysAreComparedToo() {
        ConflictView view = new ConflictView(SyncSamples.conflict(EntryType.SSH_KEY,
            new SshKeyEntry("PC", "a\nb".toCharArray(), "pub", "ED25519", "f"),
            new SshKeyEntry("PC", "a\nc".toCharArray(), "pub", "ED25519", "f")));
        assertEquals(List.of("ssh.private_key"), labels(view));
    }

    @Test
    void multiLineSecretSurvivesItsField() {
        javax.swing.JPasswordField field = new javax.swing.JPasswordField();
        SecretText.set(field, "a\nb\n".toCharArray());
        assertArrayEquals("a\nb\n".toCharArray(), field.getPassword());
        SecretText.clear(field);
        assertEquals(0, field.getPassword().length);
    }
}
