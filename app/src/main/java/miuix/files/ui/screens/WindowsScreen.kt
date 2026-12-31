package miuix.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import miuix.files.R
import miuix.files.core.model.FileCategory
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.EsBgColor
import miuix.files.ui.components.EsCardColor
import miuix.files.ui.components.EsDividerColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import miuix.files.ui.components.EsToolSection
import miuix.files.ui.components.EsTopHeader
import miuix.files.ui.components.EsWindowTab
import miuix.files.ui.components.ToolItem
import miuix.files.ui.theme.MiuiXFilesPreferences
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File
import java.util.Locale

/** "Janelas": grade de janelas abertas com as ações Novo, Padrão e Limpar Tudo. */
@Composable
fun WindowsScreen(
    tabs: List<EsWindowTab>,
    activeTabId: String,
    onSelect: (EsWindowTab) -> Unit,
    onClose: (EsWindowTab) -> Unit,
    onNew: () -> Unit,
    onDefault: () -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    EsSubScreen("Janelas", onBack) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f).fillMaxWidth().overScrollVertical(),
            contentPadding = PaddingValues(18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(tabs, key = { it.id }) { tab ->
                WindowTile(tab, tab.id == activeTabId, onClick = { onSelect(tab) }, onClose = { onClose(tab) })
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(EsDividerColor))
        Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
            WindowAction("Novo", onNew)
            Box(Modifier.width(1.dp).fillMaxHeight().background(EsDividerColor))
            WindowAction("Padrão", onDefault)
            Box(Modifier.width(1.dp).fillMaxHeight().background(EsDividerColor))
            WindowAction("Limpar Tudo", onClearAll)
        }
    }
}

@Composable
private fun RowScope.WindowAction(label: String, onClick: () -> Unit) {
    Box(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 15.sp, color = MiuixTheme.colorScheme.primary)
    }
}

@Composable
private fun WindowTile(tab: EsWindowTab, active: Boolean, onClick: () -> Unit, onClose: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(EsCardColor)
                .then(if (active) Modifier.border(2.dp, MiuixTheme.colorScheme.primary, shape) else Modifier)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painterResource(tab.iconRes), null, Modifier.size(56.dp),
                colorFilter = if (tab.tintIcon) ColorFilter.tint(EsTextPrimary) else null
            )
            Text(
                "✕",
                fontSize = 15.sp,
                color = EsTextSecondary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .clickable(onClick = onClose)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
            if (active) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MiuixTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✓", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            tab.title, fontSize = 13.5.sp, color = EsTextPrimary, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
        )
    }
}

/** "Histórico": atalhos dos volumes seguidos dos itens abertos, com o botão Limpar. */
@Composable
fun EsHistoryDialog(onOpen: (File) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }
    val volumes = remember { StorageManager.getStorageVolumes(context) }
    val entries = remember(refreshTick) {
        val dirsOnly = MiuiXFilesPreferences.prefs(context).getBoolean(MiuiXFilesPreferences.KEY_HISTORY_DIRS_ONLY, false)
        val fixed = volumes.map { it.path.absolutePath } + "/"
        MiuiXFilesPreferences.getHistory(context).filter {
            (!dirsOnly || it.isDirectory) && it.absolutePath !in fixed
        }
    }
    val gb = 1024.0 * 1024.0 * 1024.0

    OverlayDialog(show = true, title = "Histórico", onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            item { HistoryRow(R.drawable.toolbar_root, "Dispositivo") { onOpen(File("/")) } }
            items(volumes, key = { it.path.absolutePath }) { volume ->
                val usage = String.format(
                    Locale("pt", "BR"), "%.2f GB/%.2f GB",
                    volume.usedBytes / gb, volume.totalBytes / gb
                )
                HistoryRow(R.drawable.toolbar_local, "${volume.title} ($usage)") { onOpen(volume.path) }
            }
            items(entries, key = { it.absolutePath }) { file ->
                HistoryRow(
                    if (file.isDirectory) R.drawable.format_folder else R.drawable.format_document,
                    if (file.isDirectory) "${file.absolutePath}/" else file.absolutePath,
                    tint = false
                ) { onOpen(file) }
            }
        }
        Spacer(Modifier.height(12.dp))
        TextButton(
            text = "Limpar",
            onClick = {
                MiuiXFilesPreferences.clearHistory(context)
                refreshTick++
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun HistoryRow(iconRes: Int, label: String, tint: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(iconRes), null, Modifier.size(24.dp),
                colorFilter = if (tint) ColorFilter.tint(EsTextPrimary.copy(alpha = 0.85f)) else null
            )
            Spacer(Modifier.width(14.dp))
            Text(label, fontSize = 14.sp, color = EsTextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(EsDividerColor))
    }
}

/** "Caixa de ferramentas": aba com as ferramentas agrupadas por seção. */
@Composable
fun ToolsScreen(
    tabs: List<EsWindowTab>,
    activeTabId: String,
    onTabSelect: (EsWindowTab) -> Unit,
    onTabClose: (EsWindowTab) -> Unit,
    onMenuClick: () -> Unit,
    onCleaner: () -> Unit,
    onCloud: () -> Unit,
    onCategory: (FileCategory) -> Unit,
    onSender: () -> Unit,
    onTextEditor: () -> Unit,
    onNetwork: () -> Unit,
    onViewPc: () -> Unit,
    onAppManager: () -> Unit,
    onHideList: () -> Unit = {},
    onDownloader: () -> Unit = {},
    onGestures: () -> Unit = {}
) {
    val cleaner = ToolItem("Cleaner", R.drawable.es_tool_cleaner, onCleaner)
    val cloud = ToolItem("Unid. de nuvem", R.drawable.es_tool_cloud, onCloud)
    val archive = ToolItem("Compactado", R.drawable.es_tool_archive) { onCategory(FileCategory.ARCHIVES) }
    val sender = ToolItem("Remetente", R.drawable.es_tool_sender, onSender)
    val editor = ToolItem("Editor de texto", R.drawable.es_tool_texteditor, onTextEditor)
    val network = ToolItem("Rede", R.drawable.es_tool_network, onNetwork)
    val recycle = ToolItem("Reciclagem", R.drawable.es_tool_recycle) { onCategory(FileCategory.RECYCLE_BIN) }
    val downloads = ToolItem("Downloader", R.drawable.es_tool_downloader, onDownloader)
    val viewPc = ToolItem("Ver no PC", R.drawable.es_tool_viewpc, onViewPc)
    val apps = ToolItem("APP", R.drawable.es_cat_app, onAppManager)
    val hideList = ToolItem("Ocultos", R.drawable.toolbar_hidelist, onHideList)
    val gestures = ToolItem("Gestos", R.drawable.toolbar_gesture, onGestures)

    Column(Modifier.fillMaxSize().background(EsBgColor)) {
        EsTopHeader(
            onMenuClick = onMenuClick,
            onTabCloseClick = {},
            tabs = tabs,
            activeTabId = activeTabId,
            onTabSelect = onTabSelect,
            onTabClose = onTabClose
        )
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().overScrollVertical().navigationBarsPadding(),
            contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { EsToolSection("Minhas Ferramentas", listOf(cleaner, cloud, archive, sender, editor, network, recycle, downloads, viewPc, hideList, gestures)) }
            item { EsToolSection("Gerenciamento de Arquivos", listOf(cleaner, recycle, archive, downloads, editor, apps, hideList, gestures)) }
            item { EsToolSection("Conexão Remota", listOf(cloud, network)) }
            item { EsToolSection("Transferência de Arquivo", listOf(sender, viewPc)) }
        }
    }
}
