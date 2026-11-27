package com.shik.app.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileSetupScreen(
    initialProfile: ShikUserProfile,
    repository: UserPreferencesRepository,
    onContinue: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"
    var username by remember(initialProfile.username) { mutableStateOf(initialProfile.username) }
    var connectionPassword by remember { mutableStateOf("") }
    var photoUri by remember(initialProfile.profilePictureUri) {
        mutableStateOf(initialProfile.profilePictureUri)
    }
    var avatarId by remember(initialProfile.presetAvatarId) {
        mutableStateOf(initialProfile.presetAvatarId)
    }
    var language by remember(initialProfile.language) { mutableStateOf(initialProfile.language) }
    var showPassword by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val persisted = ProfilePhotoStorage.persistPickedPhoto(context.applicationContext, uri)
                if (persisted != null) {
                    photoUri = persisted
                } else {
                    errorText = if (isPersian) "بارگذاری تصویر انتخاب‌شده انجام نشد." else "Could not load the selected photo."
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = shikString("پروفایل شما", "Your profile"),
            style = MaterialTheme.typography.headlineLarge,
            color = ShikColors.DeepBlue
        )
        Text(
            text = shikString(
                "نام و رمز اتصال را مشخص کن تا دستگاه‌های دیگر بتوانند هویت مقصد را تشخیص دهند.",
                "Choose a name and connection password so other devices can identify the receiver."
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = ShikColors.TextSecondary
        )

        Surface(
            modifier = Modifier.fillMaxWidth().shikGlass(cornerRadius = 26.dp, elevation = 4.dp).padding(18.dp),
            color = ShikColors.GlassWhite,
            shape = MaterialTheme.shapes.large
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ProfileAvatar(photoUri, avatarId, size = 92.dp)
                TextButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                ) {
                    Text(shikString("انتخاب تصویر از گالری", "Choose a gallery photo"))
                }
                Text(
                    text = shikString("یا یکی از آواتارها را انتخاب کن", "Or choose a preset avatar"),
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary
                )
                AvatarSelector(selectedAvatarId = avatarId, onSelect = {
                    avatarId = it
                    photoUri = null
                })
            }
        }

        OutlinedTextField(
            value = username,
            onValueChange = { username = it; errorText = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(shikString("نام کاربری", "Username")) },
            singleLine = true
        )
        OutlinedTextField(
            value = connectionPassword,
            onValueChange = { connectionPassword = it; errorText = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(shikString("رمز اتصال", "Connection password")) },
            supportingText = {
                Text(shikString("حداقل ۸ نویسه؛ این رمز در حافظه امن دستگاه رمزگذاری می‌شود.", "At least 8 characters; the secret is encrypted using Android Keystore."))
            },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = shikString("نمایش یا مخفی‌کردن رمز", "Toggle password visibility")
                    )
                }
            },
            singleLine = true
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
        ) {
            Text(
                text = shikString("زبان برنامه", "App language"),
                color = ShikColors.TextSecondary,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            TextButton(onClick = { language = "fa" }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("فارسی", color = if (language == "fa") ShikColors.RoyalBlue else ShikColors.TextSecondary)
            }
            TextButton(onClick = { language = "en" }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("English", color = if (language == "en") ShikColors.RoyalBlue else ShikColors.TextSecondary)
            }
        }

        if (errorText != null) {
            Text(errorText.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = {
                val cleanName = username.trim()
                when {
                    cleanName.length < 2 -> errorText = if (isPersian) "نام کاربری باید حداقل ۲ نویسه باشد." else "Username must contain at least 2 characters."
                    connectionPassword.length < 8 -> errorText = if (isPersian) "رمز اتصال باید حداقل ۸ نویسه باشد." else "Connection password must contain at least 8 characters."
                    else -> {
                        isSaving = true
                        scope.launch {
                            runCatching {
                                repository.saveProfile(
                                    username = cleanName,
                                    connectionPassword = connectionPassword,
                                    profilePictureUri = photoUri,
                                    presetAvatarId = avatarId,
                                    language = language
                                )
                            }.onSuccess { onContinue() }
                                .onFailure { errorText = if (isPersian) "ذخیره پروفایل انجام نشد. دوباره تلاش کن." else "Profile could not be saved. Please try again." }
                            isSaving = false
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = !isSaving
        ) {
            Text(if (isSaving) shikString("در حال ذخیره…", "Saving…") else shikString("ادامه", "Continue"))
        }
    }
}
