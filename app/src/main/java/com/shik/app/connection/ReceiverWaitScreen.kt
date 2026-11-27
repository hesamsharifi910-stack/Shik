package com.shik.app.connection

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shik.app.profile.ProfileAvatar
import com.shik.app.transfer.TransferProgressScreen
import com.shik.app.transfer.TransferProgressStore
import com.shik.app.transfer.TransferRole
import com.shik.app.transfer.TransferServiceController
import com.shik.app.transfer.TransferSessionCrypto
import com.shik.app.transfer.TransferStatus
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SERVER_READY_TIMEOUT_MS = 12_000L

@Composable
fun ReceiverWaitScreen(
    username: String,
    profilePictureUri: String?,
    presetAvatarId: String,
    connectionPassword: String?,
    networkManager: ShikNetworkManager,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val screenActive = remember { AtomicBoolean(true) }
    val isPersian = shikString("fa", "en") == "fa"
    val transferProgress by TransferProgressStore.state.collectAsStateWithLifecycle()

    var qr by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var status by remember { mutableStateOf(if (isPersian) "در حال آماده‌سازی شبکه محلی…" else "Preparing local Wi-Fi network…") }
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
                    scope.launch {
                        val preparedSession = withContext(Dispatchers.Default) {
                            runCatching {
                                val nonceBytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
                                val nonce = Base64.encodeToString(nonceBytes, Base64.NO_WRAP)
                                nonceBytes.fill(0)
                                val sessionKey = TransferSessionCrypto.deriveSessionKey(connectionPassword.toCharArray(), nonce)
                                val expiresAt = System.currentTimeMillis() + 180_000L
                                Triple(nonce, sessionKey, expiresAt)
                            }
                        }

                        if (!screenActive.get()) {
                            networkManager.stopReceiverHotspot()
                            return@launch
                        }

                        preparedSession.onFailure { error ->
                            networkManager.stopReceiverHotspot()
                            status = error.localizedMessage ?: if (isPersian) "آماده‌سازی رمزنگاری ناموفق بود." else "Could not initialize transfer security."
                            failed = true
                            return@launch
                        }

                        val (nonce, sessionKey, expiresAt) = preparedSession.getOrThrow()
                        val displayUsername = username.ifBlank { "Shik" }

                        status = if (isPersian) "در حال راه‌اندازی سرور انتقال…" else "Starting the transfer server…"
                        val started = runCatching {
                            TransferServiceController.startReceiver(
                                context = context,
                                ipAddress = info.ipAddress,
                                port = info.port,
                                nonce = nonce,
                                sessionKey = sessionKey,
                                expiresAtMillis = expiresAt,
                                peerName = displayUsername,
                                localAvatarId = presetAvatarId,
                                localPhotoUri = profilePictureUri
                            )
                        }

                        if (started.isFailure) {
                            networkManager.stopReceiverHotspot()
                            status = started.exceptionOrNull()?.localizedMessage
                                ?: if (isPersian) "راه‌اندازی سرویس انتقال ناموفق بود." else "Could not start the transfer service."
                            failed = true
                            return@launch
                        }

                        // Wait until the TCP ServerSocket actually binds and reports its real port before building QR.
                        val boundPort = withContext(Dispatchers.Default) {
                            val deadline = SystemClock.elapsedRealtime() + SERVER_READY_TIMEOUT_MS
                            while (SystemClock.elapsedRealtime() < deadline) {
                                val st = TransferProgressStore.state.value
                                if (st.role == TransferRole.RECEIVER &&
                                    st.listeningNonce == nonce &&
                                    st.status == TransferStatus.WAITING &&
                                    st.listeningPort > 0
                                ) {
                                    return@withContext Result.success(st.listeningPort)
                                }
                                if (st.role == TransferRole.RECEIVER &&
                                    st.status in setOf(TransferStatus.FAILED, TransferStatus.CANCELLED)
                                ) {
                                    return@withContext Result.failure<Int>(
                                        IllegalStateException(st.message.ifBlank { "Transfer server failed to start." })
                                    )
                                }
                                delay(60L)
                            }
                            Result.failure<Int>(
                                IllegalStateException(
                                    if (isPersian) "سرور انتقال در زمان مجاز آماده نشد." else "The transfer server did not become ready in time."
                                )
                            )
                        }

                        if (!screenActive.get()) {
                            TransferServiceController.stop(context)
                            networkManager.stopReceiverHotspot()
                            return@launch
                        }

                        boundPort.onFailure { err ->
                            TransferServiceController.stop(context)
                            networkManager.stopReceiverHotspot()
                            qr = null
                            failed = true
                            status = err.localizedMessage ?: if (isPersian) "سرور انتقال آماده نشد. دوباره تلاش کن." else "Transfer server failed to initialize."
                            return@launch
                        }

                        val actualPort = boundPort.getOrThrow()
                        val bitmapResult = withContext(Dispatchers.Default) {
                            runCatching {
                                val payload = ShikConnectionPayload(
                                    ssid = info.ssid,
                                    wifiPassword = info.password,
                                    wifiSecurityMode = info.securityMode,
                                    ipAddress = info.ipAddress,
                                    port = actualPort,
                                    receiverUsername = displayUsername,
                                    issuedAtEpochSeconds = System.currentTimeMillis() / 1000,
                                    nonce = nonce,
                                    receiverAvatarId = presetAvatarId
                                )
                                val envelope = CryptoUtils.encrypt(payload, connectionPassword.toCharArray())
                                QrCodeGenerator.generate(envelope)
                            }
                        }

                        if (!screenActive.get()) {
                            TransferServiceController.stop(context)
                            networkManager.stopReceiverHotspot()
                            return@launch
                        }

                        bitmapResult.onSuccess { bitmap ->
                            qr = bitmap
                            expiresAtMillis = expiresAt
                            remainingSeconds = ((expiresAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                            failed = false
                            status = if (isPersian) {
                                "شبکه و سرور انتقال آماده‌اند؛ کد را با گوشی فرستنده اسکن کن."
                            } else {
                                "Local network and transfer server are ready. Scan this QR code with the sender phone."
                            }
                        }.onFailure { error ->
                            TransferServiceController.stop(context)
                            networkManager.stopReceiverHotspot()
                            qr = null
                            failed = true
                            status = error.localizedMessage ?: if (isPersian) "ساخت QR ناموفق بود." else "Could not generate the QR code."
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

    LaunchedEffect(expiresAtMillis, transferProgress.status) {
        if (expiresAtMillis <= 0L) return@LaunchedEffect
        if (transferProgress.role == TransferRole.RECEIVER && transferProgress.status in setOf(
                TransferStatus.AUTHENTICATING, TransferStatus.TRANSFERRING,
                TransferStatus.PROCESSING, TransferStatus.COMPLETED
            )
        ) return@LaunchedEffect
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
        )
    ) {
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
        modifier = Modifier
            .fillMaxSize()
            .background(ShikColors.IceBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("receiver_back_button")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = shikString("بازگشت", "Back"),
                    tint = ShikColors.DeepBlue
                )
            }
            Text(
                text = shikString("دریافت فایل", "Receive files"),
                style = MaterialTheme.typography.titleLarge,
                color = ShikColors.DeepBlue,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    networkManager.stopReceiverHotspot()
                    restartToken++
                },
                modifier = Modifier.size(48.dp).testTag("refresh_qr_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = shikString("تولید QR تازه", "Generate fresh QR"),
                    tint = ShikColors.RoyalBlue
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .shikGlass(cornerRadius = 28.dp, elevation = 6.dp)
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProfileAvatar(profilePictureUri, presetAvatarId, size = 54.dp)
                Column {
                    Text(
                        text = username.ifBlank { "Shik" },
                        style = MaterialTheme.typography.titleMedium,
                        color = ShikColors.DeepBlue,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = shikString("آماده دریافت امن", "Ready for secure receive"),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                }
            }

            qr?.let { bitmap ->
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.White,
                    shadowElevation = 6.dp
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = shikString("کد اتصال شیک", "Shik connection QR"),
                        modifier = Modifier.size(268.dp).padding(12.dp).testTag("receiver_qr_image")
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xFFE7F2FF)
                ) {
                    Text(
                        text = "${remainingSeconds / 60}:${(remainingSeconds % 60).toString().padStart(2, '0')}",
                        color = ShikColors.DeepBlue,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            } ?: if (!failed) {
                Column(
                    modifier = Modifier.size(220.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = ShikColors.RoyalBlue)
                }
            } else {
                Spacer(Modifier.height(4.dp))
            }

            Text(
                text = status,
                textAlign = TextAlign.Center,
                color = if (failed) MaterialTheme.colorScheme.error else ShikColors.DeepBlue,
                style = MaterialTheme.typography.bodyMedium
            )

            if (transferProgress.role == TransferRole.RECEIVER && transferProgress.status == TransferStatus.WAITING && qr != null) {
                Text(
                    text = shikString("سرور انتقال فعال است و منتظر گوشی فرستنده می‌ماند.", "Transfer server is listening and waiting for the sender phone."),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF168653)
                )
            }
        }

        Text(
            text = shikString(
                "گوشی فرستنده باید Shik را باز کند، فایل‌ها را انتخاب کند و این کد را اسکن کند. هر کد ۳ دقیقه اعتبار دارد.",
                "On the sender phone, open Shik, pick your files, and scan this QR code. Each code stays valid for 3 minutes."
            ),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
            color = ShikColors.TextSecondary,
            modifier = Modifier.widthIn(max = 500.dp)
        )

        if (failed && Build.VERSION.SDK_INT >= 33 && !permissionReady) {
            Button(
                onClick = { nearbyPermission.launch(Manifest.permission.NEARBY_WIFI_DEVICES) },
                modifier = Modifier.height(48.dp).testTag("allow_nearby_button")
            ) {
                Text(shikString("اجازه دستگاه‌های نزدیک", "Allow nearby devices"))
            }
        } else if (failed) {
            Button(
                onClick = {
                    networkManager.stopReceiverHotspot()
                    restartToken++
                },
                modifier = Modifier.height(48.dp).testTag("retry_qr_button")
            ) {
                Text(shikString("تولید QR جدید", "Generate a new QR"))
            }
        }
    }
}
