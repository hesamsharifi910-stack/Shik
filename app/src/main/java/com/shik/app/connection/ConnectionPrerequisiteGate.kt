package com.shik.app.connection

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass

data class ConnectionPrerequisitesState(
    val wifiEnabled: Boolean,
    val nearbyGranted: Boolean,
    val cameraGranted: Boolean
) {
    fun allSatisfied(requireCamera: Boolean): Boolean =
        wifiEnabled && nearbyGranted && (!requireCamera || cameraGranted)
}

@Composable
fun rememberConnectionPrerequisites(): Pair<ConnectionPrerequisitesState, () -> Unit> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val wifiManager = remember(context) { context.applicationContext.getSystemService(WifiManager::class.java) }

    fun readState(): ConnectionPrerequisitesState {
        val wifiOn = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(true)
        val nearby = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.NEARBY_WIFI_DEVICES
        ) == PackageManager.PERMISSION_GRANTED
        val camera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        return ConnectionPrerequisitesState(wifiEnabled = wifiOn, nearbyGranted = nearby, cameraGranted = camera)
    }

    var state by remember { mutableStateOf(readState()) }

    DisposableEffect(context, lifecycleOwner) {
        val wifiReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                state = readState()
            }
        }
        runCatching {
            context.registerReceiver(wifiReceiver, IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION))
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                state = readState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            runCatching { context.unregisterReceiver(wifiReceiver) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    return state to { state = readState() }
}

@Composable
fun ConnectionPrerequisitePrompt(
    state: ConnectionPrerequisitesState,
    requireCamera: Boolean,
    onRefreshState: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val wifiSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { onRefreshState() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onRefreshState() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shikGlass(cornerRadius = 28.dp, elevation = 6.dp)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.size(68.dp),
                shape = CircleShape,
                color = ShikColors.SurfaceTint
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when {
                            !state.wifiEnabled -> Icons.Outlined.WifiOff
                            !state.nearbyGranted -> Icons.Outlined.Wifi
                            else -> Icons.Outlined.CameraAlt
                        },
                        contentDescription = null,
                        tint = ShikColors.RoyalBlue,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            when {
                !state.wifiEnabled -> {
                    Text(
                        text = shikString("وای‌فای خاموش است", "Wi-Fi is turned off"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ShikColors.DeepBlue,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = shikString(
                            "برای برقراری ارتباط سریع بین دو گوشی، ابتدا Wi‑Fi را روشن کن.",
                            "Turn on Wi-Fi to create or join a local Shik connection."
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ShikColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = {
                            val panelIntent = Intent(Settings.Panel.ACTION_WIFI)
                            runCatching { wifiSettingsLauncher.launch(panelIntent) }
                                .onFailure {
                                    wifiSettingsLauncher.launch(Intent(Settings.ACTION_WIFI_SETTINGS))
                                }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("enable_wifi_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                    ) {
                        Text(shikString("روشن‌کردن وای‌فای", "Turn on Wi-Fi"))
                    }
                }
                !state.nearbyGranted || (requireCamera && !state.cameraGranted) -> {
                    val missing = buildList {
                        if (!state.nearbyGranted && Build.VERSION.SDK_INT >= 33) {
                            add(Manifest.permission.NEARBY_WIFI_DEVICES)
                        }
                        if (requireCamera && !state.cameraGranted) {
                            add(Manifest.permission.CAMERA)
                        }
                    }
                    Text(
                        text = shikString("نیاز به مجوز اتصال", "Connection permission required"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ShikColors.DeepBlue,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = shikString(
                            if (requireCamera) "برای اسکن کد QR و اتصال محلی Wi‑Fi، دسترسی‌های دوربین و دستگاه‌های نزدیک را فعال کن."
                            else "برای ساخت شبکه محلی Wi‑Fi، دسترسی دستگاه‌های نزدیک را فعال کن.",
                            if (requireCamera) "Grant Camera and Nearby Wi-Fi Devices permissions to scan the QR code and connect."
                            else "Grant Nearby Wi-Fi Devices permission to start the local Shik connection."
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ShikColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = {
                            if (missing.isNotEmpty()) {
                                permissionLauncher.launch(missing.toTypedArray())
                            } else {
                                onRefreshState()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("grant_connection_permissions_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                    ) {
                        Text(shikString("اعطای مجوز", "Grant permission"))
                    }
                }
            }
        }
    }
}
