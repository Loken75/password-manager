package com.passwordmanager.android.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

open class BiometricHelper(private val context: Context?) {

    private val keyStore by lazy { KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) } }

    open fun canAuthenticate(): Boolean {
        val ctx = context ?: return false
        val biometricManager = BiometricManager.from(ctx)
        return biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    open fun generateKey(username: String) {
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias(username),
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        keyGenerator.init(spec)
        keyGenerator.generateKey()
    }

    open fun deleteKey(username: String) {
        val alias = keyAlias(username)
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }

    /**
     * L'empreinte ouvre une copie chiffrée du mot de passe maître : à oublier dès que celui-ci
     * change. Renvoie `true` si elle était active.
     */
    fun forget(config: ConfigRepository, account: String): Boolean {
        if (!config.isBiometricEnabled(account)) return false
        config.clearBiometricData(account)
        deleteKey(account)
        return true
    }

    open fun getEncryptCipher(username: String): Cipher? {
        return try {
            val key = keyStore.getKey(keyAlias(username), null) as SecretKey
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, key)
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            deleteKey(username)
            null
        }
    }

    open fun getDecryptCipher(username: String, iv: ByteArray): Cipher? {
        return try {
            val key = keyStore.getKey(keyAlias(username), null) as SecretKey
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            deleteKey(username)
            null
        }
    }

    open fun showBiometricPrompt(
        activity: FragmentActivity,
        cryptoObject: BiometricPrompt.CryptoObject,
        title: String,
        subtitle: String,
        negativeText: String,
        onSuccess: (BiometricPrompt.CryptoObject?) -> Unit,
        onError: (Int, String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess(result.cryptoObject)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(errorCode, errString.toString())
            }

            override fun onAuthenticationFailed() {
                // Individual attempt failed, prompt stays open — no action needed
            }
        }
        val prompt = BiometricPrompt(activity, executor, callback)
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeText)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(promptInfo, cryptoObject)
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH = 128

        private fun keyAlias(username: String) = "biometric_key_$username"

        fun encryptPassword(cipher: Cipher, password: CharArray): Pair<ByteArray, ByteArray> {
            val byteBuffer = Charsets.UTF_8.encode(CharBuffer.wrap(password))
            val bytes = ByteArray(byteBuffer.remaining())
            byteBuffer.get(bytes)
            // Wipe the intermediate ByteBuffer
            byteBuffer.clear()
            while (byteBuffer.hasRemaining()) byteBuffer.put(0)
            try {
                val encrypted = cipher.doFinal(bytes)
                val iv = cipher.iv
                return Pair(encrypted, iv)
            } finally {
                bytes.fill(0)
            }
        }

        fun decryptPassword(cipher: Cipher, encryptedData: ByteArray): CharArray {
            val bytes = cipher.doFinal(encryptedData)
            try {
                val charBuffer = Charsets.UTF_8.decode(ByteBuffer.wrap(bytes))
                val chars = CharArray(charBuffer.remaining())
                charBuffer.get(chars)
                // Wipe the intermediate CharBuffer
                charBuffer.clear()
                while (charBuffer.hasRemaining()) charBuffer.put('\u0000')
                return chars
            } finally {
                bytes.fill(0)
            }
        }
    }
}
