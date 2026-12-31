package miuix.files.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import miuix.files.R
import miuix.files.core.model.FileItem
import miuix.files.core.net.ConnectionStore
import miuix.files.core.net.FtpServerStatus
import miuix.files.core.net.NetworkService
import miuix.files.core.net.RemoteClient
import miuix.files.core.net.RemoteConnection
import miuix.files.core.net.RemoteEntry
import miuix.files.core.net.RemoteProtocol
import miuix.files.core.net.Transfer
import miuix.files.core.net.TransferDirection
import miuix.files.core.net.TransferManager
import miuix.files.core.net.TransferState
import miuix.files.core.net.describeError
import miuix.files.core.net.localIpv4Address
import miuix.files.core.net.openRemoteClient
import miuix.files.core.net.parentRemotePath
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.EsCardColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import miuix.files.ui.theme.MiuiXFilesPreferences
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.net.NetworkInterface
import java.util.UUID

private val LAN_PROTOCOLS = listOf(RemoteProtocol.SMB, RemoteProtocol.FTP, RemoteProtocol.SFTP)
private val CLOUD_PROTOCOLS = listOf(RemoteProtocol.WEBDAV)

private fun protocolsFor(cloud: Boolean) = if (cloud) CLOUD_PROTOCOLS else LAN_PROTOCOLS

@Composable
private fun NetworkCard(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
    if (onClick != null) {
        Card(Modifier.fillMaxWidth(), cornerRadius = 10.dp, insideMargin = PaddingValues(16.dp), colors = colors, onClick = onClick) { content() }
    } else {
        Card(Modifier.fillMaxWidth(), cornerRadius = 10.dp, insideMargin = PaddingValues(16.dp), colors = colors) { content() }
    }
}

