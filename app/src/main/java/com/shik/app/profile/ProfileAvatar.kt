package com.shik.app.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

private val avatarColors = mapOf(
    "blue" to Color(0xFF1E50FF),
    "cyan" to Color(0xFF16BDEB),
    "violet" to Color(0xFF7657F5),
    "navy" to Color(0xFF153B91)
)

@Composable
fun ProfileAvatar(
    photoUri: String?,
    avatarId: String,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp
) {
    if (!photoUri.isNullOrBlank()) {
        AsyncImage(
            model = photoUri,
            contentDescription = "Profile picture",
            modifier = modifier.size(size).clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        PresetAvatarView(avatarId = avatarId, modifier = modifier, size = size)
    }
}

@Composable
fun PeerProfileAvatar(
    photoBytes: ByteArray?,
    photoUri: String?,
    avatarId: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    val model: Any? = when {
        photoBytes != null && photoBytes.isNotEmpty() -> photoBytes
        !photoUri.isNullOrBlank() -> photoUri
        else -> null
    }
    if (model != null) {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            modifier = modifier.size(size).clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        PresetAvatarView(avatarId = avatarId, modifier = modifier, size = size)
    }
}

@Composable
fun PresetAvatarView(
    avatarId: String,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp
) {
    val background = avatarColors[avatarId] ?: avatarColors.getValue("blue")
    Canvas(modifier = modifier.size(size).clip(CircleShape)) {
        val centerX = this.size.width / 2f
        drawCircle(
            color = background,
            radius = minOf(this.size.width, this.size.height) / 2f,
            center = Offset(centerX, this.size.height / 2f)
        )
        val headRadius = minOf(this.size.width, this.size.height) * 0.17f
        drawCircle(
            color = Color.White.copy(alpha = 0.96f),
            radius = headRadius,
            center = Offset(centerX, this.size.height * 0.36f)
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.96f),
            topLeft = Offset(this.size.width * 0.23f, this.size.height * 0.57f),
            size = Size(this.size.width * 0.54f, this.size.height * 0.34f),
            cornerRadius = CornerRadius(minOf(this.size.width, this.size.height) * 0.22f)
        )
        drawCircle(
            color = background,
            radius = minOf(this.size.width, this.size.height) * 0.04f,
            center = Offset(this.size.width * 0.76f, this.size.height * 0.2f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AvatarSelector(selectedAvatarId: String, onSelect: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        listOf("blue", "cyan", "violet", "navy").forEach { avatarId ->
            Surface(
                modifier = Modifier
                    .size(58.dp)
                    .border(
                        width = if (selectedAvatarId == avatarId) 2.5.dp else 1.dp,
                        color = if (selectedAvatarId == avatarId) MaterialTheme.colorScheme.primary else Color(0x3390A7D8),
                        shape = CircleShape
                    )
                    .clickable { onSelect(avatarId) },
                shape = CircleShape,
                color = Color.Transparent
            ) {
                PresetAvatarView(avatarId = avatarId, size = 58.dp)
            }
        }
    }
}
