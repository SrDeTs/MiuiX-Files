package miuix.files.core.net

import com.hierynomus.mssmb2.SMBApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicLong

enum class TransferDirection { DOWNLOAD, UPLOAD }
enum class TransferState { QUEUED, RUNNING, DONE, FAILED, CANCELED }

data class Transfer(
    val id: Long,
    val connectionId: String,
    val remoteDir: String,
    val name: String,
    val direction: TransferDirection,
    val total: Long,
    val done: Long = 0,
    val state: TransferState = TransferState.QUEUED,
    val error: String? = null
) {
    val isActive get() = state == TransferState.QUEUED || state == TransferState.RUNNING
    val progress get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** Fila única de transferências, independente das telas: uma por vez, cada uma com conexão própria. */
object TransferManager {
    private const val PROGRESS_INTERVAL_MS = 150L
    private const val PARTIAL_SUFFIX = ".part"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Semaphore(1)
    private val ids = AtomicLong()
    private val jobs = HashMap<Long, Job>()
    private val _transfers = MutableStateFlow<List<Transfer>>(emptyList())
    val transfers: StateFlow<List<Transfer>> = _transfers

    fun download(
        connection: RemoteConnection,
        password: String,
        entry: RemoteEntry,
        targetDir: File,
        onSaved: (File) -> Unit = {}
    ) {
        val transfer = Transfer(
            ids.incrementAndGet(), connection.id, parentRemotePath(entry.path), entry.name,
            TransferDirection.DOWNLOAD, entry.size
        )
        enqueue(transfer) { progress ->
            targetDir.mkdirs()
            val name = uniqueFileName(entry.name) { File(targetDir, it).exists() }
            val partial = File(targetDir, name + PARTIAL_SUFFIX)
            val saved = File(targetDir, name)
            try {
                openRemoteClient(connection, password).use { client ->
                    partial.outputStream().use { client.download(entry.path, it, progress) }
                }
                if (!partial.renameTo(saved)) throw IOException("Falha ao salvar $name")
            } finally {
                partial.delete()
            }
            onSaved(saved)
        }
    }

    /** O nome final é escolhido na hora do envio para nunca sobrescrever um arquivo remoto. */
    fun upload(
        connection: RemoteConnection,
        password: String,
        remoteDir: String,
        name: String,
        length: Long,
        open: () -> InputStream
    ) {
        val transfer = Transfer(
            ids.incrementAndGet(), connection.id, remoteDir, name, TransferDirection.UPLOAD, length
        )
        enqueue(transfer) { progress ->
            openRemoteClient(connection, password).use { client ->
                val taken = client.list(remoteDir).mapTo(HashSet()) { it.name }
                val path = joinRemotePath(remoteDir, uniqueFileName(name, taken::contains))
                try {
                    open().use { client.upload(path, it, length, progress) }
                } catch (e: Throwable) {
                    // Conexão própria para limpar: a do envio pode estar no meio do comando
                    runCatching { openRemoteClient(connection, password).use { it.delete(path) } }
                    throw e
                }
            }
        }
    }

    fun cancel(id: Long) {
        synchronized(jobs) { jobs[id] }?.cancel()
    }

    fun clearFinished() = _transfers.update { list -> list.filter { it.isActive } }

    private fun enqueue(transfer: Transfer, body: suspend CoroutineScope.((Long) -> Unit) -> Unit) {
        _transfers.update { it + transfer }
        val job = scope.launch {
            try {
                queue.withPermit {
                    change(transfer.id) { it.copy(state = TransferState.RUNNING) }
                    val context = currentCoroutineContext()
                    var lastUpdate = 0L
                    body { bytes ->
                        context.ensureActive()
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= PROGRESS_INTERVAL_MS) {
                            lastUpdate = now
                            change(transfer.id) { it.copy(done = bytes) }
                        }
                    }
                }
                change(transfer.id) { it.copy(state = TransferState.DONE, done = it.total) }
            } catch (e: CancellationException) {
                change(transfer.id) { it.copy(state = TransferState.CANCELED) }
            } catch (e: Exception) {
                change(transfer.id) { it.copy(state = TransferState.FAILED, error = describeError(e)) }
            } finally {
                synchronized(jobs) { jobs.remove(transfer.id) }
            }
        }
        synchronized(jobs) { if (job.isActive) jobs[transfer.id] = job }
    }

    private fun change(id: Long, transform: (Transfer) -> Transfer) =
        _transfers.update { list -> list.map { if (it.id == id) transform(it) else it } }
}

fun describeError(e: Throwable): String = when (e) {
    is RemoteException -> e.message.orEmpty()
    is SMBApiException -> smbErrorMessage(e)
    is UnknownHostException -> "Servidor não encontrado"
    is ConnectException, is SocketTimeoutException -> "Sem resposta do servidor"
    else -> e.cause?.takeIf { it !== e }?.let(::describeError)
        ?: e.message?.takeIf { it.isNotBlank() }
        ?: "Falha na conexão"
}
