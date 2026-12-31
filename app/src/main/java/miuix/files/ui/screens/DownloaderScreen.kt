package miuix.files.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.EsCardColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import miuix.files.ui.theme.MiuiXFilesPreferences
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class DownloadStatus { RUNNING, PAUSED, COMPLETED, FAILED }

data class DownloadTask(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val fileName: String,
    val targetFile: File,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val status: DownloadStatus = DownloadStatus.RUNNING,
    val error: String? = null
)

object DownloaderManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val jobs = HashMap<String, Job>()
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    fun enqueue(url: String, targetDir: File, customName: String? = null): String {
        targetDir.mkdirs()
        val guessed = customName?.takeIf { it.isNotBlank() }
            ?: url.substringBefore('?').substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: "download_${System.currentTimeMillis()}"
        val targetFile = File(targetDir, guessed)
        val task = DownloadTask(url = url, fileName = guessed, targetFile = targetFile)
        _tasks.update { listOf(task) + it }
        startJob(task.id)
        return task.id
    }

    fun pause(id: String) {
        jobs.remove(id)?.cancel()
        updateTask(id) { it.copy(status = DownloadStatus.PAUSED) }
    }

    fun resume(id: String) {
        updateTask(id) { it.copy(status = DownloadStatus.RUNNING, error = null) }
        startJob(id)
    }

    fun remove(id: String, deleteFile: Boolean = false) {
        jobs.remove(id)?.cancel()
        val current = _tasks.value.firstOrNull { it.id == id }
        if (deleteFile) current?.targetFile?.delete()
        _tasks.update { list -> list.filterNot { it.id == id } }
    }

    private fun startJob(id: String) {
        jobs[id]?.cancel()
        jobs[id] = scope.launch {
            val task = _tasks.value.firstOrNull { it.id == id } ?: return@launch
            try {
                val existingLen = if (task.targetFile.exists()) task.targetFile.length() else 0L
                val reqBuilder = Request.Builder().url(task.url)
                if (existingLen > 0L) {
                    reqBuilder.header("Range", "bytes=$existingLen-")
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        error("HTTP ${resp.code}")
                    }
                    val body = resp.body ?: error("Resposta vazia")
                    val isPartial = resp.code == 206
                    val startOffset = if (isPartial) existingLen else 0L
                    val contentLen = body.contentLength()
                    val total = if (contentLen > 0) startOffset + contentLen else -1L
                    var downloaded = startOffset
                    updateTask(id) { it.copy(downloadedBytes = downloaded, totalBytes = total, status = DownloadStatus.RUNNING) }

                    FileOutputStream(task.targetFile, isPartial).use { fos ->
                        val buf = ByteArray(32 * 1024)
                        val input = body.byteStream()
                        var lastUi = 0L
                        var len: Int
                        while (input.read(buf).also { len = it } > 0) {
                            ensureActive()
                            fos.write(buf, 0, len)
                            downloaded += len
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 180) {
                                lastUi = now
                                updateTask(id) { it.copy(downloadedBytes = downloaded, totalBytes = total) }
                            }
                        }
                    }
                    StorageManager.invalidateCaches()
                    updateTask(id) { it.copy(downloadedBytes = downloaded, totalBytes = downloaded, status = DownloadStatus.COMPLETED) }
                }
            } catch (_: CancellationException) {
                // paused or removed
            } catch (e: Exception) {
                updateTask(id) { it.copy(status = DownloadStatus.FAILED, error = e.message ?: "Erro de rede") }
            } finally {
                jobs.remove(id)
            }
        }
    }

    private fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }
}

/** Gerenciador de Downloads por URL 1:1 estilo ES DownloaderActivity (fila, pausa/retomada e pasta Downloads). */
@Composable
fun DownloaderScreen(
    onBack: () -> Unit,
    onOpenFile: (File) -> Unit,
    onOpenDownloadsDir: (File) -> Unit
) {
    val context = LocalContext.current
    val downloadDir = remember { MiuiXFilesPreferences.downloadDir(context) }
    val tasks by DownloaderManager.tasks.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf("") }
    var nameInput by remember { mutableStateOf("") }

    BackHandler(onBack = onBack)

    EsSubScreen("Downloader", onBack) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { showAddDialog = true },
                modifier = Modifier.weight(1f)
            ) {
                Text("+ Novo Download (URL)")
            }
            TextButton(
                text = "Pasta Downloads",
                onClick = { onOpenDownloadsDir(downloadDir) }
            )
        }

        if (tasks.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Nenhum download ativo", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = EsTextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Toque em '+ Novo Download (URL)' para baixar arquivos HTTP/HTTPS com pausa e retomada.",
                        fontSize = 12.5.sp,
                        color = EsTextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().overScrollVertical(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tasks, key = { it.id }) { task ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EsCardColor)
                            .clickable(enabled = task.status == DownloadStatus.COMPLETED && task.targetFile.exists()) {
                                onOpenFile(task.targetFile)
                            }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(task.fileName, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(task.url, fontSize = 11.sp, color = EsTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val progress = if (task.totalBytes > 0) (task.downloadedBytes.toFloat() / task.totalBytes).coerceIn(0f, 1f) else 0f
                        LinearProgressIndicator(progress = progress, height = 4.dp)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val sizeLabel = if (task.totalBytes > 0) {
                                "${StorageManager.formatFileSize(task.downloadedBytes)} / ${StorageManager.formatFileSize(task.totalBytes)}"
                            } else {
                                StorageManager.formatFileSize(task.downloadedBytes)
                            }
                            val statusText = when (task.status) {
                                DownloadStatus.RUNNING -> "Baixando • $sizeLabel"
                                DownloadStatus.PAUSED -> "Pausado • $sizeLabel"
                                DownloadStatus.COMPLETED -> "Concluído • $sizeLabel"
                                DownloadStatus.FAILED -> "Erro: ${task.error ?: "falha"}"
                            }
                            Text(
                                statusText,
                                fontSize = 11.5.sp,
                                color = if (task.status == DownloadStatus.FAILED) Color(0xFFEF5350) else MiuixTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                when (task.status) {
                                    DownloadStatus.RUNNING -> TextButton(text = "Pausar", onClick = { DownloaderManager.pause(task.id) })
                                    DownloadStatus.PAUSED, DownloadStatus.FAILED -> TextButton(text = "Retomar", onClick = { DownloaderManager.resume(task.id) })
                                    DownloadStatus.COMPLETED -> TextButton(text = "Abrir", onClick = { if (task.targetFile.exists()) onOpenFile(task.targetFile) })
                                }
                                TextButton(text = "✕", onClick = { DownloaderManager.remove(task.id) })
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        OverlayDialog(
            show = true,
            title = "Novo Download",
            onDismissRequest = { showAddDialog = false }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = "URL (http:// ou https://)",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = "Nome do arquivo (opcional)",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(text = "Cancelar", onClick = { showAddDialog = false }, modifier = Modifier.weight(1f))
                    TextButton(
                        text = "Baixar",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = {
                            val u = urlInput.trim()
                            if (u.startsWith("http://") || u.startsWith("https://")) {
                                DownloaderManager.enqueue(u, downloadDir, nameInput.trim())
                                urlInput = ""
                                nameInput = ""
                                showAddDialog = false
                            } else {
                                Toast.makeText(context, "Informe uma URL válida (http:// ou https://)", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
