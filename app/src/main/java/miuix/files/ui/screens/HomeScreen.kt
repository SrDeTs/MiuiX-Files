package miuix.files.ui.screens

import miuix.files.ui.theme.MiuiXFilesPreferences
import miuix.files.ui.theme.rememberBoolPref
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import miuix.files.R
import miuix.files.core.model.FileCategory
import miuix.files.core.model.FileItem
import miuix.files.core.model.StorageVolumeInfo
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.*
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File

/** Grupo de recentes no estilo ES: "2 hora atrás  2 imagem de .Statuses". */
data class RecentGroup(val time: String, val label: String, val folder: File, val items: List<FileItem>, val media: Boolean)

fun relativeTime(ts: Long): String {
    val m = (System.currentTimeMillis() - ts) / 60000
    return when {
        m < 1 -> "agora"
        m < 60 -> "$m min atrás"
        m < 1440 -> "${m / 60} hora atrás"
        else -> "${m / 1440} dia atrás"
    }
}

fun kindLabel(items: List<FileItem>): String {
    val e = items.first().extension.lowercase()
    val n = items.size
    return when {
        e in setOf("jpg", "jpeg", "png", "webp", "gif", "heic") -> "$n imagens"
        e in setOf("mp4", "mkv", "avi", "mov", "3gp", "webm") -> "$n vídeos"
        e in setOf("mp3", "flac", "wav", "m4a", "ogg", "opus") -> "$n músicas"
        e == "apk" -> "$n APKs"
        else -> "$n arquivos"
    }
}

fun groupRecents(files: List<FileItem>): List<RecentGroup> =
    files.sortedByDescending { it.lastModified }
        .groupBy { (it.file.parentFile?.path ?: "") + "|" + relativeTime(it.lastModified) }
        .values.map { g ->
            val parent = g.first().file.parentFile ?: File("/")
            RecentGroup(relativeTime(g.first().lastModified), "${kindLabel(g)} de ${parent.name}", parent, g, g.all { isMediaFile(it.file) })
        }

fun iconFor(item: FileItem): Int = when (item.extension.lowercase()) {
    "apk" -> R.drawable.format_apk
    "jpg", "jpeg", "png", "webp", "gif" -> R.drawable.format_picture
    "mp4", "mkv", "avi", "mov" -> R.drawable.format_video
    "mp3", "flac", "wav", "m4a" -> R.drawable.format_music
    "zip", "rar", "7z" -> R.drawable.format_zip
    "pdf" -> R.drawable.format_pdf
    "doc", "docx" -> R.drawable.format_word
    "xls", "xlsx", "csv" -> R.drawable.format_excel
    "ppt", "pptx" -> R.drawable.format_ppt
    "txt", "log", "json", "xml", "md" -> R.drawable.format_text
    else -> if (item.isDirectory) R.drawable.format_folder else R.drawable.format_unkown
}

