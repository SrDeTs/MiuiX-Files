package miuix.files.ui.screens

import android.content.SharedPreferences
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import miuix.files.R
import miuix.files.core.net.ConnectionStore
import miuix.files.core.storage.FileOperations
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.EsCardColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import miuix.files.ui.components.clearThumbnailCache
import miuix.files.ui.theme.MiuiXFilesPreferences
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File

private enum class SettingsPage(val title: String) {
    ROOT("Configurações"),
    DISPLAY("Exibição"),
    CLEANUP("Limpeza"),
    FOLDERS("Pastas"),
    HOME_LAYOUT("Página Inicial"),
    DRAWER("Barra Lateral"),
    TOOLBAR("Barra de Ferramentas"),
    PASSWORD("Senha"),
    BACKUP("Backup"),
    APPS("APP"),
    PC_SERVER("Ver no PC"),
    FTP_SERVER("Servidor FTP"),
    WINDOWS("Janelas"),
    RECYCLE("Reciclagem"),
    ABOUT("Sobre")
}

private val LocalPrefs = staticCompositionLocalOf<SharedPreferences> { error("prefs ausente") }

private val THEME_NAMES = listOf("ES Dark (Padrão)", "MIUIX Escuro", "MIUIX Claro", "Monet Escuro", "Monet Claro", "Automático (Sistema)")
private val VIEW_MODE_NAMES = listOf(
    "Ícone Grande", "Ícone Médio", "Ícone Pequeno",
    "Lista Grande", "Lista Média", "Lista Pequena",
    "Detalhes Grandes", "Detalhes Médios", "Detalhes Pequenos"
)
private val SORT_NAMES = listOf("Nome (A → Z)", "Nome (Z → A)", "Data (Recente)", "Tamanho (Maior)", "Tipo (A → Z)", "Data (Antiga)", "Tamanho (Menor)", "Tipo (Z → A)")
private val DEFAULT_WINDOW_NAMES = listOf("Página Inicial", "Local") +
    MiuiXFilesPreferences.DEFAULT_WINDOW_CATEGORIES.map { it.label }

@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember(context) { MiuiXFilesPreferences.prefs(context) }
    var page by remember { mutableStateOf(SettingsPage.ROOT) }
    val rootListState = rememberLazyListState()

    val goBack: () -> Unit = { if (page == SettingsPage.ROOT) onNavigateBack() else page = SettingsPage.ROOT }
    BackHandler(onBack = goBack)

    CompositionLocalProvider(LocalPrefs provides prefs) {
        EsSubScreen(page.title, goBack, modifier) {
            key(page) {
                val listState = if (page == SettingsPage.ROOT) rootListState else rememberLazyListState()
                LazyColumn(
                    modifier = Modifier.fillMaxSize().overScrollVertical(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (page) {
                        SettingsPage.ROOT -> item { RootPage(onOpen = { page = it }) }
                        SettingsPage.DISPLAY -> item { DisplayPage() }
                        SettingsPage.CLEANUP -> item { CleanupPage() }
                        SettingsPage.FOLDERS -> item { FoldersPage() }
                        SettingsPage.HOME_LAYOUT -> item { HomeLayoutPage() }
                        SettingsPage.DRAWER -> item { DrawerPage() }
                        SettingsPage.TOOLBAR -> item { ToolbarPage() }
                        SettingsPage.PASSWORD -> item { PasswordPage() }
                        SettingsPage.BACKUP -> item { BackupPage() }
                        SettingsPage.APPS -> item { AppsPage() }
                        SettingsPage.PC_SERVER -> item { PcServerPage() }
                        SettingsPage.FTP_SERVER -> item { FtpServerPage() }
                        SettingsPage.WINDOWS -> item { WindowsPage() }
                        SettingsPage.RECYCLE -> item { RecyclePage() }
                        SettingsPage.ABOUT -> item { AboutPage() }
                    }
                }
            }
        }
    }
}

// ---------- Páginas ----------

