package miuix.files.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import miuix.files.R
import miuix.files.core.model.FileCategory
import miuix.files.core.model.FileItem
import miuix.files.core.model.SortOption
import miuix.files.core.storage.FileOperations
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.EsAnalyzerPercentageTag
import miuix.files.ui.components.EsApkPropertiesDialog
import miuix.files.ui.components.EsBgColor
import miuix.files.ui.components.EsClipboardSideTab
import miuix.files.ui.components.EsDividerColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import miuix.files.ui.components.EsTopHeader
import miuix.files.ui.components.EsWindowTab
import miuix.files.ui.components.FileGridItem
import miuix.files.ui.components.FileListItem
import miuix.files.ui.components.InlineTransferProgressStrip
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.utils.SinkFeedback
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.pressable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import miuix.files.core.apps.AppManager
import miuix.files.core.apps.InstalledAppItem
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

enum class EsAppSubFilter(val label: String) {
    USER_APPS("Aplicativos do usuário"),
    SYSTEM_APPS("Aplicativos do sistema"),
    PHONE_APPS("Instaladas no telefone"),
    SD_APPS("Instaladas no cartão sd"),
    BACKUP_APPS("Aplicativos com backup"),
    ALL_APKS("Todas as apks")
}

@Composable
fun CategoryScreen(
    category: FileCategory,
    onNavigateBack: () -> Unit,
    onOpenFile: (File) -> Unit,
    onMenuClick: () -> Unit = {},
    tabs: List<EsWindowTab> = emptyList(),
    activeTabId: String = "",
    onTabSelect: (EsWindowTab) -> Unit = {},
    onTabClose: (EsWindowTab) -> Unit = {},
    onAddTab: (() -> Unit)? = null,
    onAnalyzerClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val cached = remember(category) { StorageManager.getCachedCategory(category) }
    var files by remember(category) { mutableStateOf(cached ?: emptyList()) }
    var isLoading by remember(category) { mutableStateOf(cached == null) }
    var isGridView by remember { mutableStateOf(true) }
    var viewGridColumns by remember { mutableIntStateOf(4) }
    var showViewMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchCategory by remember(category) {
        mutableStateOf(
            when (category) {
                FileCategory.IMAGES -> miuix.files.ui.components.EsSearchCategory.IMAGES
                FileCategory.AUDIO -> miuix.files.ui.components.EsSearchCategory.AUDIO
                FileCategory.VIDEOS -> miuix.files.ui.components.EsSearchCategory.VIDEOS
                FileCategory.APPS -> miuix.files.ui.components.EsSearchCategory.APPS
                FileCategory.DOCUMENTS -> miuix.files.ui.components.EsSearchCategory.DOCUMENTS
                else -> miuix.files.ui.components.EsSearchCategory.ALL
            }
        )
    }
    var searchQuery by remember { mutableStateOf("") }
    var currentSort by remember { mutableStateOf(SortOption.DATE_DESC) }
    var showMoreMenu by remember { mutableStateOf(false) }

    // 1:1 ES File Explorer APP category states (installed apps + sub-filter dropdown)
    val isAppCategory = category == FileCategory.APPS
    var appSubFilter by remember { mutableStateOf(EsAppSubFilter.USER_APPS) }
    var showAppSubFilterMenu by remember { mutableStateOf(false) }
    val cachedInstalledApps = remember { AppManager.getCachedApps() }
    var installedApps by remember { mutableStateOf(cachedInstalledApps ?: emptyList()) }
    var isAppsLoading by remember { mutableStateOf(cachedInstalledApps == null) }
    var selectedPackages by remember(category, appSubFilter) { mutableStateOf<Set<String>>(emptySet()) }
    var tappedInstalledApp by remember { mutableStateOf<InstalledAppItem?>(null) }
    var appBackupStatusMessage by remember { mutableStateOf<String?>(null) }

    val displayInstalledApps = remember(installedApps, appSubFilter, searchQuery, currentSort) {
        val base = when (appSubFilter) {
            EsAppSubFilter.USER_APPS -> installedApps.filter { !it.isSystemApp }
            EsAppSubFilter.SYSTEM_APPS -> installedApps.filter { it.isSystemApp }
            EsAppSubFilter.PHONE_APPS -> installedApps.filter { !it.isSystemApp && !it.isExternalStorage }
            EsAppSubFilter.SD_APPS -> installedApps.filter { it.isExternalStorage }
            EsAppSubFilter.BACKUP_APPS -> installedApps.filter { it.hasBackup }
            EsAppSubFilter.ALL_APKS -> emptyList()
        }
        val filtered = if (searchQuery.isBlank()) base else base.filter {
            it.appName.contains(searchQuery, ignoreCase = true) || it.packageName.contains(searchQuery, ignoreCase = true)
        }
        when (currentSort) {
            SortOption.NAME_DESC -> filtered.sortedByDescending { it.appName.lowercase() }
            SortOption.SIZE_DESC -> filtered.sortedByDescending { it.apkSize }
            else -> filtered.sortedBy { it.appName.lowercase() }
        }
    }
    val showingInstalledApps = isAppCategory && appSubFilter != EsAppSubFilter.ALL_APKS

    val displayFiles = remember(files, searchQuery, currentSort) {
        val filtered = if (searchQuery.isBlank()) files else files.filter { it.name.contains(searchQuery, ignoreCase = true) }
        when (currentSort) {
            SortOption.NAME_ASC -> filtered.sortedBy { it.name.lowercase() }
            SortOption.NAME_DESC -> filtered.sortedByDescending { it.name.lowercase() }
            SortOption.SIZE_DESC -> filtered.sortedByDescending { it.size }
            else -> filtered.sortedByDescending { it.lastModified }
        }
    }
    var selectedPaths by remember(category) { mutableStateOf<Set<String>>(emptySet()) }
    val isSelectionMode = if (showingInstalledApps) selectedPackages.isNotEmpty() else selectedPaths.isNotEmpty()
    val activeSelectedCount = if (showingInstalledApps) selectedPackages.size else selectedPaths.size
    val activeTotalCount = if (showingInstalledApps) displayInstalledApps.size else displayFiles.size
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameFileName by remember { mutableStateOf("") }
    var showSelectionMoreDialog by remember { mutableStateOf(false) }
    var showOpenAsDialog by remember { mutableStateOf(false) }
    var showPropertiesDialog by remember { mutableStateOf(false) }
    var tappedApkFile by remember { mutableStateOf<File?>(null) }

    androidx.activity.compose.BackHandler(enabled = isSelectionMode || showAppSubFilterMenu || showSearchBar) {
        if (showSearchBar) {
            showSearchBar = false
            searchQuery = ""
        } else if (showAppSubFilterMenu) {
            showAppSubFilterMenu = false
        } else {
            selectedPaths = emptySet()
            selectedPackages = emptySet()
        }
    }

    LaunchedEffect(category) {
        if (isAppCategory) {
            if (cachedInstalledApps == null) isAppsLoading = true
            installedApps = AppManager.getInstalledApps(context)
            isAppsLoading = false
        }
        if (cached == null) isLoading = true
        files = StorageManager.getCategoryFiles(category, context = context)
        isLoading = false
    }

    val catIcon = when (category) {
        FileCategory.IMAGES -> R.drawable.es_cat_photo
        FileCategory.VIDEOS -> R.drawable.es_cat_movie
        FileCategory.DOCUMENTS -> R.drawable.es_cat_doc
        FileCategory.AUDIO -> R.drawable.es_cat_music
        FileCategory.APPS -> R.drawable.es_cat_app
        FileCategory.ARCHIVES -> R.drawable.format_zip
        FileCategory.DOWNLOADS -> R.drawable.es_tool_downloader
        FileCategory.RECYCLE_BIN -> R.drawable.es_tool_recycle
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EsBgColor)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1:1 Top Bar with multi-tab switching and global drawer menu (☰)
            val displayTabs = remember(tabs, activeTabId, isSelectionMode, activeSelectedCount) {
                if (tabs.isEmpty()) emptyList()
                else tabs.map { t ->
                    if (t.id == activeTabId && isSelectionMode) {
                        t.copy(title = "$activeSelectedCount selecionados")
                    } else t
                }
            }
            if (showSearchBar) {
                miuix.files.ui.components.EsSearchTopHeader(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    selectedCategory = searchCategory,
                    onCategorySelect = { searchCategory = it },
                    onSubmitSearch = {},
                    onWebSearch = {
                        if (searchQuery.isNotBlank()) {
                            runCatching {
                                val uri = android.net.Uri.parse("https://www.google.com/search?q=" + android.net.Uri.encode(searchQuery))
                                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
                            }
                        }
                    }
                )
            } else {
                EsTopHeader(
                    tabTitle = if (isSelectionMode) "$activeSelectedCount selecionados" else category.label,
                    onMenuClick = {
                        if (isSelectionMode) {
                            selectedPaths = emptySet()
                            selectedPackages = emptySet()
                        } else onMenuClick()
                    },
                    onTabCloseClick = onNavigateBack,
                    menuIconRes = if (isSelectionMode) R.drawable.toolbar_cancel else R.drawable.toolbar_menu,
                    tabs = displayTabs,
                    activeTabId = activeTabId,
                    onTabSelect = onTabSelect,
                    onTabClose = onTabClose,
                    onAddTab = onAddTab,
                    isSelectionMode = isSelectionMode,
                    selectedCount = activeSelectedCount,
                    totalCount = activeTotalCount,
                    onSelectAll = {
                        if (showingInstalledApps) {
                            selectedPackages = if (selectedPackages.size == displayInstalledApps.size && displayInstalledApps.isNotEmpty()) {
                                emptySet()
                            } else {
                                displayInstalledApps.map { it.packageName }.toSet()
                            }
                        } else {
                            selectedPaths = if (selectedPaths.size == displayFiles.size && displayFiles.isNotEmpty()) {
                                emptySet()
                            } else {
                                displayFiles.map { it.path }.toSet()
                            }
                        }
                    }
                )
            }

            // Path Header Bar with Pointed Gauge Tag (and 1:1 Blue Dropdown Selector for APP category!)
            val extRoot = remember { android.os.Environment.getExternalStorageDirectory() }
            val usedPct = remember(extRoot) {
                val total = extRoot.totalSpace
                if (total > 0) (((total - extRoot.freeSpace) * 100L) / total).toInt().coerceIn(0, 100) else 22
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(EsBgColor)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isAppCategory) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { showAppSubFilterMenu = !showAppSubFilterMenu }
                            .padding(vertical = 2.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = appSubFilter.label,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            color = Color(0xFF1F75FE)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        // 1:1 Circular Outline Icon (∨ when closed, ∧ when open)
                        Canvas(modifier = Modifier.size(16.dp)) {
                            val strokeColor = Color(0xFF9EA2A6)
                            drawCircle(
                                color = strokeColor,
                                radius = size.minDimension / 2f - 0.8.dp.toPx(),
                                style = Stroke(width = 1.15.dp.toPx())
                            )
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val dx = size.width * 0.22f
                            val dy = size.height * 0.12f
                            val path = Path().apply {
                                if (showAppSubFilterMenu) {
                                    moveTo(cx - dx, cy + dy * 0.7f)
                                    lineTo(cx, cy - dy)
                                    lineTo(cx + dx, cy + dy * 0.7f)
                                } else {
                                    moveTo(cx - dx, cy - dy * 0.7f)
                                    lineTo(cx, cy + dy)
                                    lineTo(cx + dx, cy - dy * 0.7f)
                                }
                            }
                            drawPath(
                                path = path,
                                color = strokeColor,
                                style = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
                    }
                } else {
                    Text(
                        text = "${category.label} (${files.size})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = EsTextPrimary
                    )
                }

                EsAnalyzerPercentageTag(
                    percentage = usedPct,
                    onClick = onAnalyzerClick
                )
            }

            // Inline Copy / Cut Progress Strip
            InlineTransferProgressStrip(state = FileOperations.transferState)

            // Main Content Grid or List with MIUIX Folme spring transitions
            Box(modifier = Modifier.weight(1f)) {
                if (showingInstalledApps) {
                    if (isAppsLoading) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "Carregando aplicativos...",
                                fontSize = 13.sp,
                                color = Color(0xFF9E9E9E)
                            )
                        }
                    } else if (displayInstalledApps.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "Nenhum aplicativo encontrado",
                                fontSize = 14.sp,
                                color = Color(0xFF9E9E9E)
                            )
                        }
                    } else {
                        AnimatedContent(
                            targetState = Pair(isGridView, appSubFilter),
                            transitionSpec = {
                                fadeIn(animationSpec = folmeSpring(damping = 0.92f, response = 0.20f)) togetherWith
                                    fadeOut(animationSpec = folmeSpring(damping = 0.92f, response = 0.16f))
                            },
                            label = "installed_apps_view_transition"
                        ) { (gridMode, _) ->
                            if (gridMode) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(viewGridColumns),
                                    modifier = Modifier.fillMaxSize().overScrollVertical(),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    items(displayInstalledApps, key = { it.packageName }) { app ->
                                        val isSelected = selectedPackages.contains(app.packageName)
                                        InstalledAppGridItem(
                                            app = app,
                                            isSelected = isSelected,
                                            isSelectionMode = isSelectionMode,
                                            onClick = {
                                                if (isSelectionMode) {
                                                    selectedPackages = if (isSelected) selectedPackages - app.packageName else selectedPackages + app.packageName
                                                } else {
                                                    appBackupStatusMessage = null
                                                    tappedInstalledApp = app
                                                }
                                            },
                                            onLongClick = {
                                                if (!isSelectionMode) selectedPackages = setOf(app.packageName)
                                            }
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize().overScrollVertical(),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(displayInstalledApps, key = { it.packageName }) { app ->
                                        val isSelected = selectedPackages.contains(app.packageName)
                                        InstalledAppListItem(
                                            app = app,
                                            isSelected = isSelected,
                                            isSelectionMode = isSelectionMode,
                                            onClick = {
                                                if (isSelectionMode) {
                                                    selectedPackages = if (isSelected) selectedPackages - app.packageName else selectedPackages + app.packageName
                                                } else {
                                                    appBackupStatusMessage = null
                                                    tappedInstalledApp = app
                                                }
                                            },
                                            onLongClick = {
                                                if (!isSelectionMode) selectedPackages = setOf(app.packageName)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Buscando arquivos...",
                            fontSize = 13.sp,
                            color = Color(0xFF9E9E9E)
                        )
                    }
                } else if (displayFiles.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Pasta Vazia",
                            fontSize = 14.sp,
                            color = Color(0xFF9E9E9E)
                        )
                    }
                } else {
                    AnimatedContent(
                        targetState = isGridView,
                        transitionSpec = {
                            val toGrid = targetState
                            val inScale = if (toGrid) 0.90f else 1.08f
                            val outScale = if (toGrid) 1.06f else 0.92f
                            (scaleIn(
                                initialScale = inScale,
                                animationSpec = folmeSpring(damping = 0.82f, response = 0.32f)
                            ) + fadeIn(
                                animationSpec = folmeSpring(damping = 0.9f, response = 0.24f)
                            )) togetherWith (scaleOut(
                                targetScale = outScale,
                                animationSpec = folmeSpring(damping = 0.9f, response = 0.22f)
                            ) + fadeOut(
                                animationSpec = folmeSpring(damping = 0.9f, response = 0.18f)
                            ))
                        },
                        label = "category_view_mode_transition"
                    ) { gridMode ->
                        if (gridMode) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(viewGridColumns),
                                modifier = Modifier.fillMaxSize().overScrollVertical(),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(displayFiles, key = { it.path }) { item ->
                                    val isSelected = selectedPaths.contains(item.path)
                                    FileGridItem(
                                        item = item,
                                        isSelected = isSelected,
                                        isSelectionMode = isSelectionMode,
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = folmeSpring(damping = 0.9f, response = 0.25f),
                                            placementSpec = folmeSpring(damping = 0.84f, response = 0.30f, visibilityThreshold = IntOffset(1, 1)),
                                            fadeOutSpec = folmeSpring(damping = 0.9f, response = 0.20f)
                                        ),
                                        onClick = {
                                            if (isSelectionMode) {
                                                selectedPaths = if (isSelected) selectedPaths - item.path else selectedPaths + item.path
                                            } else if (item.extension == "apk") {
                                                tappedApkFile = item.file
                                            } else {
                                                onOpenFile(item.file)
                                            }
                                        },
                                        onLongClick = {
                                            if (!isSelectionMode) selectedPaths = setOf(item.path)
                                        }
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().overScrollVertical(),
                                contentPadding = PaddingValues(bottom = 12.dp)
                            ) {
                                items(displayFiles, key = { it.path }) { item ->
                                    val isSelected = selectedPaths.contains(item.path)
                                    FileListItem(
                                        item = item,
                                        isSelected = isSelected,
                                        isSelectionMode = isSelectionMode,
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = folmeSpring(damping = 0.9f, response = 0.25f),
                                            placementSpec = folmeSpring(damping = 0.84f, response = 0.30f, visibilityThreshold = IntOffset(1, 1)),
                                            fadeOutSpec = folmeSpring(damping = 0.9f, response = 0.20f)
                                        ),
                                        onClick = {
                                            if (isSelectionMode) {
                                                selectedPaths = if (isSelected) selectedPaths - item.path else selectedPaths + item.path
                                            } else if (item.extension == "apk") {
                                                tappedApkFile = item.file
                                            } else {
                                                onOpenFile(item.file)
                                            }
                                        },
                                        onLongClick = {
                                            if (!isSelectionMode) selectedPaths = setOf(item.path)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Dark-themed Dropdown Card for APP Sub-Filters (matching dark MIUIX / ES theme instead of the buggy white popup)
                if (isAppCategory && showAppSubFilterMenu) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { showAppSubFilterMenu = false }
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(start = 8.dp, top = 2.dp)
                                .width(210.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                                .border(0.8.dp, EsDividerColor, RoundedCornerShape(8.dp))
                                .padding(vertical = 6.dp)
                        ) {
                            EsAppSubFilter.entries.forEach { option ->
                                val isActive = appSubFilter == option
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            appSubFilter = option
                                            selectedPackages = emptySet()
                                            selectedPaths = emptySet()
                                            showAppSubFilterMenu = false
                                        }
                                        .background(if (isActive) Color(0xFF1F75FE).copy(alpha = 0.14f) else Color.Transparent)
                                        .padding(horizontal = 16.dp, vertical = 13.dp)
                                ) {
                                    Text(
                                        text = option.label,
                                        fontSize = 14.5.sp,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isActive) Color(0xFF2F7DF6) else EsTextPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                EsClipboardSideTab(
                    clipboard = if (!isSelectionMode) FileOperations.currentClipboard else null,
                    onPaste = {},
                    onClear = { FileOperations.currentClipboard = null },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = 60.dp)
                )
            }

            // Bottom Bar
            if (isSelectionMode && showingInstalledApps) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EsBgColor)
                        .navigationBarsPadding()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(EsDividerColor)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CategoryBottomItem("Backup", R.drawable.toolbar_copy, modifier = Modifier.weight(1f)) {
                            val selectedList = installedApps.filter { selectedPackages.contains(it.packageName) }
                            scope.launch {
                                var count = 0
                                selectedList.forEach { app ->
                                    if (AppManager.backupApp(context, app).isSuccess) count++
                                }
                                android.widget.Toast.makeText(context, "Backup concluído ($count/${selectedList.size})", android.widget.Toast.LENGTH_SHORT).show()
                                selectedPackages = emptySet()
                                installedApps = AppManager.getInstalledApps(context, forceRefresh = true)
                            }
                        }
                        CategoryBottomItem("Desinstalar", R.drawable.toolbar_delete, modifier = Modifier.weight(1f)) {
                            val selectedList = installedApps.filter { selectedPackages.contains(it.packageName) }
                            selectedList.firstOrNull()?.let { app ->
                                AppManager.uninstallApp(context, app.packageName)
                            }
                            selectedPackages = emptySet()
                        }
                        CategoryBottomItem("Compartilhar", R.drawable.toolbar_share, modifier = Modifier.weight(1f)) {
                            val selectedList = installedApps.filter { selectedPackages.contains(it.packageName) }
                            val first = selectedList.firstOrNull()
                            if (first != null) {
                                runCatching {
                                    val src = File(first.sourceDir)
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        src
                                    )
                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "application/vnd.android.package-archive"
                                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(android.content.Intent.createChooser(intent, "Compartilhar ${first.appName}"))
                                }
                            }
                            selectedPackages = emptySet()
                        }
                        if (selectedPackages.size == 1) {
                            CategoryBottomItem("Abrir", R.drawable.toolbar_app, modifier = Modifier.weight(1f)) {
                                val pkg = selectedPackages.first()
                                AppManager.launchApp(context, pkg)
                                selectedPackages = emptySet()
                            }
                        }
                        CategoryBottomItem("Propriedades", R.drawable.toolbar_more, modifier = Modifier.weight(1f)) {
                            val first = installedApps.firstOrNull { selectedPackages.contains(it.packageName) }
                            if (first != null) {
                                appBackupStatusMessage = null
                                tappedInstalledApp = first
                            }
                        }
                    }
                }
            } else if (isSelectionMode) {
                miuix.files.ui.components.FileActionBottomBar(
                    selectedCount = selectedPaths.size,
                    restoreMode = category == FileCategory.RECYCLE_BIN,
                    onCopy = {
                        val sel = files.filter { selectedPaths.contains(it.path) }.map { it.file }
                        miuix.files.core.storage.FileOperations.currentClipboard =
                            miuix.files.core.storage.FileOperations.ClipboardItem(sel, miuix.files.core.storage.FileOperations.ClipboardMode.COPY)
                        selectedPaths = emptySet()
                    },
                    onCut = {
                        val sel = files.filter { selectedPaths.contains(it.path) }.map { it.file }
                        miuix.files.core.storage.FileOperations.currentClipboard =
                            miuix.files.core.storage.FileOperations.ClipboardItem(sel, miuix.files.core.storage.FileOperations.ClipboardMode.CUT)
                        selectedPaths = emptySet()
                    },
                    onDelete = {
                        val prefs = miuix.files.ui.theme.MiuiXFilesPreferences.prefs(context)
                        val confirm = prefs.getBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_CONFIRM_BEFORE_DELETE, true)
                        if (confirm || category == FileCategory.RECYCLE_BIN) {
                            showDeleteDialog = true
                        } else {
                            val useRecycle = prefs.getBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_USE_RECYCLE_BIN, true)
                            val toDel = files.filter { selectedPaths.contains(it.path) }.map { it.file }
                            scope.launch {
                                if (useRecycle) {
                                    miuix.files.core.storage.FileOperations.moveToRecycle(toDel)
                                } else {
                                    miuix.files.core.storage.FileOperations.deleteFiles(toDel)
                                }
                                selectedPaths = emptySet()
                                files = StorageManager.getCategoryFiles(category, context = context, forceRefresh = true)
                            }
                        }
                    },
                    onRename = {
                        if (category == FileCategory.RECYCLE_BIN) {
                            val sel = files.filter { selectedPaths.contains(it.path) }.map { it.file }
                            scope.launch {
                                miuix.files.core.storage.FileOperations.restoreFromRecycle(sel)
                                selectedPaths = emptySet()
                                files = StorageManager.getCategoryFiles(category, context = context, forceRefresh = true)
                            }
                        } else {
                            val firstSelected = files.firstOrNull { selectedPaths.contains(it.path) }
                            if (firstSelected != null) {
                                renameFileName = firstSelected.name
                                showRenameDialog = true
                            }
                        }
                    },
                    onMore = {
                        showSelectionMoreDialog = true
                    }
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EsBgColor)
                        .navigationBarsPadding()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(EsDividerColor)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CategoryBottomItem(if (category == FileCategory.RECYCLE_BIN) "Limpar Tudo" else "Novo", if (category == FileCategory.RECYCLE_BIN) R.drawable.toolbar_delete else R.drawable.toolbar_new, modifier = Modifier.weight(1f)) {
                            if (category == FileCategory.RECYCLE_BIN) {
                                scope.launch {
                                    miuix.files.core.storage.FileOperations.emptyRecycle()
                                    files = StorageManager.getCategoryFiles(category, context = context, forceRefresh = true)
                                }
                            } else if (showingInstalledApps) {
                                if (displayInstalledApps.isNotEmpty()) {
                                    selectedPackages = setOf(displayInstalledApps.first().packageName)
                                }
                            } else {
                                if (files.isNotEmpty()) {
                                    selectedPaths = setOf(files.first().path)
                                }
                            }
                        }
                        CategoryBottomItem("Procurar", R.drawable.toolbar_search, modifier = Modifier.weight(1f)) {
                            showSearchBar = !showSearchBar
                            if (!showSearchBar) searchQuery = ""
                        }
                        CategoryBottomItem("Atualizar", R.drawable.toolbar_refresh, modifier = Modifier.weight(1f)) {
                            scope.launch {
                                if (isAppCategory) {
                                    isAppsLoading = true
                                    installedApps = AppManager.getInstalledApps(context, forceRefresh = true)
                                    isAppsLoading = false
                                }
                                isLoading = true
                                files = StorageManager.getCategoryFiles(category, context = context, forceRefresh = true)
                                isLoading = false
                            }
                        }
                        CategoryBottomItem("Visualizar", R.drawable.toolbar_view, modifier = Modifier.weight(1f)) {
                            showViewMenu = true
                        }
                        CategoryBottomItem("Mais", R.drawable.toolbar_more, modifier = Modifier.weight(1f)) {
                            showMoreMenu = true
                        }
                    }
                }
            }
        }
    }

    if (showViewMenu) {
        OverlayDialog(
            show = showViewMenu,
            onDismissRequest = { showViewMenu = false },
            title = "Visualizar",
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Modo de Exibição", fontSize = 12.sp, color = EsTextSecondary, fontWeight = FontWeight.Bold)
                    TextButton(
                        text = if (isGridView && viewGridColumns == 4) "✓ Ícone Grande (4 colunas)" else "Ícone Grande (4 colunas)",
                        onClick = { isGridView = true; viewGridColumns = 4; showViewMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        text = if (isGridView && viewGridColumns == 5) "✓ Ícone Médio (5 colunas)" else "Ícone Médio (5 colunas)",
                        onClick = { isGridView = true; viewGridColumns = 5; showViewMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        text = if (!isGridView) "✓ Lista Detalhada" else "Lista Detalhada",
                        onClick = { isGridView = false; showViewMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        text = "Fechar",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = { showViewMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
    }

    if (showDeleteDialog) {
        val isRecycleCategory = category == FileCategory.RECYCLE_BIN
        val defaultRecycle = miuix.files.ui.theme.rememberBoolPref(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_USE_RECYCLE_BIN, true)
        var moveToRecycleBin by remember(isRecycleCategory) { mutableStateOf(!isRecycleCategory && defaultRecycle) }
        OverlayDialog(
            show = showDeleteDialog,
            onDismissRequest = { showDeleteDialog = false },
            title = "Excluir (${selectedPaths.size})",
            summary = if (moveToRecycleBin && !isRecycleCategory) {
                "Mover ${selectedPaths.size} arquivo(s) para a Reciclagem?"
            } else {
                "Tem certeza de que deseja excluir permanentemente ${selectedPaths.size} arquivo(s)?"
            },
            content = {
                if (!isRecycleCategory) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { moveToRecycleBin = !moveToRecycleBin }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            state = if (moveToRecycleBin) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off,
                            onClick = { moveToRecycleBin = !moveToRecycleBin }
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Mover para a Reciclagem",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = EsTextPrimary
                            )
                            Text(
                                text = if (moveToRecycleBin) "Pode ser restaurado depois" else "Desmarcado: exclusão direta e permanente",
                                fontSize = 11.5.sp,
                                color = if (moveToRecycleBin) EsTextSecondary else Color(0xFFFF6B6B)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                } else {
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TextButton(
                        text = "Cancelar",
                        onClick = { showDeleteDialog = false },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        text = if (moveToRecycleBin && !isRecycleCategory) "Mover" else "Excluir",
                        colors = ButtonDefaults.textButtonColorsPrimary(
                            color = if (moveToRecycleBin && !isRecycleCategory) Color(0xFF2F7DF6) else Color(0xFFE53935),
                            textColor = Color.White
                        ),
                        onClick = {
                            val toDel = files.filter { selectedPaths.contains(it.path) }.map { it.file }
                            val useRecycle = moveToRecycleBin && !isRecycleCategory
                            showDeleteDialog = false
                            scope.launch {
                                if (useRecycle) {
                                    miuix.files.core.storage.FileOperations.moveToRecycle(toDel)
                                } else {
                                    miuix.files.core.storage.FileOperations.deleteFiles(toDel)
                                }
                                selectedPaths = emptySet()
                                files = StorageManager.getCategoryFiles(category, context = context, forceRefresh = true)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        )
    }

    if (tappedApkFile != null) {
        EsApkPropertiesDialog(
            apkFile = tappedApkFile!!,
            onDismiss = { tappedApkFile = null },
            onViewContent = { file ->
                tappedApkFile = null
                onOpenFile(file)
            }
        )
    }

    if (showRenameDialog) {
        miuix.files.ui.components.EsInputDialog(
            title = "Renomear",
            value = renameFileName,
            onValueChange = { renameFileName = it },
            placeholder = "Novo nome",
            confirmText = "OK",
            onConfirm = {
                val targetItem = files.firstOrNull { selectedPaths.contains(it.path) }
                if (targetItem != null && renameFileName.isNotBlank()) {
                    scope.launch {
                        FileOperations.rename(targetItem.file, renameFileName.trim())
                        showRenameDialog = false
                        selectedPaths = emptySet()
                        files = StorageManager.getCategoryFiles(category, context = context, forceRefresh = true)
                    }
                } else {
                    showRenameDialog = false
                }
            },
            onDismiss = { showRenameDialog = false }
        )
    }

    if (showSelectionMoreDialog) {
        val selectedItems = files.filter { selectedPaths.contains(it.path) }
        val singleItem = selectedItems.singleOrNull()
        val isFav = singleItem != null && miuix.files.ui.theme.MiuiXFilesPreferences.isFavorite(context, singleItem.file)
        OverlayDialog(
            show = showSelectionMoreDialog,
            onDismissRequest = { showSelectionMoreDialog = false },
            title = "Mais Ações (${selectedItems.size})",
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (singleItem != null && !singleItem.isDirectory) {
                        TextButton(
                            text = "Abrir como...",
                            onClick = {
                                showSelectionMoreDialog = false
                                showOpenAsDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    TextButton(
                        text = "Compartilhar",
                        onClick = {
                            showSelectionMoreDialog = false
                            val first = selectedItems.firstOrNull()?.file
                            if (first != null && !first.isDirectory) {
                                runCatching {
                                    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", first)
                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "*/*"
                                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(android.content.Intent.createChooser(intent, "Compartilhar ${first.name}"))
                                }
                            }
                            selectedPaths = emptySet()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (singleItem != null) {
                        TextButton(
                            text = if (isFav) "★ Remover dos Favoritos" else "☆ Adicionar aos Favoritos",
                            onClick = {
                                miuix.files.ui.theme.MiuiXFilesPreferences.toggleFavorite(context, singleItem.file)
                                showSelectionMoreDialog = false
                                selectedPaths = emptySet()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextButton(
                            text = "Copiar Caminho Completo",
                            onClick = {
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                cm?.setPrimaryClip(android.content.ClipData.newPlainText("path", singleItem.path))
                                android.widget.Toast.makeText(context, "Caminho copiado: ${singleItem.path}", android.widget.Toast.LENGTH_SHORT).show()
                                showSelectionMoreDialog = false
                                selectedPaths = emptySet()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    TextButton(
                        text = "Propriedades",
                        onClick = {
                            showSelectionMoreDialog = false
                            showPropertiesDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        text = "Fechar",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = { showSelectionMoreDialog = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
    }

    if (showOpenAsDialog) {
        val target = files.firstOrNull { selectedPaths.contains(it.path) }?.file
        OverlayDialog(
            show = showOpenAsDialog,
            onDismissRequest = { showOpenAsDialog = false },
            title = "Abrir como",
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val mimeOptions = listOf(
                        "Texto" to "text/plain",
                        "Áudio" to "audio/*",
                        "Vídeo" to "video/*",
                        "Imagem" to "image/*",
                        "Outros / Qualquer App" to "*/*"
                    )
                    mimeOptions.forEach { (label, mime) ->
                        TextButton(
                            text = label,
                            onClick = {
                                showOpenAsDialog = false
                                if (target != null) {
                                    runCatching {
                                        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
                                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, mime)
                                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(android.content.Intent.createChooser(intent, "Abrir ${target.name} como $label"))
                                    }
                                }
                                selectedPaths = emptySet()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        )
    }

    if (showPropertiesDialog) {
        val selectedItems = files.filter { selectedPaths.contains(it.path) }
        val totalSize = remember(selectedItems) { selectedItems.sumOf { it.size } }
        OverlayDialog(
            show = showPropertiesDialog,
            onDismissRequest = { showPropertiesDialog = false },
            title = "Propriedades",
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selectedItems.size == 1) {
                        val item = selectedItems.first()
                        Text("Nome: ${item.name}", fontSize = 13.5.sp, color = EsTextPrimary, fontWeight = FontWeight.Bold)
                        Text("Caminho: ${item.path}", fontSize = 12.sp, color = EsTextSecondary)
                        Text("Tamanho: ${StorageManager.formatFileSize(totalSize)} ($totalSize B)", fontSize = 12.sp, color = EsTextSecondary)
                        Text("Modificado: ${StorageManager.formatDate(item.lastModified)}", fontSize = 12.sp, color = EsTextSecondary)
                        val r = if (item.file.canRead()) "r" else "-"
                        val w = if (item.file.canWrite()) "w" else "-"
                        val x = if (item.file.canExecute()) "x" else "-"
                        Text("Permissões: $r$w$x", fontSize = 12.sp, color = EsTextSecondary)
                    } else {
                        Text("Itens selecionados: ${selectedItems.size}", fontSize = 13.5.sp, color = EsTextPrimary, fontWeight = FontWeight.Bold)
                        Text("Tamanho Total: ${StorageManager.formatFileSize(totalSize)} ($totalSize B)", fontSize = 12.sp, color = EsTextSecondary)
                    }
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        text = "Fechar",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = { showPropertiesDialog = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
    }

    if (showMoreMenu) {
        OverlayDialog(
            show = showMoreMenu,
            onDismissRequest = { showMoreMenu = false },
            title = "Ordenar ${category.label}",
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        text = "Ordenar por Data (Mais recente)",
                        onClick = { currentSort = SortOption.DATE_DESC; showMoreMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        text = "Ordenar por Nome (A-Z)",
                        onClick = { currentSort = SortOption.NAME_ASC; showMoreMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        text = "Ordenar por Nome (Z-A)",
                        onClick = { currentSort = SortOption.NAME_DESC; showMoreMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        text = "Ordenar por Tamanho (Maior)",
                        onClick = { currentSort = SortOption.SIZE_DESC; showMoreMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        text = "Fechar",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = { showMoreMenu = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
    }

    tappedInstalledApp?.let { app ->
        OverlayDialog(
            show = true,
            onDismissRequest = { tappedInstalledApp = null },
            title = app.appName,
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Pacote: ${app.packageName}",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        text = "Versão: ${app.versionName}",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        text = "Tamanho do APK: ${StorageManager.formatFileSize(app.apkSize)}",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )

                    if (appBackupStatusMessage != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = appBackupStatusMessage!!,
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TextButton(
                            text = "Backup APK",
                            onClick = {
                                scope.launch {
                                    val res = AppManager.backupApp(context, app)
                                    appBackupStatusMessage = if (res.isSuccess) {
                                        installedApps = AppManager.getInstalledApps(context, forceRefresh = true)
                                        "Salvo em: ${res.getOrNull()?.name}"
                                    } else {
                                        "Erro ao extrair APK"
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )

                        TextButton(
                            text = "Abrir",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            onClick = {
                                AppManager.launchApp(context, app.packageName)
                                tappedInstalledApp = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TextButton(
                            text = "Compartilhar APK",
                            onClick = {
                                runCatching {
                                    val src = File(app.sourceDir)
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        src
                                    )
                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "application/vnd.android.package-archive"
                                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(android.content.Intent.createChooser(intent, "Compartilhar ${app.appName}"))
                                }
                                tappedInstalledApp = null
                            },
                            modifier = Modifier.weight(1f)
                        )

                        TextButton(
                            text = "Propriedades",
                            onClick = {
                                runCatching {
                                    val intent = android.content.Intent(
                                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:${app.packageName}")
                                    )
                                    context.startActivity(intent)
                                }
                                tappedInstalledApp = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (!app.isSystemApp) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            text = "Desinstalar",
                            colors = ButtonDefaults.textButtonColorsPrimary(
                                color = Color(0xFFE53935),
                                textColor = Color.White
                            ),
                            onClick = {
                                tappedInstalledApp = null
                                scope.launch {
                                    val autoBackup = miuix.files.ui.theme.MiuiXFilesPreferences.prefs(context)
                                        .getBoolean(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_AUTO_APP_BACKUP, false)
                                    if (autoBackup && AppManager.backupApp(context, app).isFailure) {
                                        android.widget.Toast.makeText(context, "Falha no backup; desinstalação cancelada", android.widget.Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    AppManager.uninstallApp(context, app.packageName)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun InstalledAppGridItem(
    app: InstalledAppItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isSelected) Color(0xFF007AFF).copy(alpha = 0.22f) else Color.Transparent
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier.size(64.dp),
            contentAlignment = Alignment.Center
        ) {
            if (app.iconBitmap != null) {
                Image(
                    bitmap = app.iconBitmap,
                    contentDescription = app.appName,
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                )
            } else {
                AppIconImage(iconBitmap = null, drawable = app.icon)
            }
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = (-1).dp, y = (-1).dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) Color(0xFF2F7DF6) else Color.White)
                        .border(1.dp, if (isSelected) Color(0xFF2F7DF6) else Color(0xFF9EA2A6), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Text(
                            text = "✓",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = app.appName,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Normal,
            color = if (app.hasBackup) Color(0xFF4CAF50) else EsTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun InstalledAppListItem(
    app: InstalledAppItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isSelected) Color(0xFF007AFF).copy(alpha = 0.22f) else Color.Transparent
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (app.iconBitmap != null) {
            Image(
                bitmap = app.iconBitmap,
                contentDescription = app.appName,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
            )
        } else {
            AppIconImage(iconBitmap = null, drawable = app.icon)
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.appName,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (app.hasBackup) Color(0xFF4CAF50) else EsTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${app.versionName} | ${StorageManager.formatFileSize(app.apkSize)}",
                fontSize = 11.sp,
                color = EsTextSecondary,
                maxLines = 1
            )
        }
        if (isSelectionMode) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) Color(0xFF2F7DF6) else Color.White)
                    .border(1.dp, if (isSelected) Color(0xFF2F7DF6) else Color(0xFF9EA2A6), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Text(
                        text = "✓",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryBottomItem(
    title: String,
    iconRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxHeight()
            .pressable(
                interactionSource = interactionSource,
                indication = SinkFeedback()
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 4.dp)
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = title,
            modifier = Modifier.size(23.dp),
            colorFilter = ColorFilter.tint(EsTextPrimary.copy(alpha = 0.88f))
        )
        if (miuix.files.ui.theme.rememberBoolPref(miuix.files.ui.theme.MiuiXFilesPreferences.KEY_TOOLBAR_SHOW_NAME, true)) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = title,
                fontSize = 10.5.sp,
                color = EsTextSecondary,
                fontWeight = FontWeight.Normal
            )
        }
    }
}