@Composable
fun HomeScreen(
    onNavigateDir: (File) -> Unit,
    onNavigateCategory: (FileCategory) -> Unit,
    onNavigateCleaner: () -> Unit,
    onNavigateAppManager: () -> Unit,
    onNavigateSettings: () -> Unit,
    onOpenFile: (File) -> Unit,
    onSearch: () -> Unit = {},
    onHistory: () -> Unit = {},
    onCloud: () -> Unit = {},
    onSender: () -> Unit = {},
    onTextEditor: () -> Unit = {},
    onNetwork: () -> Unit = {},
    onViewPc: () -> Unit = {},
    onAnalyzer: () -> Unit = {},
    onMenuClick: () -> Unit = {},
    onWindows: () -> Unit = {},
    onAllTools: () -> Unit = {},
    tabs: List<EsWindowTab> = emptyList(),
    activeTabId: String = "home",
    onTabSelect: (EsWindowTab) -> Unit = {},
    onTabClose: (EsWindowTab) -> Unit = {},
    onAddTab: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) { context.getSharedPreferences(miuix.files.ui.theme.MiuiXFilesPreferences.PREFS_NAME, android.content.Context.MODE_PRIVATE) }
    var volumes by remember { mutableStateOf(StorageManager.getCachedVolumes() ?: StorageManager.getStorageVolumes(context)) }
    var recentFiles by remember { mutableStateOf(StorageManager.getCachedRecents() ?: emptyList()) }
    var showRecent by remember { mutableStateOf(prefs.getBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_SHOW_RECENTS_HOME, true)) }
    val showCategories = rememberBoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_CATEGORIES, true)
    val showStorage = rememberBoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_STORAGE, true)
    val showAnalyzer = rememberBoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_ANALYZER, true)
    val showTools = rememberBoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_TOOLS, true)
    val showRecentsCard = rememberBoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_RECENTS_CARD, true)
    var showNew by remember { mutableStateOf(false) }
    val favorites = remember { MiuiXFilesPreferences.getFavorites(context) }
    var newName by remember { mutableStateOf("") }
    val groups = remember(recentFiles) { groupRecents(recentFiles) }

    // 1:1 ES File Explorer inline top search bar state on HomeScreen
    var showSearchHeader by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchCategory by remember { mutableStateOf(miuix.files.ui.components.EsSearchCategory.ALL) }
    var searchResults by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    androidx.activity.compose.BackHandler(enabled = showSearchHeader) {
        showSearchHeader = false
        searchQuery = ""
        searchResults = emptyList()
    }

    LaunchedEffect(showSearchHeader, searchQuery, searchCategory) {
        if (!showSearchHeader || searchQuery.trim().isEmpty()) {
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(100)
        isSearching = true
        val q = searchQuery.trim().lowercase()
        val targetCat = searchCategory.fileCategory
        searchResults = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (targetCat != null) {
                val catFiles = StorageManager.getCategoryFiles(targetCat, context = context)
                catFiles.filter { it.name.lowercase().contains(q) }
            } else {
                val out = ArrayList<FileItem>()
                val seen = HashSet<String>()
                runCatching {
                    val uri = android.provider.MediaStore.Files.getContentUri("external")
                    val proj = arrayOf(
                        android.provider.MediaStore.MediaColumns.DATA,
                        android.provider.MediaStore.MediaColumns.SIZE,
                        android.provider.MediaStore.MediaColumns.DATE_MODIFIED
                    )
                    context.contentResolver.query(
                        uri, proj,
                        "${android.provider.MediaStore.MediaColumns.DATA} LIKE ?",
                        arrayOf("%$q%"),
                        "${android.provider.MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                    )?.use { c ->
                        val dCol = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.DATA)
                        while (c.moveToNext() && out.size < 200) {
                            val p = c.getString(dCol) ?: continue
                            val f = File(p)
                            if (f.name.lowercase().contains(q) && f.exists() && seen.add(p)) {
                                out.add(FileItem(f))
                            }
                        }
                    }
                }
                android.os.Environment.getExternalStorageDirectory().walkTopDown()
                    .maxDepth(2)
                    .onEnter { !it.name.startsWith(".") && it.name != "Android" }
                    .filter { it.name.lowercase().contains(q) && seen.add(it.absolutePath) }
                    .take(100)
                    .forEach { out.add(FileItem(it)) }
                out
            }
        }
        isSearching = false
    }

    fun reload(force: Boolean = false) {
        volumes = StorageManager.getStorageVolumes(context)
        scope.launch {
            recentFiles = StorageManager.getRecentFiles(context = context, forceRefresh = force)
        }
    }
    LaunchedEffect(Unit) {
        if (recentFiles.isEmpty()) reload(force = false)
        // Pré-aquece em background as categorias e lista de apps para abrir com 0ms de espera
        scope.launch {
            FileCategory.entries.forEach { cat ->
                StorageManager.getCategoryFiles(cat, context = context)
            }
            miuix.files.core.apps.AppManager.getInstalledApps(context)
            miuix.files.core.cleaner.CleanerEngine.scanJunk(context)
        }
    }

    Box(modifier.fillMaxSize().background(EsBgColor)) {
        Column(Modifier.fillMaxSize()) {
            if (showSearchHeader) {
                miuix.files.ui.components.EsSearchTopHeader(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    selectedCategory = searchCategory,
                    onCategorySelect = { searchCategory = it },
                    onSubmitSearch = {},
                    onWebSearch = {
                        val q = searchQuery.trim()
                        if (q.isNotBlank()) {
                            runCatching {
                                val intent = android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://www.google.com/search?q=${android.net.Uri.encode(q)}")
                                )
                                context.startActivity(intent)
                            }
                        }
                    }
                )
            } else {
                EsTopHeader(
                    tabTitle = "Página Inicial",
                    onMenuClick = onMenuClick,
                    onTabCloseClick = { tabs.firstOrNull { it.id == activeTabId }?.let(onTabClose) },
                    tabs = tabs,
                    activeTabId = activeTabId,
                    onTabSelect = onTabSelect,
                    onTabClose = onTabClose,
                    onAddTab = onAddTab
                )
            }

            if (showSearchHeader && searchQuery.trim().isNotEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    if (isSearching) {
                        Text("Procurando...", color = EsTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                    } else if (searchResults.isEmpty()) {
                        Text("Nenhum resultado encontrado", color = EsTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                    } else {
                        LazyColumn(Modifier.fillMaxSize().overScrollVertical()) {
                            items(searchResults, key = { it.path }) { f ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (f.isDirectory) onNavigateDir(f.file) else onOpenFile(f.file)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FileThumbnail(f.file, iconFor(f), Modifier.size(38.dp).clip(RoundedCornerShape(4.dp)))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(f.name, fontSize = 14.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${if (f.isDirectory) "Pasta" else StorageManager.formatFileSize(f.size)} • ${f.file.parent ?: ""}",
                                            fontSize = 11.sp,
                                            color = EsTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().overScrollVertical(),
                    contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (showCategories) item { EsTopCategoryRow(onCategoryClick = onNavigateCategory) }
                    if (showStorage) item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            volumes.getOrNull(0)?.let { v -> EsStorageCard(v, { onNavigateDir(v.path) }, Modifier.weight(1f), Color(0xFF2F7DF6)) }
                            volumes.getOrNull(1)?.let { v -> EsStorageCard(v, { onNavigateDir(v.path) }, Modifier.weight(1f), Color(0xFF3FE0F0)) }
                        }
                    }
                    if (showAnalyzer) item {
                        Card(
                            Modifier.fillMaxWidth(), cornerRadius = 10.dp,
                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 13.dp),
                            colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary),
                            pressFeedbackType = PressFeedbackType.Sink, onClick = onAnalyzer
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Image(painterResource(R.drawable.es_icon_analyse_pie), null, Modifier.size(38.dp))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Analis. de espaço", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = EsTextPrimary.copy(alpha = 0.88f))
                                    Spacer(Modifier.height(2.dp))
                                    Text("mais arquivos para limpar", fontSize = 10.sp, color = EsTextSecondary)
                                }
                            }
                        }
                    }
                    if (showTools) item {
                        EsToolGrid(
                            onCleanerClick = onNavigateCleaner,
                            onCloudClick = onCloud,
                            onArchiveClick = { onNavigateCategory(FileCategory.ARCHIVES) },
                            onSenderClick = onSender,
                            onTextEditorClick = onTextEditor,
                            onNetworkClick = onNetwork,
                            onRecycleBinClick = { onNavigateCategory(FileCategory.RECYCLE_BIN) },
                            onDownloadClick = { onNavigateCategory(FileCategory.DOWNLOADS) },
                            onViewPcClick = onViewPc,
                            onAllToolsClick = onAllTools
                        )
                    }
                    // Arquivado Recentemente: tudo dentro de um único card, como no ES
                    if (showRecentsCard) item {
                        Card(
                            Modifier.fillMaxWidth(), cornerRadius = 10.dp,
                            insideMargin = PaddingValues(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 6.dp),
                            colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Arquivado Recentemente:", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = EsTextPrimary, modifier = Modifier.weight(1f))
                                Image(
                                    painterResource(if (showRecent) R.drawable.toolbar_show else R.drawable.toolbar_hide), null,
                                    Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).clickable {
                                        showRecent = !showRecent
                                        prefs.edit().putBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_SHOW_RECENTS_HOME, showRecent).apply()
                                    },
                                    colorFilter = ColorFilter.tint(EsTextSecondary)
                                )
                            }
                            AnimatedVisibility(
                                visible = showRecent,
                                enter = expandVertically(animationSpec = folmeSpring(damping = 0.85f, response = 0.30f)) + fadeIn(),
                                exit = shrinkVertically(animationSpec = folmeSpring(damping = 0.9f, response = 0.22f)) + fadeOut()
                            ) {
                                Column {
                                    if (groups.isEmpty()) {
                                        Text("Nenhum arquivo recente", fontSize = 12.sp, color = EsTextSecondary, modifier = Modifier.padding(vertical = 16.dp))
                                    }
                                    groups.take(6).forEachIndexed { i, g ->
                                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(EsDividerColor))
                                        RecentGroupBlock(g, onOpenFile, onNavigateDir)
                                    }
                                    if (groups.isNotEmpty()) SeeAllFooter(onHistory)
                                }
                            }
                        }
                    }
                    if (favorites.isNotEmpty()) item {
                        Card(
                            Modifier.fillMaxWidth(), cornerRadius = 10.dp,
                            insideMargin = PaddingValues(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 6.dp),
                            colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
                        ) {
                            Text("Favoritos", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = EsTextPrimary)
                            Spacer(Modifier.height(8.dp))
                            favorites.take(3).forEach { fav ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { if (fav.isDirectory) onNavigateDir(fav) else onOpenFile(fav) }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Image(painterResource(if (fav.isDirectory) R.drawable.format_folder else R.drawable.format_document), null, Modifier.size(32.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(fav.name, fontSize = 13.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            SeeAllFooter(onMenuClick)
                        }
                    }
                }
            }
            EsBottomBar(
                onNewClick = { newName = ""; showNew = true },
                onSearchClick = {
                    showSearchHeader = !showSearchHeader
                    if (!showSearchHeader) {
                        searchQuery = ""
                        searchResults = emptyList()
                    }
                },
                onRefreshClick = { reload(force = true) },
                onWindowsClick = onWindows,
                onHistoryClick = onHistory
            )
        }
    }

    if (showNew) {
        EsInputDialog(
            title = "Nova Pasta",
            value = newName,
            onValueChange = { newName = it },
            placeholder = "Nome da pasta",
            confirmText = "Criar",
            onConfirm = {
                val root = volumes.firstOrNull()?.path
                if (root != null && newName.isNotBlank()) {
                    val d = File(root, newName.trim())
                    if (d.exists() || d.mkdirs()) onNavigateDir(d)
                }
                showNew = false
            },
            onDismiss = { showNew = false }
        )
    }
}

