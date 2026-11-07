package miuix.files.core.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import miuix.files.core.storage.StorageManager
import java.io.File
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/**
 * Servidor HTTP do "Ver no PC": navega e baixa arquivos dentro de [root].
 * Com [checkPassword] definido, exige HTTP Basic (usuário livre, senha do app).
 */
class PcHttpServer(
    root: File,
    private val port: Int,
    private val checkPassword: ((String) -> Boolean)? = null
) {
    private val root: File = root.canonicalFile
    private val acceptedAuth = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var socket: ServerSocket? = null

    /** Bloqueia até [close]; lança exceção se a porta não puder ser aberta. */
    fun run(scope: CoroutineScope) {
        val server = ServerSocket(port)
        socket = server
        while (!server.isClosed) {
            val client = server.accept()
            scope.launch(Dispatchers.IO) {
                runCatching { client.use(::handle) }
            }
        }
    }

    fun close() {
        runCatching { socket?.close() }
    }

    private fun handle(client: Socket) {
        client.soTimeout = SOCKET_TIMEOUT_MS
        val reader = client.getInputStream().bufferedReader()
        val parts = reader.readLine()?.split(" ").orEmpty()
        val headers = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }.toList()
        val out = client.getOutputStream()

        if (parts.size < 2) return out.status("400 Bad Request")
        if (parts[0] != "GET") return out.status("405 Method Not Allowed")
        if (!isAuthorized(headers)) {
            return out.status("401 Unauthorized", "WWW-Authenticate: Basic realm=\"MiuiX Files\", charset=\"UTF-8\"\r\n")
        }

        val path = runCatching {
            URLDecoder.decode(parts[1].substringBefore('?').replace("+", "%2B"), "UTF-8")
        }.getOrNull() ?: return out.status("400 Bad Request")

        val target = File(root, path).canonicalFile
        val insideRoot = target == root || target.path.startsWith(root.path + File.separator)
        when {
            !insideRoot -> out.status("403 Forbidden")
            target.isDirectory -> out.sendDirectory(target)
            target.isFile -> out.sendFile(target)
            else -> out.status("404 Not Found")
        }
    }

    private fun isAuthorized(headers: List<String>): Boolean {
        val check = checkPassword ?: return true
        val value = headers.firstOrNull { it.startsWith("authorization:", ignoreCase = true) }
            ?.substringAfter(':')?.trim() ?: return false
        if (value in acceptedAuth) return true
        if (!value.startsWith("Basic ", ignoreCase = true)) return false
        val decoded = runCatching { String(Base64.getDecoder().decode(value.substring(6).trim())) }.getOrNull()
            ?: return false
        return check(decoded.substringAfter(':')).also { ok -> if (ok) acceptedAuth.add(value) }
    }

    private fun OutputStream.status(status: String, extraHeaders: String = "") {
        val body = status.toByteArray()
        write(
            ("HTTP/1.1 $status\r\n${extraHeaders}Content-Type: text/plain; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        write(body)
        flush()
    }

    private fun OutputStream.sendDirectory(dir: File) {
        val entries = dir.listFiles()
            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            .orEmpty()
        val html = buildString {
            append("<!DOCTYPE html><html><head><meta charset='utf-8'><title>MiuiX Files - Ver no PC</title>")
            append("<style>body{background:#292C2E;color:#fff;font-family:sans-serif;padding:24px}")
            append("a{color:#3FE0F0;text-decoration:none}li{padding:6px 0;border-bottom:1px solid #383C42}</style></head><body>")
            append("<h2>📁 ${escapeHtml(dir.path)}</h2><ul>")
            if (dir != root) {
                append("<li><a href='${hrefFor(dir.parentFile ?: root)}'>⬅ .. (Pasta anterior)</a></li>")
            }
            for (f in entries) {
                val icon = if (f.isDirectory) "📁" else "📄"
                val size = if (f.isDirectory) "Pasta" else StorageManager.formatFileSize(f.length())
                append("<li>$icon <a href='${hrefFor(f)}'>${escapeHtml(f.name)}</a> ($size)</li>")
            }
            append("</ul></body></html>")
        }.toByteArray()
        write(
            ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${html.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        write(html)
        flush()
    }

    private fun OutputStream.sendFile(file: File) {
        write(
            ("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n" +
                "Content-Disposition: attachment; filename*=UTF-8''${encode(file.name)}\r\n" +
                "Content-Length: ${file.length()}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        file.inputStream().use { it.copyTo(this) }
        flush()
    }

    private fun hrefFor(file: File): String =
        "/" + file.relativeTo(root).path.split(File.separatorChar).filter { it.isNotEmpty() }.joinToString("/", transform = ::encode)

    private fun encode(segment: String) = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun escapeHtml(text: String) = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private companion object {
        const val SOCKET_TIMEOUT_MS = 15_000
    }
}
