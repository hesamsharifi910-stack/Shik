package com.shik.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shik.app.connection.CameraQrScannerScreen
import com.shik.app.connection.CryptoUtils
import com.shik.app.connection.QrReplayGuard
import com.shik.app.connection.ReceiverWaitScreen
import com.shik.app.connection.ShikConnectionPayload
import com.shik.app.connection.ShikNetworkManager
import com.shik.app.content.ContentPickerScreen
import com.shik.app.content.FileManagerScreen
import com.shik.app.content.PICKER_TAB_APPS
import com.shik.app.content.PendingSelectionStore
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.home.ShikHomeScreen
import com.shik.app.onboarding.OnboardingNavGraph
import com.shik.app.optimization.DeviceOptimizationScreen
import com.shik.app.profile.EditProfileScreen
import com.shik.app.transfer.SenderTransferQueue
import com.shik.app.transfer.TransferProgressScreen
import com.shik.app.transfer.TransferProgressStore
import com.shik.app.transfer.TransferRole
import com.shik.app.transfer.TransferServiceController
import com.shik.app.transfer.TransferSessionCrypto
import com.shik.app.transfer.TransferStatus
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.ShikTheme
import com.shik.app.ui.theme.shikPageTransition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val preferencesRepository by lazy { UserPreferencesRepository(applicationContext) }
    private val networkManager by lazy { ShikNetworkManager(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val rootProfile by preferencesRepository.profile.collectAsStateWithLifecycle(initialValue = ShikUserProfile())
            ShikTheme(
                darkTheme = rootProfile.isDarkMode,
                reducedMotion = rootProfile.batterySaverEnabled
            ) {
                var showEditProfile by remember { mutableStateOf(false) }
                var showFileManager by remember { mutableStateOf(false) }
                var showDeviceOptimization by remember { mutableStateOf(false) }
                var showContentPicker by remember { mutableStateOf(false) }
                var pickerInitialTab by remember { mutableIntStateOf(PICKER_TAB_APPS) }
                var isAppendingToActiveTransfer by remember { mutableStateOf(false) }
                var showReceiver by remember { mutableStateOf(false) }
                var showScanner by remember { mutableStateOf(false) }
                var scannedEnvelope by remember { mutableStateOf<String?>(null) }
                var connectionPassword by remember { mutableStateOf("") }
                var showConnectPassword by remember { mutableStateOf(false) }
                var scanError by remember { mutableStateOf<String?>(null) }
                var connecting by remember { mutableStateOf(false) }

                val transferState by TransferProgressStore.state.collectAsStateWithLifecycle()
                var showConnectionScreen by remember {
                    mutableStateOf(
                        TransferProgressStore.state.value.isSessionActive ||
                            TransferProgressStore.state.value.status in setOf(
                                TransferStatus.PREPARING,
                                TransferStatus.CONNECTING
                            )
                    )
                }

                var pendingPayload by remember { mutableStateOf<ShikConnectionPayload?>(null) }
                var decryptedPayload by remember { mutableStateOf<ShikConnectionPayload?>(null) }
                var senderSessionKey by remember { mutableStateOf<ByteArray?>(null) }
                var currentLanguage by remember { mutableStateOf("fa") }
                var currentSenderName by remember { mutableStateOf("Shik") }
                var currentSenderAvatarId by remember { mutableStateOf("blue") }
                var currentSenderPhotoUri by remember { mutableStateOf<String?>(null) }

                val scope = rememberCoroutineScope()

                // Transition Receiver automatically onto the shared Connection screen as soon as authenticated!
                LaunchedEffect(transferState.status) {
                    if (transferState.isSessionActive) {
                        showReceiver = false
                        showConnectionScreen = true
                    }
                }

                DisposableEffect(Unit) {
                    onDispose {
                        senderSessionKey?.fill(0)
                        senderSessionKey = null
                    }
                }

                fun disconnectAndCloseSession() {
                    TransferServiceController.stop(this@MainActivity)
                    networkManager.release()
                    TransferProgressStore.reset()
                    PendingSelectionStore.clear()
                    showConnectionScreen = false
                    showReceiver = false
                    showFileManager = false
                    showDeviceOptimization = false
                    showContentPicker = false
                    isAppendingToActiveTransfer = false
                    senderSessionKey?.fill(0)
                    senderSessionKey = null
                }

                fun launchSenderOnResolvedRoute(
                    payload: ShikConnectionPayload,
                    targetHost: String,
                    targetPort: Int,
                    routeLabel: String,
                    linkMbps: Int
                ) {
                    connecting = false
                    if (!CryptoUtils.isFresh(payload)) {
                        networkManager.disconnectSender()
                        showConnectionScreen = false
                        decryptedPayload = null
                        senderSessionKey?.fill(0)
                        senderSessionKey = null
                        scanError = if (currentLanguage == "fa") "اعتبار QR تمام شده است. QR تازه بگیر." else "This QR has expired. Scan a fresh QR."
                        return
                    }
                    val sessionKey = senderSessionKey
                    if (sessionKey == null) {
                        networkManager.disconnectSender()
                        scanError = if (currentLanguage == "fa") "کلید نشست موجود نیست؛ QR را دوباره اسکن کن." else "The transfer session key is missing. Scan the QR again."
                        return
                    }
                    senderSessionKey = null
                    val expiresAt = payload.issuedAtEpochSeconds * 1000L + 180_000L
                    runCatching {
                        TransferProgressStore.begin(
                            role = TransferRole.SENDER,
                            peerName = payload.receiverUsername,
                            status = TransferStatus.PREPARING,
                            message = if (currentLanguage == "fa") "در حال اتصال و آماده‌سازی…" else "Preparing connection…",
                            activeRouteLabel = routeLabel,
                            measuredLinkMbps = linkMbps
                        )
                        TransferServiceController.startSender(
                            context = this@MainActivity,
                            host = targetHost,
                            port = targetPort,
                            nonce = payload.nonce,
                            sessionKey = sessionKey,
                            expiresAtMillis = expiresAt,
                            peerName = payload.receiverUsername,
                            peerAvatarId = payload.receiverAvatarId,
                            senderName = currentSenderName,
                            senderAvatarId = currentSenderAvatarId,
                            senderPhotoUri = currentSenderPhotoUri,
                            activeRouteLabel = routeLabel,
                            measuredLinkMbps = linkMbps
                        )
                    }.onSuccess {
                        showConnectionScreen = true
                        scannedEnvelope = null
                        connectionPassword = ""
                        showConnectPassword = false
                        senderSessionKey?.fill(0)
                        senderSessionKey = null
                        pendingPayload = null
                        decryptedPayload = null
                        scanError = null
                    }.onFailure { serviceError ->
                        sessionKey.fill(0)
                        networkManager.disconnectSender()
                        showConnectionScreen = false
                        decryptedPayload = null
                        connectionPassword = ""
                        scanError = serviceError.localizedMessage ?: "Could not start the transfer service. Enter the connection password again to retry."
                    }
                }

                fun startConnection(payload: ShikConnectionPayload) {
                    if (!CryptoUtils.isFresh(payload)) {
                        connecting = false
                        decryptedPayload = null
                        senderSessionKey?.fill(0)
                        senderSessionKey = null
                        scanError = if (currentLanguage == "fa") "اعتبار QR تمام شده است. از گوشی گیرنده یک QR تازه بگیر." else "QR has expired. Ask the receiver for a fresh QR."
                        return
                    }
                    if (!QrReplayGuard.isAvailable(payload.nonce)) {
                        connecting = false
                        senderSessionKey?.fill(0)
                        senderSessionKey = null
                        decryptedPayload = null
                        scanError = if (currentLanguage == "fa") {
                            "این QR قبلاً در این اجرا استفاده شده است. از گوشی گیرنده QR تازه بگیر."
                        } else {
                            "This QR has already been used in this app session. Ask the receiver for a fresh QR."
                        }
                        return
                    }
                    connecting = true
                    scanError = null
                    scope.launch {
                        val lanHost = payload.lanIpAddress?.takeIf { it.isNotBlank() }
                        val lanPort = payload.lanPort.takeIf { it in 1..65535 } ?: payload.port
                        val lanReachable = if (lanHost != null) {
                            withContext(Dispatchers.IO) {
                                networkManager.probeLanReachability(lanHost, lanPort)
                            }
                        } else {
                            false
                        }
                        if (lanReachable && lanHost != null) {
                            val linkMbps = maxOf(networkManager.resolveSenderLinkBandwidthMbps(), payload.wifiLinkMbps)
                            launchSenderOnResolvedRoute(
                                payload = payload,
                                targetHost = lanHost,
                                targetPort = lanPort,
                                routeLabel = "Wi-Fi LAN",
                                linkMbps = linkMbps
                            )
                            return@launch
                        }

                        networkManager.connectSender(
                            ssid = payload.ssid,
                            password = payload.wifiPassword,
                            securityMode = payload.wifiSecurityMode,
                            onResult = { result ->
                                result.onSuccess {
                                    val linkMbps = maxOf(networkManager.resolveSenderLinkBandwidthMbps(), payload.wifiLinkMbps)
                                    launchSenderOnResolvedRoute(
                                        payload = payload,
                                        targetHost = payload.ipAddress,
                                        targetPort = payload.port,
                                        routeLabel = payload.routeHint.ifBlank { "Wi-Fi Direct / Hotspot" },
                                        linkMbps = linkMbps
                                    )
                                }.onFailure { error ->
                                    connecting = false
                                    scanError = error.localizedMessage ?: if (currentLanguage == "fa") "اتصال Wi-Fi ناموفق بود." else "Wi-Fi connection failed."
                                }
                            },
                            onConnectionLost = {
                                val currentState = TransferProgressStore.state.value
                                if (currentState.isSessionActive) {
                                    TransferServiceController.stop(this@MainActivity)
                                    TransferProgressStore.markPeerDisconnected(
                                        if (currentLanguage == "fa") "دوست شما اتصال را قطع کرد!" else "Your friend has disconnected the connection!"
                                    )
                                } else if (currentState.status in setOf(TransferStatus.PREPARING, TransferStatus.CONNECTING)) {
                                    TransferServiceController.stop(this@MainActivity)
                                    TransferProgressStore.fail(
                                        if (currentLanguage == "fa") "اتصال Wi-Fi قطع شد." else "Wi-Fi connection was lost."
                                    )
                                }
                            }
                        )
                    }
                }

                val nearbyPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    val payload = pendingPayload
                    pendingPayload = null
                    if (granted && payload != null) {
                        startConnection(payload)
                    } else if (!granted) {
                        connecting = false
                        scanError = if (currentLanguage == "fa") "برای اتصال به Wi-Fi محلی، اجازه دستگاه‌های نزدیک لازم است." else "Nearby devices permission is required to connect to local Wi-Fi."
                    }
                }

                OnboardingNavGraph(repository = preferencesRepository) { profile ->
                    currentLanguage = profile.language
                    currentSenderName = profile.username
                    currentSenderAvatarId = profile.presetAvatarId
                    currentSenderPhotoUri = profile.profilePictureUri

                    val layoutDirection = LocalLayoutDirection.current
                    val activeRoute = when {
                        showEditProfile -> MainScreenRoute.EDIT_PROFILE
                        showDeviceOptimization -> MainScreenRoute.DEVICE_OPTIMIZATION
                        showFileManager -> MainScreenRoute.FILE_MANAGER
                        showContentPicker && isAppendingToActiveTransfer -> MainScreenRoute.APPEND_PICKER
                        showContentPicker -> MainScreenRoute.PICKER
                        showReceiver -> MainScreenRoute.RECEIVER
                        showScanner -> MainScreenRoute.SCANNER
                        showConnectionScreen -> MainScreenRoute.CONNECTION
                        else -> MainScreenRoute.HOME
                    }

                    AnimatedContent(
                        targetState = activeRoute,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ShikColors.IceBackground),
                        transitionSpec = {
                            shikPageTransition(
                                isForward = targetState.depth >= initialState.depth,
                                layoutDirection = layoutDirection,
                                reducedMotion = profile.batterySaverEnabled
                            )
                        },
                        contentKey = { it },
                        label = "shik_main_navigation"
                    ) { route ->
                        when (route) {
                            MainScreenRoute.EDIT_PROFILE -> EditProfileScreen(
                                initialProfile = profile,
                                repository = preferencesRepository,
                                onBack = { showEditProfile = false },
                                onSaved = { showEditProfile = false }
                            )

                            MainScreenRoute.DEVICE_OPTIMIZATION -> DeviceOptimizationScreen(
                                profile = profile,
                                repository = preferencesRepository,
                                onBack = { showDeviceOptimization = false }
                            )

                            MainScreenRoute.FILE_MANAGER -> FileManagerScreen(
                                batterySaverEnabled = profile.batterySaverEnabled,
                                onBack = { showFileManager = false }
                            )

                            MainScreenRoute.PICKER,
                            MainScreenRoute.APPEND_PICKER -> ContentPickerScreen(
                                isAppendMode = route == MainScreenRoute.APPEND_PICKER,
                                initialTab = pickerInitialTab,
                                onTabChanged = { pickerInitialTab = it },
                                onBack = {
                                    showContentPicker = false
                                    isAppendingToActiveTransfer = false
                                },
                                onSendSelected = { selectedItems ->
                                    if (isAppendingToActiveTransfer && SenderTransferQueue.isActiveSession()) {
                                        scope.launch {
                                            val appendResult = withContext(Dispatchers.IO) {
                                                SenderTransferQueue.appendItems(applicationContext, selectedItems)
                                            }
                                            appendResult.onSuccess { added ->
                                                showContentPicker = false
                                                isAppendingToActiveTransfer = false
                                                showConnectionScreen = true
                                                val msg = if (currentLanguage == "fa") {
                                                    "${added.size} مورد بلافاصله ارسال می‌شود."
                                                } else {
                                                    "Sending ${added.size} item(s) over active connection."
                                                }
                                                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                            }.onFailure { err ->
                                                Toast.makeText(
                                                    this@MainActivity,
                                                    err.localizedMessage ?: "Could not queue files.",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    } else {
                                        PendingSelectionStore.replace(selectedItems)
                                        showConnectionScreen = false
                                        showContentPicker = false
                                        isAppendingToActiveTransfer = false
                                        showScanner = true
                                        scanError = null
                                    }
                                }
                            )

                            MainScreenRoute.RECEIVER -> ReceiverWaitScreen(
                                username = profile.username,
                                profilePictureUri = profile.profilePictureUri,
                                presetAvatarId = profile.presetAvatarId,
                                connectionPassword = profile.connectionPassword,
                                networkManager = networkManager,
                                onBack = { showReceiver = false }
                            )

                            MainScreenRoute.SCANNER -> CameraQrScannerScreen(
                                onCodeScanned = { raw ->
                                    scannedEnvelope = raw
                                    showScanner = false
                                    scanError = null
                                },
                                onBack = {
                                    // Retain all selected items & return directly to ContentPickerScreen!
                                    showScanner = false
                                    isAppendingToActiveTransfer = false
                                    showContentPicker = true
                                }
                            )

                            MainScreenRoute.CONNECTION -> TransferProgressScreen(
                                onCancel = { disconnectAndCloseSession() },
                                onSelectFiles = {
                                    isAppendingToActiveTransfer = true
                                    pickerInitialTab = PICKER_TAB_APPS
                                    showContentPicker = true
                                }
                            )

                            MainScreenRoute.HOME -> ShikHomeScreen(
                                profile = profile,
                                repository = preferencesRepository,
                                onEditProfileClick = { showEditProfile = true },
                                onSendClick = {
                                    PendingSelectionStore.clear()
                                    pickerInitialTab = PICKER_TAB_APPS
                                    isAppendingToActiveTransfer = false
                                    showContentPicker = true
                                },
                                onReceiveClick = { showReceiver = true },
                                onOptimizationClick = { showDeviceOptimization = true },
                                onStorageClick = {
                                    showFileManager = true
                                }
                            )
                        }
                    }

                    if (scannedEnvelope != null) {
                        AlertDialog(
                            onDismissRequest = {
                                if (!connecting) {
                                    scannedEnvelope = null
                                    connectionPassword = ""
                                    showConnectPassword = false
                                    senderSessionKey?.fill(0)
                                    senderSessionKey = null
                                    pendingPayload = null
                                    decryptedPayload = null
                                    scanError = null
                                }
                            },
                            title = { Text(if (profile.language == "fa") "رمز اتصال گیرنده" else "Receiver connection password") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(if (profile.language == "fa") "رمز اتصال تنظیم‌شده روی گوشی گیرنده را وارد کن. حداقل ۸ نویسه لازم است." else "Enter the password configured on the receiver. At least 8 characters are required.")
                                    OutlinedTextField(
                                        value = connectionPassword,
                                        onValueChange = { connectionPassword = it; scanError = null },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(if (profile.language == "fa") "رمز اتصال" else "Connection password") },
                                        visualTransformation = if (showConnectPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        trailingIcon = {
                                            IconButton(onClick = { showConnectPassword = !showConnectPassword }, modifier = Modifier.size(48.dp)) {
                                                Icon(
                                                    imageVector = if (showConnectPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                    contentDescription = if (profile.language == "fa") "نمایش رمز" else "Toggle password visibility"
                                                )
                                            }
                                        },
                                        singleLine = true
                                    )
                                    scanError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    enabled = !connecting && (
                                        decryptedPayload != null || connectionPassword.length >= CryptoUtils.MIN_PASSWORD_LENGTH
                                    ),
                                    onClick = {
                                        val readyPayload = decryptedPayload
                                        if (readyPayload != null) {
                                            val hasNearbyPermission = Build.VERSION.SDK_INT < 33 ||
                                                ContextCompat.checkSelfPermission(
                                                    this@MainActivity,
                                                    Manifest.permission.NEARBY_WIFI_DEVICES
                                                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                            if (hasNearbyPermission) {
                                                startConnection(readyPayload)
                                            } else {
                                                pendingPayload = readyPayload
                                                nearbyPermissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                                            }
                                            return@TextButton
                                        }

                                        val envelope = scannedEnvelope ?: return@TextButton
                                        connecting = true
                                        scanError = null
                                        val passwordChars = connectionPassword.toCharArray()
                                        val sessionPasswordChars = connectionPassword.toCharArray()
                                        scope.launch(Dispatchers.Default) {
                                            val result = runCatching {
                                                val payload = CryptoUtils.decrypt(envelope, passwordChars)
                                                val key = TransferSessionCrypto.deriveSessionKey(sessionPasswordChars, payload.nonce)
                                                payload to key
                                            }
                                            if (result.isFailure) sessionPasswordChars.fill('\u0000')
                                            withContext(Dispatchers.Main.immediate) {
                                                result.onSuccess { (payload, sessionKey) ->
                                                    senderSessionKey?.fill(0)
                                                    senderSessionKey = sessionKey
                                                    connectionPassword = ""
                                                    showConnectPassword = false
                                                    decryptedPayload = payload
                                                    val hasNearbyPermission = Build.VERSION.SDK_INT < 33 ||
                                                        ContextCompat.checkSelfPermission(
                                                            this@MainActivity,
                                                            Manifest.permission.NEARBY_WIFI_DEVICES
                                                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                                    if (hasNearbyPermission) {
                                                        startConnection(payload)
                                                    } else {
                                                        connecting = false
                                                        pendingPayload = payload
                                                        nearbyPermissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                                                    }
                                                }.onFailure {
                                                    connecting = false
                                                    scanError = if (profile.language == "fa") "رمز اشتباه است یا QR معتبر نیست." else "Incorrect password or invalid QR code."
                                                }
                                            }
                                        }
                                    }
                                ) {
                                    Text(
                                        if (profile.language == "fa") {
                                            if (connecting) "در حال بررسی و اتصال…" else if (decryptedPayload != null) "تلاش دوباره برای اتصال" else "تأیید و اتصال"
                                        } else {
                                            if (connecting) "Verifying and connecting…" else if (decryptedPayload != null) "Retry connection" else "Verify and connect"
                                        }
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    enabled = !connecting,
                                    onClick = {
                                        scannedEnvelope = null
                                        connectionPassword = ""
                                        showConnectPassword = false
                                        senderSessionKey?.fill(0)
                                        senderSessionKey = null
                                        pendingPayload = null
                                        decryptedPayload = null
                                        scanError = null
                                    }
                                ) { Text(if (profile.language == "fa") "لغو" else "Cancel") }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            TransferServiceController.stop(this)
            networkManager.release()
            TransferProgressStore.reset()
        }
        super.onDestroy()
    }
}

private enum class MainScreenRoute(val depth: Int) {
    HOME(0),
    EDIT_PROFILE(1),
    DEVICE_OPTIMIZATION(1),
    FILE_MANAGER(1),
    RECEIVER(1),
    PICKER(1),
    SCANNER(2),
    CONNECTION(3),
    APPEND_PICKER(4)
}
