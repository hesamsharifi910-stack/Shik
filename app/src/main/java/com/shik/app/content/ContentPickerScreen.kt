@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.shik.app.content

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image as ImageIcon
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val TAB_APPS = 0
private const val TAB_PHOTOS = 1
private const val TAB_VIDEOS = 2
private const val TAB_FILES = 3
private const val TAB_CONTACTS = 4

@Composable
fun ContentPickerScreen(
    onBack: () -> Unit,
    onSendSelected: (List<ShikContentItem>) -> Unit,
    isAppendMode: Boolean = false
) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    val repository = remember(context) { DataExtractorsRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var refreshCounter by remember { mutableIntStateOf(0) }
    var loadingApps by remember { mutableStateOf(true) }
    var loadingPhotos by remember { mutableStateOf(true) }
    var loadingVideos by remember { mutableStateOf(true) }
    var loadingFiles by remember { mutableStateOf(true) }
    var loadingContacts by remember { mutableStateOf(true) }

    var apps by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var photos by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var videos by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var files by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var contacts by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    val selectedMap = remember { mutableStateMapOf<String, ShikContentItem>() }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshCounter++ }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshCounter++ }
    val allFilesSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshCounter++ }

    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    val hasImageAccess = hasPermission(Manifest.permission.READ_MEDIA_IMAGES) ||
        (Build.VERSION.SDK_INT >= 34 && hasPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED"))
    val hasVideoAccess = hasPermission(Manifest.permission.READ_MEDIA_VIDEO) ||
        (Build.VERSION.SDK_INT >= 34 && hasPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED"))
    val hasAudioAccess = hasPermission(Manifest.permission.READ_MEDIA_AUDIO)
    val hasContactsAccess = hasPermission(Manifest.permission.READ_CONTACTS)
    val hasAllFilesAccess = Environment.isExternalStorageManager()

    fun requestImagePermission() {
        val permissions = buildList {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            if (Build.VERSION.SDK_INT >= 34) add("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        }
        mediaPermissionLauncher.launch(permissions.toTypedArray())
    }

    fun requestVideoPermission() {
        val permissions = buildList {
            add(Manifest.permission.READ_MEDIA_VIDEO)
            if (Build.VERSION.SDK_INT >= 34) add("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        }
        mediaPermissionLauncher.launch(permissions.toTypedArray())
    }

    fun requestAudioPermission() {
        mediaPermissionLauncher.launch(arrayOf(Manifest.permission.READ_MEDIA_AUDIO))
    }

    fun openAllFilesSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        allFilesSettingsLauncher.launch(intent)
    }

    LaunchedEffect(refreshCounter, hasImageAccess, hasVideoAccess, hasAudioAccess, hasContactsAccess, hasAllFilesAccess) {
        loadingApps = true
        loadingPhotos = hasImageAccess
        loadingVideos = hasVideoAccess
        loadingFiles = true
        loadingContacts = hasContactsAccess

        launch(Dispatchers.IO) {
            apps = runCatching { repository.loadInstalledApps() }.getOrDefault(emptyList())
            loadingApps = false
        }
        launch(Dispatchers.IO) {
            photos = if (hasImageAccess) runCatching { repository.loadPhotos() }.getOrDefault(emptyList()) else emptyList()
            loadingPhotos = false
        }
        launch(Dispatchers.IO) {
            videos = if (hasVideoAccess) runCatching { repository.loadVideos() }.getOrDefault(emptyList()) else emptyList()
            loadingVideos = false
        }
        launch(Dispatchers.IO) {
            files = runCatching { repository.loadFiles(includeAudio = hasAudioAccess) }.getOrDefault(emptyList())
            loadingFiles = false
        }
        launch(Dispatchers.IO) {
            contacts = if (hasContactsAccess) runCatching { repository.loadContacts() }.getOrDefault(emptyList()) else emptyList()
            loadingContacts = false
        }
    }

    val anyLoading = loadingApps || loadingPhotos || loadingVideos || loadingFiles || loadingContacts
    val selectedCount by remember { derivedStateOf { selectedMap.size } }
    val selectedBytes by remember {
        derivedStateOf { selectedMap.values.sumOf { it.sizeBytes.coerceAtLeast(0L) } }
    }

    val toggleSelection: (ShikContentItem) -> Unit = remember {
        { item ->
            if (selectedMap.containsKey(item.id)) selectedMap.remove(item.id)
            else selectedMap[item.id] = item
        }
    }

    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { 5 })

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ShikColors.IceBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        PickerHeader(
            onBack = onBack,
            onRefresh = { refreshCounter++ },
            isLoading = anyLoading,
            isAppendMode = isAppendMode
        )

        val tabs = listOf(
            shikString("برنامه‌ها", "Apps"),
            shikString("تصاویر", "Photos"),
            shikString("ویدئوها", "Videos"),
            shikString("فایل‌ها", "Files"),
            shikString("مخاطبین", "Contacts")
        )
        ScrollableTabRow(
            selectedTabIndex = pagerState.currentPage,
            edgePadding = 12.dp,
            containerColor = Color.Transparent,
            contentColor = ShikColors.RoyalBlue,
            divider = {}
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = pagerState.currentPage == index,
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                    text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }

        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { page ->
            when (page) {
                TAB_APPS -> AppsPage(
                    items = apps,
                    selectedMap = selectedMap,
                    isLoading = loadingApps,
                    onToggle = toggleSelection
                )
                TAB_PHOTOS -> PhotosPage(
                    photos = photos,
                    selectedMap = selectedMap,
                    isLoading = loadingPhotos,
                    hasAccess = hasImageAccess,
                    onRequestAccess = ::requestImagePermission,
                    onToggle = toggleSelection
                )
                TAB_VIDEOS -> VideosPage(
                    videos = videos,
                    selectedMap = selectedMap,
                    isLoading = loadingVideos,
                    hasAccess = hasVideoAccess,
                    onRequestAccess = ::requestVideoPermission,
                    onToggle = toggleSelection
                )
                TAB_FILES -> FilesPage(
                    files = files,
                    selectedMap = selectedMap,
                    isLoading = loadingFiles,
                    hasAllFilesAccess = hasAllFilesAccess,
                    hasAudioAccess = hasAudioAccess,
                    onRequestMediaAccess = ::requestAudioPermission,
                    onRequestAllFilesAccess = ::openAllFilesSettings,
                    onToggle = toggleSelection
                )
                TAB_CONTACTS -> ContactsPage(
                    contacts = contacts,
                    selectedMap = selectedMap,
                    isLoading = loadingContacts,
                    hasAccess = hasContactsAccess,
                    onRequestAccess = { contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS) },
                    onSelectAll = {
                        val allSelected = contacts.isNotEmpty() && contacts.all { selectedMap.containsKey(it.id) }
                        if (allSelected) {
                            contacts.forEach { selectedMap.remove(it.id) }
                        } else {
                            contacts.forEach { selectedMap[it.id] = it }
                        }
                    },
                    onToggle = toggleSelection
                )
            }
        }

        SelectionBottomBar(
            selectedCount = selectedCount,
            selectedBytes = selectedBytes,
            isAppendMode = isAppendMode,
            onClear = { selectedMap.clear() },
            onSend = { onSendSelected(selectedMap.values.toList()) }
        )
    }
}

@Composable
private fun PickerHeader(onBack: () -> Unit, onRefresh: () -> Unit, isLoading: Boolean, isAppendMode: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = shikString("بازگشت", "Back"), tint = ShikColors.DeepBlue)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (isAppendMode) shikString("افزودن به انتقال فعلی", "Add to active transfer")
                else shikString("انتخاب محتوا", "Choose content"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = ShikColors.DeepBlue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (isAppendMode) shikString("فایل‌های تازه بلافاصله به صف ارسال اضافه می‌شوند", "New items will be appended to the live queue")
                else shikString("موارد دلخواهت را برای ارسال انتخاب کن", "Select the items you want to send"),
                style = MaterialTheme.typography.bodySmall,
                color = ShikColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRefresh, enabled = !isLoading, modifier = Modifier.size(48.dp)) {
            if (isLoading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.Refresh, contentDescription = shikString("به‌روزرسانی", "Refresh"), tint = ShikColors.RoyalBlue)
        }
    }
}

