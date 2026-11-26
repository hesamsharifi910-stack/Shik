package com.shik.app.connection

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Password-derived authenticated QR envelope. The user password is never embedded in it. */
object CryptoUtils {
    private const val ITERATIONS = 310_000
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val MAX_AGE_SECONDS = 180L
    private const val MAX_FUTURE_SKEW_SECONDS = 30L
    private const val MAX_ENVELOPE_CHARS = 4_000
    private const val MAX_CIPHERTEXT_BYTES = 2_500
    private val AAD = "SHIK-QR-v1".toByteArray(Charsets.UTF_8)

    /** Consumes and clears [userPassword]. Call from Dispatchers.Default/IO, not the UI thread. */
    fun encrypt(payload: ShikConnectionPayload, userPassword: CharArray): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        var plaintext: ByteArray? = null
        var encrypted: ByteArray? = null
        try {
            require(userPassword.size >= MIN_PASSWORD_LENGTH) { "Connection password must contain at least 8 characters." }
            val key = deriveKey(userPassword, salt)
            val plaintextBytes = payload.toJson().toString().toByteArray(Charsets.UTF_8)
            plaintext = plaintextBytes
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(AAD)
            val encryptedBytes = cipher.doFinal(plaintextBytes)
            encrypted = encryptedBytes
            return JSONObject().apply {
                put("magic", "SHIK")
                put("version", 1)
                put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                put("ciphertext", Base64.encodeToString(encryptedBytes, Base64.NO_WRAP))
            }.toString().also { require(it.length <= MAX_ENVELOPE_CHARS) }
        } finally {
            plaintext?.fill(0)
            encrypted?.fill(0)
            userPassword.fill('\u0000')
            salt.fill(0)
            iv.fill(0)
        }
    }

    /** Consumes and clears [userPassword]. Call from Dispatchers.Default/IO, not the UI thread. */
    fun decrypt(
        envelope: String,
        userPassword: CharArray,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000
    ): ShikConnectionPayload {
        var plaintext: ByteArray? = null
        var ciphertext: ByteArray? = null
        var salt: ByteArray? = null
        var iv: ByteArray? = null
        try {
            require(userPassword.size >= MIN_PASSWORD_LENGTH) { "Connection password must contain at least 8 characters." }
            require(envelope.length in 1..MAX_ENVELOPE_CHARS) { "QR payload length is invalid." }
            val json = JSONObject(envelope)
            require(json.getString("magic") == "SHIK" && json.getInt("version") == 1) { "Unsupported Shik QR." }
            val decodedSalt = Base64.decode(json.getString("salt"), Base64.NO_WRAP)
            val decodedIv = Base64.decode(json.getString("iv"), Base64.NO_WRAP)
            val decodedCiphertext = Base64.decode(json.getString("ciphertext"), Base64.NO_WRAP)
            salt = decodedSalt
            iv = decodedIv
            ciphertext = decodedCiphertext
            require(decodedSalt.size == 16 && decodedIv.size == 12 && decodedCiphertext.size in 17..MAX_CIPHERTEXT_BYTES) {
                "QR cryptographic fields are invalid."
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(userPassword, decodedSalt), GCMParameterSpec(TAG_BITS, decodedIv))
            cipher.updateAAD(AAD)
            val plaintextBytes = cipher.doFinal(decodedCiphertext)
            plaintext = plaintextBytes
            val payload = ShikConnectionPayload.fromJson(JSONObject(String(plaintextBytes, Charsets.UTF_8)))
            require(isFresh(payload, nowEpochSeconds)) { "QR expired or device clock is invalid." }
            return payload
        } finally {
            plaintext?.fill(0)
            ciphertext?.fill(0)
            salt?.fill(0)
            iv?.fill(0)
            userPassword.fill('\u0000')
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        return try {
            val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try {
                SecretKeySpec(encoded, "AES")
            } finally {
                encoded.fill(0)
            }
        } finally {
            spec.clearPassword()
        }
    }

    fun isFresh(
        payload: ShikConnectionPayload,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000
    ): Boolean {
        val ageSeconds = nowEpochSeconds - payload.issuedAtEpochSeconds
        return ageSeconds in -MAX_FUTURE_SKEW_SECONDS..MAX_AGE_SECONDS
    }

    const val MIN_PASSWORD_LENGTH = 8
}
