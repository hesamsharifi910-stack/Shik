@file:Suppress("UnsafeOptInUsageError")

package com.shik.app.content

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private enum class ViewerMode {
    IMAGE, VIDEO, AUDIO, PDF, TEXT, CONTACT, FALLBACK
}

@Composable
fun MediaAndFileViewerDialog(
    item: ShikContentItem,
    onDismiss: () -> Unit
) {
    val mode = remember(item) { resolveViewerMode(item) }
    val darkChrome = mode == ViewerMode.IMAGE || mode == ViewerMode.VIDEO

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(if (darkChrome) Color(0xFF0A101F) else ShikColors.IceBackground)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("in_app_viewer_dialog")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp).testTag("close_viewer_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = shikString("بستن", "Close"),
                        tint = if (darkChrome) Color.White else ShikColors.DeepBlue
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (darkChrome) Color.White else ShikColors.DeepBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOf(item.subtitle, formatByteSize(item.sizeBytes))
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (darkChrome) Color.White.copy(alpha = 0.72f) else ShikColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (mode) {
                    ViewerMode.IMAGE -> ImageViewerContent(item)
                    ViewerMode.VIDEO -> VideoPlayerContent(item)
                    ViewerMode.AUDIO -> AudioPlayerContent(item)
                    ViewerMode.PDF -> PdfViewerContent(item)
                    ViewerMode.TEXT -> TextViewerContent(item)
                    ViewerMode.CONTACT -> ContactViewerContent(item)
                    ViewerMode.FALLBACK -> FallbackViewerContent(item)
                }
            }
        }
    }
}

private fun resolveViewerMode(item: ShikContentItem): ViewerMode {
    val ext = item.name.substringAfterLast('.', "").lowercase()
    val mime = item.mimeType.orEmpty().lowercase()
    return when {
        item.type == ShikContentType.CONTACT -> ViewerMode.CONTACT
        item.type == ShikContentType.PHOTO || mime.startsWith("image/") || ext in IMAGE_EXTENSIONS -> ViewerMode.IMAGE
        item.type == ShikContentType.VIDEO || mime.startsWith("video/") || ext in VIDEO_EXTENSIONS -> ViewerMode.VIDEO
        item.type == ShikContentType.MUSIC || mime.startsWith("audio/") || ext in AUDIO_EXTENSIONS -> ViewerMode.AUDIO
        mime == "application/pdf" || ext == "pdf" -> ViewerMode.PDF
        mime.startsWith("text/") || ext in TEXT_EXTENSIONS -> ViewerMode.TEXT
        else -> ViewerMode.FALLBACK
    }
}

@Composable
private fun ImageViewerContent(item: ShikContentItem) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val model: Any? = item.uri ?: item.filePath?.let(::File)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    if (nextScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = model,
            contentDescription = item.name,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                ),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun VideoPlayerContent(item: ShikContentItem) {
    val context = LocalContext.current
    val mediaUri = remember(item) { resolveItemUri(item) }
    if (mediaUri == null) {
        FallbackViewerContent(item)
        return
    }
    val exoPlayer = remember(mediaUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(mediaUri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = true
            }
        },
        update = { view ->
            if (view.player !== exoPlayer) {
                view.player = exoPlayer
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun AudioPlayerContent(item: ShikContentItem) {
    val context = LocalContext.current
    val mediaUri = remember(item) { resolveItemUri(item) }
    if (mediaUri == null) {
        FallbackViewerContent(item)
        return
    }

    val exoPlayer = remember(mediaUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(mediaUri))
            prepare()
            playWhenReady = true
        }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(item.durationMillis ?: 0L) }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                val playerDur = exoPlayer.duration
                if (playerDur > 0L) durationMs = playerDur
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val d = exoPlayer.duration
            if (d > 0L) durationMs = d
            delay(250L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.size(220.dp),
            shape = RoundedCornerShape(32.dp),
            color = Color.White,
            shadowElevation = 10.dp
        ) {
            val coverRequest = remember(item.id, item.uri, item.filePath, item.albumId) {
                ImageRequest.Builder(context)
                    .data(AudioCoverRef(item.uri, item.filePath, item.albumId))
                    .size(512, 512)
                    .build()
            }
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = ShikColors.RoyalBlue.copy(alpha = 0.45f),
                    modifier = Modifier.size(84.dp)
                )
                AsyncImage(
                    model = coverRequest,
                    contentDescription = item.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            text = item.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = ShikColors.DeepBlue,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (item.artist.isNotBlank() || item.subtitle.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = item.artist.ifBlank { item.subtitle },
                style = MaterialTheme.typography.bodyMedium,
                color = ShikColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(22.dp))
        val safeDuration = durationMs.coerceAtLeast(1L)
        val sliderPos = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
        Slider(
            value = sliderPos,
            onValueChange = { frac ->
                val target = (frac * safeDuration).toLong()
                positionMs = target
                exoPlayer.seekTo(target)
            },
            colors = SliderDefaults.colors(
                thumbColor = ShikColors.RoyalBlue,
                activeTrackColor = ShikColors.RoyalBlue
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatDuration(positionMs), style = MaterialTheme.typography.labelSmall, color = ShikColors.TextSecondary)
            Text(formatDuration(durationMs), style = MaterialTheme.typography.labelSmall, color = ShikColors.TextSecondary)
        }

        Spacer(Modifier.height(20.dp))
        Surface(
            modifier = Modifier.size(68.dp),
            shape = CircleShape,
            color = ShikColors.RoyalBlue,
            shadowElevation = 8.dp
        ) {
            IconButton(
                onClick = {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                },
                modifier = Modifier.fillMaxSize()
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = if (isPlaying) shikString("توقف", "Pause") else shikString("پخش", "Play"),
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
    }
}

@Composable
private fun PdfViewerContent(item: ShikContentItem) {
    val context = LocalContext.current
    var pageCount by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    val renderMutex = remember { Mutex() }

    LaunchedEffect(item.id) {
        withContext(Dispatchers.IO) {
            runCatching {
                val fd = item.filePath?.let { ParcelFileDescriptor.open(File(it), ParcelFileDescriptor.MODE_READ_ONLY) }
                    ?: item.uri?.let { context.contentResolver.openFileDescriptor(it, "r") }
                    ?: throw IllegalStateException("Cannot open PDF file.")
                val pdfRenderer = PdfRenderer(fd)
                pfd = fd
                renderer = pdfRenderer
                pageCount = pdfRenderer.pageCount
            }.onFailure { err ->
                errorMessage = err.localizedMessage ?: "Unable to render PDF."
            }
        }
    }

    DisposableEffect(item.id) {
        onDispose {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            renderer = null
            pfd = null
        }
    }

    if (errorMessage != null) {
        FallbackViewerContent(item, errorMessage)
        return
    }
    if (renderer == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = ShikColors.RoyalBlue)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(pageCount) { pageIndex ->
            PdfPageCard(
                renderer = renderer!!,
                pageIndex = pageIndex,
                mutex = renderMutex
            )
        }
    }
}

@Composable
private fun PdfPageCard(
    renderer: PdfRenderer,
    pageIndex: Int,
    mutex: Mutex
) {
    var bitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(renderer, pageIndex) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        val targetWidth = 1080
                        val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
                        val targetHeight = (page.height * scale).toInt().coerceIn(200, 2400)
                        val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap = bmp
                    }
                }
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        shadowElevation = 4.dp
    ) {
        val currentBmp = bitmap
        if (currentBmp != null) {
            Image(
                bitmap = currentBmp.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(currentBmp.width.toFloat() / currentBmp.height.coerceAtLeast(1)),
                contentScale = ContentScale.Fit
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), color = ShikColors.RoyalBlue)
            }
        }
    }
}

