package com.passwordmanager.android.ui.settings

import com.jcraft.jsch.KeyPair
import com.passwordmanager.android.data.SessionHolder
import com.passwordmanager.android.data.SshCrypto
import com.passwordmanager.android.test.MainDispatcherExtension
import com.passwordmanager.android.test.TestSessionHelper
import com.passwordmanager.android.test.eventually
import com.passwordmanager.util.SecureCharsets
import com.passwordmanager.vault.Vault
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(MainDispatcherExtension::class)
class SshKeyManagementViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var vault: Vault
    private lateinit var viewModel: SshKeyManagementViewModel

    @BeforeEach
    fun setUp() {
        vault = TestSessionHelper.unlockWithEmptyVault(tempDir)
        viewModel = SshKeyManagementViewModel(SessionHolder)
    }

    @AfterEach
    fun tearDown() = SessionHolder.lock()

    @Test
    fun `an ed25519 key generated in the app is usable from the vault`() {
        viewModel.generateKey("telephone", "ED25519")
        eventually { viewModel.uiState.value.keys.isNotEmpty() || viewModel.uiState.value.error != null }
        assertNull(viewModel.uiState.value.error)

        val stored = vault.sshKeyEntries.single()
        assertTrue(stored.publicKey.startsWith("ssh-ed25519 "))
        assertEquals("telephone", stored.publicKey.trim().substringAfterLast(' '))
        val loaded = KeyPair.load(SshCrypto.newJsch(), SecureCharsets.toUtf8Bytes(stored.privateKey), null)
        assertEquals(KeyPair.ED25519, loaded.keyType)
        assertEquals(stored.fingerprint, loaded.fingerPrint)
    }

    @Test
    fun `deleting a key leaves a tombstone so that sync propagates it`() {
        viewModel.generateKey("telephone", "ED25519")
        eventually { viewModel.uiState.value.keys.isNotEmpty() }
        viewModel.deleteKey(viewModel.uiState.value.keys.single().id)

        assertTrue(viewModel.uiState.value.keys.isEmpty())
        val tombstone = vault.sshKeyEntries.single()
        assertTrue(tombstone.isDeleted)
        assertNull(tombstone.privateKey)
    }
}