@Composable
private fun AppsPage(
    items: List<ShikContentItem>,
    selectedMap: Map<String, ShikContentItem>,
    isLoading: Boolean,
    onToggle: (ShikContentItem) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var includeSystemApps by remember { mutableStateOf(false) }

    val userAppsCount = remember(items) { items.count { !it.isSystemApp } }
    val systemAppsCount = remember(items) { items.count { it.isSystemApp } }

    val filteredApps by remember(items, searchQuery, includeSystemApps) {
        derivedStateOf {
            val trimmed = searchQuery.trim()
            items.filter { app ->
                (includeSystemApps || !app.isSystemApp) &&
                    (trimmed.isEmpty() || app.name.contains(trimmed, ignoreCase = true) ||
                        app.subtitle.contains(trimmed, ignoreCase = true))
            }
        }
    }

    if (isLoading) return LoadingState()
    if (items.isEmpty()) return EmptyState(
        icon = { Icon(Icons.Outlined.Apps, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(42.dp)) },
        title = shikString("برنامه‌ای پیدا نشد", "No installed apps found"),
        message = shikString("برنامه‌های نصب‌شده روی دستگاه در این فهرست نمایش داده می‌شوند.", "Installed apps on this device appear here.")
    )

    val listState = rememberLazyListState()
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .testTag("apps_search_input"),
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            placeholder = { Text(shikString("جست‌وجوی برنامه یا پکیج", "Search apps or package name")) },
            shape = RoundedCornerShape(18.dp)
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = !includeSystemApps,
                onClick = { includeSystemApps = false },
                label = { Text(shikString("برنامه‌های کاربر ($userAppsCount)", "User apps ($userAppsCount)")) },
                modifier = Modifier.testTag("filter_user_apps_chip")
            )
            FilterChip(
                selected = includeSystemApps,
                onClick = { includeSystemApps = true },
                label = { Text(shikString("همه + سیستمی (${userAppsCount + systemAppsCount})", "Include system (${userAppsCount + systemAppsCount})")) },
                modifier = Modifier.testTag("filter_system_apps_chip")
            )
        }

        if (filteredApps.isEmpty()) {
            EmptyState(
                icon = { Icon(Icons.Outlined.Apps, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(42.dp)) },
                title = shikString("نتیجه‌ای پیدا نشد", "No matching apps"),
                message = shikString("عبارت جست‌وجو یا فیلتر برنامه‌ها را تغییر بده.", "Try another search query or switch the filter.")
            )
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = filteredApps,
                    key = { it.id },
                    contentType = { "app_row" }
                ) { item ->
                    SelectableContentRow(
                        item = item,
                        selected = selectedMap.containsKey(item.id),
                        onToggle = onToggle
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotosPage(
    photos: List<ShikContentItem>,
    selectedMap: Map<String, ShikContentItem>,
    isLoading: Boolean,
    hasAccess: Boolean,
    onRequestAccess: () -> Unit,
    onToggle: (ShikContentItem) -> Unit
) {
    if (!hasAccess) return PermissionPrompt(
        title = shikString("دسترسی تصاویر فعال نیست", "Photo access is not enabled"),
        message = shikString("برای نمایش تصاویر، اجازه دسترسی به عکس‌ها را فعال کن.", "Grant photo access to browse images on this device."),
        buttonText = shikString("فعال‌کردن دسترسی رسانه", "Grant media access"),
        onClick = onRequestAccess
    )
    if (isLoading) return LoadingState()
    if (photos.isEmpty()) return EmptyState(
        icon = { Icon(Icons.Outlined.ImageIcon, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(42.dp)) },
        title = shikString("تصویری پیدا نشد", "No photos found"),
        message = shikString("تصاویر قابل دسترس در گالری دستگاه نمایش داده می‌شوند.", "Accessible images from your device appear here.")
    )

    val currentLanguage = shikString("fa", "en")
    val dateFormatter = remember(currentLanguage) {
        SimpleDateFormat(
            if (currentLanguage == "fa") "yyyy/MM/dd" else "MMM d, yyyy",
            if (currentLanguage == "fa") Locale("fa") else Locale.US
        )
    }
    val grouped = remember(photos, currentLanguage) {
        photos.groupBy { item ->
            val timestamp = (item.dateAddedSeconds ?: 0L) * 1000L
            dateFormatter.format(Date(timestamp))
        }
    }
    val gridState = rememberLazyGridState()
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        grouped.forEach { (date, dateItems) ->
            item(
                key = "photo_header_$date",
                contentType = "date_header",
                span = { GridItemSpan(maxLineSpan) }
            ) {
                Text(
                    text = date,
                    modifier = Modifier.padding(start = 5.dp, top = 7.dp, bottom = 2.dp),
                    color = ShikColors.TextSecondary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            gridItems(
                items = dateItems,
                key = { it.id },
                contentType = { "photo_tile" }
            ) { item ->
                MediaGridTile(
                    item = item,
                    selected = selectedMap.containsKey(item.id),
                    thumbSizePx = 256,
                    cachePrefix = "pthumb_",
                    onToggle = onToggle
                )
            }
        }
    }
}

@Composable
private fun VideosPage(
    videos: List<ShikContentItem>,
    selectedMap: Map<String, ShikContentItem>,
    isLoading: Boolean,
    hasAccess: Boolean,
    onRequestAccess: () -> Unit,
    onToggle: (ShikContentItem) -> Unit
) {
    if (!hasAccess) return PermissionPrompt(
        title = shikString("دسترسی ویدئوها فعال نیست", "Video access is not enabled"),
        message = shikString("برای نمایش ویدئوها، دسترسی رسانه را فعال کن.", "Grant media access to browse videos on this device."),
        buttonText = shikString("فعال‌کردن دسترسی رسانه", "Grant media access"),
        onClick = onRequestAccess
    )
    if (isLoading) return LoadingState()
    if (videos.isEmpty()) return EmptyState(
        icon = { Icon(Icons.Outlined.VideoLibrary, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(42.dp)) },
        title = shikString("ویدئویی پیدا نشد", "No videos found"),
        message = shikString("ویدئوهای قابل دسترس دستگاه اینجا نمایش داده می‌شوند.", "Accessible videos on your device appear here.")
    )
    val gridState = rememberLazyGridState()
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        gridItems(
            items = videos,
            key = { it.id },
            contentType = { "video_tile" }
        ) { item ->
            MediaGridTile(
                item = item,
                selected = selectedMap.containsKey(item.id),
                showDuration = true,
                thumbSizePx = 360,
                cachePrefix = "vthumb_",
                onToggle = onToggle
            )
        }
    }
}

@Composable
private fun FilesPage(
    files: List<ShikContentItem>,
    selectedMap: Map<String, ShikContentItem>,
    isLoading: Boolean,
    hasAllFilesAccess: Boolean,
    hasAudioAccess: Boolean,
    onRequestMediaAccess: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onToggle: (ShikContentItem) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf<ShikFileGroup?>(null) }
    val filteredItems by remember(files, search, selectedGroup) {
        derivedStateOf {
            files.filter { item ->
                (selectedGroup == null || item.fileGroup == selectedGroup) &&
                    (search.isBlank() || item.name.contains(search, ignoreCase = true) || item.subtitle.contains(search, ignoreCase = true))
            }
        }
    }
    val listState = rememberLazyListState()

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            placeholder = { Text(shikString("جست‌وجوی فایل‌ها", "Search files")) },
            shape = RoundedCornerShape(18.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            FileGroupChip(shikString("همه", "All"), selectedGroup == null) { selectedGroup = null }
            FileGroupChip(shikString("اسناد", "Documents"), selectedGroup == ShikFileGroup.DOCUMENT) { selectedGroup = ShikFileGroup.DOCUMENT }
            FileGroupChip(shikString("فشرده", "Archives"), selectedGroup == ShikFileGroup.ARCHIVE) { selectedGroup = ShikFileGroup.ARCHIVE }
            FileGroupChip(shikString("موسیقی", "Music"), selectedGroup == ShikFileGroup.MUSIC) { selectedGroup = ShikFileGroup.MUSIC }
            FileGroupChip(shikString("دانلودها", "Downloads"), selectedGroup == ShikFileGroup.DOWNLOAD) { selectedGroup = ShikFileGroup.DOWNLOAD }
        }

        if (!hasAllFilesAccess) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                colors = CardDefaults.cardColors(containerColor = ShikColors.GlassWhite),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        shikString("دسترسی فایل‌های عمومی محدود است", "General file access is limited"),
                        color = ShikColors.DeepBlue,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        shikString(
                            "برای اسناد، آرشیوها و پوشه دانلودها، دسترسی ویژه مدیریت فایل لازم است. این دسترسی اختیاری است؛ موسیقی با مجوز رسانه جداگانه قابل نمایش است.",
                            "Documents, archives and arbitrary Downloads files require optional all-files access. Music can be browsed separately with media permission."
                        ),
                        color = ShikColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = onRequestAllFilesAccess,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(shikString("فعال‌سازی فایل‌ها", "Enable file access"))
                        }
                        if (!hasAudioAccess) {
                            TextButton(
                                onClick = onRequestMediaAccess,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(shikString("دسترسی موسیقی", "Music access"))
                            }
                        }
                    }
                }
            }
        }

        if (isLoading) return@Column LoadingState()
        if (filteredItems.isEmpty()) {
            EmptyState(
                icon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(42.dp)) },
                title = shikString("فایلی پیدا نشد", "No files found"),
                message = shikString("دسترسی لازم را فعال کن یا عبارت جست‌وجو را تغییر بده.", "Grant the required access or change your search.")
            )
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = filteredItems,
                    key = { it.id },
                    contentType = { "file_row" }
                ) { item ->
                    SelectableContentRow(
                        item = item,
                        selected = selectedMap.containsKey(item.id),
                        onToggle = onToggle
                    )
                }
            }
        }
    }
}

