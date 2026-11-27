package com.shik.app.transfer

/** Short-lived in-process handoff from the receiver UI to the started foreground service. */
object ReceiverServiceKeyStore {
    private var nonce: String? = null
    private var key: ByteArray? = null

    @Synchronized
    fun set(nonceBase64: String, sessionKey: ByteArray) {
        clear()
        require(sessionKey.size == 32)
        nonce = nonceBase64
        key = sessionKey.copyOf()
    }

    @Synchronized
    fun take(nonceBase64: String): ByteArray {
        val valid = nonce == nonceBase64 && key != null
        val result = if (valid) key!!.copyOf() else null
        clear()
        return result ?: throw IllegalStateException("Receiver session key is missing or does not match this QR.")
    }

    @Synchronized
    fun clearIfMatches(nonceBase64: String) {
        if (nonce == nonceBase64) clear()
    }

    @Synchronized
    fun clear() {
        key?.fill(0)
        key = null
        nonce = null
    }
}
