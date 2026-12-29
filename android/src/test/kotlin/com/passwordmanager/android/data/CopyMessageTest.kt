package com.passwordmanager.android.data

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CopyMessageTest {
    @Test
    fun `l'appli n'annonce la copie que si le systeme ne le fait pas`() {
        assertFalse(systemConfirmsCopy(sdk = 32))
        assertTrue(systemConfirmsCopy(sdk = 33))
    }
}
