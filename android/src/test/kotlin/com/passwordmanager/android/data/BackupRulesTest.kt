package com.passwordmanager.android.data

import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals

/**
 * Coffres, réglages et état de synchro ne doivent quitter le téléphone ni par la sauvegarde
 * Google, ni par le transfert vers un nouvel appareil. Android compare chaque dossier à la liste :
 * exclure « root » n'exclut pas files/.
 */
class BackupRulesTest {

    @Test
    fun `every private domain is excluded from backup and device transfer`() {
        val expected = setOf("root", "file", "database", "sharedpref", "external")
        assertEquals(expected, excluded("data_extraction_rules.xml", "cloud-backup"))
        assertEquals(expected, excluded("data_extraction_rules.xml", "device-transfer"))
        assertEquals(expected - "root", excluded("backup_rules.xml", "full-backup-content"))
    }

    private fun excluded(file: String, section: String): Set<String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/xml/$file"))
        val rules = (document.getElementsByTagName(section).item(0) as Element).getElementsByTagName("exclude")
        return (0 until rules.length).map { rules.item(it) as Element }
            .filter { it.getAttribute("path") == "." }
            .map { it.getAttribute("domain") }.toSet()
    }
}
