package miuix.files.core.net

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpProgressMonitor
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties

/** Cliente SFTP (SSH) 1:1 para conexões remotas seguras no MiuiX-Files. */
class SftpRemoteClient(
    private val connection: RemoteConnection,
    private val password: String
) : RemoteClient {

    private val session: Session
    private val channel: ChannelSftp
    private val basePath: String = connection.path.trim().trimEnd('/').ifEmpty { "" }

    init {
        try {
            val jsch = JSch()
            val port = if (connection.port > 0) connection.port else RemoteProtocol.SFTP.defaultPort
            val s = jsch.getSession(connection.username.ifBlank { "root" }, connection.host, port)
            s.setPassword(password)
            val cfg = Properties().apply {
                put("StrictHostKeyChecking", "no")
                put("PreferredAuthentications", "password,keyboard-interactive")
            }
            s.setConfig(cfg)
            s.connect(12_000)
            val ch = s.openChannel("sftp") as ChannelSftp
            ch.connect(12_000)
            session = s
            channel = ch
        } catch (e: Exception) {
            throw RemoteException("Falha ao conectar SFTP: ${e.message ?: "verifique host/usuário/senha"}", e)
        }
    }

    private fun fullPath(relative: String): String {
        val clean = relative.trimStart('/')
        return when {
            basePath.isEmpty() && clean.isEmpty() -> "/"
            basePath.isEmpty() -> "/$clean"
            clean.isEmpty() -> if (basePath.startsWith("/")) basePath else "/$basePath"
            else -> {
                val root = if (basePath.startsWith("/")) basePath else "/$basePath"
                "$root/$clean"
            }
        }
    }

    override fun list(path: String): List<RemoteEntry> = try {
        val target = fullPath(path)
        @Suppress("UNCHECKED_CAST")
        val entries = channel.ls(target) as java.util.Vector<ChannelSftp.LsEntry>
        entries.mapNotNull { e ->
            val name = e.filename
            if (name == "." || name == "..") return@mapNotNull null
            val attrs = e.attrs
            RemoteEntry(
                name = name,
                path = joinRemotePath(path, name),
                isDirectory = attrs.isDir,
                size = attrs.size.coerceAtLeast(0L),
                lastModified = attrs.mTime * 1000L
            )
        }.sortedForDisplay()
    } catch (e: Exception) {
        throw RemoteException("Erro ao listar SFTP: ${e.message ?: "falha"}", e)
    }

    override fun download(path: String, target: OutputStream, onBytes: (Long) -> Unit) {
        try {
            var total = 0L
            val monitor = object : SftpProgressMonitor {
                override fun init(op: Int, src: String?, dest: String?, max: Long) {}
                override fun count(count: Long): Boolean {
                    total += count
                    onBytes(total)
                    return true
                }
                override fun end() {}
            }
            channel.get(fullPath(path), target, monitor)
        } catch (e: Exception) {
            throw RemoteException("Erro ao baixar via SFTP: ${e.message ?: "falha"}", e)
        }
    }

    override fun upload(path: String, source: InputStream, length: Long, onBytes: (Long) -> Unit) {
        try {
            var total = 0L
            val monitor = object : SftpProgressMonitor {
                override fun init(op: Int, src: String?, dest: String?, max: Long) {}
                override fun count(count: Long): Boolean {
                    total += count
                    onBytes(total)
                    return true
                }
                override fun end() {}
            }
            channel.put(source, fullPath(path), monitor, ChannelSftp.OVERWRITE)
        } catch (e: Exception) {
            throw RemoteException("Erro ao enviar via SFTP: ${e.message ?: "falha"}", e)
        }
    }

    override fun delete(path: String) {
        try {
            val target = fullPath(path)
            val attrs = channel.stat(target)
            if (attrs.isDir) channel.rmdir(target) else channel.rm(target)
        } catch (e: Exception) {
            throw RemoteException("Erro ao excluir via SFTP: ${e.message ?: "falha"}", e)
        }
    }

    override fun close() {
        runCatching { channel.disconnect() }
        runCatching { session.disconnect() }
    }
}
