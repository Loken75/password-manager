package com.passwordmanager.android.ui.components

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TimestampsTest {
    @Test
    fun `une date absente ou illisible ne s'affiche pas`() {
        assertEquals(1_700_000_000_000, timestampMillis("2023-11-14T22:13:20Z"))
        for (bad in listOf(null, "", "hier")) assertNull(timestampMillis(bad))
    }
}
