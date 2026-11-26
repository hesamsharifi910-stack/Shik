package com.shik.app.transfer

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import java.util.Locale

@Composable
fun TransferProgressScreen(
    onBack: () -> Unit,
    onCancel: () -> Unit
) {
    val progress by TransferProgressStore.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"
    var pendingContactImport by remember { androidx.compose.runtime.mutableStateOf<ReceivedFile?>(null) }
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

    Column(
        modifier = Modifier.fillMaxSize().background(ShikColors.IceBackground).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isReceiver) shikString("دریافت فایل", "Receiving files") else shikString("ارسال فایل", "Sending files"),
                style = MaterialTheme.typography.titleLarge,
                color = ShikColors.DeepBlue,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            Surface(shape = RoundedCornerShape(50), color = statusColor(progress.status).copy(alpha = 0.12f)) {
                Text(
                    statusLabel(progress.status, isPersian),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    color = statusColor(progress.status),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = Color.White,
            shadowElevation = 5.dp
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = CircleShape, color = Color(0xFFE8F3FF), modifier = Modifier.size(48.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            androidx.compose.material3.Icon(
                                if (isReceiver) Icons.Outlined.CloudDownload else Icons.Outlined.CloudUpload,
                                contentDescription = null,
                                tint = ShikColors.RoyalBlue,
                                modifier = Modifier.size(27.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            progress.peerName.ifBlank { "Shik" },
                            style = MaterialTheme.typography.titleMedium,
                            color = ShikColors.TextPrimary
                        )
                        Text(
                            progress.message.ifBlank { statusLabel(progress.status, isPersian) },
                            style = MaterialTheme.typography.bodySmall,
                            color = ShikColors.TextSecondary
                        )
                    }
                    if (active && progress.status != TransferStatus.WAITING && progress.status != TransferStatus.TRANSFERRING) {
                        CircularProgressIndicator(modifier = Modifier.size(25.dp), strokeWidth = 2.dp)
                    }
                }

                LinearProgressIndicator(
                    progress = progress.percent / 100f,
                    modifier = Modifier.fillMaxWidth().height(9.dp),
                    color = ShikColors.RoyalBlue,
                    trackColor = Color(0xFFE5EDF9)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${progress.percent}%", color = ShikColors.DeepBlue, style = MaterialTheme.typography.titleMedium)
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
                        icon = { androidx.compose.material3.Icon(Icons.Outlined.Speed, contentDescription = null, tint = ShikColors.RoyalBlue) },
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        title = shikString("زمان باقی‌مانده", "ETA"),
                        value = progress.etaSeconds?.let { formatEta(it) } ?: "—",
                        icon = { androidx.compose.material3.Icon(Icons.Outlined.InsertDriveFile, contentDescription = null, tint = ShikColors.RoyalBlue) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    shikString(
                        "${progress.completedFiles} از ${progress.totalFiles} فایل تکمیل شده",
                        "${progress.completedFiles} of ${progress.totalFiles} files completed"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary
                )
                if (progress.currentFileName.isNotBlank()) {
                    Text(
                        progress.currentFileName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ShikColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (progress.receivedFiles.isNotEmpty()) {
            Text(shikString("فایل‌های دریافت‌شده", "Received items"), style = MaterialTheme.typography.titleMedium, color = ShikColors.DeepBlue)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f, fill = false)) {
                items(progress.receivedFiles, key = { it.contentUri.toString() }) { file ->
                    Surface(color = Color.White, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(file.displayName, style = MaterialTheme.typography.bodyMedium, color = ShikColors.TextPrimary)
                            file.contactImportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary) }
                            if ((file.wireType == "CONTACT_VCF" || file.wireType == "CONTACT_JSON") &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                                Button(onClick = {
                                    pendingContactImport = file
                                    writeContactsPermission.launch(Manifest.permission.WRITE_CONTACTS)
                                }) {
                                    Text(shikString("اجازه و واردکردن مخاطبین", "Allow and import contacts"))
                                }
                            }
                            if (file.wireType == "APK" || file.wireType == "APK_BUNDLE") {
                                Text(
                                    shikString(
                                        "فقط برنامه‌هایی را نصب کن که فرستنده و ناشر آن‌ها را می‌شناسی. Android پیش از نصب تأیید جداگانه می‌خواهد.",
                                        "Only install apps from senders and publishers you trust. Android will ask for separate confirmation before installation."
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ShikColors.TextSecondary
                                )
                                Button(onClick = {
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            ReceivedDataProcessor.installApkOrBundle(context.applicationContext, file)
                                        }
                                        result.onFailure { error ->
                                            Toast.makeText(context, error.localizedMessage ?: "Could not start installer.", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }) {
                                    Text(shikString("نصب برنامه", "Install app"))
                                }
                            }
                        }
                    }
                }
            }
        } else if (progress.completedFileNames.isNotEmpty()) {
            Text(shikString("فایل‌های ارسال‌شده", "Sent items"), style = MaterialTheme.typography.titleMedium, color = ShikColors.DeepBlue)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.weight(1f, fill = false)) {
                items(progress.completedFileNames, key = { it }) { name ->
                    Surface(color = Color.White, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(name, modifier = Modifier.padding(11.dp), color = ShikColors.TextPrimary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        if (progress.status == TransferStatus.COMPLETED) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                androidx.compose.material3.Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = Color(0xFF178553))
                Text(shikString("انتقال با موفقیت انجام شد.", "Transfer completed successfully."), color = Color(0xFF178553), fontWeight = FontWeight.SemiBold)
            }
        }
        if (progress.status == TransferStatus.FAILED) {
            Text(progress.message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (active) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                    Text(shikString("لغو انتقال", "Cancel transfer"))
                }
            }
            Button(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text(if (isPersian) "بازگشت" else "Back")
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
    Surface(modifier, color = Color(0xFFF3F7FD), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            icon()
            Text(title, color = ShikColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
            Text(value, color = ShikColors.DeepBlue, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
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