@Composable
private fun SeeAllFooter(onClick: () -> Unit) {
    Text(
        "Ver tudo >",
        fontSize = 13.sp,
        color = EsTextSecondary,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)
    )
}

@Composable
private fun RecentGroupBlock(g: RecentGroup, onOpenFile: (File) -> Unit, onNavigateDir: (File) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { onNavigateDir(g.folder) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(g.time, fontSize = 12.sp, color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(g.label, fontSize = 12.sp, color = EsTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("›", fontSize = 18.sp, color = EsTextSecondary)
        }
        Spacer(Modifier.height(10.dp))
        if (g.media) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                g.items.take(4).forEach { f ->
                    FileThumbnail(
                        f.file, iconFor(f),
                        Modifier.size(width = 72.dp, height = 72.dp).clip(RoundedCornerShape(4.dp)).clickable { onOpenFile(f.file) }
                    )
                }
            }
        } else {
            g.items.take(3).forEach { f ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenFile(f.file) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(painterResource(iconFor(f)), null, Modifier.size(36.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontSize = 13.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(StorageManager.formatFileSize(f.size), fontSize = 10.5.sp, color = EsTextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun EsDrawer(
    onClose: () -> Unit,
    onHome: () -> Unit,
    onLocal: () -> Unit,
    onRoot: () -> Unit,
    onCategory: (FileCategory) -> Unit,
    onCleaner: () -> Unit,
    onAnalyzer: () -> Unit,
    onApps: () -> Unit,
    onSettings: () -> Unit,
    onNetwork: () -> Unit = {},
    onViewPc: () -> Unit = {},
    onSender: () -> Unit = {},
    onTextEditor: () -> Unit = {},
    onOpenFavorite: (File) -> Unit = {},
    onHideList: () -> Unit = {},
    onDownloader: () -> Unit = {},
    onGestures: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(miuix.files.ui.theme.MiuiXFilesPreferences.PREFS_NAME, android.content.Context.MODE_PRIVATE) }
    var favorites by remember { mutableStateOf(miuix.files.ui.theme.MiuiXFilesPreferences.getFavorites(context)) }
    val showLocalSection = remember { prefs.getBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_DRAWER_SHOW_LOCAL, false) }
    val showLibrarySection = remember { prefs.getBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_DRAWER_SHOW_LIBRARY, false) }
    val showToolsSection = remember { prefs.getBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_DRAWER_SHOW_TOOLS, false) }
    val showDeviceRoot = remember { prefs.getBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_ROOT_EXPLORER, false) }

    Column(Modifier.fillMaxHeight().fillMaxWidth(0.8f).background(EsBgColor).statusBarsPadding()) {
        LazyColumn(Modifier.weight(1f)) {
            if (showLocalSection) {
                item { DrawerSection("Local") }
                item { DrawerItem(R.drawable.icon_home_tab_home, "Página Inicial", onHome) }
                item { DrawerItem(R.drawable.toolbar_local, "Interno", onLocal) }
                if (showDeviceRoot) item { DrawerItem(R.drawable.toolbar_root, "Dispositivo ( / )", onRoot) }
            }

            item { DrawerSection("Favoritos") }
            if (favorites.isEmpty()) {
                item {
                    Text(
                        "Nenhum favorito marcado",
                        fontSize = 12.5.sp,
                        color = EsTextSecondary.copy(alpha = 0.7f),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }
            } else {
                items(favorites, key = { it.absolutePath }) { fav ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFavorite(fav) }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painterResource(if (fav.isDirectory) R.drawable.format_folder else R.drawable.format_document),
                            null,
                            Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(
                            fav.name.ifBlank { fav.absolutePath },
                            fontSize = 14.sp,
                            color = EsTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "✕",
                            fontSize = 12.sp,
                            color = EsTextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    miuix.files.ui.theme.MiuiXFilesPreferences.toggleFavorite(context, fav)
                                    favorites = miuix.files.ui.theme.MiuiXFilesPreferences.getFavorites(context)
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (showLibrarySection) {
                item { DrawerSection("Biblioteca") }
                items(listOf(
                    Triple(R.drawable.toolbar_image, "Fotografias", FileCategory.IMAGES),
                    Triple(R.drawable.toolbar_music, "Música", FileCategory.AUDIO),
                    Triple(R.drawable.toolbar_video, "Filmes", FileCategory.VIDEOS),
                    Triple(R.drawable.toolbar_document, "Livros", FileCategory.DOCUMENTS),
                    Triple(R.drawable.toolbar_app, "APP", FileCategory.APPS),
                    Triple(R.drawable.toolbar_download, "Download", FileCategory.DOWNLOADS),
                    Triple(R.drawable.toolbar_delete, "Reciclagem", FileCategory.RECYCLE_BIN)
                )) { (ic, t, c) -> DrawerItem(ic, t) { onCategory(c) } }
            }

            if (showToolsSection) {
                item { DrawerSection("Ferramentas") }
                item { DrawerItem(R.drawable.toolbar_clean, "Cleaner", onCleaner) }
                item { DrawerItem(R.drawable.toolbar_analyer, "Analis. de espaço", onAnalyzer) }
                item { DrawerItem(R.drawable.toolbar_app, "Gerenciador de APPs", onApps) }
                item { DrawerItem(R.drawable.toolbar_sender, "Transferir", onSender) }
                item { DrawerItem(R.drawable.toolbar_remoteplay, "Ver no PC", onViewPc) }
                item { DrawerItem(R.drawable.toolbar_edit, "Editor de texto", onTextEditor) }
                item { DrawerItem(R.drawable.toolbar_download, "Downloader (URL)", onDownloader) }
                item { DrawerItem(R.drawable.toolbar_hidelist, "Lista de Ocultos", onHideList) }
                item { DrawerItem(R.drawable.toolbar_gesture, "Gestos", onGestures) }
                item { DrawerItem(R.drawable.toolbar_windows, "Rede", onNetwork) }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(EsDividerColor)
        )
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onSettings)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painterResource(R.drawable.toolbar_setting),
                null,
                Modifier.size(22.dp),
                colorFilter = ColorFilter.tint(EsTextPrimary.copy(alpha = 0.85f))
            )
            Spacer(Modifier.width(18.dp))
            Text("Configurações", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = EsTextPrimary)
        }
    }
}

@Composable
private fun DrawerSection(t: String) =
    Text(t, fontSize = 12.sp, color = EsTextSecondary, modifier = Modifier.padding(start = 18.dp, top = 16.dp, bottom = 6.dp))

@Composable
private fun DrawerItem(icon: Int, title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(icon), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(EsTextPrimary.copy(alpha = 0.85f)))
        Spacer(Modifier.width(18.dp))
        Text(title, fontSize = 14.sp, color = EsTextPrimary)
    }
}
