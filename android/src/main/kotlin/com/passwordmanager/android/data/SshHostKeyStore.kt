package com.passwordmanager.android.data

import com.passwordmanager.util.Sha256
import java.io.File
import java.util.Base64

/**
 * Trust-on-confirmation store for SSH host keys, backed by a private file.
 *
 * The host *public* key is not a secret, so app-private storage ([File] under
 * `filesDir`) is sufficient -- the security property we need is that other apps
 * cannot tamper with it, which the app sandbox already guarantees.
 *
 * Pure java.io so the logic is unit-testable on the local JVM.
 */
class SshHostKeyStore(private val file: File) {

    sealed interface Status {
        /** Presented key matches the pinned key. */
        object Match : Status
        /** No key pinned for this host yet (first use). */
        data class Unknown(val fingerprint: String, val keyType: String) : Status
        /** A key is pinned but the presented key differs (possible MITM or key rotation). */
        data class Changed(val fingerprint: String, val keyType: String) : Status
    }

    @Synchronized
    fun status(host: String, port: Int, blob: ByteArray): Status {
        val pinned = load()[keyOf(host, port)]
        val presentedB64 = Base64.getEncoder().encodeToString(blob)
        return when {
            pinned == null -> Status.Unknown(fingerprint(blob), parseKeyType(blob))
            pinned.blobB64 == presentedB64 -> Status.Match
            else -> Status.Changed(fingerprint(blob), parseKeyType(blob))
        }
    }

    @Synchronized
    fun isPinned(host: String, port: Int): Boolean = load().containsKey(keyOf(host, port))

    /** Type de la clé épinglée (« ssh-ed25519 »…), ou null. */
    @Synchronized
    fun pinnedKeyType(host: String, port: Int): String? = load()[keyOf(host, port)]?.keyType

    /** Pins (or overwrites) the host key for the given host:port. */
    @Synchronized
    fun pin(host: String, port: Int, blob: ByteArray) {
        val map = load()
        map[keyOf(host, port)] = Pinned(host, port, parseKeyType(blob), Base64.getEncoder().encodeToString(blob))
        save(map)
    }

    private data class Pinned(val host: String, val port: Int, val keyType: String, val blobB64: String)

    private fun keyOf(host: String, port: Int) = "$host\u0000$port"

    private fun load(): MutableMap<String, Pinned> {
        val map = LinkedHashMap<String, Pinned>()
        if (!file.exists()) return map
        file.readLines().forEach { line ->
            if (line.isBlank()) return@forEach
            val parts = line.split('\t')
            if (parts.size == 4) {
                val port = parts[1].toIntOrNull() ?: return@forEach
                map[keyOf(parts[0], port)] = Pinned(parts[0], port, parts[2], parts[3])
            }
        }
        return map
    }

    private fun save(map: Map<String, Pinned>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.absolutePath + ".tmp")
        tmp.bufferedWriter().use { w ->
            for (p in map.values) {
                w.write("${p.host}\t${p.port}\t${p.keyType}\t${p.blobB64}\n")
            }
        }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        /** OpenSSH-style SHA-256 fingerprint: "SHA256:" + base64(sha256(blob)) without padding. */
        fun fingerprint(blob: ByteArray): String {
            val digest = Sha256.digest(blob)
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        }

        /** Parses the SSH algorithm name (e.g. "ssh-ed25519") from the start of a public-key blob. */
        fun parseKeyType(blob: ByteArray): String {
            if (blob.size < 4) return "unknown"
            val len = ((blob[0].toInt() and 0xFF) shl 24) or
                ((blob[1].toInt() and 0xFF) shl 16) or
                ((blob[2].toInt() and 0xFF) shl 8) or
                (blob[3].toInt() and 0xFF)
            if (len <= 0 || len > 64 || 4 + len > blob.size) return "unknown"
            return String(blob, 4, len, Charsets.US_ASCII)
        }
    }
}
