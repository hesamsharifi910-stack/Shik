package com.shik.app.transfer

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A separately authenticated AES-GCM frame for one transfer chunk. */
data class EncryptedTransferChunk(
    val iv: ByteArray,
    val ciphertextAndTag: ByteArray
)

/**
 * Pure-JVM chunk crypto shared by sender and receiver. Each 64 KiB frame has an independent
 * 96-bit IV and GCM tag. The metadata tuple is authenticated as AAD, preventing chunk reorder,
 * cross-file substitution, truncation/relabeling and size tampering.
 */
object TransferChunkCrypto {
    const val IV_BYTES = 12
    const val TAG_BYTES = 16
    const val MAX_CHUNK_BYTES = 65_536
    private const val TAG_BITS = TAG_BYTES * 8
    private val secureRandom = SecureRandom()

    fun encrypt(
        sessionKey: ByteArray,
        nonce: ByteArray,
        fileIndex: Int,
        fileName: String,
        fileSize: Long,
        chunkIndex: Int,
        plain: ByteArray,
        offset: Int = 0,
        length: Int = plain.size
    ): EncryptedTransferChunk {
        validate(sessionKey, nonce, fileIndex, fileName, fileSize, chunkIndex, length)
        require(offset >= 0 && offset + length <= plain.size) { "Invalid plaintext range." }
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad(nonce, fileIndex, fileName, fileSize, chunkIndex, length))
            EncryptedTransferChunk(iv, cipher.doFinal(plain, offset, length))
        } catch (error: Throwable) {
            iv.fill(0)
            throw error
        }
    }

    @Throws(AEADBadTagException::class)
    fun decrypt(
        sessionKey: ByteArray,
        nonce: ByteArray,
        fileIndex: Int,
        fileName: String,
        fileSize: Long,
        chunkIndex: Int,
        plainLength: Int,
        iv: ByteArray,
        ciphertextAndTag: ByteArray
    ): ByteArray {
        validate(sessionKey, nonce, fileIndex, fileName, fileSize, chunkIndex, plainLength)
        require(iv.size == IV_BYTES) { "Invalid AES-GCM IV length." }
        require(ciphertextAndTag.size == plainLength + TAG_BYTES) { "Invalid AES-GCM frame length." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad(nonce, fileIndex, fileName, fileSize, chunkIndex, plainLength))
        return cipher.doFinal(ciphertextAndTag).also {
            require(it.size == plainLength) { "Decrypted chunk length mismatch." }
        }
    }

    private fun aad(
        nonce: ByteArray,
        fileIndex: Int,
        fileName: String,
        fileSize: Long,
        chunkIndex: Int,
        plainLength: Int
    ): ByteArray {
        val encodedNonce = Base64.getEncoder().encodeToString(nonce)
        return "SHIK-CHUNK-v2|$encodedNonce|$fileIndex|$fileName|$fileSize|$chunkIndex|$plainLength"
            .toByteArray(Charsets.UTF_8)
    }

    private fun validate(
        sessionKey: ByteArray,
        nonce: ByteArray,
        fileIndex: Int,
        fileName: String,
        fileSize: Long,
        chunkIndex: Int,
        plainLength: Int
    ) {
        require(sessionKey.size == 32) { "Session key must be 256 bits." }
        require(nonce.size == 24) { "Session nonce must be 192 bits." }
        require(fileIndex >= 0 && chunkIndex >= 0) { "Invalid file or chunk index." }
        require(fileName.isNotBlank() && fileName.length <= 120) { "Invalid transfer file name." }
        require(fileSize >= 0L && plainLength in 1..MAX_CHUNK_BYTES) { "Invalid chunk size." }
    }
}
