package com.passwordmanager.android.data

import com.jcraft.jsch.KeyPair
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Sur Android, JSch n'a pas d'Ed25519 : ces tests vérifient que nos classes sont bien celles
 * utilisées, et qu'elles s'entendent avec une autre réalisation (celle du JDK).
 */
class SshCryptoTest {
    private val message = "message signé".toByteArray()

    @Test
    fun `jsch uses our ed25519 classes`() {
        SshCrypto.newJsch()
        assertEquals(TinkKeyPairGenEd25519::class.java.name, com.jcraft.jsch.JSch.getConfig("keypairgen.eddsa"))
        assertEquals(TinkSignatureEd25519::class.java.name, com.jcraft.jsch.JSch.getConfig("ssh-ed25519"))
    }

    @Test
    fun `generated key survives a round trip and signs`() {
        val jsch = SshCrypto.newJsch()
        val generated = KeyPair.genKeyPair(jsch, KeyPair.ED25519, 0)
        val pem = ByteArrayOutputStream().also { generated.writeOpenSSHv1PrivateKey(it, null) }.toByteArray()

        val reloaded = KeyPair.load(jsch, pem, null)

        assertContentEquals(generated.publicKeyBlob, reloaded.publicKeyBlob)
        val signature = reloaded.getSignature(message, "ssh-ed25519")
        val publicKey = reloaded.publicKeyBlob.let { it.copyOfRange(it.size - 32, it.size) }
        assertTrue(jdkVerify(publicKey, signature.copyOfRange(signature.size - 64, signature.size)))
    }

    @Test
    fun `verifies a server signature and rejects a tampered one`() {
        val keys = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val raw = Signature.getInstance("Ed25519").run { initSign(keys.private); update(message); sign() }
        val publicKey = keys.public.encoded.let { it.copyOfRange(it.size - 32, it.size) }
        val type = "ssh-ed25519".toByteArray()
        val wire = byteArrayOf(0, 0, 0, type.size.toByte()) + type + byteArrayOf(0, 0, 0, 64) + raw

        fun check(signature: ByteArray): Boolean = TinkSignatureEd25519().run {
            init(); setPubKey(publicKey); update(message); verify(signature)
        }
        assertTrue(check(wire))
        assertTrue(check(raw))
        assertFalse(check(wire.clone().also { it[it.size - 1] = (it.last() + 1).toByte() }))
        assertFalse(check(ByteArray(10)))
    }

    private fun jdkVerify(publicKey: ByteArray, signature: ByteArray): Boolean {
        val spki = Base64.getDecoder().decode("MCowBQYDK2VwAyEA") + publicKey
        val key = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(spki))
        return Signature.getInstance("Ed25519").run { initVerify(key); update(message); verify(signature) }
    }
}
