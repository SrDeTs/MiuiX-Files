package miuix.files.core.net

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration

/** FTP em modo passivo. Sem [RemoteConnection.path], a raiz é a pasta inicial do login. */
class FtpRemoteClient(connection: RemoteConnection, password: String) : RemoteClient {
    private val ftp = FTPClient().apply {
        autodetectUTF8 = true
        controlEncoding = "UTF-8"
        connectTimeout = TIMEOUT_MS
        setDefaultTimeout(TIMEOUT_MS)
        setDataTimeout(Duration.ofMillis(TIMEOUT_MS.toLong()))
        bufferSize = 64 * 1024
    }
    private val basePath: String
    private val hasMlsd: Boolean

    init {
        try {
            ftp.connect(connection.host, connection.port)
            if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw failure()
            ftp.soTimeout = TIMEOUT_MS
            val user = connection.username.ifBlank { "anonymous" }
            if (!ftp.login(user, password.ifEmpty { "guest@" })) {
                throw RemoteException("Usuário ou senha incorretos")
            }
            if (!ftp.setFileType(FTP.BINARY_FILE_TYPE)) throw failure()
            ftp.enterLocalPassiveMode()
            basePath = connection.path.trim().ifEmpty { ftp.printWorkingDirectory() ?: "/" }.trimEnd('/')
            // O RFC 3659 anuncia MLSD pelo recurso MLST; só ele traz datas em UTC
            hasMlsd = ftp.hasFeature("MLST") || ftp.hasFeature("MLSD")
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun failure() = IOException(ftp.replyString?.trim() ?: "Falha no servidor FTP")

    private fun ftpPath(path: String) = (basePath + "/" + path.trim('/')).trimEnd('/').ifEmpty { "/" }

    override fun list(path: String): List<RemoteEntry> {
        val dir = ftpPath(path)
        // Entrar na pasta evita problemas de LIST com espaços e nomes iniciados por "-"
        if (!ftp.changeWorkingDirectory(dir)) throw failure()
        val files: Array<FTPFile?> = if (hasMlsd) ftp.mlistDir() else ftp.listFiles()
        return files.filterNotNull()
            .filter { it.name != null && it.name != "." && it.name != ".." }
            .map {
                RemoteEntry(
                    name = it.name,
                    path = joinRemotePath(path, it.name),
                    isDirectory = it.isDirectory || (it.isSymbolicLink && ftp.changeWorkingDirectory("$dir/${it.name}")),
                    size = it.size.coerceAtLeast(0),
                    lastModified = it.timestamp?.timeInMillis ?: 0L
                )
            }
            .sortedForDisplay()
    }

    override fun download(path: String, target: OutputStream, onBytes: (Long) -> Unit) {
        val input = ftp.retrieveFileStream(ftpPath(path)) ?: throw failure()
        input.use { it.pumpTo(target, onBytes) }
        if (!ftp.completePendingCommand()) throw failure()
    }

    override fun upload(path: String, source: InputStream, length: Long, onBytes: (Long) -> Unit) {
        val output = ftp.storeFileStream(ftpPath(path)) ?: throw failure()
        output.use { source.pumpTo(it, onBytes) }
        if (!ftp.completePendingCommand()) throw failure()
    }

    override fun delete(path: String) {
        if (!ftp.deleteFile(ftpPath(path))) throw failure()
    }

    override fun close() {
        runCatching { ftp.disconnect() }
    }

    private companion object {
        const val TIMEOUT_MS = 30_000
    }
}
