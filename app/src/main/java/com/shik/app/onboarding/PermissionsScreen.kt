package com.shik.app.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass

private data class PermissionGroup(
    val titleFa: String,
    val titleEn: String,
    val detailFa: String,
    val detailEn: String,
    val icon: ImageVector,
    val permissions: List<String> = emptyList(),
    val specialAllFiles: Boolean = false
)

@Composable
fun PermissionsScreen(onContinue: () -> Unit) {
    val context = LocalContext.current
    var refreshVersion by remember { mutableIntStateOf(0) }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshVersion++
    }
    val allFilesSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshVersion++
    }

    val groups = remember {
        buildList {
            add(
                PermissionGroup(
                    titleFa = "اتصال و دستگاه‌های نزدیک",
                    titleEn = "Connection and nearby devices",
                    detailFa = "برای راه‌اندازی هات‌اسپات محلی و اتصال Wi‑Fi بین دو گوشی استفاده می‌شود.",
                    detailEn = "Used to start a local-only hotspot and connect the two phones over Wi-Fi.",
                    icon = Icons.Outlined.Wifi,
                    permissions = listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
                )
            )
            val mediaPermissions = mutableListOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                mediaPermissions.add("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
            }
            add(
                PermissionGroup(
                    titleFa = "عکس، ویدئو و موسیقی",
                    titleEn = "Photos, videos and audio",
                    detailFa = "برای نمایش و انتخاب رسانه‌های موردنظر جهت ارسال. در Android 14 ممکن است فقط رسانه‌های انتخاب‌شده در دسترس باشند.",
                    detailEn = "Allows the user to browse and select media to send. Android 14 may grant access only to selected photos and videos.",
                    icon = Icons.Outlined.Image,
                    permissions = mediaPermissions
                )
            )
            add(
                PermissionGroup(
                    titleFa = "دوربین",
                    titleEn = "Camera",
                    detailFa = "فقط برای اسکن QR هنگام اتصال به دستگاه دیگر.",
                    detailEn = "Used only to scan a QR code when connecting to another device.",
                    icon = Icons.Outlined.CameraAlt,
                    permissions = listOf(Manifest.permission.CAMERA)
                )
            )
            add(
                PermissionGroup(
                    titleFa = "مخاطبین",
                    titleEn = "Contacts",
                    detailFa = "برای انتخاب مخاطب و واردکردن مخاطب دریافتی. خواندن و نوشتن فقط هنگام استفاده از این قابلیت انجام می‌شود.",
                    detailEn = "Used to select contacts and import received contacts. Read and write access is requested only when this feature is used.",
                    icon = Icons.Outlined.Contacts,
                    permissions = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
                )
            )
            add(
                PermissionGroup(
                    titleFa = "مدیریت همه فایل‌ها",
                    titleEn = "Manage all files",
                    detailFa = "دسترسی ویژه و غیرضروری برای همه نسخه‌هاست. ترجیحاً در فاز فایل‌گزین از MediaStore و Storage Access Framework استفاده می‌کنیم.",
                    detailEn = "A special, non-essential access. The file picker should prefer MediaStore and the Storage Access Framework.",
                    icon = Icons.Outlined.FolderOpen,
                    specialAllFiles = true
                )
            )
            add(
                PermissionGroup(
                    titleFa = "اعلان‌ها",
                    titleEn = "Notifications",
                    detailFa = "برای نمایش وضعیت انتقال در اعلان پایدار اندروید ۱۳ به بالا.",
                    detailEn = "Used to show persistent transfer status notifications on Android 13 and later.",
                    icon = Icons.Outlined.Notifications,
                    permissions = listOf(Manifest.permission.POST_NOTIFICATIONS)
                )
            )
        }
    }

    val allFilesGranted = Environment.isExternalStorageManager()
    val permissionRefreshKey = refreshVersion

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = shikString("دسترسی‌های شیک", "Shik permissions"),
            style = MaterialTheme.typography.headlineLarge,
            color = ShikColors.DeepBlue
        )
        Text(
            text = shikString(
                "برای حفظ حریم خصوصی، هر دسترسی جداگانه و فقط برای قابلیت مربوط به آن درخواست می‌شود. می‌توانی دسترسی‌های غیرضروری را رد کنی و بعداً از تنظیمات فعال کنی.",
                "To protect your privacy, each permission is requested separately for its feature. You can decline optional permissions and enable them later in Settings."
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = ShikColors.TextSecondary
        )

        androidx.compose.runtime.key(permissionRefreshKey) {
        groups.forEach { group ->
            val grantedCount = if (group.specialAllFiles) {
                if (allFilesGranted) 1 else 0
            } else {
                group.permissions.count {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                }
            }
            val totalCount = if (group.specialAllFiles) 1 else group.permissions.size
            val isGranted = grantedCount == totalCount
            val isPartial = grantedCount in 1 until totalCount
            val status = when {
                isGranted -> shikString("فعال است", "Granted")
                isPartial -> shikString("دسترسی جزئی", "Partial access")
                else -> shikString("فعال نشده", "Not granted")
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = ShikColors.GlassWhite
            ) {
                Column(
                    modifier = Modifier.shikGlass(cornerRadius = 22.dp, elevation = 3.dp).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = group.icon,
                            contentDescription = null,
                            tint = if (isGranted) ShikColors.RoyalBlue else ShikColors.TextSecondary
                        )
                        Text(
                            text = shikString(group.titleFa, group.titleEn),
                            modifier = Modifier.weight(1f).padding(start = 10.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = ShikColors.TextPrimary
                        )
                        Text(status, style = MaterialTheme.typography.labelSmall, color = ShikColors.RoyalBlue)
                    }
                    Text(
                        text = shikString(group.detailFa, group.detailEn),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                    TextButton(
                        onClick = {
                            if (group.specialAllFiles) {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                runCatching { allFilesSettingsLauncher.launch(intent) }
                                    .onFailure {
                                        allFilesSettingsLauncher.launch(
                                            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                        )
                                    }
                            } else {
                                runtimePermissionLauncher.launch(group.permissions.toTypedArray())
                            }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(
                            text = when {
                                isGranted -> shikString("بررسی مجدد", "Check again")
                                group.specialAllFiles -> shikString("بازکردن تنظیمات", "Open settings")
                                else -> shikString("درخواست دسترسی", "Request access")
                            }
                        )
                    }
                }
            }
        }
        }

        Text(
            text = shikString(
                "نکته: دسترسی «مدیریت همه فایل‌ها» مجوزی ویژه است و برای انتشار در Google Play به توجیه و تأیید نیاز دارد.",
                "Note: All-files access is a special permission and requires policy justification and approval for Google Play."
            ),
            style = MaterialTheme.typography.bodySmall,
            color = ShikColors.TextSecondary
        )
        Spacer(Modifier.height(4.dp))
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text(shikString("ادامه", "Continue"))
        }
    }
}
