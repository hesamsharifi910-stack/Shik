package com.shik.app.transfer

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.SecureRandom

class TransferSessionCryptoTest {
    @Test
    fun challengeBoundProofIsOneTimeAndCannotBeReplayed() {
        val random = SecureRandom()
        val nonce = ByteArray(24).also(random::nextBytes)
        val challenge = ByteArray(TransferSessionCrypto.CHALLENGE_BYTES).also(random::nextBytes)
        val password = "shik-test-password".toCharArray()
        val nonceEncoded = Base64.getEncoder().encodeToString(nonce)
        val key = TransferSessionCrypto.deriveSessionKey(password, nonceEncoded)
        val proof = TransferSessionCrypto.clientProof(key, nonce, challenge)

        ReceiverSessionRegistry.register(nonceEncoded, key, System.currentTimeMillis() + 60_000L)
        val accepted = ReceiverSessionRegistry.authenticate(nonce, challenge, proof)
        assertNotNull(accepted)
        assertArrayEquals(key, accepted)
        assertNull(ReceiverSessionRegistry.authenticate(nonce, challenge, proof))

        accepted?.fill(0)
        key.fill(0)
        nonce.fill(0)
        challenge.fill(0)
        proof.fill(0)
    }

    @Test
    fun proofForDifferentChallengeIsRejected() {
        val random = SecureRandom()
        val nonce = ByteArray(24).also(random::nextBytes)
        val challenge = ByteArray(TransferSessionCrypto.CHALLENGE_BYTES).also(random::nextBytes)
        val otherChallenge = ByteArray(TransferSessionCrypto.CHALLENGE_BYTES).also(random::nextBytes)
        val nonceEncoded = Base64.getEncoder().encodeToString(nonce)
        val key = TransferSessionCrypto.deriveSessionKey("shik-test-password".toCharArray(), nonceEncoded)
        val proof = TransferSessionCrypto.clientProof(key, nonce, challenge)

        ReceiverSessionRegistry.register(nonceEncoded, key, System.currentTimeMillis() + 60_000L)
        assertNull(ReceiverSessionRegistry.authenticate(nonce, otherChallenge, proof))
        assertNotNull(ReceiverSessionRegistry.authenticate(nonce, challenge, proof))

        ReceiverSessionRegistry.clear()
        key.fill(0)
        nonce.fill(0)
        challenge.fill(0)
        otherChallenge.fill(0)
        proof.fill(0)
    }
}
