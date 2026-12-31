package miuix.files.ui.screens

import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import miuix.files.R
import miuix.files.core.model.FileItem
import miuix.files.core.storage.FileOperations
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.CircularStorageGauge
import miuix.files.ui.components.EsCardColor
import miuix.files.ui.components.EsDividerColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

private data class DuplicateGroup(val hash: String, val size: Long, val files: List<FileItem>)

private data class AnalyzerResult(
    val dirs: List<Pair<File, Long>>,
    val bigFiles: List<FileItem>,
    val duplicates: List<DuplicateGroup>,
    val dailyFiles: List<FileItem>,
    val emptyDirs: List<File>
)

private var analyzerCache: AnalyzerResult? = null

/** Pré-filtro barato (início + fim). Nunca basta para considerar arquivos iguais: ver [fullHash]. */
private fun quickHash(file: File): String? = runCatching {
    val md = MessageDigest.getInstance("MD5")
    FileInputStream(file).use { fis ->
        val buf = ByteArray(16 * 1024)
        val firstRead = fis.read(buf)
        if (firstRead > 0) md.update(buf, 0, firstRead)
        val len = file.length()
        if (len > 32 * 1024) {
            fis.channel.position(len - 16 * 1024)
            val tailRead = fis.read(buf)
            if (tailRead > 0) md.update(buf, 0, tailRead)
        }
    }
    md.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

/** SHA-256 do conteúdo inteiro; null se o arquivo não puder ser lido. */
private fun fullHash(file: File): String? = runCatching {
    val md = MessageDigest.getInstance("SHA-256")
    FileInputStream(file).use { fis ->
        val buf = ByteArray(128 * 1024)
        while (true) {
            val n = fis.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
    }
    md.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

/**
 * Remove as cópias de cada grupo mantendo sempre um arquivo. O resultado exibido pode estar em cache,
 * então o conteúdo é conferido de novo e só sai o que ainda é idêntico a um arquivo existente.
 */
private suspend fun deleteDuplicates(groups: List<DuplicateGroup>): Int = withContext(Dispatchers.IO) {
    var removed = 0
    groups.forEach { group ->
        val identical = group.files.map { it.file }.filter {
            ensureActive()
            fullHash(it) == group.hash
        }
        val copies = identical.drop(1)
        if (copies.isNotEmpty()) {
            FileOperations.deleteFiles(copies)
            removed += copies.count { !it.exists() }
        }
    }
    removed
}

/**
 * Analis. de espaço 1:1 estilo ES File Explorer (AnalysisResultDetailActivity + NewFileDailyActivity):
 * Pastas Maiores, Duplicados (com limpeza inteligente), Arquivos Grandes, Novos Hoje (24h) e Pastas Vazias.
 */
@Composable
fun AnalyzerScreen(onBack: () -> Unit, onOpenDir: (File) -> Unit, onOpenFile: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val root = remember { Environment.getExternalStorageDirectory() }
    var result by remember { mutableStateOf(analyzerCache) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Pastas, 1=Duplicados, 2=Grandes, 3=Novos 24h, 4=Vazias
    var scanTick by remember { mutableIntStateOf(0) }
    var confirmDuplicates by remember { mutableStateOf<List<DuplicateGroup>?>(null) }
    var deletingDuplicates by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    LaunchedEffect(scanTick) {
        if (scanTick == 0 && result != null) return@LaunchedEffect
        result = null
        result = withContext(Dispatchers.IO) {
            val big = ArrayList<FileItem>()
            val daily = ArrayList<FileItem>()
            val emptyDirs = ArrayList<File>()
            val bySize = HashMap<Long, MutableList<File>>()
            val dayAgo = System.currentTimeMillis() - 24L * 60 * 60 * 1000

            val dirs = root.listFiles().orEmpty().filter { it.isDirectory }.map { d ->
                var total = 0L
                d.walkTopDown().onEnter { it.canRead() && !it.name.equals("Android", ignoreCase = true) }.forEach { f ->
                    if (f.isDirectory) {
                        val children = f.listFiles()
                        if (children != null && children.isEmpty() && f != d) {
                            emptyDirs.add(f)
                        }
                    } else if (f.isFile) {
                        val len = f.length()
                        total += len
                        if (len > 10L * 1024 * 1024) {
                            big.add(FileItem(f, size = len, isDirectory = false))
                        }
                        if (f.lastModified() >= dayAgo && !f.name.startsWith(".")) {
                            daily.add(FileItem(f, size = len, isDirectory = false))
                        }
                        if (len >= 50L * 1024) { // >= 50 KB para duplicados relevantes
                            bySize.getOrPut(len) { ArrayList() }.add(f)
                        }
                    }
                }
                d to total
            }.sortedByDescending { it.second }

            val dupGroups = ArrayList<DuplicateGroup>()
            bySize.entries.filter { it.value.size > 1 }.sortedByDescending { it.key * it.value.size }.take(120).forEach { (sz, list) ->
                val candidates = list.groupBy { ensureActive(); quickHash(it) }
                    .filter { (h, same) -> h != null && same.size > 1 }
                    .values.flatten()
                val byHash = HashMap<String, MutableList<FileItem>>()
                candidates.forEach { f ->
                    ensureActive()
                    val h = fullHash(f) ?: return@forEach
                    byHash.getOrPut(h) { ArrayList() }.add(FileItem(f, size = sz, isDirectory = false))
                }
                byHash.filter { it.value.size > 1 }.forEach { (h, items) ->
                    dupGroups.add(DuplicateGroup(h, sz, items.sortedBy { it.lastModified }))
                }
            }

            AnalyzerResult(
                dirs = dirs,
                bigFiles = big.sortedByDescending { it.size }.take(100),
                duplicates = dupGroups.sortedByDescending { it.size * (it.files.size - 1) },
                dailyFiles = daily.sortedByDescending { it.lastModified }.take(100),
                emptyDirs = emptyDirs.take(200)
            )
        }.also { analyzerCache = it }
    }

    val total = root.totalSpace
    val used = total - root.freeSpace

    EsSubScreen("Analis. de espaço", onBack) {
        Column(Modifier.fillMaxSize()) {
            // Resumo de armazenamento + abas
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                cornerRadius = 10.dp,
                insideMargin = PaddingValues(14.dp),
                colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val p = if (total > 0) used.toFloat() / total else 0f
                    CircularStorageGauge(p, (p * 100).toInt())
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Armazenamento interno", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = EsTextPrimary)
                        Text(
                            "Usado ${StorageManager.formatFileSize(used)} de ${StorageManager.formatFileSize(total)}",
                            fontSize = 12.sp,
                            color = EsTextSecondary
                        )
                        result?.let { r ->
                            val dupBytes = r.duplicates.sumOf { it.size * (it.files.size - 1) }
                            Text(
                                "Duplicados: ${StorageManager.formatFileSize(dupBytes)} • Vazias: ${r.emptyDirs.size}",
                                fontSize = 11.5.sp,
                                color = MiuixTheme.colorScheme.primary
                            )
                        }
                    }
                    TextButton(text = "↻", onClick = { scanTick++ })
                }
            }

            val tabs = listOf(
                "Pastas",
                "Duplicados (${result?.duplicates?.size ?: 0})",
                "Grandes (${result?.bigFiles?.size ?: 0})",
                "Novos 24h (${result?.dailyFiles?.size ?: 0})",
                "Vazias (${result?.emptyDirs?.size ?: 0})"
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) MiuixTheme.colorScheme.primary else EsCardColor)
                            .clickable { activeTab = idx }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(label, fontSize = 12.sp, color = if (selected) Color.White else EsTextPrimary)
                    }
                }
            }

            val r = result
            if (r == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Analisando armazenamento, duplicados e pastas vazias...", color = EsTextSecondary, fontSize = 13.sp)
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().overScrollVertical(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (activeTab) {
                        0 -> {
                            val maxDir = r.dirs.firstOrNull()?.second?.coerceAtLeast(1L) ?: 1L
                            items(r.dirs.take(25), key = { "d" + it.first.path }) { (d, size) ->
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(EsCardColor)
                                        .clickable { onOpenDir(d) }.padding(12.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Image(painterResource(R.drawable.format_folder), null, Modifier.size(30.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(d.name, fontSize = 13.5.sp, color = EsTextPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(StorageManager.formatFileSize(size), fontSize = 12.5.sp, color = EsTextSecondary)
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(EsDividerColor)) {
                                        Box(Modifier.fillMaxWidth(size.toFloat() / maxDir).fillMaxHeight().background(MiuixTheme.colorScheme.primary))
                                    }
                                }
                            }
                        }
                        1 -> {
                            if (r.duplicates.isNotEmpty()) {
                                item {
                                    val redundantCount = r.duplicates.sumOf { it.files.size - 1 }
                                    val redundantBytes = r.duplicates.sumOf { it.size * (it.files.size - 1) }
                                    TextButton(
                                        text = if (deletingDuplicates) "Verificando e excluindo..."
                                        else "Limpar $redundantCount cópia(s) duplicada(s) (${StorageManager.formatFileSize(redundantBytes)})",
                                        enabled = !deletingDuplicates,
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        onClick = { confirmDuplicates = r.duplicates },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            } else {
                                item { Text("Nenhum arquivo duplicado encontrado", color = EsTextSecondary, fontSize = 13.sp) }
                            }
                            items(r.duplicates, key = { it.hash + it.size }) { group ->
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(EsCardColor).padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "${group.files.size} cópias • ${StorageManager.formatFileSize(group.size)} cada",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MiuixTheme.colorScheme.primary
                                    )
                                    group.files.forEachIndexed { i, fi ->
                                        Row(
                                            Modifier.fillMaxWidth().clickable { onOpenFile(fi.file) }.padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Image(painterResource(iconFor(fi)), null, Modifier.size(26.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    fi.name + if (i == 0) " (Original)" else "",
                                                    fontSize = 13.sp,
                                                    color = EsTextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(fi.file.parent ?: "", fontSize = 10.5.sp, color = EsTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        2 -> {
                            if (r.bigFiles.isEmpty()) item { Text("Nenhum arquivo grande (>10 MB)", color = EsTextSecondary, fontSize = 13.sp) }
                            items(r.bigFiles, key = { "b" + it.path }) { f ->
                                AnalyzerFileRow(f, onOpenFile) {
                                    scope.launch {
                                        FileOperations.deleteFiles(listOf(f.file))
                                        Toast.makeText(context, "Excluído: ${f.name}", Toast.LENGTH_SHORT).show()
                                        scanTick++
                                    }
                                }
                            }
                        }
                        3 -> {
                            if (r.dailyFiles.isEmpty()) item { Text("Nenhum arquivo novo nas últimas 24 horas", color = EsTextSecondary, fontSize = 13.sp) }
                            items(r.dailyFiles, key = { "n" + it.path }) { f ->
                                AnalyzerFileRow(f, onOpenFile) {
                                    scope.launch {
                                        FileOperations.deleteFiles(listOf(f.file))
                                        Toast.makeText(context, "Excluído: ${f.name}", Toast.LENGTH_SHORT).show()
                                        scanTick++
                                    }
                                }
                            }
                        }
                        4 -> {
                            if (r.emptyDirs.isNotEmpty()) {
                                item {
                                    TextButton(
                                        text = "Limpar todas as ${r.emptyDirs.size} pastas vazias",
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        onClick = {
                                            scope.launch {
                                                val removed = withContext(Dispatchers.IO) {
                                                    r.emptyDirs.count { it.delete() }
                                                }
                                                StorageManager.invalidateCaches()
                                                Toast.makeText(context, "$removed pasta(s) vazia(s) removida(s)", Toast.LENGTH_SHORT).show()
                                                scanTick++
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            } else {
                                item { Text("Nenhuma pasta vazia encontrada", color = EsTextSecondary, fontSize = 13.sp) }
                            }
                            items(r.emptyDirs, key = { "e" + it.absolutePath }) { d ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(EsCardColor)
                                        .clickable { onOpenDir(d) }.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Image(painterResource(R.drawable.format_folder), null, Modifier.size(28.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(d.name, fontSize = 13.5.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(d.parent ?: "", fontSize = 10.5.sp, color = EsTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        confirmDuplicates?.let { groups ->
            val count = groups.sumOf { it.files.size - 1 }
            val bytes = groups.sumOf { it.size * (it.files.size - 1) }
            OverlayDialog(
                show = true,
                title = "Excluir duplicados?",
                onDismissRequest = { confirmDuplicates = null }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        "$count cópia(s) (${StorageManager.formatFileSize(bytes)}) serão excluídas permanentemente, " +
                            "sem passar pela lixeira. O arquivo marcado como \"Original\" de cada grupo será mantido.",
                        fontSize = 13.sp,
                        color = EsTextSecondary
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(
                            text = "Cancelar",
                            onClick = { confirmDuplicates = null },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            text = "Excluir",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            onClick = {
                                confirmDuplicates = null
                                deletingDuplicates = true
                                scope.launch {
                                    val removed = deleteDuplicates(groups)
                                    deletingDuplicates = false
                                    Toast.makeText(context, "$removed duplicado(s) removido(s)", Toast.LENGTH_SHORT).show()
                                    scanTick++
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyzerFileRow(f: FileItem, onOpen: (File) -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(EsCardColor)
            .clickable { onOpen(f.file) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(painterResource(iconFor(f)), null, Modifier.size(30.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, fontSize = 13.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(f.file.parent ?: "", fontSize = 10.5.sp, color = EsTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(StorageManager.formatFileSize(f.size), fontSize = 12.sp, color = EsTextSecondary)
        Spacer(Modifier.width(8.dp))
        Text(
            "🗑",
            fontSize = 15.sp,
            modifier = Modifier.clickable(onClick = onDelete).padding(4.dp)
        )
    }
}