@Composable
private fun RootPage(onOpen: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    var showReset by remember { mutableStateOf(false) }

    @Composable
    fun Link(page: SettingsPage, summary: String) =
        ArrowPreference(title = page.title, summary = summary, onClick = { onOpen(page) })

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsGroup("Configurações gerais") {
            Link(SettingsPage.DISPLAY, "Tema, ordenação, ocultos e miniaturas")
            Link(SettingsPage.CLEANUP, "Cache e histórico")
            Link(SettingsPage.FOLDERS, "Diretório inicial e downloads")
        }
        SettingsGroup("Gestão de layout") {
            Link(SettingsPage.HOME_LAYOUT, "Blocos exibidos na tela inicial")
            Link(SettingsPage.DRAWER, "Seções do menu lateral")
            Link(SettingsPage.TOOLBAR, "Botões e nomes da barra inferior")
        }
        SettingsGroup("Segurança") {
            Link(SettingsPage.PASSWORD, "Proteger o app e o acesso pela rede")
            Link(SettingsPage.BACKUP, "Salvar e restaurar configurações")
        }
        SettingsGroup("Ferramentas") {
            Link(SettingsPage.APPS, "Backup de APKs e desinstalação")
            Link(SettingsPage.PC_SERVER, "Porta e pasta compartilhada")
            Link(SettingsPage.FTP_SERVER, "Porta, pasta raiz e conta")
            Link(SettingsPage.WINDOWS, "Janela aberta ao iniciar")
            Link(SettingsPage.RECYCLE, "Exclusão e esvaziamento")
        }
        SettingsGroup("Sistema") {
            Link(SettingsPage.ABOUT, "Versão do aplicativo")
            ArrowPreference(
                title = "Restaurar padrões",
                summary = "Mantém favoritos, histórico e senha",
                onClick = { showReset = true }
            )
        }
    }

    if (showReset) {
        ConfirmDialog(
            title = "Restaurar padrões",
            summary = "Redefinir todas as configurações? Favoritos, histórico e senha serão mantidos.",
            confirmText = "Redefinir",
            onConfirm = {
                MiuiXFilesPreferences.resetToDefaults(context)
                StorageManager.invalidateCaches()
                Toast.makeText(context, "Configurações restauradas", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showReset = false }
        )
    }
}

@Composable
private fun DisplayPage() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsGroup("Aparência") {
            IntDropdown(MiuiXFilesPreferences.KEY_THEME_MODE, "Tema do aplicativo", THEME_NAMES)
            IntDropdown(
                MiuiXFilesPreferences.KEY_VIEW_MODE, "Visualização padrão", VIEW_MODE_NAMES,
                default = MiuiXFilesPreferences.viewMode(LocalContext.current)
            )
        }
        SettingsGroup("Arquivos") {
            IntDropdown(
                MiuiXFilesPreferences.KEY_SORT_OPTION, "Ordenação padrão", SORT_NAMES,
                onChanged = { StorageManager.invalidateCaches() }
            )
            BoolPref(
                MiuiXFilesPreferences.KEY_SHOW_HIDDEN, false, "Mostrar arquivos ocultos",
                "Exibir itens cujo nome começa por ponto"
            ) { StorageManager.invalidateCaches() }
            BoolPref(MiuiXFilesPreferences.KEY_FOLDERS_FIRST, true, "Listar pastas primeiro", "Agrupar pastas antes dos arquivos")
            BoolPref(MiuiXFilesPreferences.KEY_PIN_MEDIA_FOLDERS, true, "Fixar DCIM e Download", "Priorizar no armazenamento interno")
        }
        SettingsGroup("Miniaturas") {
            BoolPref(MiuiXFilesPreferences.KEY_SHOW_THUMBNAILS, true, "Miniaturas", "Prévias de fotos, vídeos e APKs")
            BoolPref(
                MiuiXFilesPreferences.KEY_SHOW_FOLDER_APP_ICONS, true, "Ícone do app na pasta",
                "Mostrar o aplicativo dono da pasta"
            ) { clearThumbnailCache() }
        }
        SettingsGroup("Histórico") {
            BoolPref(MiuiXFilesPreferences.KEY_HISTORY_DIRS_ONLY, false, "Exibir apenas pastas", "Não listar arquivos no histórico")
        }
        SettingsGroup("Outros") {
            BoolPref(MiuiXFilesPreferences.KEY_SHOW_DISK_USAGE, true, "Mostrar uso do disco", "Percentual na barra de caminho")
            BoolPref(MiuiXFilesPreferences.KEY_SHOW_CLIPBOARD_TAB, true, "Botão da área de transferência", "Aba lateral quando houver itens copiados")
        }
    }
}

