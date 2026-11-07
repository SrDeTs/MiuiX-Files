package miuix.files.core.net

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Servidor FTP limitado a [root]. A conta [username]/[password] tem leitura e escrita;
 * com [allowAnonymous], os usuários "anonymous" e "ftp" entram sem senha, só para leitura.
 */
class LocalFtpServer(
    root: File,
    private val port: Int,
    private val username: String?,
    private val password: String?,
    private val allowAnonymous: Boolean
) : Closeable {
    private val root: File = root.canonicalFile
    private val sessions = ConcurrentHashMap.newKeySet<Socket>()

    @Volatile
    private var listener: ServerSocket? = null

    /** Porta realmente aberta, útil com port = 0. */
    val boundPort: Int get() = listener?.localPort ?: port

    /** Abre a porta e retorna; lança exceção se ela estiver ocupada. */
    fun start() {
        val server = ServerSocket(port)
        listener = server
        thread(isDaemon = true, name = "ftp-accept") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                if (sessions.size >= MAX_SESSIONS) {
                    runCatching {
                        client.getOutputStream().write("421 Muitas conexões\r\n".toByteArray())
                        client.close()
                    }
                    continue
                }
                sessions.add(client)
                thread(isDaemon = true, name = "ftp-session") {
                    try {
                        client.use { Session(it).run() }
                    } catch (_: IOException) {
                        // Cliente desconectou
                    } finally {
                        sessions.remove(client)
                    }
                }
            }
        }
    }

    override fun close() {
        runCatching { listener?.close() }
        sessions.forEach { runCatching { it.close() } }
    }

    private inner class Session(private val control: Socket) {
        private val input = BufferedInputStream(control.getInputStream())
        private val output = control.getOutputStream()
        private var pendingUser: String? = null
        private var loggedIn = false
        private var canWrite = false
        private var failedLogins = 0
        private var cwd = "/"
        private var passive: ServerSocket? = null
        private var active: InetSocketAddress? = null
        private var restOffset = 0L
        private var renameFrom: File? = null

        fun run() {
            control.soTimeout = IDLE_TIMEOUT_MS
            reply(220, "MiuiX Files FTP")
            try {
                while (true) {
                    val line = readCommand() ?: break
                    val command = line.substringBefore(' ').uppercase(Locale.US)
                    val argument = line.substringAfter(' ', "").trim()
                    if (command == "QUIT") {
                        reply(221, "Até logo")
                        break
                    }
                    if (!handleSafely(command, argument)) break
                }
            } catch (_: SocketTimeoutException) {
                reply(421, "Tempo esgotado")
            } finally {
                closePassive()
            }
        }

        private fun readCommand(): String? {
            val bytes = java.io.ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b < 0) return null
                if (b == '\n'.code) break
                if (bytes.size() >= MAX_LINE_BYTES) throw IOException("Comando longo demais")
                bytes.write(b)
            }
            return bytes.toString(Charsets.UTF_8.name()).trimEnd('\r')
        }

        private fun handleSafely(command: String, arg: String): Boolean = try {
            handle(command, arg)
        } catch (e: SocketTimeoutException) {
            throw e
        } catch (e: IOException) {
            if (control.isClosed) throw e
            reply(550, "Falha na operação")
            true
        }

        /** Retorna false para encerrar a sessão. */
        private fun handle(command: String, arg: String): Boolean {
            when (command) {
                "USER" -> {
                    pendingUser = arg
                    loggedIn = false
                    canWrite = false
                    reply(331, "Informe a senha")
                    return true
                }
                "PASS" -> return handlePass(arg)
                "NOOP" -> return okReply(200, "OK")
                "SYST" -> return okReply(215, "UNIX Type: L8")
                "FEAT" -> {
                    sendRaw(
                        "211-Recursos:\r\n UTF8\r\n SIZE\r\n MDTM\r\n REST STREAM\r\n EPSV\r\n PASV\r\n" +
                            " MLST type*;size*;modify*;\r\n211 Fim\r\n"
                    )
                    return true
                }
                "OPTS" -> return okReply(200, "OK")
                "AUTH" -> return okReply(502, "TLS indisponível")
            }
            if (!loggedIn) return okReply(530, "Faça login primeiro")

            when (command) {
                "TYPE", "MODE", "STRU", "ALLO" -> reply(200, "OK")
                "ABOR" -> reply(226, "Nada a abortar")
                "PWD", "XPWD" -> reply(257, "\"${cwd.replace("\"", "\"\"")}\" é a pasta atual")
                "CWD", "XCWD" -> changeDirectory(arg)
                "CDUP", "XCUP" -> changeDirectory("..")
                "PASV" -> enterPassive(extended = false)
                "EPSV" -> enterPassive(extended = true)
                "PORT" -> enterActive(parsePort(arg))
                "EPRT" -> enterActive(parseEprt(arg))
                "LIST" -> sendListing(arg, ::listLine)
                "NLST" -> sendListing(arg) { it.name }
                "MLSD" -> sendListing(arg, ::factsLine)
                "MLST" -> sendFacts(arg)
                "SIZE" -> withExisting(arg) { reply(213, it.length().toString()) }
                "MDTM" -> withExisting(arg) { reply(213, timestamp(it)) }
                "REST" -> {
                    restOffset = arg.toLongOrNull()?.coerceAtLeast(0) ?: 0
                    reply(350, "Posição definida")
                }
                "RETR" -> sendFile(arg)
                "STOR" -> receiveFile(arg, append = false)
                "APPE" -> receiveFile(arg, append = true)
                "DELE" -> mutate(arg) { if (it.isFile && it.delete()) reply(250, "Excluído") else reply(550, "Falha ao excluir") }
                "RMD", "XRMD" -> mutate(arg) { if (it.isDirectory && it.delete()) reply(250, "Excluída") else reply(550, "Falha ao excluir") }
                "MKD", "XMKD" -> mutate(arg) {
                    if (it.mkdir()) reply(257, "\"${virtualPath(arg).replace("\"", "\"\"")}\" criada") else reply(550, "Falha ao criar")
                }
                "RNFR" -> mutate(arg) {
                    if (it.exists()) {
                        renameFrom = it
                        reply(350, "Informe o novo nome")
                    } else reply(550, "Não encontrado")
                }
                "RNTO" -> mutate(arg) {
                    val from = renameFrom
                    renameFrom = null
                    when {
                        from == null -> reply(503, "Use RNFR primeiro")
                        !it.exists() && from.renameTo(it) -> reply(250, "Renomeado")
                        else -> reply(550, "Falha ao renomear")
                    }
                }
                else -> reply(502, "Comando não suportado")
            }
            return true
        }

        private fun okReply(code: Int, message: String): Boolean {
            reply(code, message)
            return true
        }

        private fun handlePass(arg: String): Boolean {
            val user = pendingUser ?: return okReply(503, "Use USER primeiro")
            val anonymous = user.equals("anonymous", true) || user.equals("ftp", true)
            when {
                anonymous && allowAnonymous -> {
                    loggedIn = true
                    canWrite = false
                }
                !anonymous && matches(user, username) && matches(arg, password) -> {
                    loggedIn = true
                    canWrite = true
                }
            }
            if (loggedIn) return okReply(230, "Bem-vindo")
            Thread.sleep(FAILED_LOGIN_DELAY_MS)
            reply(530, "Usuário ou senha incorretos")
            return ++failedLogins < MAX_FAILED_LOGINS
        }

        private fun matches(given: String, expected: String?): Boolean {
            if (expected.isNullOrEmpty()) return false
            return MessageDigest.isEqual(given.toByteArray(), expected.toByteArray())
        }

        // ---------- Caminhos ----------

        private fun virtualPath(arg: String): String {
            val segments = ArrayList<String>()
            val full = if (arg.startsWith("/")) arg else "$cwd/$arg"
            for (part in full.split('/')) {
                when (part) {
                    "", "." -> Unit
                    ".." -> segments.removeLastOrNull()
                    else -> segments.add(part)
                }
            }
            return "/" + segments.joinToString("/")
        }

        /** Null quando o alvo escapa de [root], inclusive por link simbólico. */
        private fun resolve(arg: String): File? {
            val file = File(root, virtualPath(arg)).canonicalFile
            val inside = file == root || file.path.startsWith(root.path.trimEnd('/') + "/")
            return file.takeIf { inside }
        }

        private fun withExisting(arg: String, block: (File) -> Unit) {
            val file = resolve(arg)
            if (file == null || !file.exists()) reply(550, "Não encontrado") else block(file)
        }

        private fun mutate(arg: String, block: (File) -> Unit) {
            val file = resolve(arg)
            when {
                !canWrite -> reply(550, "Acesso somente leitura")
                file == null || file == root -> reply(550, "Não permitido")
                else -> block(file)
            }
        }

        private fun changeDirectory(arg: String) {
            val file = resolve(arg)
            if (file != null && file.isDirectory) {
                cwd = virtualPath(arg)
                reply(250, "Pasta alterada")
            } else {
                reply(550, "Pasta não encontrada")
            }
        }

        // ---------- Canal de dados ----------

        private fun closePassive() {
            runCatching { passive?.close() }
            passive = null
        }

        private fun enterPassive(extended: Boolean) {
            closePassive()
            active = null
            val local: InetAddress = control.localAddress
            if (!extended && local !is Inet4Address) {
                reply(425, "Use EPSV")
                return
            }
            val socket = ServerSocket(0, 1, local)
            socket.soTimeout = DATA_TIMEOUT_MS
            passive = socket
            if (extended) {
                reply(229, "Modo passivo (|||${socket.localPort}|)")
            } else {
                val address = local.address.joinToString(",") { (it.toInt() and 0xFF).toString() }
                reply(227, "Modo passivo ($address,${socket.localPort shr 8},${socket.localPort and 0xFF})")
            }
        }

        private fun enterActive(target: InetSocketAddress?) {
            closePassive()
            // Só aceita o próprio cliente, o que impede ataques de FTP bounce
            if (target == null || target.address != control.inetAddress) {
                reply(501, "Endereço inválido")
            } else {
                active = target
                reply(200, "OK")
            }
        }

        private fun parsePort(arg: String): InetSocketAddress? {
            val numbers = arg.split(',').map { it.trim().toIntOrNull() ?: return null }
            if (numbers.size != 6 || numbers.any { it !in 0..255 }) return null
            val address = InetAddress.getByAddress(ByteArray(4) { numbers[it].toByte() })
            return InetSocketAddress(address, numbers[4] * 256 + numbers[5])
        }

        private fun parseEprt(arg: String): InetSocketAddress? {
            if (arg.length < 2) return null
            val parts = arg.split(arg[0])
            if (parts.size < 4) return null
            val port = parts[3].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            // Só literais numéricos: getByName não pode disparar DNS aqui
            if (parts[2].any { !(it.isLetterOrDigit() || it == ':' || it == '.') } ||
                parts[2].none { it == ':' || it == '.' }
            ) return null
            return runCatching { InetSocketAddress(InetAddress.getByName(parts[2]), port) }.getOrNull()
        }

        private fun openData(): Socket {
            val listening = passive
            val socket = if (listening != null) {
                val deadline = System.currentTimeMillis() + DATA_TIMEOUT_MS
                var accepted: Socket?
                do {
                    accepted = listening.accept()
                    // Evita que outro host roube a conexão de dados
                    if (accepted.inetAddress != control.inetAddress) {
                        accepted.close()
                        accepted = null
                    }
                } while (accepted == null && System.currentTimeMillis() < deadline)
                closePassive()
                accepted ?: throw IOException("Sem conexão de dados")
            } else {
                val target = active ?: throw IOException("Use PASV ou PORT primeiro")
                active = null
                Socket().apply { connect(target, DATA_TIMEOUT_MS) }
            }
            socket.soTimeout = DATA_TIMEOUT_MS
            return socket
        }

        private fun withData(block: (Socket) -> Unit) {
            reply(150, "Abrindo conexão de dados")
            try {
                openData().use(block)
                reply(226, "Concluído")
            } catch (e: IOException) {
                closePassive()
                reply(426, "Conexão de dados falhou")
            }
        }

        // ---------- Listagens ----------

        private fun sendListing(arg: String, format: (File) -> String) {
            val path = arg.split(' ').filterNot { it.startsWith("-") }.joinToString(" ")
            val dir = resolve(path)
            if (dir == null || !dir.exists()) return reply(550, "Pasta não encontrada")
            val files = if (dir.isDirectory) dir.listFiles().orEmpty().toList() else listOf(dir)
            val body = files.filterNot { '\n' in it.name || '\r' in it.name }
                .joinToString("") { format(it) + "\r\n" }
                .toByteArray(Charsets.UTF_8)
            withData { it.getOutputStream().write(body) }
        }

        private fun sendFacts(arg: String) = withExisting(arg) { file ->
            sendRaw("250-Fatos\r\n ${factsLine(file)}\r\n250 Fim\r\n")
        }

        private fun listLine(file: File): String {
            val mode = (if (file.isDirectory) "d" else "-") + (if (file.canWrite()) "rwxr-xr-x" else "r-xr-xr-x")
            val modified = Date(file.lastModified())
            val recent = System.currentTimeMillis() - file.lastModified() < SIX_MONTHS_MS
            val date = SimpleDateFormat(if (recent) "MMM dd HH:mm" else "MMM dd  yyyy", Locale.US).format(modified)
            return "$mode 1 ftp ftp ${if (file.isDirectory) 0 else file.length()} $date ${file.name}"
        }

        private fun factsLine(file: File): String {
            val type = if (file.isDirectory) "dir" else "file"
            val size = if (file.isDirectory) 0 else file.length()
            return "type=$type;size=$size;modify=${timestamp(file)}; ${file.name}"
        }

        private fun timestamp(file: File): String =
            SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date(file.lastModified()))

        // ---------- Arquivos ----------

        private fun sendFile(arg: String) {
            val offset = restOffset
            restOffset = 0
            val file = resolve(arg)
            if (file == null || !file.isFile) return reply(550, "Arquivo não encontrado")
            file.inputStream().use { source ->
                source.skipFully(offset)
                withData { source.copyTo(it.getOutputStream(), BUFFER_BYTES) }
            }
        }

        private fun receiveFile(arg: String, append: Boolean) {
            val offset = restOffset
            restOffset = 0
            val file = resolve(arg)
            when {
                !canWrite -> return reply(550, "Acesso somente leitura")
                file == null || file.isDirectory -> return reply(550, "Não permitido")
            }
            val target = file!!
            withData { data ->
                val source = data.getInputStream()
                if (offset > 0) {
                    RandomAccessFile(target, "rw").use { out ->
                        out.seek(offset)
                        out.setLength(offset)
                        source.copyToRandomAccess(out)
                    }
                } else {
                    java.io.FileOutputStream(target, append).use { source.copyTo(it, BUFFER_BYTES) }
                }
            }
        }

        private fun InputStream.skipFully(count: Long) {
            var left = count
            while (left > 0) {
                val skipped = skip(left)
                if (skipped <= 0) break
                left -= skipped
            }
        }

        private fun InputStream.copyToRandomAccess(out: RandomAccessFile) {
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
            }
        }

        private fun reply(code: Int, message: String) = sendRaw("$code $message\r\n")

        private fun sendRaw(text: String) {
            output.write(text.toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }

    private companion object {
        const val MAX_SESSIONS = 16
        const val MAX_LINE_BYTES = 4096
        const val MAX_FAILED_LOGINS = 3
        const val FAILED_LOGIN_DELAY_MS = 1_000L
        const val IDLE_TIMEOUT_MS = 300_000
        const val DATA_TIMEOUT_MS = 60_000
        const val BUFFER_BYTES = 64 * 1024
        const val SIX_MONTHS_MS = 182L * 24 * 60 * 60 * 1000
    }
}
