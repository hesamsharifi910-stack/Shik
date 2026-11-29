@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.shik.app.content

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class FileManagerFilter {
    DIRECTORY, DOCUMENTS, ARCHIVES, DOWNLOADS
}

private enum class FileClipboardMode {
    COPY, MOVE
}

private data class FileClipboardState(
    val mode: FileClipboardMode,
    val paths: List<String>
)

@Composable
fun FileManagerScreen(
    batterySaverEnabled: Boolean = false,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPersian = shikString("fa", "en") == "fa"
    val repository = remember(context) { DataExtractorsRepository(context.applicationContext) }

    val rootPath = remember { Environment.getExternalStorageDirectory().absolutePath }
    var currentDirPath by remember { mutableStateOf(rootPath) }
    var refreshCounter by remember { mutableIntStateOf(0) }

    var directoryEntries by remember { mutableStateOf(emptyList<DirectoryEntry>()) }
    var recursiveSearchEntries by remember { mutableStateOf(emptyList<DirectoryEntry>()) }
    var allFiles by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var loadingDir by remember { mutableStateOf(true) }
    var loadingFiles by remember { mutableStateOf(true) }
    var searchingSubtree by remember { mutableStateOf(false) }

    var search by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(FileManagerFilter.DIRECTORY) }

    val selectedPaths = remember { mutableStateMapOf<String, Boolean>() }
    val inSelectionMode by remember { derivedStateOf { selectedPaths.isNotEmpty() } }

    var clipboard by remember { mutableStateOf<FileClipboardState?>(null) }
    var viewerItem by remember { mutableStateOf<ShikContentItem?>(null) }
    var operationBusy by remember { mutableStateOf(false) }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    var showCreateFileDialog by remember { mutableStateOf(false) }
    var newFileName by remember { mutableStateOf("") }
    var newFileExtension by remember { mutableStateOf("txt") }
    var packSelectedIntoFile by remember { mutableStateOf(false) }

    var showZipDialog by remember { mutableStateOf(false) }
    var zipArchiveName by remember { mutableStateOf("") }

    var showDeleteConfirm by remember { mutableStateOf(false) }

    var hasAllFilesAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    val allFilesSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasAllFilesAccess = Environment.isExternalStorageManager()
        refreshCounter++
    }

    fun openAllFilesSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { allFilesSettingsLauncher.launch(intent) }
            .onFailure {
                allFilesSettingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
    }

    LaunchedEffect(refreshCounter, hasAllFilesAccess, activeFilter, batterySaverEnabled) {
        hasAllFilesAccess = Environment.isExternalStorageManager()
        val shouldSkipEagerGlobalScan = batterySaverEnabled &&
            hasAllFilesAccess &&
            activeFilter == FileManagerFilter.DIRECTORY &&
            refreshCounter == 0
        if (shouldSkipEagerGlobalScan) {
            loadingFiles = false
            return@LaunchedEffect
        }
        loadingFiles = true
        allFiles = withContext(Dispatchers.IO) {
            runCatching { repository.loadFiles() }.getOrDefault(emptyList())
        }
        loadingFiles = false
    }

    LaunchedEffect(currentDirPath, hasAllFilesAccess, refreshCounter) {
        if (hasAllFilesAccess) {
            loadingDir = true
            directoryEntries = withContext(Dispatchers.IO) {
                repository.listDirectory(currentDirPath)
            }
            loadingDir = false
        } else {
            directoryEntries = emptyList()
            loadingDir = false
        }
    }

    LaunchedEffect(search, currentDirPath, activeFilter, hasAllFilesAccess, refreshCounter, batterySaverEnabled) {
        val trimmed = search.trim()
        val minQueryChars = if (batterySaverEnabled) 2 else 1
        val scanDebounceMs = if (batterySaverEnabled) 550L else 150L
        if (activeFilter == FileManagerFilter.DIRECTORY && trimmed.length >= minQueryChars && hasAllFilesAccess) {
            searchingSubtree = true
            delay(scanDebounceMs)
            recursiveSearchEntries = repository.searchDirectoryRecursive(currentDirPath, trimmed)
            searchingSubtree = false
        } else {
            recursiveSearchEntries = emptyList()
            searchingSubtree = false
        }
    }

    val minSearchChars = if (batterySaverEnabled) 2 else 1
    val isSubdirSearch = activeFilter == FileManagerFilter.DIRECTORY && search.trim().length >= minSearchChars && hasAllFilesAccess
    val useCategoryOrLimitedFiles = activeFilter != FileManagerFilter.DIRECTORY || !hasAllFilesAccess

    val filteredGlobalFiles by remember(allFiles, search, activeFilter) {
        derivedStateOf {
            val targetGroup = when (activeFilter) {
                FileManagerFilter.DOCUMENTS -> ShikFileGroup.DOCUMENT
                FileManagerFilter.ARCHIVES -> ShikFileGroup.ARCHIVE
                FileManagerFilter.DOWNLOADS -> ShikFileGroup.DOWNLOAD
                FileManagerFilter.DIRECTORY -> null
            }
            allFiles.filter { item ->
                (targetGroup == null || item.fileGroup == targetGroup) &&
                    (search.isBlank() ||
                        item.name.contains(search, ignoreCase = true) ||
                        item.subtitle.contains(search, ignoreCase = true) ||
                        (item.filePath?.contains(search, ignoreCase = true) == true))
            }
        }
    }

    BackHandler(enabled = viewerItem == null) {
        when {
            inSelectionMode -> selectedPaths.clear()
            search.isNotBlank() -> search = ""
            hasAllFilesAccess && activeFilter == FileManagerFilter.DIRECTORY && currentDirPath != rootPath -> {
                val parent = File(currentDirPath).parentFile?.absolutePath ?: rootPath
                currentDirPath = if (parent.length >= rootPath.length) parent else rootPath
            }
            else -> onBack()
        }
    }

    fun togglePathSelection(path: String?) {
        if (path.isNullOrBlank()) {
            Toast.makeText(
                context,
                if (isPersian) "مسیر مستقیم این فایل قابل مدیریت نیست." else "This item cannot be managed here.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        if (selectedPaths.containsKey(path)) selectedPaths.remove(path)
        else selectedPaths[path] = true
    }

    val listState = rememberLazyListState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ShikColors.IceBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("file_manager_screen")
    ) {
        // Unified File Manager Header with title actions + persistent real-time search bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .shikGlass(cornerRadius = 22.dp, elevation = 4.dp)
                .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        if (inSelectionMode) selectedPaths.clear() else onBack()
                    },
                    modifier = Modifier.size(48.dp).testTag("file_manager_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = shikString("بازگشت", "Back"),
                        tint = ShikColors.DeepBlue
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (inSelectionMode) {
                            shikString("${selectedPaths.size} مورد انتخاب‌شده", "${selectedPaths.size} selected")
                        } else {
                            shikString("مدیریت فایل", "File Manager")
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = ShikColors.DeepBlue,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (hasAllFilesAccess) {
                    IconButton(
                        onClick = {
                            newFileName = ""
                            newFileExtension = "txt"
                            packSelectedIntoFile = false
                            showCreateFileDialog = true
                        },
                        modifier = Modifier.size(48.dp).testTag("file_manager_top_new_file_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NoteAdd,
                            contentDescription = shikString("فایل جدید", "New file"),
                            tint = ShikColors.RoyalBlue
                        )
                    }
                    IconButton(
                        onClick = {
                            newFolderName = ""
                            showNewFolderDialog = true
                        },
                        modifier = Modifier.size(48.dp).testTag("file_manager_new_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = shikString("پوشه جدید", "New folder"),
                            tint = ShikColors.RoyalBlue
                        )
                    }
                }
                IconButton(
                    onClick = { refreshCounter++ },
                    modifier = Modifier.size(48.dp).testTag("file_manager_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = shikString("به‌روزرسانی", "Refresh"),
                        tint = ShikColors.RoyalBlue
                    )
                }
            }

            // Persistent search bar directly inside the header
            TextField(
                value = search,
                onValueChange = { search = it },
                placeholder = {
                    Text(
                        if (activeFilter == FileManagerFilter.DIRECTORY && hasAllFilesAccess) {
                            shikString("جست‌وجو در این پوشه و زیرپوشه‌ها…", "Search folders & files here and subfolders…")
                        } else {
                            shikString("جست‌وجو در همه پوشه‌ها و فایل‌ها…", "Search across folders and files…")
                        },
                        color = ShikColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = ShikColors.RoyalBlue) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(
                            onClick = { search = "" },
                            modifier = Modifier.size(48.dp).testTag("file_manager_clear_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = shikString("پاک کردن جست‌وجو", "Clear search"),
                                tint = ShikColors.TextSecondary
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = ShikColors.SurfaceCard,
                    unfocusedContainerColor = ShikColors.SurfaceCard,
                    focusedTextColor = ShikColors.TextPrimary,
                    unfocusedTextColor = ShikColors.TextPrimary,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .testTag("file_manager_search_input")
            )

            if (searchingSubtree) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(50)),
                    color = ShikColors.RoyalBlue,
                    trackColor = ShikColors.TrackColor
                )
            }
        }

        // Category chips matching FilesPage
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            ManagerFilterChip(
                selected = activeFilter == FileManagerFilter.DIRECTORY,
                onClick = { activeFilter = FileManagerFilter.DIRECTORY },
                label = shikString("پوشه‌ها و فایل‌ها", "Folders & Files")
            )
            ManagerFilterChip(
                selected = activeFilter == FileManagerFilter.DOCUMENTS,
                onClick = { activeFilter = FileManagerFilter.DOCUMENTS },
                label = shikString("اسناد", "Documents")
            )
            ManagerFilterChip(
                selected = activeFilter == FileManagerFilter.ARCHIVES,
                onClick = { activeFilter = FileManagerFilter.ARCHIVES },
                label = shikString("فشرده", "Archives")
            )
            ManagerFilterChip(
                selected = activeFilter == FileManagerFilter.DOWNLOADS,
                onClick = { activeFilter = FileManagerFilter.DOWNLOADS },
                label = shikString("دانلودها", "Downloads")
            )
        }

        if (!hasAllFilesAccess) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                color = ShikColors.GlassWhite,
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 2.dp
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        shikString(
                            "برای ساخت پوشه، حذف، کپی، انتقال و زیپ کردن فایل‌ها، دسترسی مدیریت فایل را فعال کن",
                            "Enable all-files access to create folders, copy, move, delete, and zip files"
                        ),
                        color = ShikColors.DeepBlue,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        onClick = ::openAllFilesSettings,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("file_manager_grant_access_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                    ) {
                        Text(shikString("فعال‌سازی دسترسی فایل", "Enable file management"))
                    }
                }
            }
        } else if (activeFilter == FileManagerFilter.DIRECTORY) {
            val relativeSegments = remember(currentDirPath, rootPath) {
                if (currentDirPath == rootPath) emptyList()
                else currentDirPath.removePrefix(rootPath).trimStart('/').split('/').filter { it.isNotBlank() }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (currentDirPath != rootPath && !isSubdirSearch) {
                    Surface(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable {
                                val parent = File(currentDirPath).parentFile?.absolutePath ?: rootPath
                                currentDirPath = if (parent.length >= rootPath.length) parent else rootPath
                            },
                        shape = CircleShape,
                        color = ShikColors.SurfaceCard
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.ArrowUpward, contentDescription = shikString("پوشه بالا", "Up folder"), tint = ShikColors.RoyalBlue, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (relativeSegments.isEmpty()) ShikColors.RoyalBlue else ShikColors.SurfaceCard,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { currentDirPath = rootPath }
                    ) {
                        Text(
                            text = shikString("حافظه داخلی", "Internal"),
                            color = if (relativeSegments.isEmpty()) ShikColors.White else ShikColors.DeepBlue,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    relativeSegments.forEachIndexed { idx, segment ->
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = ShikColors.TextSecondary, modifier = Modifier.size(18.dp))
                        val isLast = idx == relativeSegments.lastIndex
                        val targetPath = rootPath + "/" + relativeSegments.take(idx + 1).joinToString("/")
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isLast) ShikColors.RoyalBlue else ShikColors.SurfaceCard,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { currentDirPath = targetPath }
                        ) {
                            Text(
                                text = segment,
                                color = if (isLast) ShikColors.White else ShikColors.DeepBlue,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        // Main directory / sub-directory search / category list area
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isSubdirSearch -> {
                    when {
                        searchingSubtree && recursiveSearchEntries.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = ShikColors.RoyalBlue)
                            }
                        }
                        !searchingSubtree && recursiveSearchEntries.isEmpty() -> {
                            ManagerEmptyState(
                                title = shikString("موردی پیدا نشد", "No matches found"),
                                message = shikString("در این پوشه و زیرپوشه‌ها موردی مطابق جست‌وجو پیدا نشد.", "No matching folders or files in this folder or subfolders.")
                            )
                        }
                        else -> {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(recursiveSearchEntries, key = { it.id }) { entry ->
                                    if (entry.isDirectory) {
                                        val isSelected = selectedPaths.containsKey(entry.path)
                                        ManagerFolderRow(
                                            entry = entry,
                                            selected = isSelected,
                                            selectionActive = inSelectionMode,
                                            pathHint = entry.relativeSubPath,
                                            onClick = {
                                                if (inSelectionMode) togglePathSelection(entry.path)
                                                else {
                                                    currentDirPath = entry.path
                                                    search = ""
                                                }
                                            },
                                            onLongClick = { togglePathSelection(entry.path) }
                                        )
                                    } else {
                                        val fileItem = entry.contentItem
                                        if (fileItem != null) {
                                            val isSelected = selectedPaths.containsKey(entry.path)
                                            ManagerFileRow(
                                                item = fileItem,
                                                selected = isSelected,
                                                selectionActive = inSelectionMode,
                                                pathHint = entry.relativeSubPath,
                                                onClick = {
                                                    if (inSelectionMode) togglePathSelection(entry.path)
                                                    else viewerItem = fileItem
                                                },
                                                onLongClick = { togglePathSelection(entry.path) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                useCategoryOrLimitedFiles && loadingFiles -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ShikColors.RoyalBlue)
                    }
                }
                useCategoryOrLimitedFiles && filteredGlobalFiles.isEmpty() -> {
                    ManagerEmptyState(
                        title = shikString("فایلی پیدا نشد", "No files found"),
                        message = shikString("عبارت جست‌وجو یا دسته‌بندی را تغییر بده.", "Try a different search or filter.")
                    )
                }
                useCategoryOrLimitedFiles -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredGlobalFiles, key = { it.id }) { item ->
                            val path = item.filePath
                            val isSelected = path != null && selectedPaths.containsKey(path)
                            val pathHint = remember(item.id, path, rootPath) {
                                val parentPath = path?.let { File(it).parent }
                                when {
                                    !parentPath.isNullOrBlank() && parentPath.startsWith(rootPath) -> {
                                        val rel = parentPath.removePrefix(rootPath).trimStart('/')
                                        if (rel.isEmpty()) "Internal" else "Internal/$rel"
                                    }
                                    !parentPath.isNullOrBlank() -> parentPath
                                    else -> item.subtitle.takeIf { it.isNotBlank() }
                                }
                            }
                            ManagerFileRow(
                                item = item,
                                selected = isSelected,
                                selectionActive = inSelectionMode,
                                pathHint = pathHint,
                                onClick = {
                                    if (inSelectionMode) togglePathSelection(path)
                                    else viewerItem = item
                                },
                                onLongClick = { togglePathSelection(path) }
                            )
                        }
                    }
                }
                loadingDir -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ShikColors.RoyalBlue)
                    }
                }
                directoryEntries.isEmpty() -> {
                    ManagerEmptyState(
                        title = shikString("این پوشه خالی است", "This folder is empty"),
                        message = shikString("موردی در این پوشه وجود ندارد.", "No items found in this directory.")
                    )
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(directoryEntries, key = { it.id }) { entry ->
                            if (entry.isDirectory) {
                                val isSelected = selectedPaths.containsKey(entry.path)
                                ManagerFolderRow(
                                    entry = entry,
                                    selected = isSelected,
                                    selectionActive = inSelectionMode,
                                    pathHint = null,
                                    onClick = {
                                        if (inSelectionMode) togglePathSelection(entry.path)
                                        else currentDirPath = entry.path
                                    },
                                    onLongClick = { togglePathSelection(entry.path) }
                                )
                            } else {
                                val fileItem = entry.contentItem
                                if (fileItem != null) {
                                    val isSelected = selectedPaths.containsKey(entry.path)
                                    ManagerFileRow(
                                        item = fileItem,
                                        selected = isSelected,
                                        selectionActive = inSelectionMode,
                                        pathHint = null,
                                        onClick = {
                                            if (inSelectionMode) togglePathSelection(entry.path)
                                            else viewerItem = fileItem
                                        },
                                        onLongClick = { togglePathSelection(entry.path) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Persistent bottom dock: clipboard banner + selection header + always-visible 6-action menu bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .shikGlass(cornerRadius = 24.dp, elevation = 10.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .testTag("file_manager_action_menu"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val activeClipboard = clipboard
            AnimatedVisibility(
                visible = activeClipboard != null && !inSelectionMode,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                if (activeClipboard != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(ShikColors.IceBackground.copy(alpha = 0.85f))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("file_manager_clipboard_bar"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = null,
                            tint = ShikColors.RoyalBlue,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (activeClipboard.mode == FileClipboardMode.COPY) {
                                    shikString("کپی ${activeClipboard.paths.size} مورد", "Copy ${activeClipboard.paths.size} item(s)")
                                } else {
                                    shikString("انتقال ${activeClipboard.paths.size} مورد", "Move ${activeClipboard.paths.size} item(s)")
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = ShikColors.DeepBlue,
                                maxLines = 1
                            )
                            Text(
                                text = shikString("به پوشه مقصد برو و «چسباندن اینجا» را بزن", "Navigate to destination and tap Paste here"),
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            enabled = !operationBusy,
                            onClick = { clipboard = null },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(shikString("لغو", "Cancel"))
                        }
                        Button(
                            enabled = !operationBusy && hasAllFilesAccess && !isSubdirSearch && !useCategoryOrLimitedFiles,
                            onClick = {
                                operationBusy = true
                                val isMove = activeClipboard.mode == FileClipboardMode.MOVE
                                val sources = activeClipboard.paths.map(::File)
                                val dest = File(currentDirPath)
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        FileManagerRepository.copyOrMovePaths(sources, dest, isMove)
                                    }
                                    operationBusy = false
                                    res.onSuccess {
                                        clipboard = null
                                        refreshCounter++
                                        Toast.makeText(
                                            context,
                                            if (isPersian) {
                                                if (isMove) "موارد با موفقیت منتقل شدند." else "موارد با موفقیت کپی شدند."
                                            } else {
                                                if (isMove) "Moved items successfully." else "Copied items successfully."
                                            },
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.localizedMessage ?: "Operation failed.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("file_manager_paste_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
                        ) {
                            Text(shikString("چسباندن اینجا", "Paste here"), maxLines = 1)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = inSelectionMode,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ShikColors.IceBackground.copy(alpha = 0.85f))
                        .padding(start = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = shikString("${selectedPaths.size} مورد انتخاب شد", "${selectedPaths.size} item(s) selected"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ShikColors.DeepBlue,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val visiblePaths = when {
                                isSubdirSearch -> recursiveSearchEntries.map { it.path }
                                useCategoryOrLimitedFiles -> filteredGlobalFiles.mapNotNull { it.filePath }
                                else -> directoryEntries.map { it.path }
                            }
                            visiblePaths.forEach { selectedPaths[it] = true }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(shikString("همه", "All"), maxLines = 1)
                    }
                    IconButton(
                        onClick = { selectedPaths.clear() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = shikString("لغو انتخاب", "Clear selection"))
                    }
                }
            }

            val canCreate = hasAllFilesAccess && !operationBusy
            val canActOnSelection = hasAllFilesAccess && inSelectionMode && !operationBusy
            val activeSelectionBg = ShikColors.RoyalBlue.copy(alpha = 0.08f)
            val activeDeleteBg = ShikColors.DangerRed.copy(alpha = 0.08f)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("file_manager_persistent_menu_bar"),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                ManagerActionChipButton(
                    icon = Icons.Outlined.CreateNewFolder,
                    label = shikString("پوشه", "Folder"),
                    contentDescription = shikString("ساخت پوشه جدید", "Create Folder"),
                    tint = ShikColors.RoyalBlue,
                    containerColor = if (canCreate) ShikColors.IceBackground.copy(alpha = 0.7f) else Color.Transparent,
                    enabled = canCreate,
                    testTag = "file_manager_bar_new_folder_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        newFolderName = ""
                        showNewFolderDialog = true
                    }
                )
                ManagerActionChipButton(
                    icon = Icons.Outlined.NoteAdd,
                    label = shikString("فایل", "File"),
                    contentDescription = shikString("ساخت فایل جدید", "Create File"),
                    tint = ShikColors.RoyalBlue,
                    containerColor = if (canCreate) ShikColors.IceBackground.copy(alpha = 0.7f) else Color.Transparent,
                    enabled = canCreate,
                    testTag = "file_manager_create_file_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        newFileName = ""
                        newFileExtension = "txt"
                        packSelectedIntoFile = false
                        showCreateFileDialog = true
                    }
                )
                ManagerActionChipButton(
                    icon = Icons.Outlined.ContentCopy,
                    label = shikString("کپی", "Copy"),
                    contentDescription = shikString("کپی", "Copy"),
                    tint = ShikColors.RoyalBlue,
                    containerColor = if (canActOnSelection) activeSelectionBg else Color.Transparent,
                    enabled = canActOnSelection,
                    testTag = "file_manager_copy_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        clipboard = FileClipboardState(FileClipboardMode.COPY, selectedPaths.keys.toList())
                        selectedPaths.clear()
                        activeFilter = FileManagerFilter.DIRECTORY
                        search = ""
                    }
                )
                ManagerActionChipButton(
                    icon = Icons.AutoMirrored.Outlined.DriveFileMove,
                    label = shikString("انتقال", "Move"),
                    contentDescription = shikString("انتقال", "Move"),
                    tint = ShikColors.RoyalBlue,
                    containerColor = if (canActOnSelection) activeSelectionBg else Color.Transparent,
                    enabled = canActOnSelection,
                    testTag = "file_manager_move_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        clipboard = FileClipboardState(FileClipboardMode.MOVE, selectedPaths.keys.toList())
                        selectedPaths.clear()
                        activeFilter = FileManagerFilter.DIRECTORY
                        search = ""
                    }
                )
                ManagerActionChipButton(
                    icon = Icons.Outlined.FolderZip,
                    label = shikString("زیپ", "Zip"),
                    contentDescription = shikString("زیپ کردن", "Zip"),
                    tint = ShikColors.DeepBlue,
                    containerColor = if (canActOnSelection) activeSelectionBg else Color.Transparent,
                    enabled = canActOnSelection,
                    testTag = "file_manager_zip_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val firstName = selectedPaths.keys.firstOrNull()?.let { File(it).nameWithoutExtension }.orEmpty()
                        zipArchiveName = if (selectedPaths.size == 1 && firstName.isNotBlank()) firstName else "Shik_Archive"
                        showZipDialog = true
                    }
                )
                ManagerActionChipButton(
                    icon = Icons.Outlined.DeleteOutline,
                    label = shikString("حذف", "Delete"),
                    contentDescription = shikString("حذف", "Delete"),
                    tint = ShikColors.DangerRed,
                    containerColor = if (canActOnSelection) activeDeleteBg else Color.Transparent,
                    enabled = canActOnSelection,
                    testTag = "file_manager_delete_button",
                    modifier = Modifier.weight(1f),
                    onClick = { showDeleteConfirm = true }
                )
            }
        }
    }

    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { if (!operationBusy) showNewFolderDialog = false },
            title = { Text(shikString("ساخت پوشه جدید", "Create new folder")) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text(shikString("نام پوشه", "Folder name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_folder_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !operationBusy && newFolderName.isNotBlank(),
                    onClick = {
                        operationBusy = true
                        val folderTargetName = newFolderName
                        val parent = File(currentDirPath)
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                FileManagerRepository.createDirectory(parent, folderTargetName)
                            }
                            operationBusy = false
                            res.onSuccess {
                                showNewFolderDialog = false
                                activeFilter = FileManagerFilter.DIRECTORY
                                search = ""
                                refreshCounter++
                            }.onFailure { err ->
                                Toast.makeText(context, err.localizedMessage ?: "Failed to create folder.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm_new_folder_button")
                ) { Text(shikString("ساختن", "Create")) }
            },
            dismissButton = {
                TextButton(enabled = !operationBusy, onClick = { showNewFolderDialog = false }) {
                    Text(shikString("لغو", "Cancel"))
                }
            }
        )
    }

    if (showCreateFileDialog) {
        val cleanPreviewExt = newFileExtension.trim().trimStart('.')
        AlertDialog(
            onDismissRequest = { if (!operationBusy) showCreateFileDialog = false },
            title = { Text(shikString("ساخت فایل جدید", "Create new file")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newFileName,
                        onValueChange = { newFileName = it },
                        label = { Text(shikString("نام فایل", "File name")) },
                        suffix = {
                            if (cleanPreviewExt.isNotBlank()) {
                                Text(".$cleanPreviewExt")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_file_name_input")
                    )
                    OutlinedTextField(
                        value = newFileExtension,
                        onValueChange = { newFileExtension = it.trimStart('.') },
                        label = { Text(shikString("پسوند فایل", "Extension")) },
                        prefix = { Text(".") },
                        placeholder = { Text("txt") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("create_file_extension_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("txt", "md", "json", "csv", "html", "xml", "log", "zip").forEach { preset ->
                            ManagerFilterChip(
                                label = ".$preset",
                                selected = cleanPreviewExt.equals(preset, ignoreCase = true),
                                onClick = { newFileExtension = preset }
                            )
                        }
                    }
                    if (selectedPaths.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { packSelectedIntoFile = !packSelectedIntoFile }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(
                                checked = packSelectedIntoFile,
                                onCheckedChange = { packSelectedIntoFile = it }
                            )
                            Text(
                                text = shikString(
                                    "بسته‌بندی ${selectedPaths.size} مورد انتخاب‌شده با این پسوند",
                                    "Pack ${selectedPaths.size} selected item(s) with this extension"
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = ShikColors.TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !operationBusy && newFileName.isNotBlank(),
                    onClick = {
                        operationBusy = true
                        val sources = selectedPaths.keys.map(::File)
                        val destDir = if ((!isSubdirSearch && !useCategoryOrLimitedFiles) || sources.isEmpty()) {
                            File(currentDirPath)
                        } else {
                            sources.firstOrNull()?.parentFile ?: File(currentDirPath)
                        }
                        val desiredName = newFileName
                        val desiredExt = newFileExtension
                        val packSelected = packSelectedIntoFile && sources.isNotEmpty()
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                if (packSelected) {
                                    FileManagerRepository.zipPaths(sources, destDir, desiredName, desiredExt)
                                } else {
                                    FileManagerRepository.createFile(destDir, desiredName, desiredExt)
                                }
                            }
                            operationBusy = false
                            res.onSuccess { created ->
                                showCreateFileDialog = false
                                selectedPaths.clear()
                                if (!isSubdirSearch && !useCategoryOrLimitedFiles) {
                                    activeFilter = FileManagerFilter.DIRECTORY
                                    search = ""
                                }
                                refreshCounter++
                                Toast.makeText(
                                    context,
                                    if (isPersian) "فایل ${created.name} ساخته شد." else "Created ${created.name}.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.localizedMessage ?: "Failed to create file.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm_create_file_button")
                ) { Text(shikString("ساختن", "Create")) }
            },
            dismissButton = {
                TextButton(enabled = !operationBusy, onClick = { showCreateFileDialog = false }) {
                    Text(shikString("لغو", "Cancel"))
                }
            }
        )
    }

    if (showZipDialog) {
        AlertDialog(
            onDismissRequest = { if (!operationBusy) showZipDialog = false },
            title = { Text(shikString("ساخت فایل ZIP", "Create ZIP archive")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        shikString("${selectedPaths.size} مورد انتخاب‌شده فشرده می‌شوند.", "Compressing ${selectedPaths.size} selected item(s)."),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = zipArchiveName,
                        onValueChange = { zipArchiveName = it },
                        label = { Text(shikString("نام آرشیو", "Archive name")) },
                        suffix = { Text(".zip") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("zip_archive_name_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !operationBusy && zipArchiveName.isNotBlank(),
                    onClick = {
                        operationBusy = true
                        val sources = selectedPaths.keys.map(::File)
                        val destDir = if (!isSubdirSearch && !useCategoryOrLimitedFiles) {
                            File(currentDirPath)
                        } else {
                            sources.firstOrNull()?.parentFile ?: File(currentDirPath)
                        }
                        val desiredName = zipArchiveName
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                FileManagerRepository.zipPaths(sources, destDir, desiredName)
                            }
                            operationBusy = false
                            res.onSuccess { createdZip ->
                                showZipDialog = false
                                selectedPaths.clear()
                                refreshCounter++
                                Toast.makeText(
                                    context,
                                    if (isPersian) "فایل ${createdZip.name} ساخته شد." else "Created ${createdZip.name}.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.localizedMessage ?: "Zip failed.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm_zip_button")
                ) { Text(shikString("فشرده‌سازی", "Zip")) }
            },
            dismissButton = {
                TextButton(enabled = !operationBusy, onClick = { showZipDialog = false }) {
                    Text(shikString("لغو", "Cancel"))
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { if (!operationBusy) showDeleteConfirm = false },
            title = { Text(shikString("حذف موارد انتخاب‌شده", "Delete selected items")) },
            text = {
                Text(
                    shikString(
                        "آیا از حذف دائمی ${selectedPaths.size} مورد مطمئن هستی؟",
                        "Permanently delete ${selectedPaths.size} selected item(s)?"
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !operationBusy,
                    onClick = {
                        operationBusy = true
                        val targets = selectedPaths.keys.map(::File)
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                FileManagerRepository.deletePaths(targets)
                            }
                            operationBusy = false
                            res.onSuccess { count ->
                                showDeleteConfirm = false
                                selectedPaths.clear()
                                refreshCounter++
                                Toast.makeText(
                                    context,
                                    if (isPersian) "$count مورد حذف شد." else "Deleted $count item(s).",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.localizedMessage ?: "Delete failed.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm_delete_button")
                ) { Text(shikString("حذف", "Delete"), color = ShikColors.DangerRed) }
            },
            dismissButton = {
                TextButton(enabled = !operationBusy, onClick = { showDeleteConfirm = false }) {
                    Text(shikString("لغو", "Cancel"))
                }
            }
        )
    }

    viewerItem?.let { current ->
        MediaAndFileViewerDialog(
            item = current,
            onDismiss = { viewerItem = null },
            allowEditing = true,
            onFileSaved = { refreshCounter++ }
        )
    }
}

@Composable
private fun ManagerFolderRow(
    entry: DirectoryEntry,
    selected: Boolean,
    selectionActive: Boolean,
    pathHint: String? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        color = if (selected) ShikColors.SurfaceSelected else ShikColors.SurfaceCard,
        shape = RoundedCornerShape(17.dp),
        shadowElevation = if (selected) 2.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(17.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("manager_folder_${entry.name}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(ShikColors.SurfaceTint),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Folder, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(26.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.name,
                    color = ShikColors.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = shikString("${entry.childCount} مورد", "${entry.childCount} items"),
                    color = ShikColors.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
                if (!pathHint.isNullOrBlank()) {
                    Text(
                        text = pathHint,
                        color = ShikColors.RoyalBlue,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("manager_filtered_path_${entry.id}")
                    )
                }
            }
            if (selectionActive || selected) {
                Checkbox(checked = selected, onCheckedChange = null)
            } else {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = ShikColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun ManagerFileRow(
    item: ShikContentItem,
    selected: Boolean,
    selectionActive: Boolean,
    pathHint: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        color = if (selected) ShikColors.SurfaceSelected else ShikColors.SurfaceCard,
        shape = RoundedCornerShape(17.dp),
        shadowElevation = if (selected) 2.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(17.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("manager_file_${item.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(ShikColors.IceBackground),
                contentAlignment = Alignment.Center
            ) {
                val isAudio = item.fileGroup == ShikFileGroup.MUSIC || item.mimeType?.startsWith("audio/") == true
                if (isAudio) {
                    val coverRequest = remember(item.id, item.uri, item.filePath, item.albumId) {
                        ImageRequest.Builder(context)
                            .data(AudioCoverRef(item.uri, item.filePath, item.albumId))
                            .size(128, 128)
                            .memoryCacheKey("audio_cover:${item.id}")
                            .crossfade(false)
                            .build()
                    }
                    Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(24.dp))
                    AsyncImage(model = coverRequest, contentDescription = item.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    val icon = when (item.fileGroup) {
                        ShikFileGroup.ARCHIVE -> Icons.Outlined.Archive
                        ShikFileGroup.DOWNLOAD -> Icons.Outlined.Download
                        else -> Icons.Outlined.Description
                    }
                    Icon(icon, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(25.dp))
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.name,
                    color = ShikColors.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = listOf(item.subtitle, formatByteSize(item.sizeBytes))
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = ShikColors.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!pathHint.isNullOrBlank()) {
                    Text(
                        text = pathHint,
                        color = ShikColors.RoyalBlue,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("manager_filtered_path_${item.id}")
                    )
                }
            }
            if (selectionActive || selected) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = if (selected) ShikColors.RoyalBlue else ShikColors.TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun ManagerActionChipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    contentDescription: String = label,
    tint: Color,
    containerColor: Color = Color.Transparent,
    enabled: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 6.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.32f),
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) tint else tint.copy(alpha = 0.32f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ManagerFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        border = null,
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = ShikColors.SurfaceCard,
            labelColor = ShikColors.TextSecondary,
            selectedContainerColor = ShikColors.RoyalBlue,
            selectedLabelColor = ShikColors.White
        )
    )
}

@Composable
private fun ManagerEmptyState(title: String, message: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(46.dp))
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = ShikColors.DeepBlue)
        Text(message, modifier = Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
    }
}
