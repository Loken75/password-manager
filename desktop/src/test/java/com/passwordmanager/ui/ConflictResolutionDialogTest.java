package com.passwordmanager.ui;

import com.passwordmanager.sync.ConflictStrategy;
import com.passwordmanager.sync.EntryType;
import com.passwordmanager.sync.SyncConflict;
import com.passwordmanager.sync.SyncSamples;
import com.passwordmanager.vault.PasswordEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.JRadioButton;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Régler plusieurs conflits d'un coup, sans que rien ne parte avant la validation. */
class ConflictResolutionDialogTest {
    private final List<SyncConflict> conflicts = List.of(
        SyncSamples.conflict(EntryType.PASSWORD, entry("Banque", false), entry("Banque", false)),
        SyncSamples.conflict(EntryType.PASSWORD, entry("Forum", false), entry("Forum", true)));
    private int applied;
    private ConflictResolutionDialog.Content content;

    @BeforeEach
    void setUp() {
        content = new ConflictResolutionDialog.Content(conflicts, false, () -> applied++, () -> { });
    }

    private static PasswordEntry entry(String title, boolean deleted) {
        PasswordEntry entry = new PasswordEntry(title, "u", "s3cret".toCharArray(), "", "", "", null);
        entry.setNotes(String.valueOf(System.nanoTime()));
        if (deleted) entry.markDeleted();
        return entry;
    }

    private static List<JRadioButton> radios(Container parent) {
        List<JRadioButton> found = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            if (child instanceof JRadioButton) found.add((JRadioButton) child);
            else if (child instanceof Container) found.addAll(radios((Container) child));
        }
        return found;
    }

    @Test
    void nothingIsChosenInAdvance() {
        assertTrue(content.choices.isEmpty());
        assertFalse(content.applyButton.isEnabled());
        assertTrue(radios(content).stream().noneMatch(JRadioButton::isSelected));
    }

    @Test
    void oneClickFillsEveryChoiceAndAnnouncesDeletions() {
        content.allRemote.doClick();
        assertEquals(List.of(ConflictStrategy.KEEP_REMOTE, ConflictStrategy.KEEP_REMOTE),
            List.copyOf(content.choices.values()));
        assertEquals(2, radios(content).stream().filter(JRadioButton::isSelected).count());
        assertTrue(content.deletions.getText().startsWith("1 "), content.deletions.getText());
        assertEquals(0, applied);

        content.allLocal.doClick();
        assertFalse(content.deletions.getText().startsWith("1 "));
        assertEquals(0, applied);
    }

    @Test
    void eachChoiceStaysEditableAfterwards() {
        content.allRemote.doClick();
        radios(content).get(3).doClick(); // « Forum » : garder la version de ce PC
        assertEquals(ConflictStrategy.KEEP_REMOTE, content.choices.get(conflicts.get(0)));
        assertEquals(ConflictStrategy.KEEP_LOCAL, content.choices.get(conflicts.get(1)));
        content.applyButton.doClick();
        assertEquals(1, applied);
    }
}