@Composable
private fun FileGroupChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    )
}

@Composable
private fun ContactsPage(
    contacts: List<ShikContentItem>,
    selectedMap: Map<String, ShikContentItem>,
    isLoading: Boolean,
    hasAccess: Boolean,
    onRequestAccess: () -> Unit,
    onSelectAll: () -> Unit,
    onToggle: (ShikContentItem) -> Unit
) {
    if (!hasAccess) return PermissionPrompt(
        title = shikString("دسترسی مخاطبین فعال نیست", "Contacts access is not enabled"),
        message = shikString("فقط برای نمایش و انتخاب مخاطب‌ها، مجوز خواندن مخاطبین لازم است.", "Read-contacts permission is required only to browse and select contacts."),
        buttonText = shikString("اجازه دسترسی به مخاطبین", "Grant contacts access"),
        onClick = onRequestAccess
    )
    if (isLoading) return LoadingState()
    if (contacts.isEmpty()) return EmptyState(
        icon = { Icon(Icons.Outlined.Contacts, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(42.dp)) },
        title = shikString("مخاطبی پیدا نشد", "No contacts found"),
        message = shikString("مخاطبین قابل دسترس دستگاه نمایش داده می‌شوند.", "Contacts accessible to this app appear here.")
    )

    val allSelected by remember(contacts) {
        derivedStateOf { contacts.all { selectedMap.containsKey(it.id) } }
    }
    val listState = rememberLazyListState()
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                shikString("${contacts.size} مخاطب", "${contacts.size} contacts"),
                modifier = Modifier.weight(1f),
                color = ShikColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = onSelectAll) {
                Text(if (allSelected) shikString("لغو انتخاب همه", "Clear all") else shikString("انتخاب همه", "Select all"))
            }
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                items = contacts,
                key = { it.id },
                contentType = { "contact_row" }
            ) { item ->
                SelectableContentRow(
                    item = item,
                    selected = selectedMap.containsKey(item.id),
                    onToggle = onToggle
                )
            }
        }
    }
}

