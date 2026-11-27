package com.shik.app.transfer

import java.util.Base64
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Derives the ephemeral TCP-session key from the connection password and the QR nonce. */
object TransferSessionCrypto {
    private const val ITERATIONS = 180_000
    private const val KEY_BITS = 256
    private const val CLIENT_LABEL = "SHIK-TCP-v3-CLIENT"
    private const val SERVER_LABEL = "SHIK-TCP-v3-SERVER"

    fun deriveSessionKey(password: CharArray, nonceBase64: String): ByteArray {
        var salt: ByteArray? = null
        try {
            require(password.size >= 8) { "Connection password must contain at least 8 characters." }
            salt = Base64.getDecoder().decode(nonceBase64)
            require(salt.size == 24) { "Invalid Shik session nonce." }
            val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
            return try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        } finally {
            password.fill('\u0000')
            salt?.fill(0)
        }
    }

    fun clientProof(sessionKey: ByteArray, nonce: ByteArray, challenge: ByteArray): ByteArray {
        require(nonce.size == 24 && challenge.size == CHALLENGE_BYTES)
        return hmac(sessionKey, CLIENT_LABEL.toByteArray(Charsets.UTF_8) + nonce + challenge)
    }

    fun serverProof(sessionKey: ByteArray, nonce: ByteArray, challenge: ByteArray): ByteArray {
        require(nonce.size == 24 && challenge.size == CHALLENGE_BYTES)
        return hmac(sessionKey, SERVER_LABEL.toByteArray(Charsets.UTF_8) + nonce + challenge)
    }

    const val CHALLENGE_BYTES = 32

    fun constantTimeEquals(expected: ByteArray, actual: ByteArray): Boolean =
        MessageDigest.isEqual(expected, actual)

    private fun hmac(key: ByteArray, message: ByteArray): ByteArray {
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            mac.doFinal(message)
        } finally {
            message.fill(0)
        }
    }
}

/** One-time receiver credential registry. The key exists in memory only, for one short QR session. */
object ReceiverSessionRegistry {
    private data class Entry(val nonceBytes: ByteArray, val key: ByteArray, val expiresAtMillis: Long, var failures: Int = 0)
    private var entry: Entry? = null

    @Synchronized
    fun register(nonceBase64: String, sessionKey: ByteArray, expiresAtMillis: Long) {
        clear()
        val nonce = Base64.getDecoder().decode(nonceBase64)
        require(nonce.size == 24 && sessionKey.size == 32)
        entry = Entry(nonce, sessionKey.copyOf(), expiresAtMillis)
    }

    /** Returns a one-time copy of the key only after nonce, expiry and HMAC validation. */
    @Synchronized
    fun authenticate(
        nonce: ByteArray,
        challenge: ByteArray,
        proof: ByteArray,
        nowMillis: Long = System.currentTimeMillis()
    ): ByteArray? {
        val current = entry ?: return null
        if (nowMillis > current.expiresAtMillis || current.failures >= MAX_FAILURES ||
            nonce.size != 24 || challenge.size != TransferSessionCrypto.CHALLENGE_BYTES || proof.size != 32) {
            clear()
            return null
        }
        if (!TransferSessionCrypto.constantTimeEquals(current.nonceBytes, nonce)) {
            current.failures++
            return null
        }
        val expected = TransferSessionCrypto.clientProof(current.key, nonce, challenge)
        val valid = TransferSessionCrypto.constantTimeEquals(expected, proof)
        expected.fill(0)
        if (!valid) {
            current.failures++
            return null
        }
        val result = current.key.copyOf()
        clear()
        return result
    }

    @Synchronized
    fun clearIfMatches(nonceBase64: String) {
        val current = entry ?: return
        val candidate = runCatching { Base64.getDecoder().decode(nonceBase64) }.getOrNull() ?: return
        if (TransferSessionCrypto.constantTimeEquals(current.nonceBytes, candidate)) {
            clear()
        }
        candidate.fill(0)
    }

    @Synchronized
    fun clear() {
        entry?.nonceBytes?.fill(0)
        entry?.key?.fill(0)
        entry = null
    }

    private const val MAX_FAILURES = 5
}

/** Sender-side short-lived session material shared only with the service in the same app process. */
object SenderSessionStore {
    private var nonce: String? = null
    private var key: ByteArray? = null
    private var expiresAtMillis: Long = 0L

    @Synchronized
    fun set(nonceBase64: String, sessionKey: ByteArray, expiresAtMillis: Long) {
        clear()
        require(sessionKey.size == 32)
        nonce = nonceBase64
        key = sessionKey.copyOf()
        this.expiresAtMillis = expiresAtMillis
    }

    @Synchronized
    fun take(nonceBase64: String, nowMillis: Long = System.currentTimeMillis()): ByteArray? {
        val currentNonce = nonce
        val currentKey = key
        val valid = currentNonce == nonceBase64 && currentKey != null && nowMillis <= expiresAtMillis
        val result = if (valid) currentKey!!.copyOf() else null
        clear()
        return result
    }

    @Synchronized
    fun clear() {
        key?.fill(0)
        key = null
        nonce = null
        expiresAtMillis = 0L
    }
}
