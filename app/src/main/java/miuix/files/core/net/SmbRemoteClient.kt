package miuix.files.core.net

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.security.bc.BCSecurityProvider
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** SMB 2/3. Usuário vazio entra como convidado; "DOMINIO\usuario" define o domínio. */
class SmbRemoteClient(connection: RemoteConnection, password: String) : RemoteClient {
    private val client: SMBClient
    private val link: Connection
    private val session: Session
    private val share: DiskShare
    private val basePath: String

    init {
        val parts = connection.path.replace('\\', '/').trim('/').split('/')
        val shareName = parts.first()
        if (shareName.isEmpty()) throw RemoteException("Informe o compartilhamento")
        basePath = parts.drop(1).joinToString("\\")

        client = SMBClient(
            SmbConfig.builder()
                .withSecurityProvider(BCSecurityProvider())
                .withTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .withSoTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
        )
        try {
            link = client.connect(connection.host, connection.port)
            session = link.authenticate(authentication(connection.username, password))
            share = session.connectShare(shareName) as? DiskShare
                ?: throw RemoteException("\"$shareName\" não é uma pasta compartilhada")
        } catch (e: Exception) {
            runCatching { client.close() }
            throw e
        }
    }

    private fun authentication(username: String, password: String): AuthenticationContext {
        if (username.isBlank()) return AuthenticationContext.guest()
        val domain = username.substringBefore('\\', "")
        return AuthenticationContext(username.substringAfter('\\'), password.toCharArray(), domain)
    }

    private fun smbPath(path: String): String =
        listOf(basePath, path.trim('/').replace('/', '\\')).filter { it.isNotEmpty() }.joinToString("\\")

    override fun list(path: String): List<RemoteEntry> =
        share.list(smbPath(path))
            .filter { it.fileName != "." && it.fileName != ".." }
            .map {
                RemoteEntry(
                    name = it.fileName,
                    path = joinRemotePath(path, it.fileName),
                    isDirectory = EnumWithValue.EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
                    size = it.endOfFile,
                    lastModified = it.lastWriteTime.toEpochMillis()
                )
            }
            .sortedForDisplay()

    override fun download(path: String, target: OutputStream, onBytes: (Long) -> Unit) {
        open(path, AccessMask.GENERIC_READ, SMB2CreateDisposition.FILE_OPEN).use { file ->
            file.inputStream.use { it.pumpTo(target, onBytes) }
        }
    }

    override fun upload(path: String, source: InputStream, length: Long, onBytes: (Long) -> Unit) {
        open(path, AccessMask.GENERIC_WRITE, SMB2CreateDisposition.FILE_OVERWRITE_IF).use { file ->
            file.outputStream.use { source.pumpTo(it, onBytes) }
        }
    }

    override fun delete(path: String) = share.rm(smbPath(path))

    private fun open(path: String, access: AccessMask, disposition: SMB2CreateDisposition): SmbFile =
        share.openFile(smbPath(path), EnumSet.of(access), null, SMB2ShareAccess.ALL, disposition, null)

    override fun close() {
        runCatching { client.close() }
    }

    private companion object {
        const val TIMEOUT_SECONDS = 30L
    }
}

internal fun smbErrorMessage(e: SMBApiException): String = when (e.status) {
    NtStatus.STATUS_LOGON_FAILURE -> "Usuário ou senha incorretos"
    NtStatus.STATUS_ACCESS_DENIED -> "Acesso negado"
    NtStatus.STATUS_BAD_NETWORK_NAME -> "Compartilhamento não encontrado"
    NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND -> "Pasta não encontrada"
    else -> "Erro SMB: ${e.status}"
}
