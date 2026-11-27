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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    var isLoading by remember { mutableStateOf(true) }
    var apps by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var photos by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var videos by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var files by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    var contacts by remember { mutableStateOf(emptyList<ShikContentItem>()) }
    val selectedIds = remember { mutableStateListOf<String>() }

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

    LaunchedEffect(refreshCounter) {
        isLoading = true
        val appResult = runCatching { repository.loadLaunchableApps() }.getOrDefault(emptyList())
        apps = appResult

        coroutineScope {
            val photoJob = async(Dispatchers.IO) {
                if (hasImageAccess) runCatching { repository.loadPhotos() }.getOrDefault(emptyList()) else emptyList()
            }
            val videoJob = async(Dispatchers.IO) {
                if (hasVideoAccess) runCatching { repository.loadVideos() }.getOrDefault(emptyList()) else emptyList()
            }
            val fileJob = async(Dispatchers.IO) {
                runCatching { repository.loadFiles(includeAudio = hasAudioAccess) }.getOrDefault(emptyList())
            }
            val contactJob = async(Dispatchers.IO) {
                if (hasContactsAccess) runCatching { repository.loadContacts() }.getOrDefault(emptyList()) else emptyList()
            }
            photos = photoJob.await()
            videos = videoJob.await()
            files = fileJob.await()
            contacts = contactJob.await()
        }
        isLoading = false
    }

    val allItems = remember(apps, photos, videos, files, contacts) {
        (apps + photos + videos + files + contacts).associateBy { it.id }
    }
    val selectedItems = remember(selectedIds.toList(), allItems) {
        selectedIds.mapNotNull(allItems::get)
    }
    val selectedBytes = selectedItems.sumOf { it.sizeBytes.coerceAtLeast(0L) }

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
            isLoading = isLoading,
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
                    text = { Text(title, maxLines = 1) }
                )
            }
        }

        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { page ->
            when (page) {
                TAB_APPS -> AppsPage(apps, selectedIds, isLoading, ::toggleSelection)
                TAB_PHOTOS -> PhotosPage(
                    photos = photos,
                    selectedIds = selectedIds,
                    isLoading = isLoading,
                    hasAccess = hasImageAccess,
                    onRequestAccess = ::requestImagePermission,
                    onToggle = ::toggleSelection
                )
                TAB_VIDEOS -> VideosPage(
                    videos = videos,
                    selectedIds = selectedIds,
                    isLoading = isLoading,
                    hasAccess = hasVideoAccess,
                    onRequestAccess = ::requestVideoPermission,
                    onToggle = ::toggleSelection
                )
                TAB_FILES -> FilesPage(
                    files = files,
                    selectedIds = selectedIds,
                    isLoading = isLoading,
                    hasAllFilesAccess = hasAllFilesAccess,
                    hasAudioAccess = hasAudioAccess,
                    onRequestMediaAccess = ::requestAudioPermission,
                    onRequestAllFilesAccess = ::openAllFilesSettings,
                    onToggle = ::toggleSelection
                )
                TAB_CONTACTS -> ContactsPage(
                    contacts = contacts,
                    selectedIds = selectedIds,
                    isLoading = isLoading,
                    hasAccess = hasContactsAccess,
                    onRequestAccess = { contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS) },
                    onSelectAll = {
                        val allContactIds = contacts.map { it.id }
                        val allSelected = allContactIds.isNotEmpty() && allContactIds.all { it in selectedIds }
                        if (allSelected) selectedIds.removeAll(allContactIds.toSet())
                        else allContactIds.filterNot { it in selectedIds }.forEach { selectedIds.add(it) }
                    },
                    onToggle = ::toggleSelection
                )
            }
        }

        SelectionBottomBar(
            selectedCount = selectedItems.size,
            selectedBytes = selectedBytes,
            isAppendMode = isAppendMode,
            onClear = { selectedIds.clear() },
            onSend = { onSendSelected(selectedItems) }
        )
    }
}

private fun toggleSelection(item: ShikContentItem, selectedIds: MutableList<String>) {
    if (item.id in selectedIds) selectedIds.remove(item.id) else selectedIds.add(item.id)
}

@Composable
private fun PickerHeader(onBack: () -> Unit, onRefresh: () -> Unit, isLoading: Boolean, isAppendMode: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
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
                color = ShikColors.DeepBlue
            )
            Text(
                if (isAppendMode) shikString("فایل‌های تازه بلافاصله به صف ارسال اضافه می‌شوند", "New items will be appended to the live queue")
                else shikString("موارد دلخواهت را برای ارسال انتخاب کن", "Select the items you want to send"),
                style = MaterialTheme.typography.bodySmall,
                color = ShikColors.TextSecondary
            )
        }
        IconButton(onClick = onRefresh, enabled = !isLoading) {
            if (isLoading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.Refresh, contentDescription = shikString("به‌روزرسانی", "Refresh"), tint = ShikColors.RoyalBlue)
        }
    }
}

@Composable
private fun AppsPage(
    items: List<ShikContentItem>,
    selectedIds: MutableList<String>,
    isLoading: Boolean,
    onToggle: (ShikContentItem, MutableList<String>) -> Unit
) {
    if (isLoading) return LoadingState()
    if (items.isEmpty()) return EmptyState(
        icon = { Icon(Icons.Outlined.Apps, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(42.dp)) },
        title = shikString("برنامه‌ای پیدا نشد", "No launchable apps found"),
        message = shikString("برنامه‌های نصب‌شده و قابل اجرا در این فهرست نمایش داده می‌شوند.", "Installed apps with a launcher entry appear here.")
    )
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items, key = { it.id }) { item ->
            SelectableContentRow(
                item = item,
                selected = item.id in selectedIds,
                onClick = { onToggle(item, selectedIds) }
            )
        }
    }
}

