package miuix.files.core.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import miuix.files.core.model.FileItem
import java.io.File

data class LinuxPermInfo(
    val octal: String,      // e.g. "0755"
    val symbolic: String,   // e.g. "rwxr-xr-x"
    val owner: String,
    val group: String
)

data class SuResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

/**
 * Explorador Root 1:1 estilo ES File Explorer:
 * verificação `su`, listagem de pastas protegidas (`/data`, `/system`),
 * alteração de permissões (`chmod`), proprietário (`chown`) e remontagem R/W.
 */
object RootManager {

    @Volatile
    private var cachedRootAvailable: Boolean? = null

    private fun shellQuote(path: String): String = "'${path.replace("'", "'\\''")}'"

    suspend fun execSu(command: String): SuResult = withContext(Dispatchers.IO) {
        try {
            val process = ProcessBuilder("su", "-c", command).start()
            val out = process.inputStream.bufferedReader().readText()
            val err = process.errorStream.bufferedReader().readText()
            val code = process.waitFor()
            SuResult(code, out.trim(), err.trim())
        } catch (e: Exception) {
            SuResult(-1, "", e.message ?: "su indisponível")
        }
    }

    suspend fun isRootAvailable(forceCheck: Boolean = false): Boolean {
        if (!forceCheck) cachedRootAvailable?.let { return it }
        val ok = execSu("id").let { it.isSuccess && it.stdout.contains("uid=0") }
        cachedRootAvailable = ok
        return ok
    }

    suspend fun listFilesAsRoot(directory: File, showHidden: Boolean): List<FileItem> = withContext(Dispatchers.IO) {
        val dirPath = directory.absolutePath
        val cmd = "ls -la ${shellQuote(dirPath)}"
        val res = execSu(cmd)
        if (!res.isSuccess) return@withContext emptyList()
        val out = ArrayList<FileItem>()
        res.stdout.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("total ")) return@forEach
            val parts = trimmed.split(Regex("\\s+"), limit = 8)
            if (parts.size < 8) return@forEach
            val mode = parts[0]
            val rawName = parts[7].substringBefore(" -> ")
            if (rawName == "." || rawName == "..") return@forEach
            val hidden = rawName.startsWith(".")
            if (!showHidden && hidden) return@forEach
            val isDir = mode.startsWith("d") || mode.startsWith("l")
            val size = parts[4].toLongOrNull() ?: 0L
            val child = File(directory, rawName)
            out.add(
                FileItem(
                    file = child,
                    name = rawName,
                    path = child.absolutePath,
                    isDirectory = isDir,
                    size = if (isDir) 0L else size,
                    lastModified = child.lastModified(),
                    itemCount = 0,
                    isHidden = hidden
                )
            )
        }
        out
    }

    suspend fun getPermissions(file: File, useRoot: Boolean): LinuxPermInfo = withContext(Dispatchers.IO) {
        val fallback = LinuxPermInfo(
            octal = buildString {
                var u = 0
                if (file.canRead()) u += 4
                if (file.canWrite()) u += 2
                if (file.canExecute()) u += 1
                append("0${u}44")
            },
            symbolic = buildString {
                append(if (file.canRead()) 'r' else '-')
                append(if (file.canWrite()) 'w' else '-')
                append(if (file.canExecute()) 'x' else '-')
                append("r--r--")
            },
            owner = "-",
            group = "-"
        )
        val cmd = "stat -c '%a %A %U %G' ${shellQuote(file.absolutePath)}"
        val res = if (useRoot) {
            execSu(cmd)
        } else {
            try {
                val p = ProcessBuilder("sh", "-c", cmd).start()
                val out = p.inputStream.bufferedReader().readText().trim()
                val err = p.errorStream.bufferedReader().readText().trim()
                SuResult(p.waitFor(), out, err)
            } catch (e: Exception) {
                SuResult(-1, "", e.message.orEmpty())
            }
        }
        if (!res.isSuccess) return@withContext fallback
        val tokens = res.stdout.split(Regex("\\s+"))
        if (tokens.size < 4) return@withContext fallback
        val rawOctal = tokens[0].padStart(4, '0')
        val sym = tokens[1].let { if (it.length >= 10) it.substring(1, 10) else it }
        LinuxPermInfo(octal = rawOctal, symbolic = sym, owner = tokens[2], group = tokens[3])
    }

    suspend fun chmod(file: File, octalMode: String, useRoot: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = octalMode.filter { it in '0'..'7' }.takeLast(4)
        if (clean.length < 3) return@withContext Result.failure(IllegalArgumentException("Modo octal inválido"))
        if (useRoot) {
            val res = execSu("chmod $clean ${shellQuote(file.absolutePath)}")
            if (res.isSuccess) Result.success(Unit) else Result.failure(Exception(res.stderr.ifBlank { "chmod falhou" }))
        } else {
            runCatching {
                android.system.Os.chmod(file.absolutePath, clean.toInt(8))
            }
        }
    }

    suspend fun remountRw(mountPoint: String = "/system"): Result<String> = withContext(Dispatchers.IO) {
        val res = execSu("mount -o rw,remount ${shellQuote(mountPoint)} || mount -o rw,remount /")
        if (res.isSuccess) Result.success("Montado como R/W")
        else Result.failure(Exception(res.stderr.ifBlank { "Falha ao remontar R/W (verifique se o dispositivo tem root)" }))
    }

    suspend fun remountRo(mountPoint: String = "/system"): Result<String> = withContext(Dispatchers.IO) {
        val res = execSu("mount -o ro,remount ${shellQuote(mountPoint)} || mount -o ro,remount /")
        if (res.isSuccess) Result.success("Montado como R/O")
        else Result.failure(Exception(res.stderr.ifBlank { "Falha ao remontar R/O" }))
    }
}
