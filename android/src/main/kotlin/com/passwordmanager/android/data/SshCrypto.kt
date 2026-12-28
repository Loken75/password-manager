package com.passwordmanager.android.data

import com.google.crypto.tink.subtle.Ed25519Sign
import com.google.crypto.tink.subtle.Ed25519Verify
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPairGenEdDSA
import com.jcraft.jsch.SignatureEdDSA
import com.passwordmanager.util.SecureWiper
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException

/**
 * Point d'entrée unique vers JSch. Sur Android, JSch cherche Ed25519 dans BouncyCastle, absent de
 * l'appli (ses classes Java 15 sont dans la partie « multi-release » du JAR, qu'Android ignore).
 * On lui fournit donc Ed25519 par Tink, déjà embarqué pour les réglages chiffrés.
 */
object SshCrypto {
    init {
        JSch.setConfig("keypairgen.eddsa", TinkKeyPairGenEd25519::class.java.name)
        JSch.setConfig("ssh-ed25519", TinkSignatureEd25519::class.java.name)
    }

    fun newJsch(): JSch = JSch()
}

/** Instancié par JSch, par son nom (voir proguard-rules.pro). */
class TinkKeyPairGenEd25519 : KeyPairGenEdDSA {
    private lateinit var keyPair: Ed25519Sign.KeyPair

    override fun init(name: String, keylen: Int) {
        requireEd25519(name)
        keyPair = Ed25519Sign.KeyPair.newKeyPair()
    }

    override fun init(name: String, prv: ByteArray) {
        requireEd25519(name)
        keyPair = Ed25519Sign.KeyPair.newKeyPairFromSeed(prv)
    }

    override fun getPub(): ByteArray = keyPair.publicKey

    override fun getPrv(): ByteArray = keyPair.privateKey

    private fun requireEd25519(name: String) {
        if (name != "Ed25519") throw GeneralSecurityException("Unsupported curve: $name")
    }
}

/** Instancié par JSch, par son nom (voir proguard-rules.pro). */
class TinkSignatureEd25519 : SignatureEdDSA {
    private val message = ByteArrayOutputStream()
    private var publicKey: ByteArray? = null
    private var privateKey: ByteArray? = null

    override fun init() = message.reset()

    override fun setPubKey(key: ByteArray) { publicKey = key.clone() }

    override fun setPrvKey(key: ByteArray) { privateKey = key.clone() }

    override fun update(data: ByteArray) = message.write(data)

    override fun sign(): ByteArray {
        val key = checkNotNull(privateKey) { "No private key" }
        try {
            return Ed25519Sign(key).sign(message.toByteArray())
        } finally {
            SecureWiper.wipe(key)
            privateKey = null
        }
    }

    override fun verify(signature: ByteArray): Boolean {
        val key = checkNotNull(publicKey) { "No public key" }
        return try {
            Ed25519Verify(key).verify(rawSignature(signature), message.toByteArray())
            true
        } catch (_: GeneralSecurityException) {
            false
        }
    }

    /** Le serveur envoie « longueur, "ssh-ed25519", longueur, signature » ; Tink attend les 64 octets. */
    private fun rawSignature(signature: ByteArray): ByteArray =
        if (signature.size == SIGNATURE_LENGTH) signature
        else {
            val header = SshHostKeyStore.parseKeyType(signature)
            val start = 4 + header.length + 4
            if (header != "ssh-ed25519" || signature.size != start + SIGNATURE_LENGTH) {
                throw GeneralSecurityException("Malformed signature")
            }
            signature.copyOfRange(start, signature.size)
        }

    private companion object {
        const val SIGNATURE_LENGTH = 64
    }
}
