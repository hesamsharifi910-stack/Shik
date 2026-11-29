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
 * Pure-JVM chunk crypto shared by sender and receiver. Up to 512 KiB frames, each with an independent
 * 96-bit IV and GCM tag. The metadata tuple is authenticated as AAD, preventing chunk reorder,
 * cross-file substitution, truncation/relabeling and size tampering.
 */
object TransferChunkCrypto {
    const val IV_BYTES = 12
    const val TAG_BYTES = 16
    const val MAX_CHUNK_BYTES = 524_288
    private const val TAG_BITS = TAG_BYTES * 8

    private val cipherLocal: ThreadLocal<Cipher> = ThreadLocal.withInitial {
        Cipher.getInstance("AES/GCM/NoPadding")
    }
    private val secureRandomLocal: ThreadLocal<SecureRandom> = ThreadLocal.withInitial {
        SecureRandom()
    }

    /** Caches the SecretKeySpec and pre-encoded UTF-8 AAD prefix for zero-allocation per-chunk crypto. */
    class FileCryptoContext(
        sessionKey: ByteArray,
        nonce: ByteArray,
        private val fileIndex: Int,
        private val fileName: String,
        private val fileSize: Long
    ) {
        private val keySpec: SecretKeySpec
        private val aadPrefixLen: Int
        private val aadBuffer: ByteArray

        init {
            require(sessionKey.size == 32) { "Session key must be 256 bits." }
            require(nonce.size == 24) { "Session nonce must be 192 bits." }
            require(fileIndex >= 0) { "Invalid file or chunk index." }
            require(fileName.isNotBlank() && fileName.length <= 120) { "Invalid transfer file name." }
            require(fileSize >= 0L) { "Invalid chunk size." }
            keySpec = SecretKeySpec(sessionKey, "AES")
            val encodedNonce = Base64.getEncoder().encodeToString(nonce)
            val prefixBytes = "SHIK-CHUNK-v2|$encodedNonce|$fileIndex|$fileName|$fileSize|".toByteArray(Charsets.UTF_8)
            aadPrefixLen = prefixBytes.size
            aadBuffer = ByteArray(aadPrefixLen + 32)
            System.arraycopy(prefixBytes, 0, aadBuffer, 0, aadPrefixLen)
        }

        private fun populateAad(chunkIndex: Int, plainLength: Int): Int {
            var pos = writeUnsignedIntAscii(chunkIndex, aadBuffer, aadPrefixLen)
            aadBuffer[pos++] = '|'.code.toByte()
            pos = writeUnsignedIntAscii(plainLength, aadBuffer, pos)
            return pos
        }

        fun encryptInto(
            chunkIndex: Int,
            plain: ByteArray,
            offset: Int,
            length: Int,
            outIv: ByteArray,
            outCiphertextAndTag: ByteArray
        ): Int {
            require(chunkIndex >= 0) { "Invalid file or chunk index." }
            require(length in 1..MAX_CHUNK_BYTES) { "Invalid chunk size." }
            require(offset >= 0 && offset + length <= plain.size) { "Invalid plaintext range." }
            require(outIv.size == IV_BYTES) { "Output IV buffer must be $IV_BYTES bytes." }
            require(outCiphertextAndTag.size >= length + TAG_BYTES) { "Output ciphertext buffer too small." }
            secureRandomLocal.get().nextBytes(outIv)
            val cipher = cipherLocal.get()
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, outIv))
            val aadLen = populateAad(chunkIndex, length)
            cipher.updateAAD(aadBuffer, 0, aadLen)
            return cipher.doFinal(plain, offset, length, outCiphertextAndTag, 0)
        }

        @Throws(AEADBadTagException::class)
        fun decryptInto(
            chunkIndex: Int,
            plainLength: Int,
            iv: ByteArray,
            ciphertextAndTag: ByteArray,
            ciphertextLength: Int,
            outPlain: ByteArray,
            outOffset: Int = 0
        ): Int {
            require(chunkIndex >= 0) { "Invalid file or chunk index." }
            require(plainLength in 1..MAX_CHUNK_BYTES) { "Invalid chunk size." }
            require(iv.size == IV_BYTES) { "Invalid AES-GCM IV length." }
            require(ciphertextLength == plainLength + TAG_BYTES && ciphertextLength <= ciphertextAndTag.size) {
                "Invalid AES-GCM frame length."
            }
            require(outOffset >= 0 && outOffset + plainLength <= outPlain.size) {
                "Output plaintext buffer too small."
            }
            val cipher = cipherLocal.get()
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, iv))
            val aadLen = populateAad(chunkIndex, plainLength)
            cipher.updateAAD(aadBuffer, 0, aadLen)
            val written = cipher.doFinal(ciphertextAndTag, 0, ciphertextLength, outPlain, outOffset)
            require(written == plainLength) { "Decrypted chunk length mismatch." }
            return written
        }

        fun encrypt(
            chunkIndex: Int,
            plain: ByteArray,
            offset: Int = 0,
            length: Int = plain.size
        ): EncryptedTransferChunk {
            val iv = ByteArray(IV_BYTES)
            val cipherOut = ByteArray(length + TAG_BYTES)
            return try {
                val written = encryptInto(chunkIndex, plain, offset, length, iv, cipherOut)
                val finalCipher = if (written == cipherOut.size) cipherOut else cipherOut.copyOf(written)
                EncryptedTransferChunk(iv, finalCipher)
            } catch (error: Throwable) {
                iv.fill(0)
                cipherOut.fill(0)
                throw error
            }
        }

        @Throws(AEADBadTagException::class)
        fun decrypt(
            chunkIndex: Int,
            plainLength: Int,
            iv: ByteArray,
            ciphertextAndTag: ByteArray
        ): ByteArray {
            val outPlain = ByteArray(plainLength)
            return try {
                decryptInto(chunkIndex, plainLength, iv, ciphertextAndTag, ciphertextAndTag.size, outPlain, 0)
                outPlain
            } catch (error: Throwable) {
                outPlain.fill(0)
                throw error
            }
        }
    }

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
        val iv = ByteArray(IV_BYTES).also(secureRandomLocal.get()::nextBytes)
        return try {
            val cipher = cipherLocal.get()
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
        val cipher = cipherLocal.get()
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad(nonce, fileIndex, fileName, fileSize, chunkIndex, plainLength))
        return cipher.doFinal(ciphertextAndTag).also {
            require(it.size == plainLength) { "Decrypted chunk length mismatch." }
        }
    }

    private fun writeUnsignedIntAscii(value: Int, dst: ByteArray, startOffset: Int): Int {
        if (value == 0) {
            dst[startOffset] = '0'.code.toByte()
            return startOffset + 1
        }
        var n = value
        var len = 0
        var tmp = n
        while (tmp > 0) {
            tmp /= 10
            len++
        }
        var idx = startOffset + len - 1
        while (n > 0) {
            dst[idx--] = ('0'.code + (n % 10)).toByte()
            n /= 10
        }
        return startOffset + len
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