@Composable
private fun CleanupPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showClearHistory by remember { mutableStateOf(false) }

    SettingsGroup("Limpeza") {
        BoolPref(MiuiXFilesPreferences.KEY_CLEAR_HISTORY_ON_EXIT, false, "Limpar histórico ao sair")
        BoolPref(MiuiXFilesPreferences.KEY_CLEAR_CACHE_ON_EXIT, false, "Limpar cache ao sair")
        ArrowPreference(
            title = "Limpar cache",
            summary = "Miniaturas e índices de pastas",
            onClick = {
                scope.launch {
                    val evicted = clearThumbnailCache()
                    StorageManager.invalidateCaches()
                    withContext(Dispatchers.IO) { context.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
                    Toast.makeText(context, "Cache limpo ($evicted miniaturas)", Toast.LENGTH_SHORT).show()
                }
            }
        )
        ArrowPreference(title = "Limpar histórico", onClick = { showClearHistory = true })
    }

    if (showClearHistory) {
        ConfirmDialog(
            title = "Limpar histórico",
            summary = "Remover todos os itens do histórico?",
            confirmText = "Limpar",
            onConfirm = { MiuiXFilesPreferences.clearHistory(context) },
            onDismiss = { showClearHistory = false }
        )
    }
}

@Composable
private fun FoldersPage() {
    val context = LocalContext.current
    SettingsGroup("Pastas") {
        DirPref(
            MiuiXFilesPreferences.KEY_DEFAULT_HOME_DIR, "Diretório inicial",
            MiuiXFilesPreferences.defaultHomeDir(context)
        )
        DirPref(
            MiuiXFilesPreferences.KEY_DOWNLOAD_DIR, "Pasta de downloads",
            MiuiXFilesPreferences.downloadDir(context)
        ) { StorageManager.invalidateCaches() }
    }
}

@Composable
private fun HomeLayoutPage() {
    SettingsGroup("Blocos da Página Inicial") {
        BoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_CATEGORIES, true, "Categorias")
        BoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_STORAGE, true, "Armazenamento")
        BoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_ANALYZER, true, "Analisador de espaço")
        BoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_TOOLS, true, "Ferramentas")
        BoolPref(MiuiXFilesPreferences.KEY_HOME_SHOW_RECENTS_CARD, true, "Arquivado recentemente")
    }
}

@Composable
private fun DrawerPage() {
    SettingsGroup("Seções") {
        BoolPref(MiuiXFilesPreferences.KEY_DRAWER_SHOW_LOCAL, false, "Local", "Página Inicial e armazenamento")
        BoolPref(MiuiXFilesPreferences.KEY_ROOT_EXPLORER, false, "Dispositivo ( / )", "Acesso à raiz na seção Local")
        BoolPref(MiuiXFilesPreferences.KEY_DRAWER_SHOW_LIBRARY, false, "Biblioteca", "Fotografias, Música, Filmes e outros")
        BoolPref(MiuiXFilesPreferences.KEY_DRAWER_SHOW_TOOLS, false, "Ferramentas", "Cleaner, Analisador, Rede e outros")
    }
}

@Composable
private fun ToolbarPage() {
    SettingsGroup("Barra de ferramentas") {
        BoolPref(MiuiXFilesPreferences.KEY_TOOLBAR_SHOW_NAME, true, "Mostrar nomes", "Texto abaixo dos ícones")
        BoolPref(MiuiXFilesPreferences.KEY_SHOW_WINDOWS_BUTTON, true, "Botão Janelas", "Na barra da Página Inicial")
    }
}

