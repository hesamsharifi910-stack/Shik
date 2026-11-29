package com.shik.app.connection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shik.app.content.PendingSelectionStore
import com.shik.app.content.formatByteSize
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors

@Composable
fun ConnectionReadyScreen(
    receiverName: String,
    onDisconnect: () -> Unit
) {
    val selected = PendingSelectionStore.peek()
    val totalBytes = selected.sumOf { it.sizeBytes.coerceAtLeast(0L) }

    Column(
        modifier = Modifier.fillMaxSize().background(ShikColors.IceBackground).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(shape = CircleShape, color = ShikColors.SuccessTint, modifier = Modifier.size(92.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Outlined.Wifi, contentDescription = null, tint = ShikColors.SuccessGreen, modifier = Modifier.size(48.dp))
            }
        }
        Text(shikString("اتصال Wi-Fi محلی برقرار شد", "Local Wi-Fi connected"), style = MaterialTheme.typography.headlineSmall, color = ShikColors.DeepBlue, modifier = Modifier.padding(top = 22.dp))
        Text(shikString("شبکه گیرنده: $receiverName", "Receiver: $receiverName"), style = MaterialTheme.typography.titleMedium, color = ShikColors.TextPrimary, modifier = Modifier.padding(top = 8.dp))
        Text(
            shikString("اتصال Wi‑Fi محلی تأیید شد. نشست انتقال رمزنگاری‌شده با گوشی مقابل آماده است.", "The local Wi-Fi association is active and ready for encrypted file transfer."),
            textAlign = TextAlign.Center,
            color = ShikColors.TextSecondary,
            modifier = Modifier.padding(top = 10.dp, bottom = 20.dp)
        )
        Surface(color = ShikColors.SurfaceCard, shape = MaterialTheme.shapes.large, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(shikString("محتوای آماده ارسال", "Selected content"), style = MaterialTheme.typography.titleMedium, color = ShikColors.TextPrimary)
                Text(shikString("${selected.size} مورد انتخاب‌شده", "${selected.size} items selected"), color = ShikColors.TextSecondary)
                Text(shikString("حجم قابل محاسبه: ${formatByteSize(totalBytes)}", "Calculated size: ${formatByteSize(totalBytes)}"), color = ShikColors.TextSecondary)
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onDisconnect, modifier = Modifier.weight(1f)) { Text(shikString("قطع اتصال", "Disconnect")) }
            Button(onClick = onDisconnect, modifier = Modifier.weight(1f)) { Text(shikString("بازگشت", "Back")) }
        }
    }
}
