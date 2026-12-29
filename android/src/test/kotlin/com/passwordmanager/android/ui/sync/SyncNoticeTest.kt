package com.passwordmanager.android.ui.sync

import com.passwordmanager.android.sync.SyncAction
import com.passwordmanager.android.sync.SyncInfo
import com.passwordmanager.sync.SyncCause
import com.passwordmanager.sync.SyncState
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncNoticeTest {

    @Test
    fun `pas de bandeau quand il n'y a rien a faire`() {
        for (state in listOf(SyncState.UP_TO_DATE, SyncState.RUNNING, SyncState.PENDING, SyncState.DISABLED)) {
            assertNull(noticeOf(SyncInfo(state)), state.name)
        }
    }

    @Test
    fun `un conflit mene au choix, meme hors ligne ou pendant une synchro`() {
        for (state in listOf(SyncState.CONFLICTS, SyncState.OFFLINE, SyncState.RUNNING)) {
            val notice = noticeOf(SyncInfo(state, conflictCount = 2))!!
            assertEquals(SyncAction.RESOLVE_CONFLICTS, notice.action)
            assertTrue(notice.urgent)
        }
    }

    @Test
    fun `mot de passe change ailleurs, puis erreurs et hors ligne`() {
        assertEquals(
            SyncAction.CONFIRM_PASSWORD, noticeOf(SyncInfo(SyncState.PENDING, passwordChangePending = true))!!.action
        )
        // Le détail explique la cause avant de proposer une action.
        val error = noticeOf(SyncInfo(SyncState.ERROR, cause = SyncCause.HOST_KEY))!!
        assertNull(error.action)
        assertTrue(error.urgent)
        assertFalse(noticeOf(SyncInfo(SyncState.OFFLINE))!!.urgent)
    }
}
