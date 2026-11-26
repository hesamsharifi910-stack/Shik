package com.shik.app.connection

/**
 * Process-local replay guard for QR nonces accepted by the sender side.
 * The receiver's authoritative one-time check is enforced by ReceiverSessionRegistry during TCP authentication.
 */
object QrReplayGuard {
    private const val MAX_ENTRIES = 512
    private const val RETENTION_MILLIS = 10 * 60 * 1000L
    private val consumed = LinkedHashMap<String, Long>()

    @Synchronized
    fun isAvailable(nonce: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (nonce.isBlank() || nonce.length > 128) return false
        val expired = consumed.entries.filter { nowMillis - it.value > RETENTION_MILLIS }.map { it.key }
        expired.forEach(consumed::remove)
        return nonce !in consumed
    }

    @Synchronized
    fun consume(nonce: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (nonce.isBlank() || nonce.length > 128) return false
        val expired = consumed.entries.filter { nowMillis - it.value > RETENTION_MILLIS }.map { it.key }
        expired.forEach(consumed::remove)
        if (nonce in consumed) return false
        consumed[nonce] = nowMillis
        while (consumed.size > MAX_ENTRIES) {
            val oldest = consumed.entries.firstOrNull()?.key ?: break
            consumed.remove(oldest)
        }
        return true
    }

    @Synchronized
    fun clear() = consumed.clear()
}
