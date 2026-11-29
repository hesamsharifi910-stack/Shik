package com.shik.app.transfer

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Explicit entry points for user-started sender and receiver foreground sessions. */
object TransferServiceController {
    fun startReceiver(
        context: Context,
        ipAddress: String,
        port: Int,
        nonce: String,
        sessionKey: ByteArray,
        expiresAtMillis: Long,
        peerName: String,
        localAvatarId: String = "blue",
        localPhotoUri: String? = null,
        activeRouteLabel: String = "",
        measuredLinkMbps: Int = 0
    ) {
        require(sessionKey.size == 32)
        ReceiverServiceKeyStore.set(nonce, sessionKey)
        val intent = Intent(context, ShikTransferService::class.java).apply {
            action = ShikTransferService.ACTION_START_RECEIVER
            putExtra(ShikTransferService.EXTRA_HOST, ipAddress)
            putExtra(ShikTransferService.EXTRA_PORT, port)
            putExtra(ShikTransferService.EXTRA_NONCE, nonce)
            putExtra(ShikTransferService.EXTRA_EXPIRES_AT, expiresAtMillis)
            putExtra(ShikTransferService.EXTRA_PEER_NAME, peerName)
            putExtra(ShikTransferService.EXTRA_LOCAL_AVATAR_ID, localAvatarId)
            putExtra(ShikTransferService.EXTRA_LOCAL_PHOTO_URI, localPhotoUri.orEmpty())
            putExtra(ShikTransferService.EXTRA_ROUTE_LABEL, activeRouteLabel)
            putExtra(ShikTransferService.EXTRA_LINK_MBPS, measuredLinkMbps)
        }
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (error: Throwable) {
            ReceiverServiceKeyStore.clearIfMatches(nonce)
            sessionKey.fill(0)
            throw error
        } finally {
            sessionKey.fill(0)
        }
    }

    fun startSender(
        context: Context,
        host: String,
        port: Int,
        nonce: String,
        sessionKey: ByteArray,
        expiresAtMillis: Long,
        peerName: String,
        peerAvatarId: String = "blue",
        senderName: String = "Shik",
        senderAvatarId: String = "blue",
        senderPhotoUri: String? = null,
        activeRouteLabel: String = "",
        measuredLinkMbps: Int = 0
    ) {
        require(sessionKey.size == 32)
        SenderSessionStore.set(nonce, sessionKey, expiresAtMillis)
        val intent = Intent(context, ShikTransferService::class.java).apply {
            action = ShikTransferService.ACTION_START_SENDER
            putExtra(ShikTransferService.EXTRA_HOST, host)
            putExtra(ShikTransferService.EXTRA_PORT, port)
            putExtra(ShikTransferService.EXTRA_NONCE, nonce)
            putExtra(ShikTransferService.EXTRA_EXPIRES_AT, expiresAtMillis)
            putExtra(ShikTransferService.EXTRA_PEER_NAME, peerName)
            putExtra(ShikTransferService.EXTRA_PEER_AVATAR_ID, peerAvatarId)
            putExtra(ShikTransferService.EXTRA_LOCAL_USER_NAME, senderName)
            putExtra(ShikTransferService.EXTRA_LOCAL_AVATAR_ID, senderAvatarId)
            putExtra(ShikTransferService.EXTRA_LOCAL_PHOTO_URI, senderPhotoUri.orEmpty())
            putExtra(ShikTransferService.EXTRA_ROUTE_LABEL, activeRouteLabel)
            putExtra(ShikTransferService.EXTRA_LINK_MBPS, measuredLinkMbps)
        }
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (error: Throwable) {
            SenderSessionStore.clear()
            throw error
        } finally {
            sessionKey.fill(0)
        }
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, ShikTransferService::class.java))
        SenderSessionStore.clear()
    }
}
