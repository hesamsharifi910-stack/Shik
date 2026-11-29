package com.shik.app.content

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
fun ZipArchiveViewerAndEditor(
    item: ShikContentItem,
    allowEditing: Boolean,
    onSaved: () -> Unit,
    onFallback: @Composable (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"

    var reloadTick by remember(item.id) { mutableIntStateOf(0) }
    var entries by remember(item.id) { mutableStateOf<List<ZipArchiveEntryInfo>?>(null) }
    var errorMessage by remember(item.id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val selectedEntries = remember(item.id) { mutableStateMapOf<String, Boolean>() }

    fun openZipStream(): java.io.InputStream =
        item.filePath?.let { FileInputStream(File(it)) }
            ?: item.uri?.let { context.contentResolver.openInputStream(it) }
            ?: throw IllegalStateException("Cannot open archive.")

    LaunchedEffect(item.id, reloadTick) {
        withContext(Dispatchers.IO) {
            FileManagerRepository.listZipEntries(::openZipStream)
                .onSuccess { list ->
                    entries = list
                    errorMessage = null
                }
                .onFailure { err ->
                    errorMessage = err.localizedMessage ?: "Unable to read ZIP archive."
                }
        }
    }

    val addFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pickedUri: Uri? ->
        if (pickedUri != null) {
            busy = true
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    val pickedName = resolveDisplayName(context, pickedUri) ?: "added_file_${System.nanoTime()}"
                    val namedTemp = File(context.cacheDir, pickedName)
                    try {
                        context.contentResolver.openInputStream(pickedUri)?.use { input ->
                            FileOutputStream(namedTemp).use { output -> input.copyTo(output) }
                        } ?: throw IllegalStateException("Could not read selected file.")
                        FileManagerRepository.editZipArchive(
                            context = context,
                            item = item,
                            deleteEntryNames = emptySet(),
                            addFiles = listOf(namedTemp)
                        )
                    } finally {
                        runCatching { namedTemp.delete() }
                    }
                }
                busy = false
                res.onSuccess {
                    reloadTick++
                    onSaved()
                    Toast.makeText(
                        context,
                        if (isPersian) "فایل به آرشیو اضافه شد." else "File added to ZIP.",
                        Toast.LENGTH_SHORT
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.localizedMessage ?: "Could not update ZIP.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    if (errorMessage != null) {
        onFallback(errorMessage!!)
        return
    }
    val currentEntries = entries
    if (currentEntries == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = ShikColors.RoyalBlue)
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // ZIP Action Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                enabled = !busy && currentEntries.isNotEmpty(),
                onClick = {
                    busy = true
                    scope.launch {
                        val destFolder = withContext(Dispatchers.IO) {
                            val baseDir = item.filePath?.let { File(it).parentFile }
                                ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Shik")
                            val targetFolder = File(baseDir, item.name.removeSuffix(".zip").ifBlank { "Extracted" })
                            val selectedOnly = selectedEntries.keys.takeIf { it.isNotEmpty() }
                            FileManagerRepository.extractZip(::openZipStream, targetFolder, selectedOnly)
                                .map { count -> targetFolder to count }
                        }
                        busy = false
                        destFolder.onSuccess { (dir, count) ->
                            onSaved()
                            Toast.makeText(
                                context,
                                if (isPersian) "$count فایل در ${dir.name} استخراج شد." else "Extracted $count item(s) to ${dir.name}.",
                                Toast.LENGTH_LONG
                            ).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.localizedMessage ?: "Extraction failed.", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("zip_extract_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
            ) {
                Icon(Icons.Outlined.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(
                    if (selectedEntries.isNotEmpty()) shikString("استخراج انتخاب‌ها", "Extract selected")
                    else shikString("استخراج همه", "Extract all"),
                    maxLines = 1
                )
            }

            if (allowEditing) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { addFileLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("zip_add_file_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(shikString("افزودن", "Add"), maxLines = 1)
                }
                if (selectedEntries.isNotEmpty()) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            val toDelete = selectedEntries.keys.toSet()
                            busy = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    FileManagerRepository.editZipArchive(context, item, toDelete, emptyList())
                                }
                                busy = false
                                res.onSuccess {
                                    selectedEntries.clear()
                                    reloadTick++
                                    onSaved()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.localizedMessage ?: "Delete failed.", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("zip_delete_entries_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ShikColors.DangerRed)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        if (busy) {
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp), color = ShikColors.RoyalBlue)
            }
        }

        if (currentEntries.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(shikString("آرشیو ZIP خالی است.", "This ZIP archive is empty."), color = ShikColors.TextSecondary)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(currentEntries, key = { it.name }) { entry ->
                    val checked = selectedEntries.containsKey(entry.name)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (checked) ShikColors.SurfaceSelected else ShikColors.SurfaceCard,
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                if (checked) selectedEntries.remove(entry.name) else selectedEntries[entry.name] = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.InsertDriveFile,
                                contentDescription = null,
                                tint = ShikColors.RoyalBlue,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!entry.isDirectory) {
                                    Text(formatByteSize(entry.sizeBytes), style = MaterialTheme.typography.labelSmall, color = ShikColors.TextSecondary)
                                }
                            }
                            Checkbox(checked = checked, onCheckedChange = null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PdfViewerAndEditor(
    item: ShikContentItem,
    allowEditing: Boolean,
    onSaved: () -> Unit,
    onFallback: @Composable (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"

    var reloadTick by remember(item.id) { mutableIntStateOf(0) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var errorMessage by remember(item.id) { mutableStateOf<String?>(null) }
    val renderMutex = remember { Mutex() }

    var isEditMode by remember(item.id) { mutableStateOf(false) }
    var isDrawMode by remember(item.id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var activePenColor by remember { mutableStateOf(Color(0xFF1E50FF)) }

    val pageSpecs = remember(item.id, reloadTick) { mutableStateListOf<PdfPageEditSpec>() }

    LaunchedEffect(item.id, reloadTick) {
        withContext(Dispatchers.IO) {
            runCatching {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                val fd = item.filePath?.let { ParcelFileDescriptor.open(File(it), ParcelFileDescriptor.MODE_READ_ONLY) }
                    ?: item.uri?.let { context.contentResolver.openFileDescriptor(it, "r") }
                    ?: throw IllegalStateException("Cannot open PDF file.")
                val pdfRenderer = PdfRenderer(fd)
                pfd = fd
                renderer = pdfRenderer
                val initialPages = (0 until pdfRenderer.pageCount).map { PdfPageEditSpec(originalPageIndex = it) }
                withContext(Dispatchers.Main) {
                    pageSpecs.clear()
                    pageSpecs.addAll(initialPages)
                }
                errorMessage = null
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
        onFallback(errorMessage!!)
        return
    }
    val activeRenderer = renderer
    if (activeRenderer == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = ShikColors.RoyalBlue)
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (allowEditing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = !saving,
                    onClick = {
                        isEditMode = !isEditMode
                        if (!isEditMode) isDrawMode = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_toggle_edit_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (isEditMode) shikString("پیش‌نمایش", "Done editing") else shikString("ویرایش PDF", "Edit PDF"))
                }

                if (isEditMode) {
                    OutlinedButton(
                        enabled = !saving,
                        onClick = { isDrawMode = !isDrawMode },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_draw_mode_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isDrawMode) ShikColors.SurfaceSelected else Color.Transparent
                        )
                    ) {
                        Icon(Icons.Outlined.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(if (isDrawMode) shikString("قلم فعال", "Drawing") else shikString("حاشیه‌نویسی", "Annotate"))
                    }

                    Spacer(Modifier.weight(1f))

                    Button(
                        enabled = !saving && pageSpecs.isNotEmpty(),
                        onClick = {
                            saving = true
                            val snapshot = pageSpecs.toList()
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    renderMutex.withLock {
                                        runCatching { renderer?.close() }
                                        runCatching { pfd?.close() }
                                        renderer = null
                                        pfd = null
                                        PdfAnnotationHelper.exportEditedPdf(context, item, snapshot)
                                    }
                                }
                                saving = false
                                res.onSuccess {
                                    isEditMode = false
                                    isDrawMode = false
                                    reloadTick++
                                    onSaved()
                                    Toast.makeText(
                                        context,
                                        if (isPersian) "فایل PDF ذخیره شد." else "PDF saved.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }.onFailure { err ->
                                    reloadTick++
                                    Toast.makeText(context, err.localizedMessage ?: "Failed to save PDF.", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_save_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(if (saving) shikString("ذخیره…", "Saving…") else shikString("ذخیره", "Save"))
                    }
                }
            }

            if (isEditMode && isDrawMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(shikString("رنگ قلم:", "Pen:"), style = MaterialTheme.typography.labelMedium, color = ShikColors.TextSecondary)
                    listOf(
                        Color(0xFF1E50FF),
                        Color(0xFFD92D20),
                        Color(0xFFF59E0B),
                        Color(0xFF168653)
                    ).forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .size(if (activePenColor == swatch) 30.dp else 24.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .clickable { activePenColor = swatch }
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            userScrollEnabled = !(isEditMode && isDrawMode),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(pageSpecs, key = { idx, spec -> "${spec.originalPageIndex}_$idx" }) { listIndex, spec ->
                EditablePdfPageCard(
                    renderer = activeRenderer,
                    spec = spec,
                    displayIndex = listIndex,
                    totalCount = pageSpecs.size,
                    isEditMode = isEditMode,
                    isDrawMode = isDrawMode,
                    activePenColor = activePenColor,
                    mutex = renderMutex,
                    onRotate = {
                        pageSpecs[listIndex] = spec.copy(rotationDegrees = (spec.rotationDegrees + 90) % 360)
                    },
                    onMoveUp = {
                        if (listIndex > 0) {
                            val moving = pageSpecs.removeAt(listIndex)
                            pageSpecs.add(listIndex - 1, moving)
                        }
                    },
                    onMoveDown = {
                        if (listIndex < pageSpecs.lastIndex) {
                            val moving = pageSpecs.removeAt(listIndex)
                            pageSpecs.add(listIndex + 1, moving)
                        }
                    },
                    onDelete = {
                        if (pageSpecs.size > 1) pageSpecs.removeAt(listIndex)
                    },
                    onAddStroke = { stroke ->
                        pageSpecs[listIndex] = spec.copy(strokes = spec.strokes + stroke)
                    },
                    onUndoStroke = {
                        if (spec.strokes.isNotEmpty()) {
                            pageSpecs[listIndex] = spec.copy(strokes = spec.strokes.dropLast(1))
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun EditablePdfPageCard(
    renderer: PdfRenderer,
    spec: PdfPageEditSpec,
    displayIndex: Int,
    totalCount: Int,
    isEditMode: Boolean,
    isDrawMode: Boolean,
    activePenColor: Color,
    mutex: Mutex,
    onRotate: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onAddStroke: (PdfAnnotationStroke) -> Unit,
    onUndoStroke: () -> Unit
) {
    var bitmap by remember(renderer, spec.originalPageIndex) { mutableStateOf<Bitmap?>(null) }
    var activePoints by remember { mutableStateOf<List<NormalizedPoint>>(emptyList()) }

    LaunchedEffect(renderer, spec.originalPageIndex) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    renderer.openPage(spec.originalPageIndex).use { page ->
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
        color = ShikColors.SurfaceCard,
        shadowElevation = 4.dp
    ) {
        Column {
            if (isEditMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ShikColors.SurfaceTint)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = shikString("صفحه ${displayIndex + 1}", "Page ${displayIndex + 1}"),
                        style = MaterialTheme.typography.labelMedium,
                        color = ShikColors.DeepBlue,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(start = 6.dp)
                    )
                    if (spec.strokes.isNotEmpty()) {
                        IconButton(onClick = onUndoStroke, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = shikString("بازگردانی", "Undo stroke"), tint = ShikColors.DeepBlue)
                        }
                    }
                    IconButton(onClick = onRotate, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.RotateRight, contentDescription = shikString("چرخش", "Rotate page"), tint = ShikColors.RoyalBlue)
                    }
                    IconButton(onClick = onMoveUp, enabled = displayIndex > 0, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.ArrowUpward, contentDescription = shikString("بالا", "Move up"))
                    }
                    IconButton(onClick = onMoveDown, enabled = displayIndex < totalCount - 1, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.ArrowDownward, contentDescription = shikString("پایین", "Move down"))
                    }
                    IconButton(onClick = onDelete, enabled = totalCount > 1, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = shikString("حذف صفحه", "Delete page"), tint = if (totalCount > 1) ShikColors.DangerRed else Color.Gray)
                    }
                }
            }

            val currentBmp = bitmap
            if (currentBmp != null) {
                val aspect = if (spec.rotationDegrees % 180 == 0) {
                    currentBmp.width.toFloat() / currentBmp.height.coerceAtLeast(1)
                } else {
                    currentBmp.height.toFloat() / currentBmp.width.coerceAtLeast(1)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspect)
                ) {
                    Image(
                        bitmap = currentBmp.asImageBitmap(),
                        contentDescription = "Page ${displayIndex + 1}",
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(rotationZ = spec.rotationDegrees.toFloat()),
                        contentScale = ContentScale.Fit
                    )
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (isEditMode && isDrawMode) {
                                    Modifier.pointerInput(spec.originalPageIndex, activePenColor) {
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                activePoints = listOf(NormalizedPoint(nx, ny))
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                activePoints = activePoints + NormalizedPoint(nx, ny)
                                            },
                                            onDragEnd = {
                                                if (activePoints.isNotEmpty()) {
                                                    onAddStroke(
                                                        PdfAnnotationStroke(
                                                            colorArgb = activePenColor.toArgb(),
                                                            widthFraction = 0.008f,
                                                            points = activePoints
                                                        )
                                                    )
                                                }
                                                activePoints = emptyList()
                                            },
                                            onDragCancel = { activePoints = emptyList() }
                                        )
                                    }
                                } else Modifier
                            )
                    ) {
                        spec.strokes.forEach { stroke ->
                            drawNormalizedStroke(stroke.colorArgb, stroke.widthFraction, stroke.points)
                        }
                        if (activePoints.isNotEmpty()) {
                            drawNormalizedStroke(activePenColor.toArgb(), 0.008f, activePoints)
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth().height(260.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), color = ShikColors.RoyalBlue)
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNormalizedStroke(
    colorArgb: Int,
    widthFraction: Float,
    points: List<NormalizedPoint>
) {
    if (points.isEmpty()) return
    val strokeWidthPx = (widthFraction * size.width).coerceAtLeast(3f)
    val path = Path().apply {
        val first = points.first()
        moveTo(first.x * size.width, first.y * size.height)
        if (points.size == 1) {
            lineTo(first.x * size.width + 1f, first.y * size.height + 1f)
        } else {
            for (i in 1 until points.size) {
                val pt = points[i]
                lineTo(pt.x * size.width, pt.y * size.height)
            }
        }
    }
    drawPath(
        path = path,
        color = Color(colorArgb),
        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun resolveDisplayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
