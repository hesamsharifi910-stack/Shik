package com.shik.app.transfer

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shik.app.content.MediaAndFileViewerDialog
import com.shik.app.content.ShikContentItem
import com.shik.app.content.ShikContentType
import com.shik.app.profile.PeerProfileAvatar
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TransferProgressScreen(
    onCancel: () -> Unit,
    onSelectFiles: () -> Unit,
    onCancelItem: ((String) -> Unit)? = { itemId -> ActiveTransferSessionRegistry.requestCancelItem(itemId) }
) {
    val progress by TransferProgressStore.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"

    var pendingContactImport by remember { mutableStateOf<ReceivedFile?>(null) }
    var showPeerProfileDialog by remember { mutableStateOf(false) }
    var activeViewerItem by remember { mutableStateOf<ShikContentItem?>(null) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    BackHandler(enabled = activeViewerItem == null, onBack = onCancel)

    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val writeContactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = pendingContactImport
        pendingContactImport = null
        if (granted && target != null) {
            scope.launch {
                val updated = withContext(Dispatchers.IO) {
                    ReceivedDataProcessor.importContactsIfPermitted(context.applicationContext, target)
                }
                TransferProgressStore.updateReceivedFile(updated)
            }
        }
    }

    val peerProfile = progress.peerProfile ?: PeerProfileInfo(
        name = progress.peerName.ifBlank { "Shik" },
        presetAvatarId = "blue",
        photoBytes = null
    )

    val isPeerDisconnected = progress.peerDisconnected
    val sessionElapsedSeconds = if (progress.sessionConnectedAtMillis > 0L) {
        ((nowMillis - progress.sessionConnectedAtMillis) / 1000L).coerceAtLeast(0L)
    } else 0L

    val displayTimerSeconds = progress.etaSeconds?.takeIf { progress.status == TransferStatus.TRANSFERRING }
        ?: sessionElapsedSeconds
    val isCountdown = progress.status == TransferStatus.TRANSFERRING && progress.etaSeconds != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ShikColors.IceBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Header with Connection Title + Corner Peer Profile Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = shikString("اتصال مستقیم شیک", "Shik connection"),
                    style = MaterialTheme.typography.titleLarge,
                    color = ShikColors.DeepBlue,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val pillColor = if (isPeerDisconnected) ShikColors.DangerRed else statusColor(progress.status)
                Surface(
                    shape = RoundedCornerShape(50),
                    color = pillColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = if (isPeerDisconnected) shikString("قطع شده", "Disconnected") else statusLabel(progress.status, isPersian),
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
                        color = pillColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Corner Peer Profile Badge (clickable to view name & photo)
            Surface(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(max = 185.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { showPeerProfileDialog = true }
                    .testTag("peer_profile_badge"),
                shape = RoundedCornerShape(50),
                color = ShikColors.SurfaceCard.copy(alpha = 0.94f),
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PeerProfileAvatar(
                        photoBytes = peerProfile.photoBytes,
                        photoUri = null,
                        avatarId = peerProfile.presetAvatarId,
                        contentDescription = peerProfile.name,
                        size = 34.dp
                    )
                    Column {
                        Text(
                            text = peerProfile.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = ShikColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isPeerDisconnected) shikString("قطع شده", "Disconnected")
                            else shikString("متصل", "Connected"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.SuccessGreen,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (isPeerDisconnected) {
            Surface(
                modifier = Modifier.fillMaxWidth().testTag("peer_disconnected_banner"),
                shape = RoundedCornerShape(18.dp),
                color = ShikColors.DangerTint
            ) {
                Text(
                    text = shikString(
                        "دوست شما اتصال را قطع کرد!",
                        "Your friend has disconnected the connection!"
                    ),
                    color = ShikColors.DangerRed,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }

        // Enlarged Top Hero Connection & Transfer Panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shikGlass(cornerRadius = 28.dp, elevation = 7.dp)
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isPeerDisconnected) ShikColors.DangerTint else ShikColors.SurfaceTint,
                    modifier = Modifier.size(54.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDone,
                            contentDescription = null,
                            tint = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.RoyalBlue,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (isPeerDisconnected) {
                            shikString("دوست شما اتصال را قطع کرد!", "Your friend has disconnected the connection!")
                        } else {
                            progress.message.ifBlank { statusLabel(progress.status, isPersian) }
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (progress.totalFiles > 0) {
                            shikString(
                                "${progress.completedFiles} از ${progress.totalFiles} مورد تکمیل‌شده • ${formatBytes(progress.transferredBytes)} / ${formatBytes(progress.totalBytes)}",
                                "${progress.completedFiles} of ${progress.totalFiles} completed • ${formatBytes(progress.transferredBytes)} / ${formatBytes(progress.totalBytes)}"
                            )
                        } else {
                            shikString(
                                "نشست دوطرفه برقرار است؛ هر دو گوشی می‌توانند فایل انتخاب و ارسال کنند.",
                                "Two-way session active. Either device can select and send files."
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (progress.status in setOf(TransferStatus.PREPARING, TransferStatus.CONNECTING, TransferStatus.AUTHENTICATING)) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = ShikColors.RoyalBlue)
                }
            }

            if ((progress.speedBytesPerSecond > 0L ||
                    progress.averageSpeedBytesPerSecond > 0L ||
                    progress.peakSpeedBytesPerSecond > 0L ||
                    progress.activeRouteLabel.isNotBlank()) && !isPeerDisconnected
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ShikColors.SurfaceTint,
                    modifier = Modifier.fillMaxWidth().testTag("transfer_telemetry_card")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Speed, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(18.dp))
                            if (progress.activeRouteLabel.isNotBlank()) {
                                val routeText = if (progress.measuredLinkMbps > 0) {
                                    "${progress.activeRouteLabel} • ${progress.measuredLinkMbps} Mbps"
                                } else {
                                    progress.activeRouteLabel
                                }
                                Text(
                                    text = routeText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ShikColors.DeepBlue,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            } else if (progress.currentFileName.isNotBlank()) {
                                Text(
                                    text = progress.currentFileName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ShikColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (progress.speedBytesPerSecond > 0L ||
                            progress.averageSpeedBytesPerSecond > 0L ||
                            progress.peakSpeedBytesPerSecond > 0L
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SpeedMetricCell(
                                        label = shikString("لحظه‌ای", "Live"),
                                        value = if (progress.speedBytesPerSecond > 0L) "${formatBytes(progress.speedBytesPerSecond)}/s" else "—",
                                        modifier = Modifier.weight(1f).testTag("speed_live_metric")
                                    )
                                    SpeedMetricCell(
                                        label = shikString("میانگین پایدار", "Sustained avg"),
                                        value = if (progress.averageSpeedBytesPerSecond > 0L) "${formatBytes(progress.averageSpeedBytesPerSecond)}/s" else "—",
                                        modifier = Modifier.weight(1f).testTag("speed_avg_metric")
                                    )
                                    SpeedMetricCell(
                                        label = shikString("حداکثر", "Peak"),
                                        value = if (progress.peakSpeedBytesPerSecond > 0L) "${formatBytes(progress.peakSpeedBytesPerSecond)}/s" else "—",
                                        modifier = Modifier.weight(1f).testTag("speed_peak_metric")
                                    )
                                }
                            }
                        }
                        if (progress.currentFileName.isNotBlank() && progress.activeRouteLabel.isNotBlank()) {
                            Text(
                                text = progress.currentFileName,
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progress.percent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(50))
                    .testTag("overall_progress_bar"),
                color = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.RoyalBlue,
                trackColor = if (isPeerDisconnected) ShikColors.DangerTrack else ShikColors.TrackColor
            )

            // Bottom-Left: Progress (0–100%) | Bottom-Right: Countdown / Session Timer
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = "${progress.percent}%",
                            style = MaterialTheme.typography.headlineMedium,
                            color = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.DeepBlue,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("overall_progress_percent")
                        )
                        Text(
                            text = if (isPeerDisconnected) shikString("قطع شده", "Disconnected")
                            else shikString("پیشرفت کل", "Overall progress"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isPeerDisconnected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.TextSecondary,
                            modifier = Modifier.testTag("overall_progress_status_label")
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = null,
                                tint = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.RoyalBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = formatEta(displayTimerSeconds),
                                style = MaterialTheme.typography.titleLarge,
                                color = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.DeepBlue,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("connection_countdown_timer")
                            )
                        }
                        Text(
                            text = when {
                                isPeerDisconnected -> shikString("اتصال قطع شد", "Connection ended")
                                isCountdown -> shikString("زمان باقی‌مانده", "Time left")
                                else -> shikString("مدت اتصال", "Connected")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = ShikColors.TextSecondary
                        )
                    }
                }
            }
        }

        // Transfer Items List (both sent and received in the persistent session)
        Text(
            text = shikString("فایل‌های نشست (${progress.items.size})", "Session files (${progress.items.size})"),
            style = MaterialTheme.typography.titleMedium,
            color = ShikColors.DeepBlue,
            fontWeight = FontWeight.Bold
        )

        if (progress.items.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isPeerDisconnected) {
                        shikString("اتصال بسته شده است.", "The connection is closed.")
                    } else {
                        shikString(
                            "هنوز فایلی انتخاب نشده است. برای ارسال از دکمه «انتخاب فایل» پایین استفاده کن.",
                            "No files yet. Tap Select File below from either phone to send."
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = ShikColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(progress.items, key = { it.id }) { item ->
                    val viewerItem = remember(item.id, item.status, item.receivedFile, item.localUri, item.localPath) {
                        toInAppViewerItem(item)
                    }
                    TransferItemRowCard(
                        item = item,
                        isPersian = isPersian,
                        canCancel = progress.isSessionActive &&
                            !isPeerDisconnected &&
                            onCancelItem != null &&
                            (item.status == TransferItemStatus.QUEUED || item.status == TransferItemStatus.TRANSFERRING),
                        onCancelItem = { onCancelItem?.invoke(item.id) },
                        onOpenInApp = viewerItem?.let { target -> { activeViewerItem = target } },
                        onInstallApk = { received ->
                            ReceivedDataProcessor.openApkInstallerChooser(context, received).onFailure { error ->
                                Toast.makeText(
                                    context,
                                    error.localizedMessage ?: if (isPersian) "برنامه‌ای برای نصب پیدا نشد." else "No app installer available.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        onRequestContactsPermission = { received ->
                            pendingContactImport = received
                            writeContactsPermission.launch(Manifest.permission.WRITE_CONTACTS)
                        },
                        hasWriteContactsPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.WRITE_CONTACTS
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }
            }
        }

        if (progress.status == TransferStatus.FAILED && progress.message.isNotBlank()) {
            Text(
                progress.message,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Bottom Controls: ONLY TWO BUTTONS — Select File and Cancel Connection
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onSelectFiles,
                enabled = progress.isSessionActive && !isPeerDisconnected,
                modifier = Modifier.weight(1.1f).heightIn(min = 50.dp).testTag("connection_select_file_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(
                    shikString("انتخاب فایل", "Select File"),
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
            Button(
                onClick = onCancel,
                modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("cancel_connection_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShikColors.DangerTint,
                    contentColor = ShikColors.DangerRed
                )
            ) {
                Text(
                    if (isPeerDisconnected) shikString("بستن", "Close")
                    else shikString("قطع اتصال", "Cancel Connection"),
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
        }
    }

    activeViewerItem?.let { viewerTarget ->
        MediaAndFileViewerDialog(
            item = viewerTarget,
            onDismiss = { activeViewerItem = null }
        )
    }

    // Peer Profile Popup Dialog
    if (showPeerProfileDialog) {
        AlertDialog(
            onDismissRequest = { showPeerProfileDialog = false },
            modifier = Modifier.testTag("peer_profile_dialog"),
            title = {
                Text(
                    text = shikString("پروفایل دستگاه مقابل", "Connected peer"),
                    color = ShikColors.DeepBlue,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        shadowElevation = 6.dp,
                        color = ShikColors.SurfaceCard
                    ) {
                        PeerProfileAvatar(
                            photoBytes = peerProfile.photoBytes,
                            photoUri = null,
                            avatarId = peerProfile.presetAvatarId,
                            contentDescription = peerProfile.name,
                            size = 96.dp,
                            modifier = Modifier.padding(3.dp)
                        )
                    }
                    Text(
                        text = peerProfile.name,
                        style = MaterialTheme.typography.headlineSmall,
                        color = ShikColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isPeerDisconnected) ShikColors.DangerTint else ShikColors.SurfaceTint
                    ) {
                        Text(
                            text = if (isPeerDisconnected) {
                                shikString("اتصال توسط دستگاه مقابل قطع شد", "Disconnected by peer")
                            } else {
                                shikString("اتصال مستقیم و رمزنگاری‌شده برقرار است", "Encrypted two-way connection active")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isPeerDisconnected) ShikColors.DangerRed else ShikColors.DeepBlue,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showPeerProfileDialog = false },
                    modifier = Modifier.height(48.dp).testTag("close_peer_profile_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                ) {
                    Text(shikString("بستن", "Close"))
                }
            }
        )
    }
}

private fun toInAppViewerItem(item: TransferItemProgress): ShikContentItem? {
    if (item.status != TransferItemStatus.COMPLETED) return null
    val isApk = item.wireType == "APK" || item.wireType == "APK_BUNDLE" || item.name.endsWith(".apk", ignoreCase = true)
    if (isApk) return null

    val received = item.receivedFile
    if (received != null) {
        val type = inferContentType(received.displayName, received.mimeType, received.wireType)
        return ShikContentItem(
            id = "session_viewer_${item.id}",
            name = received.displayName,
            type = type,
            sizeBytes = received.sizeBytes,
            uri = received.contentUri,
            mimeType = received.mimeType
        )
    }
    if (item.localUri != null || !item.localPath.isNullOrBlank()) {
        val type = inferContentType(item.name, null, item.wireType)
        return ShikContentItem(
            id = "session_viewer_${item.id}",
            name = item.name,
            type = type,
            sizeBytes = item.totalBytes,
            uri = item.localUri,
            filePath = item.localPath,
            mimeType = null
        )
    }
    return null
}

private fun inferContentType(name: String, mimeType: String?, wireType: String): ShikContentType {
    val ext = name.substringAfterLast('.', "").lowercase()
    val mime = mimeType.orEmpty().lowercase()
    return when {
        wireType == "CONTACT_VCF" || wireType == "CONTACT_JSON" -> ShikContentType.CONTACT
        mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") -> ShikContentType.PHOTO
        mime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v", "flv", "ts") -> ShikContentType.VIDEO
        mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "flac", "ogg", "aac", "wma", "opus", "amr", "mid") -> ShikContentType.MUSIC
        else -> ShikContentType.FILE
    }
}

@Composable
private fun SpeedMetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ShikColors.SurfaceCard.copy(alpha = 0.72f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ShikColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = ShikColors.DeepBlue,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TransferItemRowCard(
    item: TransferItemProgress,
    isPersian: Boolean,
    canCancel: Boolean,
    onCancelItem: () -> Unit,
    onOpenInApp: (() -> Unit)?,
    onInstallApk: (ReceivedFile) -> Unit,
    onRequestContactsPermission: (ReceivedFile) -> Unit,
    hasWriteContactsPermission: Boolean
) {
    val isIncoming = item.direction == TransferDirection.INCOMING
    val itemColor = when (item.status) {
        TransferItemStatus.COMPLETED -> ShikColors.SuccessGreen
        TransferItemStatus.CANCELLED, TransferItemStatus.FAILED -> ShikColors.DangerRed
        TransferItemStatus.TRANSFERRING -> ShikColors.RoyalBlue
        TransferItemStatus.QUEUED -> ShikColors.TextSecondary
    }
    val itemIcon = when (item.wireType) {
        "APK", "APK_BUNDLE" -> Icons.Outlined.Android
        "MEDIA" -> Icons.Outlined.PermMedia
        "CONTACT_VCF", "CONTACT_JSON" -> Icons.Outlined.Contacts
        else -> Icons.Outlined.InsertDriveFile
    }

    val rowShape = RoundedCornerShape(18.dp)
    Surface(
        color = if (item.status == TransferItemStatus.CANCELLED) ShikColors.SurfaceMuted else ShikColors.SurfaceCard,
        shape = rowShape,
        shadowElevation = if (item.status == TransferItemStatus.CANCELLED) 0.dp else 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .then(
                if (onOpenInApp != null) Modifier.clickable(onClick = onOpenInApp)
                else Modifier
            )
            .testTag("transfer_item_row_${item.id}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = itemColor.copy(alpha = 0.12f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(itemIcon, contentDescription = null, tint = itemColor, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (item.status == TransferItemStatus.CANCELLED) ShikColors.TextSecondary else ShikColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isIncoming) Icons.Outlined.ArrowDownward else Icons.Outlined.ArrowUpward,
                            contentDescription = null,
                            tint = itemColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "${formatBytes(item.transferredBytes)} / ${formatBytes(item.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShikColors.TextSecondary
                        )
                        Text("•", style = MaterialTheme.typography.labelSmall, color = ShikColors.TextSecondary)
                        Text(
                            text = itemStatusLabel(item.status, isIncoming, isPersian),
                            style = MaterialTheme.typography.labelSmall,
                            color = itemColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Text(
                    text = "${item.percent}%",
                    style = MaterialTheme.typography.titleSmall,
                    color = itemColor,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("item_percent_${item.id}")
                )

                if (canCancel) {
                    IconButton(
                        onClick = onCancelItem,
                        modifier = Modifier.size(48.dp).testTag("cancel_item_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = shikString("لغو این مورد", "Cancel item"),
                            tint = ShikColors.DangerRed
                        )
                    }
                }
            }

            if (item.status != TransferItemStatus.CANCELLED) {
                LinearProgressIndicator(
                    progress = { item.percent / 100f },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                    color = itemColor,
                    trackColor = ShikColors.TrackColor
                )
            }

            val received = item.receivedFile
            if (isIncoming && item.status == TransferItemStatus.COMPLETED && received != null) {
                received.contactImportMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
                }
                when {
                    received.wireType == "CONTACT_VCF" || received.wireType == "CONTACT_JSON" -> {
                        if (!hasWriteContactsPermission) {
                            Button(
                                onClick = { onRequestContactsPermission(received) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(shikString("اجازه و واردکردن مخاطبین", "Allow and import contacts"))
                            }
                        }
                    }
                    received.wireType == "APK" || received.wireType == "APK_BUNDLE" || received.displayName.endsWith(".apk", true) -> {
                        Button(
                            onClick = { onInstallApk(received) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("install_apk_${item.id}"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                        ) {
                            Icon(Icons.Outlined.Android, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(shikString("نصب برنامه", "Install app"))
                        }
                    }
                    onOpenInApp != null -> {
                        Text(
                            text = shikString("برای بازکردن داخل برنامه لمس کن", "Tap to open inside Shik"),
                            style = MaterialTheme.typography.labelSmall,
                            color = ShikColors.RoyalBlue,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else if (onOpenInApp != null) {
                Text(
                    text = shikString("برای بازکردن داخل برنامه لمس کن", "Tap to open inside Shik"),
                    style = MaterialTheme.typography.labelSmall,
                    color = ShikColors.RoyalBlue,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

private fun itemStatusLabel(status: TransferItemStatus, isIncoming: Boolean, persian: Boolean): String = when (status) {
    TransferItemStatus.QUEUED -> if (persian) "در صف" else "Queued"
    TransferItemStatus.TRANSFERRING -> if (isIncoming) (if (persian) "در حال دریافت" else "Receiving") else (if (persian) "در حال ارسال" else "Sending")
    TransferItemStatus.COMPLETED -> if (persian) "تکمیل شد" else "Done"
    TransferItemStatus.CANCELLED -> if (persian) "لغو شد" else "Cancelled"
    TransferItemStatus.FAILED -> if (persian) "ناموفق" else "Failed"
}

private fun statusLabel(status: TransferStatus, persian: Boolean): String = when (status) {
    TransferStatus.IDLE -> if (persian) "آماده" else "Ready"
    TransferStatus.PREPARING -> if (persian) "آماده‌سازی" else "Preparing"
    TransferStatus.WAITING -> if (persian) "در انتظار" else "Waiting"
    TransferStatus.CONNECTING -> if (persian) "در حال اتصال" else "Connecting"
    TransferStatus.AUTHENTICATING -> if (persian) "احراز هویت" else "Authenticating"
    TransferStatus.CONNECTED -> if (persian) "متصل (آماده دوطرفه)" else "Connected"
    TransferStatus.TRANSFERRING -> if (persian) "در حال انتقال" else "Transferring"
    TransferStatus.PROCESSING -> if (persian) "پردازش فایل‌ها" else "Processing"
    TransferStatus.COMPLETED -> if (persian) "تکمیل شد" else "Completed"
    TransferStatus.FAILED -> if (persian) "ناموفق" else "Failed"
    TransferStatus.CANCELLED -> if (persian) "قطع شد" else "Disconnected"
}

private fun statusColor(status: TransferStatus): Color = when (status) {
    TransferStatus.COMPLETED, TransferStatus.CONNECTED -> ShikColors.SuccessGreen
    TransferStatus.FAILED, TransferStatus.CANCELLED -> ShikColors.DangerRed
    else -> ShikColors.RoyalBlue
}

private fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.coerceAtLeast(0L).toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) { value /= 1024.0; index++ }
    return String.format(Locale.US, if (index == 0) "%.0f %s" else "%.1f %s", value, units[index])
}

private fun formatEta(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val minutes = (safe % 3600L) / 60L
    val secs = safe % 60L
    return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
    else String.format(Locale.US, "%d:%02d", minutes, secs)
}