@Composable
private fun PhotosPage(
    photos: List<ShikContentItem>,
    selectedIds: MutableList<String>,
    isLoading: Boolean,
    hasAccess: Boolean,
    onRequestAccess: () -> Unit,
    onToggle: (ShikContentItem, MutableList<String>) -> Unit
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
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        grouped.forEach { (date, dateItems) ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(date, modifier = Modifier.padding(start = 5.dp, top = 7.dp, bottom = 2.dp), color = ShikColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
            }
            gridItems(dateItems, key = { it.id }) { item ->
                MediaGridTile(
                    item = item,
                    selected = item.id in selectedIds,
                    onClick = { onToggle(item, selectedIds) }
                )
            }
        }
    }
}

@Composable
private fun VideosPage(
    videos: List<ShikContentItem>,
    selectedIds: MutableList<String>,
    isLoading: Boolean,
    hasAccess: Boolean,
    onRequestAccess: () -> Unit,
    onToggle: (ShikContentItem, MutableList<String>) -> Unit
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
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        gridItems(videos, key = { it.id }) { item ->
            MediaGridTile(
                item = item,
                selected = item.id in selectedIds,
                showDuration = true,
                onClick = { onToggle(item, selectedIds) }
            )
        }
    }
}

@Composable
private fun FilesPage(
    files: List<ShikContentItem>,
    selectedIds: MutableList<String>,
    isLoading: Boolean,
    hasAllFilesAccess: Boolean,
    hasAudioAccess: Boolean,
    onRequestMediaAccess: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onToggle: (ShikContentItem, MutableList<String>) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf<ShikFileGroup?>(null) }
    val filteredItems = remember(files, search, selectedGroup) {
        files.filter { item ->
            (selectedGroup == null || item.fileGroup == selectedGroup) &&
                (search.isBlank() || item.name.contains(search, ignoreCase = true) || item.subtitle.contains(search, ignoreCase = true))
        }
    }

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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRequestAllFilesAccess, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)) {
                            Text(shikString("فعال‌سازی فایل‌ها", "Enable file access"))
                        }
                        if (!hasAudioAccess) {
                            TextButton(onClick = onRequestMediaAccess) {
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
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredItems, key = { it.id }) { item ->
                    SelectableContentRow(
                        item = item,
                        selected = item.id in selectedIds,
                        onClick = { onToggle(item, selectedIds) }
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
        label = { Text(label) }
    )
}

@Composable
private fun ContactsPage(
    contacts: List<ShikContentItem>,
    selectedIds: MutableList<String>,
    isLoading: Boolean,
    hasAccess: Boolean,
    onRequestAccess: () -> Unit,
    onSelectAll: () -> Unit,
    onToggle: (ShikContentItem, MutableList<String>) -> Unit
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

    val allSelected = contacts.all { it.id in selectedIds }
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
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(contacts, key = { it.id }) { item ->
                SelectableContentRow(
                    item = item,
                    selected = item.id in selectedIds,
                    onClick = { onToggle(item, selectedIds) }
                )
            }
        }
    }
}

@Composable
private fun SelectableContentRow(item: ShikContentItem, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(17.dp))
            .background(if (selected) ShikColors.RoyalBlue.copy(alpha = 0.075f) else Color.White.copy(alpha = 0.78f))
            .border(1.dp, if (selected) ShikColors.RoyalBlue.copy(alpha = 0.42f) else Color.White, RoundedCornerShape(17.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ItemLeading(item, Modifier.size(46.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, color = ShikColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val subtitle = when (item.type) {
                ShikContentType.CONTACT -> item.subtitle.ifBlank { shikString("مخاطب", "Contact") }
                ShikContentType.APP -> listOf(item.subtitle, formatByteSize(item.sizeBytes)).filter { it.isNotBlank() }.joinToString(" • ")
                else -> listOf(item.subtitle, formatByteSize(item.sizeBytes)).filter { it.isNotBlank() }.joinToString(" • ")
            }
            Text(subtitle, color = ShikColors.TextSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Checkbox(checked = selected, onCheckedChange = { onClick() })
    }
}

@Composable
private fun ItemLeading(item: ShikContentItem, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(ShikColors.IceBackground),
        contentAlignment = Alignment.Center
    ) {
        if (item.appIcon != null) {
            Image(
                bitmap = item.appIcon.asImageBitmap(),
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize().padding(3.dp)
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
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(13.dp))
            .border(if (selected) 3.dp else 1.dp, if (selected) ShikColors.RoyalBlue else Color.White, RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = item.uri,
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
                Text(formatDuration(item.durationMillis), color = Color.White, style = MaterialTheme.typography.labelSmall)
                Text(formatByteSize(item.sizeBytes), color = Color.White, style = MaterialTheme.typography.labelSmall)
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
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(shikString("$selectedCount مورد انتخاب‌شده", "$selectedCount selected"), color = ShikColors.TextPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(formatByteSize(selectedBytes), color = ShikColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        if (selectedCount > 0) {
            TextButton(onClick = onClear) { Text(shikString("پاک‌کردن", "Clear")) }
        }
        Button(
            onClick = onSend,
            enabled = selectedCount > 0,
            shape = RoundedCornerShape(15.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ShikColors.RoyalBlue)
        ) {
            Text(
                if (isAppendMode) shikString("افزودن به صف", "Add to queue")
                else shikString("ارسال", "Send")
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
        Button(onClick = onClick) { Text(buttonText) }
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
