package miuix.files.ui.theme

import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Environment
import android.util.Base64
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import miuix.files.core.model.FileCategory
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.theme.darkColorScheme
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object MiuiXFilesPreferences {
    const val PREFS_NAME = "miuix_files_prefs"
    /**
     * Theme modes:
     * 0: ES Dark (Clássico - Padrão)
     * 1: MIUIX Escuro (HyperOS Dark)
     * 2: MIUIX Claro (HyperOS Light)
     * 3: Monet Escuro (Cores do Android / Papel de Parede)
     * 4: Monet Claro (Cores do Android / Papel de Parede)
     * 5: Seguir Sistema (Automático Claro / Escuro)
     */
    const val KEY_THEME_MODE = "theme_mode"
    const val KEY_SHOW_HIDDEN = "show_hidden_files"
    const val KEY_SORT_OPTION = "sort_option" // 0: Nome (A-Z), 1: Nome (Z-A), 2: Data (Recente), 3: Tamanho (Maior), 4: Tipo
    const val KEY_DEFAULT_VIEW_MODE = "default_view_mode" // Legado: 0: Grade (4), 1: Grade (5), 2: Lista Detalhada
    const val KEY_VIEW_MODE = "view_mode" // 0-2: Ícone G/M/P, 3-5: Lista G/M/P, 6-8: Detalhes G/M/P
    const val KEY_FOLDERS_FIRST = "folders_first"
    const val KEY_PIN_MEDIA_FOLDERS = "pin_media_folders"
    const val KEY_SHOW_THUMBNAILS = "show_thumbnails"
    const val KEY_SHOW_FOLDER_APP_ICONS = "show_folder_app_icons"
    const val KEY_SHOW_RECENTS_HOME = "show_recents_home"
    const val KEY_USE_RECYCLE_BIN = "use_recycle_bin"
    const val KEY_CONFIRM_BEFORE_DELETE = "confirm_before_delete"
    const val KEY_BACKUP_DIR = "apk_backup_dir"
    const val KEY_DEFAULT_HOME_DIR = "default_home_dir"
    const val KEY_ROOT_EXPLORER = "root_explorer_enabled"
    const val KEY_FAVORITES = "favorite_paths"
    const val KEY_DRAWER_SHOW_LOCAL = "drawer_show_local"
    const val KEY_DRAWER_SHOW_LIBRARY = "drawer_show_library"
    const val KEY_DRAWER_SHOW_TOOLS = "drawer_show_tools"

    // Barra de ferramentas
    const val KEY_TOOLBAR_SHOW_NAME = "toolbar_show_name"
    const val KEY_SHOW_WINDOWS_BUTTON = "show_windows_button"

    // Exibição
    const val KEY_SHOW_CLIPBOARD_TAB = "show_clipboard_tab"
    const val KEY_SHOW_DISK_USAGE = "show_disk_usage"
    const val KEY_HISTORY_DIRS_ONLY = "history_dirs_only"

    // Layout da Página Inicial
    const val KEY_HOME_SHOW_CATEGORIES = "home_show_categories"
    const val KEY_HOME_SHOW_STORAGE = "home_show_storage"
    const val KEY_HOME_SHOW_ANALYZER = "home_show_analyzer"
    const val KEY_HOME_SHOW_TOOLS = "home_show_tools"
    const val KEY_HOME_SHOW_RECENTS_CARD = "home_show_recents_card"

    // Limpeza
    const val KEY_CLEAR_HISTORY_ON_EXIT = "clear_history_on_exit"
    const val KEY_CLEAR_CACHE_ON_EXIT = "clear_cache_on_exit"

    // Pastas, APPs, janelas e Ver no PC
    const val KEY_DOWNLOAD_DIR = "download_dir"
    const val KEY_AUTO_APP_BACKUP = "auto_app_backup"
    const val KEY_DEFAULT_WINDOW = "default_window" // 0: Página Inicial, 1: Local, 2+: DEFAULT_WINDOW_CATEGORIES
    const val KEY_PC_PORT = "pc_server_port"
    const val KEY_PC_ROOT_DIR = "pc_server_root_dir"
    const val DEFAULT_PC_PORT = 8080

    // Servidor FTP (a senha fica cifrada em ConnectionStore)
    const val KEY_FTP_PORT = "ftp_server_port"
    const val KEY_FTP_ROOT_DIR = "ftp_server_root_dir"
    const val KEY_FTP_CLOSE_ON_EXIT = "ftp_server_close_on_exit"
    const val KEY_FTP_USERNAME = "ftp_server_username"
    const val KEY_FTP_ANONYMOUS = "ftp_server_anonymous"
    const val DEFAULT_FTP_PORT = 3721

    // Senha
    const val KEY_START_LOCK = "start_lock_enabled"
    const val KEY_NET_LOCK = "net_lock_enabled"
    private const val KEY_PASSWORD_HASH = "password_hash"
    private const val KEY_PASSWORD_SALT = "password_salt"

    // Histórico de abertos
    private const val KEY_HISTORY = "history_paths"
    private const val HISTORY_LIMIT = 200

    // Lista de Ocultos (HideList)
    const val KEY_HIDE_LIST = "hide_list_paths"
    @Volatile
    var cachedHideList: Set<String> = emptySet()
        private set

    fun initHideListCache(context: Context) {
        cachedHideList = prefs(context).getStringSet(KEY_HIDE_LIST, emptySet()).orEmpty().toSet()
    }

    fun getHideList(context: Context): Set<String> {
        val set = prefs(context).getStringSet(KEY_HIDE_LIST, emptySet()).orEmpty().toSet()
        cachedHideList = set
        return set
    }

    fun addToHideList(context: Context, paths: Collection<String>) {
        val updated = getHideList(context).toMutableSet().apply { addAll(paths) }
        prefs(context).edit().putStringSet(KEY_HIDE_LIST, updated).apply()
        cachedHideList = updated
    }

    fun removeFromHideList(context: Context, path: String) {
        val updated = getHideList(context).toMutableSet().apply { remove(path) }
        prefs(context).edit().putStringSet(KEY_HIDE_LIST, updated).apply()
        cachedHideList = updated
    }

    fun clearHideList(context: Context) {
        prefs(context).edit().remove(KEY_HIDE_LIST).apply()
        cachedHideList = emptySet()
    }

    /** Dados do usuário que "Restaurar padrões" preserva e que nunca vão para o backup de senha. */
    private val SECRET_KEYS = setOf(KEY_PASSWORD_HASH, KEY_PASSWORD_SALT, KEY_START_LOCK, KEY_NET_LOCK)
    private val USER_DATA_KEYS = SECRET_KEYS + KEY_FAVORITES + KEY_HISTORY

    val DEFAULT_WINDOW_CATEGORIES = listOf(
        FileCategory.IMAGES, FileCategory.AUDIO, FileCategory.VIDEOS,
        FileCategory.DOCUMENTS, FileCategory.APPS, FileCategory.DOWNLOADS
    )

    fun viewMode(context: Context): Int {
        val p = prefs(context)
        if (p.contains(KEY_VIEW_MODE)) return p.getInt(KEY_VIEW_MODE, 0).coerceIn(0, 8)
        return when (p.getInt(KEY_DEFAULT_VIEW_MODE, 0)) {
            1 -> 1
            2 -> 7
            else -> 0
        }
    }

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun dirPref(context: Context, key: String, fallback: File): File =
        prefs(context).getString(key, null)?.let(::File)?.takeIf { it.isDirectory } ?: fallback

    fun defaultHomeDir(context: Context): File =
        dirPref(context, KEY_DEFAULT_HOME_DIR, Environment.getExternalStorageDirectory())

    fun downloadDir(context: Context): File = dirPref(
        context, KEY_DOWNLOAD_DIR,
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    )

    fun pcServerRoot(context: Context): File =
        dirPref(context, KEY_PC_ROOT_DIR, Environment.getExternalStorageDirectory())

    fun ftpServerRoot(context: Context): File =
        dirPref(context, KEY_FTP_ROOT_DIR, Environment.getExternalStorageDirectory())

    /** Volta aos padrões mantendo favoritos, histórico e senha. */
    fun resetToDefaults(context: Context) {
        val p = prefs(context)
        val edit = p.edit()
        p.all.keys.filter { it !in USER_DATA_KEYS }.forEach(edit::remove)
        edit.apply()
    }

    fun exportSettings(context: Context, target: File): Result<File> = runCatching {
        val json = JSONObject()
        prefs(context).all.forEach { (key, value) ->
            if (key in USER_DATA_KEYS && key != KEY_FAVORITES) return@forEach
            when (value) {
                is Set<*> -> json.put(key, JSONArray(value))
                is Boolean, is Int, is String -> json.put(key, value)
            }
        }
        target.parentFile?.mkdirs()
        target.writeText(json.toString(2))
        target
    }

    fun importSettings(context: Context, source: File): Result<Int> = runCatching {
        val json = JSONObject(source.readText())
        val edit = prefs(context).edit()
        var count = 0
        json.keys().forEach { key ->
            if (key in SECRET_KEYS || key == KEY_HISTORY) return@forEach
            when (val value = json.get(key)) {
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is String -> edit.putString(key, value)
                is JSONArray -> edit.putStringSet(key, (0 until value.length()).map(value::getString).toSet())
                else -> return@forEach
            }
            count++
        }
        edit.apply()
        count
    }

    fun getHistory(context: Context): List<File> =
        prefs(context).getString(KEY_HISTORY, "").orEmpty()
            .split('\n').filter { it.isNotEmpty() }.map(::File).filter { it.exists() }

    fun addHistory(context: Context, file: File) {
        val p = prefs(context)
        val path = file.absolutePath
        val current = p.getString(KEY_HISTORY, "").orEmpty().split('\n').filter { it.isNotEmpty() && it != path }
        p.edit().putString(KEY_HISTORY, (listOf(path) + current).take(HISTORY_LIMIT).joinToString("\n")).apply()
    }

    fun clearHistory(context: Context) {
        prefs(context).edit().remove(KEY_HISTORY).apply()
    }

    fun hasPassword(context: Context): Boolean = prefs(context).contains(KEY_PASSWORD_HASH)

    fun setPassword(context: Context, password: String) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        prefs(context).edit()
            .putString(KEY_PASSWORD_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PASSWORD_HASH, Base64.encodeToString(hashPassword(password, salt), Base64.NO_WRAP))
            .apply()
    }

    fun clearPassword(context: Context) {
        prefs(context).edit()
            .remove(KEY_PASSWORD_HASH).remove(KEY_PASSWORD_SALT)
            .remove(KEY_START_LOCK).remove(KEY_NET_LOCK)
            .apply()
    }

    fun checkPassword(context: Context, password: String): Boolean {
        val p = prefs(context)
        val salt = p.getString(KEY_PASSWORD_SALT, null) ?: return false
        val hash = p.getString(KEY_PASSWORD_HASH, null) ?: return false
        return MessageDigest.isEqual(
            hashPassword(password, Base64.decode(salt, Base64.NO_WRAP)),
            Base64.decode(hash, Base64.NO_WRAP)
        )
    }

    private fun hashPassword(password: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, 20_000, 256))
            .encoded

    fun getFavorites(context: Context): List<java.io.File> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty()
        return raw.map { java.io.File(it) }.filter { it.exists() }.sortedBy { it.name.lowercase() }
    }

    fun toggleFavorite(context: Context, file: java.io.File): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty().toMutableSet()
        val path = file.absolutePath
        val added = if (current.contains(path)) {
            current.remove(path)
            false
        } else {
            current.add(path)
            true
        }
        prefs.edit().putStringSet(KEY_FAVORITES, current).apply()
        return added
    }

    fun isFavorite(context: Context, file: java.io.File): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty().contains(file.absolutePath)
    }
}