@Composable
private fun SelectableContentRow(
    item: ShikContentItem,
    selected: Boolean,
    onToggle: (ShikContentItem) -> Unit
) {
    val rowBg = if (selected) Color(0xFFE8F0FF) else Color.White
    val rowBorder = if (selected) ShikColors.RoyalBlue.copy(alpha = 0.48f) else Color(0xFFE6EDF8)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(17.dp))
            .background(rowBg)
            .border(1.dp, rowBorder, RoundedCornerShape(17.dp))
            .clickable { onToggle(item) }
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ItemLeading(item, Modifier.size(46.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.name,
                color = ShikColors.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = remember(item.id, item.sizeBytes, item.subtitle, item.type) {
                when (item.type) {
                    ShikContentType.CONTACT -> item.subtitle
                    else -> listOf(item.subtitle, formatByteSize(item.sizeBytes)).filter { it.isNotBlank() }.joinToString(" • ")
                }
            }.ifBlank {
                if (item.type == ShikContentType.CONTACT) shikString("مخاطب", "Contact") else ""
            }
            Text(
                text = subtitle,
                color = ShikColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Checkbox(checked = selected, onCheckedChange = { onToggle(item) })
    }
}

@Composable
private fun ItemLeading(item: ShikContentItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(ShikColors.IceBackground),
        contentAlignment = Alignment.Center
    ) {
        val pkg = item.packageName
        if (pkg != null) {
            val iconRequest = remember(pkg) {
                ImageRequest.Builder(context)
                    .data(AppIconRef(pkg))
                    .size(96, 96)
                    .memoryCacheKey("app_icon:$pkg")
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = iconRequest,
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize().padding(4.dp),
                contentScale = ContentScale.Fit
            )
        } else {
            val icon = when (item.type) {
                ShikContentType.APP -> Icons.Outlined.Apps
                ShikContentType.PHOTO -> Icons.Outlined.ImageIcon
                ShikContentType.VIDEO -> Icons.Outlined.VideoLibrary
                ShikContentType.CONTACT -> Icons.Outlined.Contacts
                ShikContentType.FILE -> when (item.fileGroup) {
                    ShikFileGroup.ARCHIVE -> Icons.Outlined.Archive
                    ShikFileGroup.MUSIC -> Icons.Outlined.MusicNote
                    ShikFileGroup.DOWNLOAD -> Icons.Outlined.Download
                    else -> Icons.Outlined.Description
                }
            }
            Icon(icon, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(25.dp))
        }
    }
}

