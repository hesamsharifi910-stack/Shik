package com.shik.app.transfer

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TransferChunkCryptoTest {
    private val random = SecureRandom()

    @Test
    fun multiChunkRoundTripPreservesAllBytes() {
        val key = ByteArray(32).also(random::nextBytes)
        val nonce = ByteArray(24).also(random::nextBytes)
        val source = ByteArray(2 * 1024 * 1024 + 73).also(random::nextBytes)
        val output = java.io.ByteArrayOutputStream()
        var offset = 0
        var chunkIndex = 0

        while (offset < source.size) {
            val count = minOf(TransferChunkCrypto.MAX_CHUNK_BYTES, source.size - offset)
            val encrypted = TransferChunkCrypto.encrypt(
                key, nonce, 0, "test.bin", source.size.toLong(), chunkIndex, source, offset, count
            )
            val plain = TransferChunkCrypto.decrypt(
                key, nonce, 0, "test.bin", source.size.toLong(), chunkIndex, count,
                encrypted.iv, encrypted.ciphertextAndTag
            )
            output.write(plain)
            plain.fill(0)
            encrypted.iv.fill(0)
            encrypted.ciphertextAndTag.fill(0)
            offset += count
            chunkIndex++
        }

        assertArrayEquals(source, output.toByteArray())
        key.fill(0)
        nonce.fill(0)
        source.fill(0)
    }

    @Test
    fun ciphertextTamperingIsRejected() {
        val key = ByteArray(32).also(random::nextBytes)
        val nonce = ByteArray(24).also(random::nextBytes)
        val plain = ByteArray(1024).also(random::nextBytes)
        val encrypted = TransferChunkCrypto.encrypt(key, nonce, 0, "x.dat", 1024, 0, plain)
        val tampered = encrypted.ciphertextAndTag.copyOf().also {
            it[it.lastIndex - 2] = (it[it.lastIndex - 2].toInt() xor 1).toByte()
        }

        assertThrows(AEADBadTagException::class.java) {
            TransferChunkCrypto.decrypt(key, nonce, 0, "x.dat", 1024, 0, 1024, encrypted.iv, tampered)
        }
    }

    @Test
    fun chunkCannotBeMovedToAnotherFileOrIndex() {
        val key = ByteArray(32).also(random::nextBytes)
        val nonce = ByteArray(24).also(random::nextBytes)
        val plain = ByteArray(128).also(random::nextBytes)
        val encrypted = TransferChunkCrypto.encrypt(key, nonce, 1, "photo.jpg", 128, 0, plain)

        assertThrows(AEADBadTagException::class.java) {
            TransferChunkCrypto.decrypt(key, nonce, 1, "other.jpg", 128, 0, 128, encrypted.iv, encrypted.ciphertextAndTag)
        }
        assertThrows(AEADBadTagException::class.java) {
            TransferChunkCrypto.decrypt(key, nonce, 1, "photo.jpg", 128, 1, 128, encrypted.iv, encrypted.ciphertextAndTag)
        }
    }
}