val LocalAppThemeMode = staticCompositionLocalOf { 0 }

/** Lê uma preferência booleana uma vez por entrada na tela. */
@Composable
fun rememberBoolPref(key: String, default: Boolean): Boolean {
    val context = LocalContext.current
    return remember(key) { MiuiXFilesPreferences.prefs(context).getBoolean(key, default) }
}

@Composable
fun rememberWallpaperOrSystemSeedColor(context: Context): Color {
    return remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val c = context.resources.getColor(android.R.color.system_accent1_500, context.theme)
                Color(c)
            }.getOrDefault(Color(0xFF0073DD))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                val wm = WallpaperManager.getInstance(context)
                val wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                val primary = wc?.primaryColor?.toArgb()
                if (primary != null) Color(primary) else Color(0xFF0073DD)
            }.getOrDefault(Color(0xFF0073DD))
        } else {
            Color(0xFF0073DD)
        }
    }
}

@Composable
fun MiuiXFilesTheme(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(MiuiXFilesPreferences.PREFS_NAME, Context.MODE_PRIVATE) }
    var themeMode by remember(prefs) { mutableIntStateOf(prefs.getInt(MiuiXFilesPreferences.KEY_THEME_MODE, 0)) }

    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == MiuiXFilesPreferences.KEY_THEME_MODE) {
                themeMode = prefs.getInt(MiuiXFilesPreferences.KEY_THEME_MODE, 0)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val sysDark = isSystemInDarkTheme()
    val seedColor = rememberWallpaperOrSystemSeedColor(context)

    // 1:1 ES Dark custom Miuix color scheme
    val esDarkColors = remember {
        darkColorScheme(
            primary = Color(0xFF2F7DF6),
            onPrimary = Color.White,
            primaryVariant = Color(0xFF2EC7E0),
            background = Color(0xFF292C2E),
            onBackground = Color.White,
            surface = Color(0xFF292C2E),
            onSurface = Color.White,
            surfaceVariant = Color(0xFF2D3032),
            surfaceContainer = Color(0xFF2D3032),
            onSurfaceContainer = Color.White,
            surfaceContainerHigh = Color(0xFF31353D),
            surfaceContainerHighest = Color(0xFF383C42),
            secondaryVariant = Color(0xFF383C42),
            onSecondaryVariant = Color.White,
            dividerLine = Color(0xFF383C42),
            outline = Color(0xFF454952)
        )
    }

    // Authentic MIUIX Dark custom surface hierarchy (so cards stand out against background)
    val miuixDarkColors = remember {
        darkColorScheme(
            primary = Color(0xFF277AF7),
            onPrimary = Color.White,
            background = Color(0xFF000000),
            onBackground = Color(0xFFF2F2F2),
            surface = Color(0xFF000000),
            onSurface = Color(0xFFF2F2F2),
            surfaceVariant = Color(0xFF1C1C1E),
            surfaceContainer = Color(0xFF1C1C1E),
            onSurfaceContainer = Color(0xFFF2F2F2),
            surfaceContainerHigh = Color(0xFF242426),
            surfaceContainerHighest = Color(0xFF2C2C2E),
            secondaryVariant = Color(0xFF2C2C2E),
            onSecondaryVariant = Color(0xFFF2F2F2),
            dividerLine = Color(0xFF2C2C2E)
        )
    }

    // Authentic MIUIX Light custom surface hierarchy (soft gray background + crisp white cards)
    val miuixLightColors = remember {
        top.yukonga.miuix.kmp.theme.lightColorScheme(
            primary = Color(0xFF3482FF),
            onPrimary = Color.White,
            background = Color(0xFFF2F3F7),
            onBackground = Color(0xFF141414),
            surface = Color(0xFFF2F3F7),
            onSurface = Color(0xFF141414),
            surfaceVariant = Color.White,
            surfaceContainer = Color.White,
            onSurfaceContainer = Color(0xFF141414),
            surfaceContainerHigh = Color(0xFFE8EAF0),
            surfaceContainerHighest = Color(0xFFDCE0E8),
            secondaryVariant = Color(0xFFE8EAF0),
            onSecondaryVariant = Color(0xFF1F1F1F),
            dividerLine = Color(0xFFE0E2E8)
        )
    }

    val controller = remember(themeMode, sysDark, seedColor) {
        when (themeMode) {
            0 -> ThemeController(
                colorSchemeMode = ColorSchemeMode.Dark,
                darkColors = esDarkColors
            )
            1 -> ThemeController(
                colorSchemeMode = ColorSchemeMode.Dark,
                darkColors = miuixDarkColors
            )
            2 -> ThemeController(
                colorSchemeMode = ColorSchemeMode.Light,
                lightColors = miuixLightColors
            )
            3 -> ThemeController(
                colorSchemeMode = ColorSchemeMode.MonetDark,
                keyColor = seedColor,
                paletteStyle = ThemePaletteStyle.Vibrant
            )
            4 -> ThemeController(
                colorSchemeMode = ColorSchemeMode.MonetLight,
                keyColor = seedColor,
                paletteStyle = ThemePaletteStyle.Vibrant
            )
            else -> ThemeController(
                colorSchemeMode = ColorSchemeMode.System,
                lightColors = miuixLightColors,
                darkColors = miuixDarkColors,
                isDark = sysDark
            )
        }
    }

    CompositionLocalProvider(LocalAppThemeMode provides themeMode) {
        MiuixTheme(
            controller = controller,
            content = content
        )
    }
}