@Composable
private fun PasswordPage() {
    val context = LocalContext.current
    val prefs = LocalPrefs.current
    var hasPassword by remember { mutableStateOf(MiuiXFilesPreferences.hasPassword(context)) }
    var startLock by remember { mutableStateOf(prefs.getBoolean(MiuiXFilesPreferences.KEY_START_LOCK, false)) }
    var netLock by remember { mutableStateOf(prefs.getBoolean(MiuiXFilesPreferences.KEY_NET_LOCK, false)) }
    var pendingKey by remember { mutableStateOf<String?>(null) }
    var showChange by remember { mutableStateOf(false) }
    var showRemove by remember { mutableStateOf(false) }

    fun setLock(key: String, enabled: Boolean) {
        prefs.edit().putBoolean(key, enabled).apply()
        if (key == MiuiXFilesPreferences.KEY_START_LOCK) startLock = enabled else netLock = enabled
    }

    fun toggle(key: String, enabled: Boolean) {
        if (enabled && !hasPassword) {
            pendingKey = key
            showChange = true
        } else {
            setLock(key, enabled)
        }
    }

    SettingsGroup("Proteção") {
        SwitchPreference(
            title = "Proteção ao iniciar",
            summary = "Pedir senha ao abrir o aplicativo",
            checked = startLock,
            onCheckedChange = { toggle(MiuiXFilesPreferences.KEY_START_LOCK, it) }
        )
        SwitchPreference(
            title = "Proteção de rede",
            summary = "Pedir senha no navegador do Ver no PC",
            checked = netLock,
            onCheckedChange = { toggle(MiuiXFilesPreferences.KEY_NET_LOCK, it) }
        )
        ArrowPreference(
            title = if (hasPassword) "Alterar senha" else "Definir senha",
            onClick = { pendingKey = null; showChange = true }
        )
        if (hasPassword) {
            ArrowPreference(title = "Remover senha", summary = "Desativa todas as proteções", onClick = { showRemove = true })
        }
    }

    if (showChange) {
        ChangePasswordDialog(
            requireCurrent = hasPassword,
            onSaved = {
                hasPassword = true
                pendingKey?.let { setLock(it, true) }
                pendingKey = null
                showChange = false
            },
            onDismiss = { pendingKey = null; showChange = false }
        )
    }
    if (showRemove) {
        RemovePasswordDialog(
            onRemoved = {
                MiuiXFilesPreferences.clearPassword(context)
                hasPassword = false
                startLock = false
                netLock = false
                showRemove = false
            },
            onDismiss = { showRemove = false }
        )
    }
}