@Composable
private fun MediaGridTile(
    item: ShikContentItem,
    selected: Boolean,
    showDuration: Boolean = false,
    thumbSizePx: Int,
    cachePrefix: String,
    onToggle: (ShikContentItem) -> Unit
) {
    val context = LocalContext.current
    val thumbRequest = remember(item.id, item.uri, thumbSizePx) {
        ImageRequest.Builder(context)
            .data(item.uri)
            .size(thumbSizePx, thumbSizePx)
            .precision(Precision.INEXACT)
            .memoryCacheKey("$cachePrefix${item.id}")
            .diskCacheKey("$cachePrefix${item.id}")
            .crossfade(false)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(13.dp))
            .background(Color(0xFFE7EFFA))
            .border(if (selected) 3.dp else 1.dp, if (selected) ShikColors.RoyalBlue else Color.White, RoundedCornerShape(13.dp))
            .clickable { onToggle(item) }
    ) {
        AsyncImage(
            model = thumbRequest,
            contentDescription = item.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        if (showDuration) {
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.62f)).padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(formatDuration(item.durationMillis), color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(formatByteSize(item.sizeBytes), color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        Box(
            modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(23.dp).clip(CircleShape)
                .background(if (selected) ShikColors.RoyalBlue else Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            else Box(Modifier.size(13.dp).border(1.5.dp, Color.White, CircleShape))
        }
    }
}

@Composable
private fun SelectionBottomBar(
    selectedCount: Int,
    selectedBytes: Long,
    isAppendMode: Boolean,
    onClear: () -> Unit,
    onSend: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .shikGlass(cornerRadius = 22.dp, elevation = 9.dp)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                shikString("$selectedCount مورد انتخاب‌شده", "$selectedCount selected"),
                color = ShikColors.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                formatByteSize(selectedBytes),
                color = ShikColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
        if (selectedCount > 0) {
            TextButton(
                onClick = onClear,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(shikString("پاک‌کردن", "Clear"), maxLines = 1)
            }
        }
        Button(
            onClick = onSend,
            enabled = selectedCount > 0,
            modifier = Modifier.heightIn(min = 48.dp),
            shape = RoundedCornerShape(15.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
        ) {
            Text(
                if (isAppendMode) shikString("افزودن به صف", "Add to queue")
                else shikString("ارسال", "Send"),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PermissionPrompt(title: String, message: String, buttonText: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(50.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = ShikColors.DeepBlue)
        Text(message, modifier = Modifier.padding(top = 7.dp, bottom = 16.dp), style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
        Button(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) { Text(buttonText) }
    }
}

@Composable
private fun EmptyState(icon: @Composable () -> Unit, title: String, message: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon()
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = ShikColors.DeepBlue)
        Text(message, modifier = Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
    }
}

@Composable
private fun LoadingState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = ShikColors.RoyalBlue)
    }
}
