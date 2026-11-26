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

@Composable
fun ConnectionReadyScreen(
    receiverName: String,
    onDisconnect: () -> Unit
) {
    val selected = PendingSelectionStore.peek()
    val totalBytes = selected.sumOf { it.sizeBytes.coerceAtLeast(0L) }

    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFFF2F8FF)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(shape = CircleShape, color = Color(0xFFDDF5E8), modifier = Modifier.size(92.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Outlined.Wifi, contentDescription = null, tint = Color(0xFF168653), modifier = Modifier.size(48.dp))
            }
        }
        Text(shikString("اتصال Wi-Fi محلی برقرار شد", "Local Wi-Fi connected"), style = MaterialTheme.typography.headlineSmall, color = Color(0xFF174B93), modifier = Modifier.padding(top = 22.dp))
        Text(shikString("شبکه گیرنده: $receiverName", "Receiver: $receiverName"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(
            shikString("اتصال Wi‑Fi محلی تأیید شد. دسترس‌پذیری سرویس شیک روی گوشی مقابل و انتقال واقعی فایل در فاز ۶ با نشست TCP احراز هویت‌شده بررسی می‌شود.", "The local Wi-Fi association is active. Shik service reachability and file transfer will be verified in Phase 6 using an authenticated TCP session."),
            textAlign = TextAlign.Center,
            color = Color(0xFF61718C),
            modifier = Modifier.padding(top = 10.dp, bottom = 20.dp)
        )
        Surface(color = Color.White, shape = MaterialTheme.shapes.large, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(shikString("محتوای آماده ارسال", "Selected content"), style = MaterialTheme.typography.titleMedium)
                Text(shikString("${selected.size} مورد انتخاب‌شده", "${selected.size} items selected"), color = Color(0xFF61718C))
                Text(shikString("حجم قابل محاسبه: ${formatByteSize(totalBytes)}", "Calculated size: ${formatByteSize(totalBytes)}"), color = Color(0xFF61718C))
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onDisconnect, modifier = Modifier.weight(1f)) { Text(shikString("قطع اتصال", "Disconnect")) }
            Button(onClick = onDisconnect, modifier = Modifier.weight(1f)) { Text(shikString("بازگشت", "Back")) }
        }
    }
}
