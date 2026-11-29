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
    val receiverAvatarId: String = "blue",
    val lanIpAddress: String? = null,
    val lanPort: Int = 0,
    val routeHint: String = "Local Hotspot",
    val wifiLinkMbps: Int = 0
) {
    init {
        require(ssid.isNotBlank() && ssid.length <= 32)
        require(wifiPassword.length in 8..63 && wifiPassword.all { it.code in 0x20..0x7E })
        require(wifiSecurityMode == WIFI_SECURITY_WPA2 || wifiSecurityMode == WIFI_SECURITY_WPA3)
        require(isPrivateIpv4(ipAddress)) { "Receiver IP must be an RFC1918 private IPv4 address." }
        if (!lanIpAddress.isNullOrBlank()) {
            require(isPrivateIpv4(lanIpAddress)) { "Receiver LAN IP must be an RFC1918 private IPv4 address." }
        }
        require(port in 1..65535)
        require(lanPort in 0..65535)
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
        if (!lanIpAddress.isNullOrBlank()) {
            put("lanIpAddress", lanIpAddress)
            put("lanPort", if (lanPort in 1..65535) lanPort else port)
        }
        put("routeHint", routeHint.take(40))
        if (wifiLinkMbps > 0) {
            put("wifiLinkMbps", wifiLinkMbps)
        }
        put("version", 1)
    }

    companion object {
        const val WIFI_SECURITY_WPA2 = "wpa2-psk"
        const val WIFI_SECURITY_WPA3 = "wpa3-sae"

        fun isPrivateIpv4(address: String): Boolean {
            val octets = address.split('.')
            if (octets.size != 4) return false
            val parts = octets.map { it.toIntOrNull() ?: return false }
            if (parts.any { it !in 0..255 }) return false
            return parts[0] == 10 ||
                (parts[0] == 172 && parts[1] in 16..31) ||
                (parts[0] == 192 && parts[1] == 168)
        }

        fun fromJson(json: JSONObject): ShikConnectionPayload {
            require(json.optInt("version") == 1) { "Unsupported QR payload version." }
            val lanIp = json.optString("lanIpAddress", "").takeIf { it.isNotBlank() && isPrivateIpv4(it) }
            val lanPort = json.optInt("lanPort", 0).takeIf { it in 1..65535 } ?: 0
            return ShikConnectionPayload(
                ssid = json.getString("ssid"),
                wifiPassword = json.getString("wifiPassword"),
                wifiSecurityMode = json.getString("wifiSecurityMode"),
                ipAddress = json.getString("ipAddress"),
                port = json.getInt("port"),
                receiverUsername = json.getString("receiverUsername"),
                issuedAtEpochSeconds = json.getLong("issuedAt"),
                nonce = json.getString("nonce"),
                receiverAvatarId = json.optString("receiverAvatarId", "blue").ifBlank { "blue" },
                lanIpAddress = lanIp,
                lanPort = lanPort,
                routeHint = json.optString("routeHint", "Local Hotspot").ifBlank { "Local Hotspot" },
                wifiLinkMbps = json.optInt("wifiLinkMbps", 0).coerceAtLeast(0)
            )
        }
    }
}
