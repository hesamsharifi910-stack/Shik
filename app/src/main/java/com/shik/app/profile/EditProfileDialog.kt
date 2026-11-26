package com.shik.app.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import kotlinx.coroutines.launch

@Composable
fun EditProfileDialog(
    initialProfile: ShikUserProfile,
    repository: UserPreferencesRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var username by remember(initialProfile.username) { mutableStateOf(initialProfile.username) }
    var newPassword by remember { mutableStateOf("") }
    var photoUri by remember(initialProfile.profilePictureUri) { mutableStateOf(initialProfile.profilePictureUri) }
    var avatarId by remember(initialProfile.presetAvatarId) { mutableStateOf(initialProfile.presetAvatarId) }
    var language by remember(initialProfile.language) { mutableStateOf(initialProfile.language) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            photoUri = uri.toString()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(shikString("ویرایش پروفایل", "Edit profile")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ProfileAvatar(photoUri, avatarId, size = 72.dp)
                TextButton(onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Text(shikString("تغییر تصویر", "Change picture"))
                }
                AvatarSelector(selectedAvatarId = avatarId, onSelect = {
                    avatarId = it
                    photoUri = null
                })
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it; errorText = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(shikString("نام کاربری", "Username")) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it; errorText = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(shikString("رمز جدید (اختیاری)", "New password (optional)")) },
                    supportingText = {
                        Text(shikString("برای حفظ رمز فعلی، این قسمت را خالی بگذار.", "Leave blank to keep the current password."))
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(shikString("زبان", "Language"), color = ShikColors.TextSecondary)
                    TextButton(onClick = { language = "fa" }) { Text("فارسی") }
                    TextButton(onClick = { language = "en" }) { Text("English") }
                }
                if (errorText != null) {
                    Text(errorText.orEmpty(), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        username.trim().length < 2 -> errorText = shikString("نام کاربری کوتاه است.", "Username is too short.")
                        newPassword.isNotEmpty() && newPassword.length < 8 -> errorText = shikString("رمز جدید باید حداقل ۸ نویسه باشد.", "New password must contain at least 8 characters.")
                        else -> {
                            saving = true
                            scope.launch {
                                runCatching {
                                    repository.saveProfile(
                                        username = username.trim(),
                                        connectionPassword = newPassword.takeIf { it.isNotBlank() },
                                        profilePictureUri = photoUri,
                                        presetAvatarId = avatarId,
                                        language = language
                                    )
                                }.onSuccess { onSaved() }
                                    .onFailure { errorText = shikString("ذخیره تغییرات ناموفق بود.", "Could not save changes.") }
                                saving = false
                            }
                        }
                    }
                },
                enabled = !saving
            ) {
                Text(if (saving) shikString("در حال ذخیره…", "Saving…") else shikString("ذخیره", "Save"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(shikString("لغو", "Cancel")) }
        }
    )
}
