package com.shik.app.connection

import android.util.Base64
import org.json.JSONObject

/** Decrypted connection details are short-lived in-memory values only. */
data class ShikConnectionPayload(
    val ssid: String,
    val wifiPassword: String,
    val wifiSecurityMode: String,
    val ipAddress: String,
    val port: Int,
    val receiverUsername: String,
    val issuedAtEpochSeconds: Long,
    val nonce: String,
    val receiverAvatarId: String = "blue"
) {
    init {
        require(ssid.isNotBlank() && ssid.length <= 32)
        require(wifiPassword.length in 8..63 && wifiPassword.all { it.code in 0x20..0x7E })
        require(wifiSecurityMode == WIFI_SECURITY_WPA2 || wifiSecurityMode == WIFI_SECURITY_WPA3)
        val octets = ipAddress.split('.')
        require(octets.size == 4 && octets.all { it.toIntOrNull()?.let { octet -> octet in 0..255 } == true })
        val parts = octets.map { it.toInt() }
        val isPrivateIpv4 = parts[0] == 10 ||
            (parts[0] == 172 && parts[1] in 16..31) ||
            (parts[0] == 192 && parts[1] == 168)
        require(isPrivateIpv4) { "Receiver IP must be an RFC1918 private IPv4 address." }
        require(port in 1..65535)
        require(receiverUsername.isNotBlank() && receiverUsername.length <= 64)
        require(issuedAtEpochSeconds > 0L)
        val nonceBytes = Base64.decode(nonce, Base64.NO_WRAP)
        require(nonceBytes.size == 24) { "Nonce must contain 192 random bits." }
        nonceBytes.fill(0)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("ssid", ssid)
        put("wifiPassword", wifiPassword)
        put("wifiSecurityMode", wifiSecurityMode)
        put("ipAddress", ipAddress)
        put("port", port)
        put("receiverUsername", receiverUsername)
        put("issuedAt", issuedAtEpochSeconds)
        put("nonce", nonce)
        put("receiverAvatarId", receiverAvatarId.take(24).ifBlank { "blue" })
        put("version", 1)
    }

    companion object {
        const val WIFI_SECURITY_WPA2 = "wpa2-psk"
        const val WIFI_SECURITY_WPA3 = "wpa3-sae"

        fun fromJson(json: JSONObject): ShikConnectionPayload {
            require(json.optInt("version") == 1) { "Unsupported QR payload version." }
            return ShikConnectionPayload(
                ssid = json.getString("ssid"),
                wifiPassword = json.getString("wifiPassword"),
                wifiSecurityMode = json.getString("wifiSecurityMode"),
                ipAddress = json.getString("ipAddress"),
                port = json.getInt("port"),
                receiverUsername = json.getString("receiverUsername"),
                issuedAtEpochSeconds = json.getLong("issuedAt"),
                nonce = json.getString("nonce"),
                receiverAvatarId = json.optString("receiverAvatarId", "blue").ifBlank { "blue" }
            )
        }
    }
}
