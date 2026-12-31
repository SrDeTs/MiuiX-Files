package miuix.files.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import miuix.files.core.net.localIpv4Address
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.EsCardColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import miuix.files.ui.theme.MiuiXFilesPreferences
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder

fun generateQrBitmap(content: String, sizePx: Int = 480): Bitmap? = runCatching {
    val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    for (x in 0 until sizePx) {
        for (y in 0 until sizePx) {
            bmp.setPixel(x, y, if (bitMatrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
    bmp
}.getOrNull()

/**
 * Remetente P2P 1:1 estilo ES File Explorer:
 * - Aba Enviar: seleciona arquivo, inicia servidor Wi-Fi local instantâneo + QR Code + link direto (e botão Compartilhar Android)
 * - Aba Receber: digita URL/IP:porta do remetente e baixa direto para Download/MiuiX_Received com barra de progresso
 */
@Composable
fun SenderP2pScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) } // 0 = Enviar, 1 = Receber
    var files by remember { mutableStateOf(StorageManager.getCachedRecents().orEmpty()) }
    var activeSendFile by remember { mutableStateOf<File?>(null) }
    var shareUrl by remember { mutableStateOf<String?>(null) }
    var serverSocket by remember { mutableStateOf<ServerSocket?>(null) }

    var receiveUrl by remember { mutableStateOf("http://") }
    var receiving by remember { mutableStateOf(false) }
    var receiveProgress by remember { mutableFloatStateOf(0f) }
    var receiveStatus by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onBack)
    DisposableEffect(Unit) {
        onDispose { runCatching { serverSocket?.close() } }
    }
    LaunchedEffect(Unit) {
        if (files.isEmpty()) files = StorageManager.getRecentFiles(limit = 100, context = context)
    }

    fun stopShareServer() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        shareUrl = null
        activeSendFile = null
    }

    fun startShareFile(file: File) {
        stopShareServer()
        activeSendFile = file
        scope.launch(Dispatchers.IO) {
            try {
                val ss = ServerSocket(0)
                serverSocket = ss
                val ip = localIpv4Address()
                val encoded = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
                val url = "http://$ip:${ss.localPort}/$encoded"
                withContext(Dispatchers.Main) { shareUrl = url }
                while (!ss.isClosed) {
                    val client = try { ss.accept() } catch (_: Exception) { break }
                    launch(Dispatchers.IO) {
                        client.use { sock ->
                            val reader = sock.getInputStream().bufferedReader()
                            reader.readLine() // consume request line
                            while (true) {
                                val h = reader.readLine() ?: break
                                if (h.isEmpty()) break
                            }
                            val out = sock.getOutputStream()
                            val header = buildString {
                                append("HTTP/1.1 200 OK\r\n")
                                append("Content-Type: application/octet-stream\r\n")
                                append("Content-Disposition: attachment; filename=\"${file.name}\"\r\n")
                                append("Content-Length: ${file.length()}\r\n")
                                append("Connection: close\r\n\r\n")
                            }
                            out.write(header.toByteArray())
                            BufferedInputStream(FileInputStream(file)).use { it.copyTo(out) }
                            out.flush()
                        }
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { stopShareServer() }
            }
        }
    }

    EsSubScreen("Remetente (Wi-Fi P2P)", onBack) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Enviar" to 0, "Receber" to 1).forEach { (label, idx) ->
                val selected = tab == idx
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) MiuixTheme.colorScheme.primary else EsCardColor)
                        .clickable { tab = idx }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (selected) Color.White else EsTextPrimary)
                }
            }
        }

        if (tab == 0) {
            val sending = activeSendFile
            val url = shareUrl
            if (sending != null && url != null) {
                val qrBmp = remember(url) { generateQrBitmap(url, 420) }
                Column(
                    Modifier.fillMaxSize().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Card(
                        Modifier.fillMaxWidth(),
                        cornerRadius = 14.dp,
                        insideMargin = PaddingValues(18.dp),
                        colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Text(sending.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(StorageManager.formatFileSize(sending.length()), fontSize = 12.sp, color = EsTextSecondary)
                            Spacer(Modifier.height(14.dp))
                            if (qrBmp != null) {
                                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp)) {
                                    Image(qrBmp.asImageBitmap(), "QR Code", Modifier.size(200.dp))
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Escaneie ou digite no outro celular/PC:", fontSize = 12.sp, color = EsTextSecondary)
                            Text(url, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.primary)
                            Spacer(Modifier.height(14.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    text = "Compartilhar App",
                                    onClick = {
                                        runCatching {
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", sending)
                                            val i = Intent(Intent.ACTION_SEND).apply {
                                                type = "*/*"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(i, "Enviar ${sending.name}"))
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    text = "Parar Envio",
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    onClick = { stopShareServer() },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    "Toque em um arquivo para gerar QR Code e enviar via Wi-Fi direto:",
                    fontSize = 12.5.sp, color = EsTextSecondary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
                FileRows(files) { item -> startShareFile(item.file) }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(
                    Modifier.fillMaxWidth(),
                    cornerRadius = 14.dp,
                    insideMargin = PaddingValues(16.dp),
                    colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Receber arquivo via Wi-Fi", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = EsTextPrimary)
                        Text(
                            "Informe o endereço exibido na aba 'Enviar' do outro aparelho (mesma rede Wi-Fi ou Hotspot).",
                            fontSize = 12.sp,
                            color = EsTextSecondary
                        )
                        TextField(
                            value = receiveUrl,
                            onValueChange = { receiveUrl = it },
                            label = "Endereço (ex: http://192.168.1.5:42123/foto.jpg)",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (receiving) {
                            LinearProgressIndicator(progress = receiveProgress, height = 5.dp)
                        }
                        receiveStatus?.let {
                            Text(it, fontSize = 12.5.sp, color = MiuixTheme.colorScheme.primary)
                        }
                        Button(
                            enabled = !receiving && receiveUrl.startsWith("http"),
                            onClick = {
                                val targetUrl = receiveUrl.trim()
                                receiving = true
                                receiveProgress = 0f
                                receiveStatus = "Conectando..."
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        val client = OkHttpClient()
                                        val req = Request.Builder().url(targetUrl).build()
                                        client.newCall(req).execute().use { resp ->
                                            if (!resp.isSuccessful) error("HTTP ${resp.code}")
                                            val body = resp.body ?: error("Resposta vazia")
                                            val rawName = targetUrl.substringAfterLast('/').substringBefore('?')
                                            val decodedName = runCatching { URLDecoder.decode(rawName, "UTF-8") }.getOrDefault(rawName)
                                                .ifBlank { "recebido_${System.currentTimeMillis()}" }
                                            val outDir = File(MiuiXFilesPreferences.downloadDir(context), "MiuiX_Received").apply { mkdirs() }
                                            val outFile = File(outDir, decodedName)
                                            val total = body.contentLength()
                                            var done = 0L
                                            FileOutputStream(outFile).use { fos ->
                                                val buf = ByteArray(32 * 1024)
                                                val input = body.byteStream()
                                                var len: Int
                                                while (input.read(buf).also { len = it } > 0) {
                                                    fos.write(buf, 0, len)
                                                    done += len
                                                    if (total > 0) {
                                                        val p = (done.toFloat() / total).coerceIn(0f, 1f)
                                                        withContext(Dispatchers.Main) { receiveProgress = p }
                                                    }
                                                }
                                            }
                                            StorageManager.invalidateCaches()
                                            withContext(Dispatchers.Main) {
                                                receiving = false
                                                receiveProgress = 1f
                                                receiveStatus = "Salvo em: ${outFile.absolutePath}"
                                                Toast.makeText(context, "Recebido: ${outFile.name}", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } catch (e: Exception) {
                                        withContext(Dispatchers.Main) {
                                            receiving = false
                                            receiveStatus = "Falha: ${e.message ?: "erro de conexão"}"
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (receiving) "Recebendo..." else "Receber Arquivo")
                        }
                    }
                }
            }
        }
    }
}
