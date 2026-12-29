package com.passwordmanager.sync;

import com.passwordmanager.vault.PasswordEntry;
import com.passwordmanager.vault.PasswordService;
import com.passwordmanager.vault.Vault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EntryEditTest {

    @Test
    void editWithoutInterferenceReplacesTheEntry() {
        PasswordService service = serviceWithEntry();
        PasswordEntry opened = service.getActiveList().get(0);
        try (EntryEdit<PasswordEntry> edit = new EntryEdit<>(service, opened)) {
            edit.getDraft().setTitle("Saisie");
            assertEquals("Site", service.getActiveList().get(0).getTitle(), "le coffre ne bouge pas avant");
            assertEquals(EntryEdit.Change.NONE, edit.saveIfUnchanged());
        }
        assertEquals("Saisie", service.getActiveList().get(0).getTitle());
        assertArrayEquals("s".toCharArray(), service.getActiveList().get(0).getPassword());
    }

    @Test
    void editNoticesWhatASyncChanged() {
        PasswordService service = serviceWithEntry();
        PasswordEntry opened = service.getActiveList().get(0);
        try (EntryEdit<PasswordEntry> edit = new EntryEdit<>(service, opened)) {
            edit.getDraft().setTitle("Saisie");
            // Dans la même seconde, seul le contenu trahit le changement.
            opened.setPassword("recu".toCharArray());
            assertEquals(EntryEdit.Change.MODIFIED, edit.saveIfUnchanged());
            assertEquals("Site", opened.getTitle(), "rien n'est écrit sans demander");
            edit.acknowledge();
            assertEquals(EntryEdit.Change.NONE, edit.compare());
            opened.setNotes("encore");
            assertEquals(EntryEdit.Change.MODIFIED, edit.compare(), "un second changement est signalé aussi");
            edit.saveAsNew();
        }
        assertEquals(2, service.getActiveList().size());
        assertArrayEquals("recu".toCharArray(), opened.getPassword());
    }

    @Test
    void editOfADeletedEntryCanBringItBack() {
        PasswordService service = serviceWithEntry();
        PasswordEntry opened = service.getActiveList().get(0);
        try (EntryEdit<PasswordEntry> edit = new EntryEdit<>(service, opened)) {
            service.deleteEntry(opened.getId());
            assertEquals(EntryEdit.Change.DELETED, edit.compare());
            edit.acknowledge();
            assertEquals(EntryEdit.Change.DELETED, edit.compare());
            edit.saveAsNew();
        }
        assertEquals(1, service.getActiveList().size());
        assertArrayEquals("s".toCharArray(), service.getActiveList().get(0).getPassword());
    }

    @Test
    void aChangeOfDateAloneAsksNothing() {
        PasswordService service = serviceWithEntry();
        PasswordEntry opened = service.getActiveList().get(0);
        try (EntryEdit<PasswordEntry> edit = new EntryEdit<>(service, opened)) {
            opened.setUpdatedAt("2099-01-01T00:00:00Z");
            edit.getDraft().setTitle("Saisie");
            assertEquals(EntryEdit.Change.NONE, edit.saveIfUnchanged());
        }
        PasswordEntry saved = service.getActiveList().get(0);
        assertEquals("Saisie", saved.getTitle());
        assertEquals("2099-01-01T00:00:00Z", saved.getUpdatedAt(), "la date ne recule pas");
    }

    /** La réponse porte sur la version montrée, pas sur une autre arrivée pendant la question. */
    @Test
    void anAnswerCoversOnlyTheVersionShown() {
        PasswordService service = serviceWithEntry();
        PasswordEntry opened = service.getActiveList().get(0);
        try (EntryEdit<PasswordEntry> edit = EntryEdit.open(service, opened.getId())) {
            edit.getDraft().setTitle("Saisie");
            opened.setNotes("montrée");
            assertEquals(EntryEdit.Change.MODIFIED, edit.saveIfUnchanged());
            opened.setNotes("pas montrée");
            edit.acknowledge();
            assertEquals(EntryEdit.Change.MODIFIED, edit.saveIfUnchanged());
            assertTrue(edit.reload());
            assertEquals("pas montrée", edit.getDraft().getNotes());
            assertEquals("Site", edit.getDraft().getTitle());
            assertEquals(EntryEdit.Change.NONE, edit.compare());
            service.deleteEntry(opened.getId());
            assertEquals(EntryEdit.Change.DELETED, edit.compare());
            assertFalse(edit.reload());
        }
        assertNull(EntryEdit.open(service, opened.getId()));
    }

    @Test
    void closingWipesTheCopiesButNotWhatWasSaved() {
        PasswordService service = serviceWithEntry();
        EntryEdit<PasswordEntry> edit = EntryEdit.open(service, service.getActiveList().get(0).getId());
        PasswordEntry draft = edit.getDraft();
        edit.saveIfUnchanged();
        edit.close();
        assertNull(draft.getPassword());
        assertArrayEquals("s".toCharArray(), service.getActiveList().get(0).getPassword());
    }

    private static PasswordService serviceWithEntry() {
        PasswordService service = new PasswordService(new Vault("alice"));
        service.addEntry(new PasswordEntry("Site", "u", "s".toCharArray(), "", "", "", null));
        return service;
    }
}