@Composable
private fun rememberNotificationRequest(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return {
        val missing = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && missing) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** Rede / Unidade de Nuvem: conexões salvas, status da rede e servidores locais. */
@Composable
fun NetworkScreen(
    title: String,
    cloud: Boolean,
    onBack: () -> Unit,
    onOpenPcServer: () -> Unit,
    onOpenFtpServer: () -> Unit,
    onEdit: (String?) -> Unit,
    onBrowse: (String) -> Unit
) {
    val context = LocalContext.current
    val ip = remember { localIpv4Address() }
    val interfaces = remember {
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        }.getOrDefault(emptyList())
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    val connections = remember(refreshTick, cloud) {
        ConnectionStore.list(context).filter { it.protocol in protocolsFor(cloud) }
    }
    var manage by remember { mutableStateOf<RemoteConnection?>(null) }
    var confirmDelete by remember { mutableStateOf<RemoteConnection?>(null) }
    var scanningLan by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableFloatStateOf(0f) }
    var discoveredHosts by remember { mutableStateOf<List<miuix.files.core.net.DiscoveredHost>>(emptyList()) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)

    EsSubScreen(title, onBack, actions = { TextButton(text = "Adicionar", onClick = { onEdit(null) }) }) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { SmallTitle(text = "Conexões", insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) }
            if (connections.isEmpty()) {
                item {
                    Text(
                        if (cloud) "Nenhuma conexão. Toque em Adicionar para usar um serviço WebDAV."
                        else "Nenhuma conexão. Toque em Adicionar para usar um servidor SMB ou FTP.",
                        fontSize = 13.sp, color = EsTextSecondary, modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
            items(connections, key = { it.id }) { connection ->
                NetworkCard(onClick = { onBrowse(connection.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.es_tool_network), null, Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(connection.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${connection.protocol.label} • ${connection.host}",
                                fontSize = 12.sp, color = EsTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(Modifier.size(36.dp).clickable { manage = connection }, contentAlignment = Alignment.Center) {
                            Image(
                                painterResource(R.drawable.toolbar_more), "Opções", Modifier.size(22.dp),
                                colorFilter = ColorFilter.tint(EsTextPrimary)
                            )
                        }
                    }
                }
            }
            if (!cloud) {
                item { SmallTitle(text = "Escanear Rede Local (LAN)", insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) }
                item {
                    NetworkCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("IPv4 local: $ip", fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
                                TextButton(
                                    text = if (scanningLan) "Escaneando..." else "Escanear LAN",
                                    enabled = !scanningLan,
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    onClick = {
                                        scanningLan = true
                                        scanProgress = 0.05f
                                        scope.launch {
                                            discoveredHosts = miuix.files.core.net.LanScanner.scanSubnet(ip) { p ->
                                                scanProgress = p
                                            }
                                            scanningLan = false
                                        }
                                    }
                                )
                            }
                            if (scanningLan) {
                                top.yukonga.miuix.kmp.basic.LinearProgressIndicator(progress = scanProgress, height = 4.dp)
                            }
                            Text(
                                "Interfaces ativas: ${interfaces.joinToString { it.displayName }.ifEmpty { "Wi-Fi / Dados" }}",
                                fontSize = 12.sp, color = EsTextSecondary
                            )
                            if (discoveredHosts.isNotEmpty()) {
                                discoveredHosts.forEach { host ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val newConn = RemoteConnection(
                                                    id = UUID.randomUUID().toString(),
                                                    name = "${host.protocol.label} (${host.ip})",
                                                    protocol = host.protocol,
                                                    host = host.ip,
                                                    port = host.port,
                                                    path = "",
                                                    username = ""
                                                )
                                                ConnectionStore.save(context, newConn, "")
                                                refreshTick++
                                                onEdit(newConn.id)
                                            }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${host.ip}:${host.port}", fontSize = 13.sp, color = EsTextPrimary, modifier = Modifier.weight(1f))
                                        Text("${host.protocol.label} → Configurar", fontSize = 12.sp, color = MiuixTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    NetworkCard(onClick = onOpenFtpServer) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.es_tool_network), null, Modifier.size(36.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Servidor FTP", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = EsTextPrimary)
                                Text("Acessar os arquivos do celular por FTP", fontSize = 12.sp, color = EsTextSecondary)
                            }
                        }
                    }
                }
                item {
                    NetworkCard(onClick = onOpenPcServer) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.es_tool_viewpc), null, Modifier.size(36.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Servidor Remoto (Ver no PC)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = EsTextPrimary)
                                Text("Compartilhar arquivos via HTTP no navegador", fontSize = 12.sp, color = EsTextSecondary)
                            }
                        }
                    }
                }
            } else {
                item { SmallTitle(text = "Provedores de Nuvem (WebDAV rápido)", insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) }
                val cloudPresets = listOf(
                    Triple("Nextcloud / OwnCloud", "https://seu-servidor/remote.php/dav/files/usuario/", "WebDAV"),
                    Triple("Koofr", "https://app.koofr.net/dav/Koofr/", "WebDAV"),
                    Triple("Yandex Disk", "https://webdav.yandex.com/", "WebDAV"),
                    Triple("pCloud", "https://webdav.pcloud.com/", "WebDAV")
                )
                items(cloudPresets, key = { it.first }) { (providerName, defaultUrl, subtitle) ->
                    NetworkCard(onClick = {
                        val preset = RemoteConnection(
                            id = UUID.randomUUID().toString(),
                            name = providerName,
                            protocol = RemoteProtocol.WEBDAV,
                            host = defaultUrl,
                            port = 0,
                            path = "",
                            username = ""
                        )
                        ConnectionStore.save(context, preset, "")
                        refreshTick++
                        onEdit(preset.id)
                    }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.es_tool_cloud), null, Modifier.size(34.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(providerName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = EsTextPrimary)
                                Text("$subtitle • Toque para configurar", fontSize = 12.sp, color = EsTextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }

    manage?.let { connection ->
        OverlayDialog(show = true, title = connection.name, onDismissRequest = { manage = null }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(
                    text = "Excluir",
                    onClick = {
                        manage = null
                        confirmDelete = connection
                    },
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    text = "Editar",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        manage = null
                        onEdit(connection.id)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
    confirmDelete?.let { connection ->
        OverlayDialog(
            show = true,
            title = "Excluir conexão",
            summary = "Remover \"${connection.name}\" e a senha salva? Os arquivos no servidor não são afetados.",
            onDismissRequest = { confirmDelete = null }
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = "Cancelar", onClick = { confirmDelete = null }, modifier = Modifier.weight(1f))
                TextButton(
                    text = "Excluir",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        ConnectionStore.delete(context, connection.id)
                        confirmDelete = null
                        refreshTick++
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Cadastro e edição de conexões SMB, FTP e WebDAV. */
@Composable
fun ConnectionEditScreen(connectionId: String?, cloud: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val existing = remember(connectionId) { connectionId?.let { ConnectionStore.get(context, it) } }
    val protocols = protocolsFor(cloud)
    var protocol by remember { mutableStateOf(existing?.protocol ?: protocols.first()) }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var host by remember { mutableStateOf(existing?.host.orEmpty()) }
    var port by remember { mutableStateOf(existing?.port?.toString().orEmpty()) }
    var path by remember { mutableStateOf(existing?.path.orEmpty()) }
    var username by remember { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    val isWebDav = protocol == RemoteProtocol.WEBDAV
    val parsedPort = if (isWebDav) 0 else port.toIntOrNull() ?: protocol.defaultPort
    val valid = host.isNotBlank() && parsedPort in 0..65535 && (protocol != RemoteProtocol.SMB || path.isNotBlank())

    fun build() = RemoteConnection(
        id = existing?.id ?: UUID.randomUUID().toString(),
        name = name.trim().ifEmpty { host.trim() },
        protocol = protocol,
        host = host.trim(),
        port = parsedPort,
        path = path.trim(),
        username = username.trim()
    )

    fun effectivePassword(): String =
        password.ifEmpty { existing?.let { ConnectionStore.password(context, it.id) }.orEmpty() }

    EsSubScreen(if (existing == null) "Nova conexão" else "Editar conexão", onBack) {
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (protocols.size > 1 && existing == null) {
                Card(
                    Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
                ) {
                    OverlayDropdownPreference(
                        title = "Tipo",
                        items = protocols.map { it.label },
                        selectedIndex = protocols.indexOf(protocol),
                        onSelectedIndexChange = { protocol = protocols[it] }
                    )
                }
            }
            NetworkField(name, "Nome (opcional)") { name = it }
            if (isWebDav) {
                NetworkField(host, "URL (https://servidor/pasta)", KeyboardType.Uri, autoCorrect = false) { host = it }
                if (host.trim().startsWith("http://", ignoreCase = true)) {
                    Text("Em http:// a senha trafega sem criptografia.", fontSize = 12.sp, color = EsTextSecondary)
                }
            } else {
                NetworkField(host, "Servidor (IP ou nome)", KeyboardType.Uri, autoCorrect = false) { host = it }
                NetworkField(port, "Porta (padrão ${protocol.defaultPort})", KeyboardType.Number) { new ->
                    port = new.filter(Char::isDigit).take(5)
                }
                NetworkField(
                    path,
                    if (protocol == RemoteProtocol.SMB) "Compartilhamento (ex.: publico/fotos)" else "Pasta inicial (opcional)",
                    autoCorrect = false
                ) { path = it }
            }
            NetworkField(
                username,
                if (protocol == RemoteProtocol.SMB) "Usuário (vazio = convidado)" else "Usuário (vazio = anônimo)",
                autoCorrect = false
            ) { username = it }
            TextField(
                value = password,
                onValueChange = { password = it },
                label = if (existing != null) "Senha (vazio = manter)" else "Senha",
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    enabled = valid && !testing,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val connection = build()
                        val secret = effectivePassword()
                        testing = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { openRemoteClient(connection, secret).use { it.list("/").size } }
                            }
                            testing = false
                            Toast.makeText(
                                context,
                                result.fold({ "Conectado: $it item(ns)" }, { describeError(it) }),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                ) { Text(if (testing) "Testando..." else "Testar") }
                Button(
                    enabled = valid,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        ConnectionStore.save(context, build(), password.takeIf { it.isNotEmpty() || existing == null })
                        onBack()
                    }
                ) { Text("Salvar") }
            }
        }
    }
}

@Composable
private fun NetworkField(
    value: String,
    label: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    autoCorrect: Boolean = true,
    onValueChange: (String) -> Unit
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            autoCorrectEnabled = autoCorrect,
            capitalization = if (autoCorrect) KeyboardCapitalization.Sentences else KeyboardCapitalization.None
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

/** Mantém um cliente aberto entre pastas e reconecta uma vez se o servidor o derrubou por inatividade. */
private class RemoteSession(private val connection: RemoteConnection, private val password: String) {
    private val mutex = Mutex()
    private var client: RemoteClient? = null

    suspend fun list(path: String): List<RemoteEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val reused = client != null
            try {
                current().list(path)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reset()
                if (!reused) throw e
                current().list(path)
            }
        }
    }

    private fun current(): RemoteClient = client ?: openRemoteClient(connection, password).also { client = it }

    private fun reset() {
        client?.close()
        client = null
    }

    /** Pode rodar em paralelo a um list: fechar o cliente é o que interrompe a espera. */
    fun close() {
        val open = client
        client = null
        Thread { open?.close() }.start()
    }
}

/** Navegação em uma conexão: toque em pasta entra, em arquivo baixa; "Enviar" faz upload para a pasta atual. */
@Composable
fun RemoteBrowserScreen(connectionId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val connection = remember(connectionId) { ConnectionStore.get(context, connectionId) }
    if (connection == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val password = remember(connectionId) { ConnectionStore.password(context, connectionId) }
    val session = remember(connection) { RemoteSession(connection, password) }
    DisposableEffect(session) { onDispose { session.close() } }

    var path by rememberSaveable { mutableStateOf("/") }
    var entries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    val askNotifications = rememberNotificationRequest()

    val transfers by TransferManager.transfers.collectAsState()
    val finishedUploads by remember(connectionId) {
        TransferManager.transfers.map { list ->
            list.count {
                it.connectionId == connectionId && it.direction == TransferDirection.UPLOAD && it.state == TransferState.DONE
            }
        }
    }.collectAsState(0)

    LaunchedEffect(path, reloadTick, finishedUploads) {
        loading = true
        error = null
        try {
            entries = session.list(path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            entries = emptyList()
            error = describeError(e)
        }
        loading = false
    }

    val goBack: () -> Unit = { if (path == "/") onBack() else path = parentRemotePath(path) }
    BackHandler(onBack = goBack)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        uris.forEach { uri -> enqueueUpload(context, connection, password, path, uri) }
        NetworkService.keepTransfersAlive(context)
    }

    EsSubScreen(
        connection.name, goBack,
        actions = {
            TextButton(
                text = "Enviar",
                onClick = {
                    askNotifications()
                    picker.launch(arrayOf("*/*"))
                }
            )
        }
    ) {
        Text(
            path, fontSize = 12.sp, color = EsTextSecondary, maxLines = 1, overflow = TextOverflow.StartEllipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val message = error
            when {
                loading && entries.isEmpty() -> CenterText("Carregando...")
                message != null -> Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(message, fontSize = 13.sp, color = EsTextSecondary)
                    Button(onClick = { reloadTick++ }) { Text("Tentar novamente") }
                }
                entries.isEmpty() -> CenterText("Pasta vazia")
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(entries, key = { it.path }) { entry ->
                        RemoteRow(entry) {
                            if (entry.isDirectory) {
                                path = entry.path
                            } else {
                                askNotifications()
                                startDownload(context, connection, password, entry)
                            }
                        }
                    }
                }
            }
        }
        TransferPanel(transfers)
    }
}

private fun startDownload(context: Context, connection: RemoteConnection, password: String, entry: RemoteEntry) {
    val appContext = context.applicationContext
    val target = MiuiXFilesPreferences.downloadDir(context)
    TransferManager.download(connection, password, entry, target) { saved ->
        StorageManager.invalidateCaches()
        MediaScannerConnection.scanFile(appContext, arrayOf(saved.absolutePath), null, null)
    }
    NetworkService.keepTransfersAlive(context)
    Toast.makeText(context, "Baixando para ${target.name}", Toast.LENGTH_SHORT).show()
}

private fun enqueueUpload(context: Context, connection: RemoteConnection, password: String, dir: String, uri: Uri) {
    val resolver = context.applicationContext.contentResolver
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "arquivo"
    var size = -1L
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
    }
    TransferManager.upload(connection, password, dir, name, size) {
        resolver.openInputStream(uri) ?: throw java.io.IOException("Não foi possível ler $name")
    }
}

@Composable
private fun BoxScope.CenterText(text: String) {
    Text(text, fontSize = 13.sp, color = EsTextSecondary, modifier = Modifier.align(Alignment.Center))
}

@Composable
private fun RemoteRow(entry: RemoteEntry, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painterResource(if (entry.isDirectory) R.drawable.format_folder else iconFor(FileItem(File(entry.name)))),
            null, Modifier.size(40.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, fontSize = 14.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val details = listOfNotNull(
                entry.lastModified.takeIf { it > 0 }?.let(::relativeTime),
                if (entry.isDirectory) "Pasta" else StorageManager.formatFileSize(entry.size)
            )
            Text(details.joinToString(" • "), fontSize = 11.sp, color = EsTextSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun TransferPanel(transfers: List<Transfer>) {
    if (transfers.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().heightIn(max = 220.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Transferências", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = EsTextPrimary, modifier = Modifier.weight(1f))
            if (transfers.any { !it.isActive }) TextButton(text = "Limpar", onClick = TransferManager::clearFinished)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(transfers.asReversed(), key = { it.id }) { TransferRow(it) }
        }
    }
}

@Composable
private fun TransferRow(transfer: Transfer) {
    val arrow = if (transfer.direction == TransferDirection.DOWNLOAD) "↓" else "↑"
    val status = when (transfer.state) {
        TransferState.QUEUED -> "Na fila"
        TransferState.RUNNING -> if (transfer.total > 0) {
            "${StorageManager.formatFileSize(transfer.done)} de ${StorageManager.formatFileSize(transfer.total)}"
        } else {
            StorageManager.formatFileSize(transfer.done)
        }
        TransferState.DONE -> "Concluído"
        TransferState.CANCELED -> "Cancelado"
        TransferState.FAILED -> transfer.error ?: "Falhou"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$arrow ${transfer.name}", fontSize = 12.5.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, fontSize = 11.sp, color = EsTextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (transfer.state == TransferState.RUNNING) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = transfer.progress, height = 4.dp)
            }
        }
        if (transfer.isActive) TextButton(text = "Cancelar", onClick = { TransferManager.cancel(transfer.id) })
    }
}

/** Servidor FTP: inicia e para o serviço; as opções valem a partir da próxima inicialização. */
@Composable
fun FtpServerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val status by NetworkService.ftpStatus.collectAsState()
    val askNotifications = rememberNotificationRequest()
    val running = status as? FtpServerStatus.Running
    BackHandler(onBack = onBack)

    fun canStart(): Boolean {
        val prefs = MiuiXFilesPreferences.prefs(context)
        val hasAccount = !prefs.getString(MiuiXFilesPreferences.KEY_FTP_USERNAME, null).isNullOrEmpty() &&
            ConnectionStore.ftpServerPassword(context).isNotEmpty()
        return hasAccount || prefs.getBoolean(MiuiXFilesPreferences.KEY_FTP_ANONYMOUS, false)
    }

    EsSubScreen("Servidor FTP", onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            NetworkCard {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Image(painterResource(R.drawable.es_tool_network), null, Modifier.size(56.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (running != null) "Servidor ativo" else "Servidor desligado",
                        fontSize = 16.sp, fontWeight = FontWeight.Bold, color = EsTextPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (val s = status) {
                            is FtpServerStatus.Running -> s.address
                            is FtpServerStatus.Failed -> s.message
                            FtpServerStatus.Stopped -> "Acesse os arquivos do celular com um cliente FTP na mesma rede."
                        },
                        fontSize = 13.sp, color = MiuixTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            when {
                                running != null -> NetworkService.stopFtp(context)
                                canStart() -> {
                                    askNotifications()
                                    NetworkService.startFtp(context)
                                }
                                else -> Toast.makeText(context, "Defina uma conta ou ative o acesso anônimo", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { Text(if (running != null) "Parar Servidor" else "Iniciar Servidor") }
                }
            }
            if (running != null) {
                Text("Alterações valem ao reiniciar o servidor.", fontSize = 12.sp, color = EsTextSecondary)
            }
            FtpServerOptions()
        }
    }
}
