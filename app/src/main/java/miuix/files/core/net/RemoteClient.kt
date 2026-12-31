package miuix.files.core.net

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class RemoteProtocol(val label: String, val defaultPort: Int) {
    SMB("SMB", 445),
    FTP("FTP", 21),
    SFTP("SFTP", 22),
    WEBDAV("WebDAV", 0)
}

/**
 * Conexão salva. Em [RemoteProtocol.WEBDAV], [host] guarda a URL completa.
 * Em SMB, [path] é "compartilhamento/subpasta"; nos demais, a pasta inicial.
 */
data class RemoteConnection(
    val id: String,
    val name: String,
    val protocol: RemoteProtocol,
    val host: String,
    val port: Int,
    val path: String,
    val username: String
)

/** [path] é relativo à raiz da conexão, sempre começando com "/". */
data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long
)

/** Falha com mensagem pronta para o usuário. */
class RemoteException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Não é thread-safe: cada transferência abre o próprio cliente. [onBytes] recebe o total acumulado. */
interface RemoteClient : Closeable {
    fun list(path: String): List<RemoteEntry>
    fun download(path: String, target: OutputStream, onBytes: (Long) -> Unit)
    fun upload(path: String, source: InputStream, length: Long, onBytes: (Long) -> Unit)
    fun delete(path: String)
}

fun openRemoteClient(connection: RemoteConnection, password: String): RemoteClient = when (connection.protocol) {
    RemoteProtocol.SMB -> SmbRemoteClient(connection, password)
    RemoteProtocol.FTP -> FtpRemoteClient(connection, password)
    RemoteProtocol.SFTP -> SftpRemoteClient(connection, password)
    RemoteProtocol.WEBDAV -> WebDavRemoteClient(connection, password)
}

fun joinRemotePath(parent: String, name: String): String = parent.trimEnd('/') + "/" + name

fun parentRemotePath(path: String): String = path.trimEnd('/').substringBeforeLast('/').ifEmpty { "/" }

/** "foto.jpg" vira "foto (1).jpg" quando o nome já existe. */
fun uniqueFileName(name: String, isTaken: (String) -> Boolean): String {
    if (!isTaken(name)) return name
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    val base = name.substring(0, dot)
    val ext = name.substring(dot)
    return generateSequence(1) { it + 1 }.map { "$base ($it)$ext" }.first { !isTaken(it) }
}

internal fun InputStream.pumpTo(target: OutputStream, onBytes: (Long) -> Unit) {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        target.write(buffer, 0, read)
        total += read
        onBytes(total)
    }
}

internal fun List<RemoteEntry>.sortedForDisplay(): List<RemoteEntry> =
    sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
