package com.shik.app.connection

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.shik.app.ui.locale.shikString
import com.shik.app.profile.ProfileAvatar
import com.shik.app.transfer.TransferProgressScreen
import com.shik.app.transfer.TransferProgressStore
import com.shik.app.transfer.TransferRole
import com.shik.app.transfer.TransferStatus
import com.shik.app.transfer.TransferServiceController
import com.shik.app.transfer.TransferSessionCrypto
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import android.os.SystemClock

private const val SERVER_READY_TIMEOUT_MS = 20_000L

@Composable
fun ReceiverWaitScreen(
    username: String,
    profilePictureUri: String?,
    presetAvatarId: String,
    connectionPassword: String?,
    networkManager: ShikNetworkManager,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val screenActive = remember { AtomicBoolean(true) }
    val isPersian = shikString("fa", "en") == "fa"
    val transferProgress by TransferProgressStore.state.collectAsStateWithLifecycle()
    var qr by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pendingQr by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var status by remember { mutableStateOf(shikString("در حال آماده‌سازی شبکه محلی…", "Preparing local Wi-Fi network…")) }
    var failed by remember { mutableStateOf(false) }
    var permissionReady by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var restartToken by remember { mutableIntStateOf(0) }
    var expiresAtMillis by remember { mutableLongStateOf(0L) }
    var remainingSeconds by remember { mutableLongStateOf(180L) }

    val nearbyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionReady = it
        if (!it) {
            status = if (isPersian) "برای ایجاد شبکه محلی، اجازه دستگاه‌های نزدیک لازم است." else "Nearby devices permission is required to start the local network."
            failed = true
        }
    }

    DisposableEffect(networkManager) {
        screenActive.set(true)
        onDispose {
            screenActive.set(false)
            TransferServiceController.stop(context)
            TransferProgressStore.reset()
            networkManager.stopReceiverHotspot()
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !permissionReady) {
            nearbyPermission.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
    }

    LaunchedEffect(connectionPassword, permissionReady, restartToken, isPersian) {
        TransferServiceController.stop(context)
        TransferProgressStore.reset()
        networkManager.stopReceiverHotspot()
        qr = null
        pendingQr = null
        failed = false
        expiresAtMillis = 0L
        status = if (isPersian) "در حال آماده‌سازی شبکه محلی…" else "Preparing local Wi-Fi network…"
        if (connectionPassword.isNullOrBlank() || connectionPassword.length < CryptoUtils.MIN_PASSWORD_LENGTH) {
            status = if (isPersian) "رمز اتصال باید حداقل ۸ نویسه داشته باشد. آن را در تنظیمات پروفایل تغییر بده." else "Connection password must be at least 8 characters. Update it in profile settings."
            failed = true
        } else if (!permissionReady) {
            status = if (isPersian) "برای ایجاد شبکه محلی، اجازه دستگاه‌های نزدیک لازم است." else "Nearby devices permission is required to start the local network."
            failed = true
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            networkManager.startReceiverHotspot(
                onHotspotStopped = {
                    if (screenActive.get()) {
                        scope.launch(Dispatchers.Main.immediate) {
                            qr = null
                            failed = true
                            status = if (isPersian) "هات‌اسپات توسط سیستم متوقف شد. یک QR تازه بساز." else "The hotspot was stopped by Android. Generate a fresh QR code."
                        }
                    }
                }
            ) { result ->
                if (!screenActive.get()) return@startReceiverHotspot
                result.onSuccess { info ->
                    scope.launch(Dispatchers.Default) {
                        val generated = runCatching {
                            val nonceBytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
                            val nonce = Base64.encodeToString(nonceBytes, Base64.NO_WRAP)
                            nonceBytes.fill(0)
                            val payload = ShikConnectionPayload(
                                ssid = info.ssid,
                                wifiPassword = info.password,
                                wifiSecurityMode = info.securityMode,
                                ipAddress = info.ipAddress,
                                port = info.port,
                                receiverUsername = username.ifBlank { "Shik" },
                                issuedAtEpochSeconds = System.currentTimeMillis() / 1000,
                                nonce = nonce
                            )
                            val envelope = CryptoUtils.encrypt(payload, connectionPassword.toCharArray())
                            val bitmap = QrCodeGenerator.generate(envelope)
                            val sessionKey = TransferSessionCrypto.deriveSessionKey(connectionPassword.toCharArray(), payload.nonce)
                            Triple(bitmap, payload, sessionKey)
                        }
                        withContext(Dispatchers.Main.immediate) {
                            if (!screenActive.get()) {
                                networkManager.stopReceiverHotspot()
                                return@withContext
                            }
                            generated.onSuccess { (bitmap, payload, sessionKey) ->
                                val expiresAt = payload.issuedAtEpochSeconds * 1000L + 180_000L
                                runCatching {
                                    TransferServiceController.startReceiver(
                                        context = context,
                                        ipAddress = info.ipAddress,
                                        port = info.port,
                                        nonce = payload.nonce,
                                        sessionKey = sessionKey,
                                        expiresAtMillis = expiresAt,
                                        peerName = payload.receiverUsername
                                    )
                                }.onSuccess {
                                    // Keep the bitmap private until the service reports its TCP listener is bound.
                                    pendingQr = bitmap
                                    qr = null
                                    expiresAtMillis = expiresAt
                                    remainingSeconds = 180L
                                    status = if (isPersian) "در حال آماده‌سازی سرور انتقال…" else "Preparing the transfer server…"
                                }.onFailure { serviceError ->
                                    sessionKey.fill(0)
                                    networkManager.stopReceiverHotspot()
                                    status = serviceError.localizedMessage ?: if (isPersian) "راه‌اندازی سرویس انتقال ناموفق بود." else "Could not start the transfer service."
                                    failed = true
                                }
                            }.onFailure { error ->
                                networkManager.stopReceiverHotspot()
                                status = error.localizedMessage ?: if (isPersian) "ساخت QR ناموفق بود." else "Could not generate the QR code."
                                failed = true
                            }
                        }
                    }
                }.onFailure { error ->
                    qr = null
                    status = error.localizedMessage ?: if (isPersian) "ساخت شبکه ناموفق بود." else "Could not start the local network."
                    failed = true
                }
            }
        } else {
            status = if (isPersian) "این نسخه اندروید برای ایجاد شبکه محلی پشتیبانی نمی‌شود." else "This Android version does not support local-only hotspot mode."
            failed = true
        }
    }

    LaunchedEffect(expiresAtMillis, pendingQr) {
        if (expiresAtMillis <= 0L || pendingQr == null) return@LaunchedEffect
        val serverReady = withContext(Dispatchers.Default) {
            val deadline = SystemClock.elapsedRealtime() + SERVER_READY_TIMEOUT_MS
            while (SystemClock.elapsedRealtime() < deadline) {
                val state = TransferProgressStore.state.value
                if (state.role == TransferRole.RECEIVER && state.status == TransferStatus.WAITING) return@withContext true
                if (state.role == TransferRole.RECEIVER && state.status in setOf(TransferStatus.FAILED, TransferStatus.CANCELLED)) return@withContext false
                delay(100L)
            }
            false
        }
        if (!screenActive.get()) return@LaunchedEffect
        if (serverReady) {
            qr = pendingQr
            pendingQr = null
            status = if (isPersian) "شبکه و سرور انتقال آماده‌اند؛ کد را با گوشی فرستنده اسکن کن." else "The local network and transfer server are ready. Scan this code with the sender phone."
        } else {
            TransferServiceController.stop(context)
            networkManager.stopReceiverHotspot()
            qr = null
            pendingQr = null
            failed = true
            status = if (isPersian) "سرور انتقال در زمان مجاز آماده نشد. دوباره تلاش کن." else "The transfer server did not become ready in time. Try again."
        }
    }

    LaunchedEffect(expiresAtMillis, transferProgress.status) {
        if (expiresAtMillis <= 0L) return@LaunchedEffect
        if (transferProgress.role == TransferRole.RECEIVER && transferProgress.status in setOf(
                TransferStatus.AUTHENTICATING, TransferStatus.TRANSFERRING,
                TransferStatus.PROCESSING, TransferStatus.COMPLETED
            )) return@LaunchedEffect
        while (true) {
            val remaining = ((expiresAtMillis - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            remainingSeconds = remaining
            if (remaining == 0L) {
                TransferServiceController.stop(context)
                networkManager.stopReceiverHotspot()
                qr = null
                status = if (isPersian) "اعتبار QR تمام شد. برای تولید کد تازه، دوباره تلاش کن." else "QR expired. Generate a new code to continue."
                failed = true
                break
            }
            delay(1_000L)
        }
    }

    if (transferProgress.role == TransferRole.RECEIVER && transferProgress.status in setOf(
            TransferStatus.AUTHENTICATING, TransferStatus.TRANSFERRING,
            TransferStatus.PROCESSING, TransferStatus.COMPLETED,
            TransferStatus.FAILED, TransferStatus.CANCELLED
        )) {
        TransferProgressScreen(
            onBack = onBack,
            onCancel = {
                TransferServiceController.stop(context)
                networkManager.stopReceiverHotspot()
                TransferProgressStore.cancel()
            }
        )
        return
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFFF2F8FF)).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(shikString("بازگشت", "Back")) }
            Spacer(Modifier.weight(1f))
            Text(shikString("دریافت فایل", "Receive files"), style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileAvatar(profilePictureUri, presetAvatarId, size = 52.dp)
            Text(username.ifBlank { "Shik" }, style = MaterialTheme.typography.titleMedium, color = Color(0xFF173B86))
        }
        val serverReady = transferProgress.role == TransferRole.RECEIVER && transferProgress.status == TransferStatus.WAITING
        if (qr != null && !serverReady) {
            CircularProgressIndicator()
        } else qr?.let { bitmap ->
            Surface(shape = RoundedCornerShape(24.dp), color = Color.White, shadowElevation = 8.dp) {
                Image(
                    bitmap.asImageBitmap(),
                    contentDescription = shikString("کد اتصال شیک", "Shik connection QR"),
                    modifier = Modifier.size(280.dp).padding(12.dp)
                )
            }
            Text("${remainingSeconds / 60}:${(remainingSeconds % 60).toString().padStart(2, '0')}", color = Color(0xFF173B86), style = MaterialTheme.typography.titleMedium)
        } ?: if (!failed) CircularProgressIndicator() else Spacer(Modifier.height(4.dp))
        Text(status, textAlign = TextAlign.Center, color = if (failed) MaterialTheme.colorScheme.error else Color(0xFF173B86))
        if (transferProgress.role == TransferRole.RECEIVER && transferProgress.status == TransferStatus.WAITING) {
            Text(
                shikString("سرور انتقال فعال است و منتظر گوشی فرستنده می‌ماند.", "Transfer server is running and waiting for the sender phone."),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF168653)
            )
        }
        Text(
            shikString("گوشی فرستنده باید Shik را داشته باشد و این کد را اسکن کند. هر کد فقط ۳ دقیقه اعتبار دارد.", "The sender phone must have Shik installed and scan this code. Each code is valid for 3 minutes."),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall
        )
        if (failed && Build.VERSION.SDK_INT >= 33 && !permissionReady) {
            Button(onClick = { nearbyPermission.launch(Manifest.permission.NEARBY_WIFI_DEVICES) }) {
                Text(shikString("اجازه دستگاه‌های نزدیک", "Allow nearby devices"))
            }
        } else if (failed) {
            Button(onClick = {
                networkManager.stopReceiverHotspot()
                restartToken++
            }) { Text(shikString("تولید QR جدید", "Generate a new QR")) }
        }
    }
}
