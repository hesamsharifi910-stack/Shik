package com.shik.app.transfer

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shik.app.profile.PeerProfileAvatar
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TransferProgressScreen(
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onSelectFiles: ((isLiveAppend: Boolean) -> Unit)? = null,
    onCancelItem: ((String) -> Unit)? = { itemId -> SenderTransferQueue.cancelItem(itemId) }
) {
    BackHandler(onBack = onBack)

    val progress by TransferProgressStore.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"

    var pendingContactImport by remember { mutableStateOf<ReceivedFile?>(null) }
    var showPeerProfileDialog by remember { mutableStateOf(false) }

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

    val isReceiver = progress.role == TransferRole.RECEIVER
    val active = progress.status in setOf(
        TransferStatus.PREPARING,
        TransferStatus.WAITING,
        TransferStatus.CONNECTING,
        TransferStatus.AUTHENTICATING,
        TransferStatus.TRANSFERRING,
        TransferStatus.PROCESSING
    )
    val canAppendLive = !isReceiver && progress.status in setOf(
        TransferStatus.PREPARING,
        TransferStatus.CONNECTING,
        TransferStatus.AUTHENTICATING,
        TransferStatus.TRANSFERRING
    )

    val peerProfile = progress.peerProfile ?: PeerProfileInfo(
        name = progress.peerName.ifBlank { "Shik" },
        presetAvatarId = "blue",
        photoBytes = null
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ShikColors.IceBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Header with Transfer Title + Corner Peer Profile Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isReceiver) shikString("دریافت فایل", "Receiving files") else shikString("ارسال فایل", "Sending files"),
                    style = MaterialTheme.typography.titleLarge,
                    color = ShikColors.DeepBlue,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor(progress.status).copy(alpha = 0.13f)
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
                    .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(50))
                    .testTag("peer_profile_badge"),
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.88f),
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
                            text = if (isReceiver) shikString("فرستنده", "Sender") else shikString("گیرنده", "Receiver"),
                            style = MaterialTheme.typography.labelSmall,
                            color = ShikColors.TextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Overall Summary Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shikGlass(cornerRadius = 24.dp, elevation = 5.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = Color(0xFFE8F3FF), modifier = Modifier.size(46.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isReceiver) Icons.Outlined.CloudDownload else Icons.Outlined.CloudUpload,
                            contentDescription = null,
                            tint = ShikColors.RoyalBlue,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = progress.message.ifBlank { statusLabel(progress.status, isPersian) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = ShikColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = shikString(
                            "${progress.completedFiles} از ${progress.totalFiles} مورد تکمیل‌شده",
                            "${progress.completedFiles} of ${progress.totalFiles} items completed"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                }
                if (active && progress.status != TransferStatus.WAITING && progress.status != TransferStatus.TRANSFERRING) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = ShikColors.RoyalBlue)
                }
            }

            LinearProgressIndicator(
                progress = { progress.percent / 100f },
                modifier = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(50)),
                color = ShikColors.RoyalBlue,
                trackColor = Color(0xFFE3ECFA)
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${progress.percent}%", color = ShikColors.DeepBlue, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${formatBytes(progress.transferredBytes)} / ${formatBytes(progress.totalBytes)}",
                    color = ShikColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    title = shikString("سرعت", "Speed"),
                    value = "${formatBytes(progress.speedBytesPerSecond)}/s",
                    icon = { Icon(Icons.Outlined.Speed, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = shikString("زمان باقی‌مانده", "ETA"),
                    value = progress.etaSeconds?.let { formatEta(it) } ?: "—",
                    icon = { Icon(Icons.Outlined.InsertDriveFile, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Per-Item Transfer List (with real individual % and cancel / install / import actions)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = shikString("فهرست فایل‌ها (${progress.items.size})", "Transfer items (${progress.items.size})"),
                style = MaterialTheme.typography.titleMedium,
                color = ShikColors.DeepBlue,
                fontWeight = FontWeight.Bold
            )
            if (!isReceiver && onSelectFiles != null && active) {
                Surface(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { onSelectFiles(canAppendLive) }
                        .testTag("inline_add_files_pill"),
                    shape = RoundedCornerShape(50),
                    color = Color(0xFFE5F0FF)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(18.dp))
                        Text(
                            text = shikString("افزودن فایل", "Add files"),
                            color = ShikColors.DeepBlue,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            items(progress.items, key = { it.id }) { item ->
                TransferItemRowCard(
                    item = item,
                    isReceiver = isReceiver,
                    isPersian = isPersian,
                    canCancel = !isReceiver && onCancelItem != null &&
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

        if (progress.status == TransferStatus.COMPLETED) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = Color(0xFF178553))
                Text(
                    shikString("انتقال با موفقیت انجام شد.", "Transfer completed successfully."),
                    color = Color(0xFF178553),
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        if (progress.status == TransferStatus.FAILED) {
            Text(
                progress.message,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Bottom Controls
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!isReceiver && onSelectFiles != null) {
                Button(
                    onClick = { onSelectFiles(canAppendLive) },
                    modifier = Modifier.weight(1.2f).heightIn(min = 48.dp).testTag("add_more_files_button"),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(
                        if (active) shikString("افزودن فایل", "Add files")
                        else shikString("انتخاب فایل", "Select files"),
                        textAlign = TextAlign.Center
                    )
                }
            }
            if (active) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cancel_all_transfer_button"),
                    shape = RoundedCornerShape(15.dp)
                ) {
                    Text(shikString("لغو انتقال", "Cancel"), textAlign = TextAlign.Center)
                }
            }
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("transfer_back_button"),
                shape = RoundedCornerShape(15.dp)
            ) {
                Text(if (isPersian) "بازگشت" else "Back", textAlign = TextAlign.Center)
            }
        }
    }

    // Peer Profile Popup Dialog
    if (showPeerProfileDialog) {
        AlertDialog(
            onDismissRequest = { showPeerProfileDialog = false },
            modifier = Modifier.testTag("peer_profile_dialog"),
            title = {
                Text(
                    text = if (isReceiver) shikString("پروفایل فرستنده", "Sender profile")
                    else shikString("پروفایل گیرنده", "Receiver profile"),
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
                            text = if (isReceiver) shikString("در حال ارسال فایل به شما", "Sending files to you")
                            else shikString("در حال دریافت فایل از شما", "Receiving files from you"),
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
    isReceiver: Boolean,
    isPersian: Boolean,
    canCancel: Boolean,
    onCancelItem: () -> Unit,
    onInstallApk: (ReceivedFile) -> Unit,
    onRequestContactsPermission: (ReceivedFile) -> Unit,
    hasWriteContactsPermission: Boolean
) {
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${formatBytes(item.transferredBytes)} / ${formatBytes(item.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShikColors.TextSecondary
                        )
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShikColors.TextSecondary
                        )
                        Text(
                            text = itemStatusLabel(item.status, isReceiver, isPersian),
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
            if (isReceiver && item.status == TransferItemStatus.COMPLETED && received != null) {
                received.contactImportMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
                }
                if ((received.wireType == "CONTACT_VCF" || received.wireType == "CONTACT_JSON") && !hasWriteContactsPermission) {
                    Button(
                        onClick = { onRequestContactsPermission(received) },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(shikString("اجازه و واردکردن مخاطبین", "Allow and import contacts"))
                    }
                }
                if (received.wireType == "APK" || received.wireType == "APK_BUNDLE") {
                    Text(
                        shikString(
                            "فقط برنامه‌هایی را نصب کن که فرستنده و ناشر آن‌ها را می‌شناسی.",
                            "Only install apps from senders and publishers you trust."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                    Button(
                        onClick = { onInstallApk(received) },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(shikString("نصب برنامه", "Install app"))
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier, color = Color(0xFFF3F7FD), shape = RoundedCornerShape(14.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            icon()
            Column {
                Text(title, color = ShikColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                Text(value, color = ShikColors.DeepBlue, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private fun itemStatusLabel(status: TransferItemStatus, isReceiver: Boolean, persian: Boolean): String = when (status) {
    TransferItemStatus.QUEUED -> if (persian) "در صف" else "Queued"
    TransferItemStatus.TRANSFERRING -> if (isReceiver) (if (persian) "در حال دریافت" else "Receiving") else (if (persian) "در حال ارسال" else "Sending")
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
    TransferStatus.TRANSFERRING -> if (persian) "در حال انتقال" else "Transferring"
    TransferStatus.PROCESSING -> if (persian) "پردازش فایل‌ها" else "Processing"
    TransferStatus.COMPLETED -> if (persian) "تکمیل شد" else "Completed"
    TransferStatus.FAILED -> if (persian) "ناموفق" else "Failed"
    TransferStatus.CANCELLED -> if (persian) "لغو شد" else "Cancelled"
}

private fun statusColor(status: TransferStatus): Color = when (status) {
    TransferStatus.COMPLETED -> Color(0xFF168653)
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