@Composable
private fun TextViewerContent(item: ShikContentItem) {
    val context = LocalContext.current
    var textContent by remember(item.id) { mutableStateOf<String?>(null) }
    var loadError by remember(item.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(item.id) {
        withContext(Dispatchers.IO) {
            runCatching {
                val stream = item.filePath?.let { FileInputStream(File(it)) }
                    ?: item.uri?.let { context.contentResolver.openInputStream(it) }
                    ?: throw IllegalStateException("File cannot be read.")
                stream.use { input ->
                    val maxBytes = 512 * 1024
                    val buffer = ByteArray(maxBytes)
                    var total = 0
                    while (total < maxBytes) {
                        val read = input.read(buffer, total, maxBytes - total)
                        if (read <= 0) break
                        total += read
                    }
                    String(buffer, 0, total, Charsets.UTF_8)
                }
            }.onSuccess { textContent = it }
                .onFailure { loadError = it.localizedMessage ?: "Failed to read text." }
        }
    }

    when {
        loadError != null -> FallbackViewerContent(item, loadError)
        textContent == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = ShikColors.RoyalBlue)
        }
        else -> Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color.White,
            shadowElevation = 2.dp
        ) {
            SelectionContainer {
                Text(
                    text = textContent.orEmpty().ifEmpty { shikString("فایل خالی است.", "File is empty.") },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = ShikColors.TextPrimary,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                )
            }
        }
    }
}

@Composable
private fun ContactViewerContent(item: ShikContentItem) {
    val contact = item.contact
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = Color.White,
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(shape = CircleShape, color = Color(0xFFE7F2FF), modifier = Modifier.size(64.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Contacts, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(32.dp))
                    }
                }
                Text(
                    text = contact?.displayName ?: item.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ShikColors.DeepBlue
                )
                contact?.phoneNumbers?.forEach { phone ->
                    Text(phone, style = MaterialTheme.typography.bodyMedium, color = ShikColors.TextPrimary)
                }
                contact?.emailAddresses?.forEach { email ->
                    Text(email, style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun FallbackViewerContent(item: ShikContentItem, customNote: String? = null) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = Color.White,
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.InsertDriveFile, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(56.dp))
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ShikColors.DeepBlue,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = customNote ?: shikString(
                        "پیش‌نمایش داخلی برای این قالب موجود نیست. می‌توانی با برنامه خارجی باز کنی.",
                        "In-app preview is not available for this format. You can open it with an external app."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = {
                        runCatching {
                            val openUri = item.uri ?: item.filePath?.let { path ->
                                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))
                            }
                            if (openUri != null) {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(openUri, item.mimeType ?: "*/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, item.name))
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                ) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(shikString("بازکردن با برنامه دیگر", "Open with external app"))
                }
            }
        }
    }
}

private fun resolveItemUri(item: ShikContentItem): Uri? =
    item.uri ?: item.filePath?.let { path -> Uri.fromFile(File(path)) }

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v")
private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "wav", "flac", "ogg", "aac", "wma", "opus")
private val TEXT_EXTENSIONS = setOf("txt", "log", "md", "csv", "json", "xml", "yml", "yaml", "vcf", "kt", "java", "py", "js", "html", "css", "ini", "conf")
