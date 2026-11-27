package com.shik.app.transfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.shik.app.MainActivity
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Foreground owner for a user-initiated local-device transfer or receiver session. */
class ShikTransferService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private var notifier: ScheduledExecutorService? = null
    private lateinit var engine: SocketTransferEngine
    private var transferWakeLock: PowerManager.WakeLock? = null
    private var transferWifiLock: WifiManager.WifiLock? = null
    @Volatile private var activeNonce: String? = null

    override fun onCreate() {
        super.onCreate()
        engine = SocketTransferEngine(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_CANCEL) {
            engine.cancel()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val role = if (intent.action == ACTION_START_RECEIVER) TransferRole.RECEIVER else TransferRole.SENDER
        startAsForeground(role)
        acquireTransferWakeLock()
        acquireTransferWifiLock()
        startNotificationUpdates(role)

        when (intent.action) {
            ACTION_START_RECEIVER -> {
                val host = intent.getStringExtra(EXTRA_HOST).orEmpty()
                val port = intent.getIntExtra(EXTRA_PORT, -1)
                val nonce = intent.getStringExtra(EXTRA_NONCE).orEmpty()
                val expiry = intent.getLongExtra(EXTRA_EXPIRES_AT, 0L)
                val peer = intent.getStringExtra(EXTRA_PEER_NAME).orEmpty()
                val localAvatarId = intent.getStringExtra(EXTRA_LOCAL_AVATAR_ID).orEmpty().ifBlank { "blue" }
                val localPhotoUri = intent.getStringExtra(EXTRA_LOCAL_PHOTO_URI)?.takeIf { it.isNotBlank() }
                activeNonce = nonce
                val serviceStartId = startId
                worker.execute {
                    try {
                        engine.serve(
                            bindAddress = host,
                            preferredPort = port,
                            nonceBase64 = nonce,
                            expiresAtMillis = expiry,
                            localName = peer,
                            localAvatarId = localAvatarId,
                            localPhotoUri = localPhotoUri
                        )
                    } catch (error: Throwable) {
                        if (TransferProgressStore.state.value.status !in setOf(TransferStatus.COMPLETED, TransferStatus.CANCELLED, TransferStatus.FAILED)) {
                            if (engine.isCancelled() || error is java.io.InterruptedIOException || Thread.currentThread().isInterrupted) {
                                TransferProgressStore.cancel("Receiver session cancelled.")
                            } else {
                                TransferProgressStore.fail(error.localizedMessage ?: "Receiver session failed.", TransferRole.RECEIVER)
                            }
                        }
                    } finally {
                        ReceiverServiceKeyStore.clearIfMatches(nonce)
                        stopSelf(serviceStartId)
                    }
                }
            }
            ACTION_START_SENDER -> {
                val host = intent.getStringExtra(EXTRA_HOST).orEmpty()
                val port = intent.getIntExtra(EXTRA_PORT, -1)
                val nonce = intent.getStringExtra(EXTRA_NONCE).orEmpty()
                val key = SenderSessionStore.take(nonce) ?: ByteArray(0)
                val expiry = intent.getLongExtra(EXTRA_EXPIRES_AT, 0L)
                val peer = intent.getStringExtra(EXTRA_PEER_NAME).orEmpty()
                val peerAvatarId = intent.getStringExtra(EXTRA_PEER_AVATAR_ID).orEmpty().ifBlank { "blue" }
                val senderName = intent.getStringExtra(EXTRA_LOCAL_USER_NAME).orEmpty()
                val senderAvatarId = intent.getStringExtra(EXTRA_LOCAL_AVATAR_ID).orEmpty().ifBlank { "blue" }
                val senderPhotoUri = intent.getStringExtra(EXTRA_LOCAL_PHOTO_URI)?.takeIf { it.isNotBlank() }
                activeNonce = nonce
                val serviceStartId = startId
                worker.execute {
                    try {
                        engine.send(
                            host = host,
                            port = port,
                            nonceBase64 = nonce,
                            sessionKey = key,
                            expiresAtMillis = expiry,
                            peerName = peer,
                            peerAvatarId = peerAvatarId,
                            senderName = senderName,
                            senderAvatarId = senderAvatarId,
                            senderPhotoUri = senderPhotoUri
                        )
                    } catch (error: Throwable) {
                        if (TransferProgressStore.state.value.status !in setOf(TransferStatus.CANCELLED, TransferStatus.COMPLETED)) {
                            if (engine.isCancelled() || error is java.io.InterruptedIOException || Thread.currentThread().isInterrupted) {
                                TransferProgressStore.cancel("Sender transfer cancelled.")
                            } else {
                                TransferProgressStore.fail(error.localizedMessage ?: "Sender transfer failed.", TransferRole.SENDER)
                            }
                        }
                        key.fill(0)
                    } finally {
                        key.fill(0)
                        stopSelf(serviceStartId)
                    }
                }
            }
            else -> {
                TransferProgressStore.fail("Unknown transfer service action.")
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground(role: TransferRole) {
        val initial = buildNotification(role, TransferProgressStore.state.value)
        val typeMask = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        ServiceCompat.startForeground(this, NOTIFICATION_ID, initial, typeMask)
    }

    private fun acquireTransferWakeLock() {
        if (transferWakeLock?.isHeld == true) return
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        transferWakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Shik:Transfer").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun acquireTransferWifiLock() {
        if (transferWifiLock?.isHeld == true) return
        val wifiManager = getSystemService(WifiManager::class.java) ?: return
        transferWifiLock = wifiManager.createWifiLock(
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY,
            "Shik:TransferWifi"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseTransferWifiLock() {
        transferWifiLock?.let { lock ->
            if (lock.isHeld) runCatching { lock.release() }
        }
        transferWifiLock = null
    }

    private fun releaseTransferWakeLock() {
        transferWakeLock?.let { lock ->
            if (lock.isHeld) runCatching { lock.release() }
        }
        transferWakeLock = null
    }

    private fun startNotificationUpdates(role: TransferRole) {
        notifier?.shutdownNow()
        notifier = Executors.newSingleThreadScheduledExecutor().also { scheduler ->
            scheduler.scheduleAtFixedRate({
                val notification = buildNotification(role, TransferProgressStore.state.value)
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
            }, 1L, 1L, TimeUnit.SECONDS)
        }
    }

    private fun buildNotification(role: TransferRole, progress: TransferProgress): Notification {
        val openIntent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val contentIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (role == TransferRole.RECEIVER) "Shik · Receiving" else "Shik · Sending"
        val description = progress.message.ifBlank { "Keeping your local transfer active." }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(if (role == TransferRole.RECEIVER) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(description.take(120))
            .setContentIntent(contentIntent)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(progress.status !in setOf(TransferStatus.COMPLETED, TransferStatus.FAILED, TransferStatus.CANCELLED))
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.percent, progress.totalBytes <= 0L && progress.status !in setOf(TransferStatus.COMPLETED, TransferStatus.FAILED))
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Shik transfers", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Notifications for local Shik file transfers"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        engine.cancel()
        activeNonce?.let { nonce ->
            ReceiverServiceKeyStore.clearIfMatches(nonce)
            ReceiverSessionRegistry.clearIfMatches(nonce)
        }
        SenderSessionStore.clear()
        notifier?.shutdownNow()
        releaseTransferWakeLock()
        releaseTransferWifiLock()
        worker.shutdownNow()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START_RECEIVER = "com.shik.app.transfer.START_RECEIVER"
        const val ACTION_START_SENDER = "com.shik.app.transfer.START_SENDER"
        const val ACTION_CANCEL = "com.shik.app.transfer.CANCEL"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_NONCE = "nonce"
        const val EXTRA_EXPIRES_AT = "expires_at"
        const val EXTRA_PEER_NAME = "peer_name"
        const val EXTRA_PEER_AVATAR_ID = "peer_avatar_id"
        const val EXTRA_LOCAL_USER_NAME = "local_user_name"
        const val EXTRA_LOCAL_AVATAR_ID = "local_avatar_id"
        const val EXTRA_LOCAL_PHOTO_URI = "local_photo_uri"
        private const val CHANNEL_ID = "shik_transfer_channel"
        private const val NOTIFICATION_ID = 45873
    }
}