@Composable
private fun BackupPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backupFile = remember {
        File(Environment.getExternalStorageDirectory(), "backups/miuixfiles_settings.json")
    }
    var showRestore by remember { mutableStateOf(false) }

    SettingsGroup("Configurações") {
        ArrowPreference(
            title = "Fazer backup",
            summary = backupFile.absolutePath,
            onClick = {
                scope.launch {
                    val result = withContext(Dispatchers.IO) { MiuiXFilesPreferences.exportSettings(context, backupFile) }
                    Toast.makeText(context, if (result.isSuccess) "Backup salvo" else "Falha ao salvar backup", Toast.LENGTH_SHORT).show()
                }
            }
        )
        ArrowPreference(
            title = "Restaurar",
            summary = "Substitui as configurações atuais",
            onClick = {
                if (backupFile.isFile) showRestore = true
                else Toast.makeText(context, "Nenhum backup encontrado", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showRestore) {
        ConfirmDialog(
            title = "Restaurar",
            summary = "Substituir as configurações atuais pelo backup? A senha não é alterada.",
            confirmText = "Restaurar",
            onConfirm = {
                scope.launch {
                    val result = withContext(Dispatchers.IO) { MiuiXFilesPreferences.importSettings(context, backupFile) }
                    StorageManager.invalidateCaches()
                    Toast.makeText(context, if (result.isSuccess) "Configurações restauradas" else "Backup inválido", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showRestore = false }
        )
    }
}

@Composable
private fun AppsPage() {
    val prefs = LocalPrefs.current
    val backupDir = remember {
        val saved = prefs.getString(MiuiXFilesPreferences.KEY_BACKUP_DIR, "backups/apps") ?: "backups/apps"
        if (saved.startsWith("/")) File(saved) else File(Environment.getExternalStorageDirectory(), saved)
    }
    SettingsGroup("APP") {
        BoolPref(MiuiXFilesPreferences.KEY_AUTO_APP_BACKUP, false, "Backup antes de desinstalar", "Salvar o APK automaticamente")
        DirPref(MiuiXFilesPreferences.KEY_BACKUP_DIR, "Pasta do backup", backupDir)
    }
}

@Composable
private fun PcServerPage() {
    val context = LocalContext.current
    SettingsGroup("Ver no PC") {
        PortPref(MiuiXFilesPreferences.KEY_PC_PORT, MiuiXFilesPreferences.DEFAULT_PC_PORT)
        DirPref(MiuiXFilesPreferences.KEY_PC_ROOT_DIR, "Pasta compartilhada", MiuiXFilesPreferences.pcServerRoot(context))
    }
}

/** Opções do servidor FTP, também exibidas na própria tela do servidor. */
@Composable
fun FtpServerOptions() {
    val context = LocalContext.current
    CompositionLocalProvider(LocalPrefs provides remember(context) { MiuiXFilesPreferences.prefs(context) }) {
        FtpServerPage()
    }
}

@Composable
private fun FtpServerPage() {
    val context = LocalContext.current
    val prefs = LocalPrefs.current
    var username by remember { mutableStateOf(prefs.getString(MiuiXFilesPreferences.KEY_FTP_USERNAME, null).orEmpty()) }
    var hasPassword by remember { mutableStateOf(ConnectionStore.ftpServerPassword(context).isNotEmpty()) }
    var editingAccount by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsGroup("Servidor") {
            PortPref(MiuiXFilesPreferences.KEY_FTP_PORT, MiuiXFilesPreferences.DEFAULT_FTP_PORT)
            DirPref(MiuiXFilesPreferences.KEY_FTP_ROOT_DIR, "Pasta raiz", MiuiXFilesPreferences.ftpServerRoot(context))
            BoolPref(
                MiuiXFilesPreferences.KEY_FTP_CLOSE_ON_EXIT, true, "Fechar ao sair",
                "Parar o servidor ao fechar o aplicativo"
            )
        }
        SettingsGroup("Acesso") {
            ArrowPreference(
                title = "Conta",
                summary = if (username.isNotEmpty() && hasPassword) "$username • leitura e escrita" else "Não definida",
                onClick = { editingAccount = true }
            )
            BoolPref(
                MiuiXFilesPreferences.KEY_FTP_ANONYMOUS, false, "Acesso anônimo",
                "Qualquer pessoa na rede lê os arquivos, sem senha"
            )
        }
    }

    if (editingAccount) {
        var newUsername by remember { mutableStateOf(username) }
        var newPassword by remember { mutableStateOf("") }
        OverlayDialog(
            show = true,
            title = "Conta",
            summary = if (hasPassword) "Deixe a senha vazia para mantê-la" else "Usada para entrar no servidor FTP",
            onDismissRequest = { editingAccount = false }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    value = newUsername,
                    onValueChange = { newUsername = it.trim() },
                    label = "Usuário",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PasswordField(newPassword, "Senha") { newPassword = it }
            }
            Spacer(Modifier.height(20.dp))
            DialogButtons(
                confirmText = "Salvar",
                confirmEnabled = newUsername.isNotEmpty() && (hasPassword || newPassword.isNotEmpty()),
                onConfirm = {
                    prefs.edit().putString(MiuiXFilesPreferences.KEY_FTP_USERNAME, newUsername).apply()
                    if (newPassword.isNotEmpty()) ConnectionStore.setFtpServerPassword(context, newPassword)
                    username = newUsername
                    hasPassword = true
                    editingAccount = false
                },
                onDismiss = { editingAccount = false }
            )
        }
    }
}

@Composable
private fun WindowsPage() {
    SettingsGroup("Janelas") {
        IntDropdown(MiuiXFilesPreferences.KEY_DEFAULT_WINDOW, "Janela padrão", DEFAULT_WINDOW_NAMES, "Aberta ao iniciar o aplicativo")
    }
}

@Composable
private fun RecyclePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var count by remember { mutableIntStateOf(0) }
    var bytes by remember { mutableLongStateOf(0L) }
    var showEmpty by remember { mutableStateOf(false) }

    suspend fun refresh() {
        val (c, b) = withContext(Dispatchers.IO) {
            val files = FileOperations.recycleDir.listFiles().orEmpty().filter { it.name != ".index" }
            files.size to files.sumOf { f -> f.walkTopDown().filter(File::isFile).sumOf(File::length) }
        }
        count = c
        bytes = b
    }
    LaunchedEffect(Unit) { refresh() }

    SettingsGroup("Reciclagem") {
        BoolPref(MiuiXFilesPreferences.KEY_USE_RECYCLE_BIN, true, "Ativar a Reciclagem", "Mover itens excluídos para poder restaurá-los")
        BoolPref(MiuiXFilesPreferences.KEY_CONFIRM_BEFORE_DELETE, true, "Confirmar antes de excluir", "Exclusão definitiva na Reciclagem sempre pede confirmação")
        ArrowPreference(
            title = "Esvaziar Reciclagem",
            summary = if (count > 0) "$count item(ns) • ${StorageManager.formatFileSize(bytes)}" else "Vazia",
            onClick = {
                if (count > 0) showEmpty = true
                else Toast.makeText(context, "A Reciclagem já está vazia", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showEmpty) {
        ConfirmDialog(
            title = "Esvaziar Reciclagem",
            summary = "Excluir permanentemente $count item(ns) (${StorageManager.formatFileSize(bytes)})?",
            confirmText = "Esvaziar",
            onConfirm = {
                scope.launch {
                    FileOperations.emptyRecycle()
                    refresh()
                    Toast.makeText(context, "Reciclagem esvaziada", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showEmpty = false }
        )
    }
}

@Composable
private fun AboutPage() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_app_logo), null, Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("MiuiX Files", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = EsTextPrimary)
                    Text("Versão $version", fontSize = 12.5.sp, color = MiuixTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Gerenciador de arquivos em Jetpack Compose e compose-miuix-ui, inspirado no ES File Explorer.",
                fontSize = 12.5.sp,
                color = EsTextSecondary
            )
        }
    }
}

// ---------- Blocos reutilizáveis ----------

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        SmallTitle(text = title, insideMargin = PaddingValues(horizontal = 4.dp, vertical = 6.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            colors = CardDefaults.defaultColors(color = EsCardColor, contentColor = EsTextPrimary)
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun BoolPref(
    key: String,
    default: Boolean,
    title: String,
    summary: String? = null,
    onChanged: (Boolean) -> Unit = {}
) {
    val prefs = LocalPrefs.current
    var checked by remember(key) { mutableStateOf(prefs.getBoolean(key, default)) }
    SwitchPreference(
        title = title,
        summary = summary,
        checked = checked,
        onCheckedChange = {
            checked = it
            prefs.edit().putBoolean(key, it).apply()
            onChanged(it)
        }
    )
}

@Composable
private fun IntDropdown(
    key: String,
    title: String,
    items: List<String>,
    summary: String? = null,
    default: Int = 0,
    onChanged: () -> Unit = {}
) {
    val prefs = LocalPrefs.current
    var selected by remember(key) { mutableIntStateOf(prefs.getInt(key, default).coerceIn(0, items.lastIndex)) }
    OverlayDropdownPreference(
        title = title,
        summary = summary,
        items = items,
        selectedIndex = selected,
        onSelectedIndexChange = {
            selected = it
            prefs.edit().putInt(key, it).apply()
            onChanged()
        }
    )
}

@Composable
private fun DirPref(key: String, title: String, current: File, onChanged: () -> Unit = {}) {
    val prefs = LocalPrefs.current
    var dir by remember(key) { mutableStateOf(current) }
    var picking by remember { mutableStateOf(false) }
    ArrowPreference(title = title, summary = dir.absolutePath, onClick = { picking = true })
    if (picking) {
        DirPickerDialog(
            title = title,
            initial = dir,
            onPick = {
                dir = it
                prefs.edit().putString(key, it.absolutePath).apply()
                onChanged()
                picking = false
            },
            onDismiss = { picking = false }
        )
    }
}

@Composable
private fun PortPref(key: String, default: Int) {
    val prefs = LocalPrefs.current
    var port by remember(key) { mutableIntStateOf(prefs.getInt(key, default)) }
    var editing by remember { mutableStateOf<String?>(null) }

    ArrowPreference(title = "Porta", summary = "$port", onClick = { editing = "$port" })

    editing?.let { value ->
        val parsed = value.toIntOrNull()
        val valid = parsed != null && parsed in 1025..65534
        OverlayDialog(show = true, title = "Porta", summary = "Entre 1025 e 65534", onDismissRequest = { editing = null }) {
            TextField(
                value = value,
                onValueChange = { new -> editing = new.filter(Char::isDigit).take(5) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(20.dp))
            DialogButtons(
                confirmText = "Salvar",
                confirmEnabled = valid,
                onConfirm = {
                    if (parsed != null) {
                        port = parsed
                        prefs.edit().putInt(key, parsed).apply()
                    }
                    editing = null
                },
                onDismiss = { editing = null }
            )
        }
    }
}

@Composable
private fun DialogButtons(
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    danger: Boolean = false
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(text = "Cancelar", onClick = onDismiss, modifier = Modifier.weight(1f))
        TextButton(
            text = confirmText,
            enabled = confirmEnabled,
            colors = if (danger) {
                ButtonDefaults.textButtonColorsPrimary(color = Color(0xFFE53935), textColor = Color.White)
            } else {
                ButtonDefaults.textButtonColorsPrimary()
            },
            onClick = onConfirm,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    summary: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    OverlayDialog(show = true, title = title, summary = summary, onDismissRequest = onDismiss) {
        Spacer(Modifier.height(8.dp))
        DialogButtons(
            confirmText = confirmText,
            danger = true,
            onConfirm = {
                onDismiss()
                onConfirm()
            },
            onDismiss = onDismiss
        )
    }
}

/** Seletor de pasta navegável, como o DirChoosePreference do original. */
@Composable
fun DirPickerDialog(title: String, initial: File, onPick: (File) -> Unit, onDismiss: () -> Unit) {
    var dir by remember {
        mutableStateOf(initial.takeIf { it.isDirectory } ?: Environment.getExternalStorageDirectory())
    }
    val subDirs = remember(dir) {
        dir.listFiles().orEmpty()
            .filter { it.isDirectory && !it.isHidden }
            .sortedBy { it.name.lowercase() }
    }
    val parent = dir.parentFile?.takeIf { it.canRead() }

    OverlayDialog(show = true, title = title, summary = dir.absolutePath, onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
            if (parent != null) item { DirRow("..") { dir = parent } }
            items(subDirs, key = { it.absolutePath }) { sub -> DirRow(sub.name) { dir = sub } }
        }
        Spacer(Modifier.height(16.dp))
        DialogButtons(confirmText = "Selecionar", onConfirm = { onPick(dir) }, onDismiss = onDismiss)
    }
}

@Composable
private fun DirRow(name: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(painterResource(R.drawable.format_folder), null, Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text(name, fontSize = 14.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PasswordField(value: String, label: String, onValueChange: (String) -> Unit) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ChangePasswordDialog(requireCurrent: Boolean, onSaved: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }

    OverlayDialog(
        show = true,
        title = if (requireCurrent) "Alterar senha" else "Definir senha",
        summary = "Sem a senha, só é possível entrar limpando os dados do app",
        onDismissRequest = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (requireCurrent) PasswordField(current, "Senha atual") { current = it }
            PasswordField(new, "Nova senha") { new = it }
            PasswordField(repeat, "Repetir nova senha") { repeat = it }
        }
        Spacer(Modifier.height(20.dp))
        DialogButtons(
            confirmText = "Salvar",
            confirmEnabled = new.isNotEmpty() && new == repeat,
            onConfirm = {
                if (requireCurrent && !MiuiXFilesPreferences.checkPassword(context, current)) {
                    Toast.makeText(context, "Senha atual incorreta", Toast.LENGTH_SHORT).show()
                } else {
                    MiuiXFilesPreferences.setPassword(context, new)
                    Toast.makeText(context, "Senha salva", Toast.LENGTH_SHORT).show()
                    onSaved()
                }
            },
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun RemovePasswordDialog(onRemoved: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var current by remember { mutableStateOf("") }
    OverlayDialog(show = true, title = "Remover senha", summary = "Todas as proteções serão desativadas", onDismissRequest = onDismiss) {
        PasswordField(current, "Senha atual") { current = it }
        Spacer(Modifier.height(20.dp))
        DialogButtons(
            confirmText = "Remover",
            danger = true,
            confirmEnabled = current.isNotEmpty(),
            onConfirm = {
                if (MiuiXFilesPreferences.checkPassword(context, current)) onRemoved()
                else Toast.makeText(context, "Senha incorreta", Toast.LENGTH_SHORT).show()
            },
            onDismiss = onDismiss
        )
    }
}

/** Tela de bloqueio exibida ao iniciar quando a proteção está ativa. */
@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(painterResource(R.drawable.ic_app_logo), null, Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("Digite a senha", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = EsTextPrimary)
        Spacer(Modifier.height(20.dp))
        PasswordField(password, "Senha") { password = it }
        Spacer(Modifier.height(16.dp))
        TextButton(
            text = "Entrar",
            enabled = password.isNotEmpty(),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            onClick = {
                if (MiuiXFilesPreferences.checkPassword(context, password)) {
                    onUnlocked()
                } else {
                    password = ""
                    Toast.makeText(context, "Senha incorreta", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
