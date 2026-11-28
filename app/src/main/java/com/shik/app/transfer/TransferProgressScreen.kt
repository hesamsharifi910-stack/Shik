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
import androidx.compose.material.icons.outlined.OpenInNew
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
    onCancelItem: ((String) -> Unit)? = { itemId -> SenderTransferQueue.cancelItem(itemId) }
) {
    BackHandler(onBack = onCancel)

    val progress by TransferProgressStore.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"

    var pendingContactImport by remember { mutableStateOf<ReceivedFile?>(null) }
    var showPeerProfileDialog by remember { mutableStateOf(false) }
    var promptedApkUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    var activeInstallPromptFile by remember { mutableStateOf<ReceivedFile?>(null) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    // Prompt automatically once per newly completed incoming .apk file
    LaunchedEffect(progress.items) {
        val newlyCompletedApk = progress.items
            .asSequence()
            .filter {
                it.direction == TransferDirection.INCOMING &&
                    it.status == TransferItemStatus.COMPLETED &&
                    (it.wireType == "APK" || it.wireType == "APK_BUNDLE")
            }
            .mapNotNull { it.receivedFile }
            .firstOrNull { it.contentUri !in promptedApkUris }

        if (newlyCompletedApk != null && activeInstallPromptFile == null) {
            promptedApkUris = promptedApkUris + newlyCompletedApk.contentUri
            activeInstallPromptFile = newlyCompletedApk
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
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor(progress.status).copy(alpha = 0.14f)
                ) {
                    Text(
                        text = statusLabel(progress.status, isPersian),
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
                        color = statusColor(progress.status),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Corner Peer Profile Badge (clickable to view name & photo + Close button)
            Surface(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(max = 185.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { showPeerProfileDialog = true }
                    .testTag("peer_profile_badge"),
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.92f),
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
                            text = shikString("متصل", "Connected"),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF168653),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Enlarged Top Hero Connection & Transfer Panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shikGlass(cornerRadius = 28.dp, elevation = 7.dp)
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(shape = CircleShape, color = Color(0xFFE7F2FF), modifier = Modifier.size(54.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDone,
                            contentDescription = null,
                            tint = ShikColors.RoyalBlue,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = progress.message.ifBlank { statusLabel(progress.status, isPersian) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ShikColors.TextPrimary,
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

            if (progress.speedBytesPerSecond > 0L) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFF2F7FF),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Speed, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(18.dp))
                        Text(
                            text = "${formatBytes(progress.speedBytesPerSecond)}/s",
                            style = MaterialTheme.typography.labelLarge,
                            color = ShikColors.DeepBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (progress.currentFileName.isNotBlank()) {
                            Text(
                                text = "• ${progress.currentFileName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = ShikColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progress.percent / 100f },
                modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)),
                color = ShikColors.RoyalBlue,
                trackColor = Color(0xFFE0EBFA)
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
                            color = ShikColors.DeepBlue,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("overall_progress_percent")
                        )
                        Text(
                            text = shikString("پیشرفت کل", "Overall progress"),
                            style = MaterialTheme.typography.labelSmall,
                            color = ShikColors.TextSecondary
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
                                tint = ShikColors.RoyalBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = formatEta(displayTimerSeconds),
                                style = MaterialTheme.typography.titleLarge,
                                color = ShikColors.DeepBlue,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("connection_countdown_timer")
                            )
                        }
                        Text(
                            text = if (isCountdown) shikString("زمان باقی‌مانده", "Time left")
                            else shikString("مدت اتصال", "Connected"),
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
                    text = shikString(
                        "هنوز فایلی انتخاب نشده است. برای ارسال از دکمه «انتخاب فایل» پایین استفاده کن.",
                        "No files yet. Tap Select File below from either phone to send."
                    ),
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
                    TransferItemRowCard(
                        item = item,
                        isPersian = isPersian,
                        canCancel = item.direction == TransferDirection.OUTGOING &&
                            onCancelItem != null &&
                            (item.status == TransferItemStatus.QUEUED || item.status == TransferItemStatus.TRANSFERRING),
                        onCancelItem = { onCancelItem?.invoke(item.id) },
                        onInstallApk = { received ->
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    ReceivedDataProcessor.installApkOrBundle(context.applicationContext, received)
                                }
                                result.onFailure { error ->
                                    Toast.makeText(context, error.localizedMessage ?: "Could not start installer.", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        onOpenExternal = { received ->
                            ReceivedDataProcessor.openExternalFile(context, received).onFailure { error ->
                                Toast.makeText(
                                    context,
                                    error.localizedMessage ?: if (isPersian) "برنامه‌ای برای بازکردن این فایل پیدا نشد." else "No app available to open this file.",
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
                enabled = progress.isSessionActive,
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
                    containerColor = Color(0xFFFFEAEA),
                    contentColor = Color(0xFFB3261E)
                )
            ) {
                Text(
                    shikString("قطع اتصال", "Cancel Connection"),
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
        }
    }

    // Automatic APK Install Prompt Dialog when an app finishes receiving
    activeInstallPromptFile?.let { apkFile ->
        AlertDialog(
            onDismissRequest = { activeInstallPromptFile = null },
            title = {
                Text(
                    text = shikString("نصب برنامه دریافت‌شده", "Install received app"),
                    color = ShikColors.DeepBlue,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = shikString(
                        "فایل «${apkFile.displayName}» به طور کامل دریافت شد. آیا می‌خواهی الان نصب شود؟",
                        "\"${apkFile.displayName}\" finished receiving. Install it now?"
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ShikColors.TextPrimary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        activeInstallPromptFile = null
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                ReceivedDataProcessor.installApkOrBundle(context.applicationContext, apkFile)
                            }
                            res.onFailure { err ->
                                Toast.makeText(context, err.localizedMessage ?: "Could not start installer.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                ) {
                    Text(shikString("نصب", "Install"))
                }
            },
            dismissButton = {
                TextButton(onClick = { activeInstallPromptFile = null }) {
                    Text(shikString("بعداً", "Later"))
                }
            }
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
                        color = Color.White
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
                        color = Color(0xFFE7F2FF)
                    ) {
                        Text(
                            text = shikString("اتصال مستقیم و رمزنگاری‌شده برقرار است", "Encrypted two-way connection active"),
                            style = MaterialTheme.typography.labelMedium,
                            color = ShikColors.DeepBlue,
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

@Composable
private fun TransferItemRowCard(
    item: TransferItemProgress,
    isPersian: Boolean,
    canCancel: Boolean,
    onCancelItem: () -> Unit,
    onInstallApk: (ReceivedFile) -> Unit,
    onOpenExternal: (ReceivedFile) -> Unit,
    onRequestContactsPermission: (ReceivedFile) -> Unit,
    hasWriteContactsPermission: Boolean
) {
    val isIncoming = item.direction == TransferDirection.INCOMING
    val itemColor = when (item.status) {
        TransferItemStatus.COMPLETED -> Color(0xFF168653)
        TransferItemStatus.CANCELLED, TransferItemStatus.FAILED -> Color(0xFFB3261E)
        TransferItemStatus.TRANSFERRING -> ShikColors.RoyalBlue
        TransferItemStatus.QUEUED -> ShikColors.TextSecondary
    }
    val itemIcon = when (item.wireType) {
        "APK", "APK_BUNDLE" -> Icons.Outlined.Android
        "MEDIA" -> Icons.Outlined.PermMedia
        "CONTACT_VCF", "CONTACT_JSON" -> Icons.Outlined.Contacts
        else -> Icons.Outlined.InsertDriveFile
    }

    Surface(
        color = if (item.status == TransferItemStatus.CANCELLED) Color(0xFFF6F7FB) else Color.White,
        shape = RoundedCornerShape(18.dp),
        shadowElevation = if (item.status == TransferItemStatus.CANCELLED) 0.dp else 2.dp,
        modifier = Modifier.fillMaxWidth()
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
                            contentDescription = shikString("لغو ارسال این مورد", "Cancel sending item"),
                            tint = Color(0xFFB3261E)
                        )
                    }
                }
            }

            if (item.status != TransferItemStatus.CANCELLED) {
                LinearProgressIndicator(
                    progress = { item.percent / 100f },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                    color = itemColor,
                    trackColor = Color(0xFFE7EFFA)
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
                    received.wireType == "APK" || received.wireType == "APK_BUNDLE" -> {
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
                    else -> {
                        Button(
                            onClick = { onOpenExternal(received) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("open_external_${item.id}"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFE6F0FF),
                                contentColor = ShikColors.DeepBlue
                            )
                        ) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(shikString("باز کردن", "Open"))
                        }
                    }
                }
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
    TransferStatus.COMPLETED, TransferStatus.CONNECTED -> Color(0xFF168653)
    TransferStatus.FAILED, TransferStatus.CANCELLED -> Color(0xFFB3261E)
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
