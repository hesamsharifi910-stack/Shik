package com.shik.app.profile

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shik.app.BuildConfig
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileScreen(
    initialProfile: ShikUserProfile,
    repository: UserPreferencesRepository,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"

    var username by remember(initialProfile.username) { mutableStateOf(initialProfile.username) }
    var newPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var photoUri by remember(initialProfile.profilePictureUri) {
        mutableStateOf(initialProfile.profilePictureUri?.takeIf { it.isNotBlank() })
    }
    var avatarId by remember(initialProfile.presetAvatarId) { mutableStateOf(initialProfile.presetAvatarId) }
    var language by remember(initialProfile.language) { mutableStateOf(initialProfile.language) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var processingPhoto by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val hasExistingPassword = !initialProfile.connectionPassword.isNullOrBlank() &&
        initialProfile.connectionPassword.length >= 8

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            processingPhoto = true
            errorText = null
            scope.launch {
                val persistedUri = ProfilePhotoStorage.persistPickedPhoto(context.applicationContext, uri)
                if (persistedUri != null) {
                    photoUri = persistedUri
                } else {
                    errorText = if (isPersian) "بارگذاری تصویر انتخاب‌شده انجام نشد." else "Could not load the selected photo."
                }
                processingPhoto = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ShikColors.IceBackground)
    ) {
        // Subtle ambient gradient backdrop matching Shik home aesthetic
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(260.dp)
                .background(Brush.radialGradient(listOf(Color(0xFF9BEFFF).copy(alpha = 0.36f), Color.Transparent)))
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp).testTag("profile_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = shikString("بازگشت", "Back"),
                        tint = ShikColors.DeepBlue
                    )
                }
                Text(
                    text = shikString("ویرایش پروفایل و امنیت", "Edit profile & security"),
                    style = MaterialTheme.typography.titleLarge,
                    color = ShikColors.DeepBlue,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Hero Avatar & Personal Photo Picker Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shikGlass(cornerRadius = 26.dp, elevation = 6.dp)
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        Box(
                            modifier = Modifier
                                .size(108.dp)
                                .shadow(8.dp, CircleShape)
                                .clip(CircleShape)
                                .background(ShikColors.SurfaceCard)
                                .clickable(enabled = !processingPhoto) {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                                .testTag("profile_avatar_preview"),
                            contentAlignment = Alignment.Center
                        ) {
                            ProfileAvatar(photoUri = photoUri, avatarId = avatarId, size = 108.dp)
                            if (processingPhoto) {
                                Box(
                                    modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                }
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .size(48.dp)
                                .clickable(enabled = !processingPhoto) {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                                .testTag("pick_personal_photo_badge"),
                            shape = CircleShape,
                            color = ShikColors.RoyalBlue,
                            shadowElevation = 4.dp
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.AddAPhoto,
                                    contentDescription = shikString("انتخاب عکس از گالری", "Choose personal photo"),
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            enabled = !processingPhoto,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("choose_gallery_photo_button"),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(shikString("انتخاب از عکس‌های شخصی", "Choose personal photo"), textAlign = TextAlign.Center)
                        }
                        if (!photoUri.isNullOrBlank()) {
                            TextButton(
                                onClick = { photoUri = null },
                                enabled = !processingPhoto,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("remove_profile_photo_button"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(shikString("حذف عکس", "Remove"), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    Text(
                        text = shikString("یا یک آواتار آماده انتخاب کن", "Or pick a preset avatar"),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                    AvatarSelector(
                        selectedAvatarId = avatarId,
                        onSelect = {
                            avatarId = it
                            photoUri = null
                        }
                    )
                }

                // Identity Section: Username
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shikGlass(cornerRadius = 24.dp, elevation = 5.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Badge, contentDescription = null, tint = ShikColors.RoyalBlue)
                        Text(
                            text = shikString("نام نمایشی دستگاه", "Device display name"),
                            style = MaterialTheme.typography.titleMedium,
                            color = ShikColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it; errorText = null },
                        modifier = Modifier.fillMaxWidth().testTag("profile_username_input"),
                        label = { Text(shikString("نام کاربری", "Username")) },
                        supportingText = {
                            Text(shikString("این نام هنگام ارسال و دریافت برای دستگاه مقابل نمایش داده می‌شود.", "Shown to the peer device during transfers."))
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp)
                    )
                }

                // Security Section: Connection Password
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shikGlass(cornerRadius = 24.dp, elevation = 5.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = ShikColors.RoyalBlue)
                        Text(
                            text = shikString("رمز اتصال انتقال", "Transfer connection password"),
                            style = MaterialTheme.typography.titleMedium,
                            color = ShikColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (hasExistingPassword) ShikColors.SuccessTint else ShikColors.WarningTint
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = if (hasExistingPassword) ShikColors.SuccessGreen else ShikColors.WarningText,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (hasExistingPassword) {
                                    shikString("رمز اتصال فعلی تنظیم شده است. برای حفظ آن، کادر زیر را خالی بگذار.", "Current password is active. Leave the field below blank to keep it.")
                                } else {
                                    shikString("هنوز رمز اتصال معتبری تنظیم نشده است (حداقل ۸ نویسه لازم است).", "No valid password set yet (minimum 8 characters required).")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasExistingPassword) ShikColors.SuccessGreen else ShikColors.WarningText
                            )
                        }
                    }

                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it; errorText = null },
                        modifier = Modifier.fillMaxWidth().testTag("profile_password_input"),
                        label = {
                            Text(
                                if (hasExistingPassword) shikString("رمز جدید (اختیاری)", "New password (optional)")
                                else shikString("رمز اتصال جدید", "New connection password")
                            )
                        },
                        supportingText = {
                            Text(
                                if (newPassword.isEmpty() && hasExistingPassword) {
                                    shikString("خالی = بدون تغییر رمز فعلی", "Blank = keep current password")
                                } else {
                                    shikString("حداقل ۸ نویسه • با Android Keystore رمزنگاری می‌شود.", "At least 8 characters • encrypted with Android Keystore.")
                                }
                            )
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(
                                onClick = { showPassword = !showPassword },
                                modifier = Modifier.size(48.dp).testTag("toggle_password_visibility")
                            ) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = shikString("نمایش یا مخفی‌کردن رمز", "Toggle password visibility")
                                )
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp)
                    )
                }

                // Language Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shikGlass(cornerRadius = 24.dp, elevation = 4.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Language, contentDescription = null, tint = ShikColors.RoyalBlue)
                        Text(
                            text = shikString("زبان برنامه", "App language"),
                            style = MaterialTheme.typography.titleMedium,
                            color = ShikColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LanguageChoiceChip(
                            label = "فارسی (RTL)",
                            selected = language == "fa",
                            onClick = { language = "fa" },
                            modifier = Modifier.weight(1f).testTag("lang_fa_chip")
                        )
                        LanguageChoiceChip(
                            label = "English (LTR)",
                            selected = language == "en",
                            onClick = { language = "en" },
                            modifier = Modifier.weight(1f).testTag("lang_en_chip")
                        )
                    }
                }

                AnimatedVisibility(visible = errorText != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorText.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }

                Text(
                    text = "Shik v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ShikColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp).testTag("edit_profile_version_label")
                )
            }

            // Bottom Save Bar
            Surface(
                color = ShikColors.SurfaceElevated.copy(alpha = 0.96f),
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onBack,
                        enabled = !saving && !processingPhoto,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(shikString("انصراف", "Cancel"), textAlign = TextAlign.Center)
                    }
                    Button(
                        onClick = {
                            val trimmed = username.trim()
                            when {
                                trimmed.length < 2 -> {
                                    errorText = if (isPersian) "نام کاربری باید حداقل ۲ نویسه باشد." else "Username must contain at least 2 characters."
                                }
                                !hasExistingPassword && newPassword.length < 8 -> {
                                    errorText = if (isPersian) "لطفاً یک رمز اتصال حداقل ۸ نویسه‌ای تعیین کن." else "Please set a connection password of at least 8 characters."
                                }
                                newPassword.isNotEmpty() && newPassword.length < 8 -> {
                                    errorText = if (isPersian) "رمز جدید باید حداقل ۸ نویسه باشد." else "New password must contain at least 8 characters."
                                }
                                else -> {
                                    saving = true
                                    scope.launch {
                                        if (photoUri == null && !initialProfile.profilePictureUri.isNullOrBlank()) {
                                            ProfilePhotoStorage.deleteSavedPhoto(context.applicationContext, initialProfile.profilePictureUri)
                                        }
                                        runCatching {
                                            repository.saveProfile(
                                                username = trimmed,
                                                connectionPassword = newPassword.takeIf { it.isNotBlank() },
                                                profilePictureUri = photoUri,
                                                presetAvatarId = avatarId,
                                                language = language
                                            )
                                        }.onSuccess {
                                            onSaved()
                                        }.onFailure {
                                            errorText = if (isPersian) "ذخیره تغییرات انجام نشد." else "Could not save profile changes."
                                        }
                                        saving = false
                                    }
                                }
                            }
                        },
                        enabled = !saving && !processingPhoto,
                        modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("save_profile_button"),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                    ) {
                        Text(
                            text = if (saving) shikString("در حال ذخیره…", "Saving…")
                            else shikString("ذخیره تغییرات", "Save changes"),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        shadowElevation = if (selected) 3.dp else 1.dp,
        color = if (selected) ShikColors.SurfaceSelected else ShikColors.SurfaceCard.copy(alpha = 0.92f)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) ShikColors.DeepBlue else ShikColors.TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}
