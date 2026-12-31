package miuix.files.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

data class DiscoveredHost(
    val ip: String,
    val protocol: RemoteProtocol,
    val port: Int
)

/**
 * Scanner de Rede Local (LAN) 1:1 estilo ES File Explorer:
 * varre a sub-rede /24 local em paralelo procurando servidores SMB (445), FTP (21) e SFTP (22).
 */
object LanScanner {

    private val PROBE_PORTS = listOf(
        RemoteProtocol.SMB to 445,
        RemoteProtocol.FTP to 21,
        RemoteProtocol.SFTP to 22
    )

    suspend fun scanSubnet(localIp: String, onProgress: (Float) -> Unit = {}): List<DiscoveredHost> =
        withContext(Dispatchers.IO) {
            val parts = localIp.split(".")
            if (parts.size != 4) return@withContext emptyList()
            val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
            val selfHost = parts[3].toIntOrNull() ?: -1
            val semaphore = Semaphore(48)
            var scanned = 0
            val found = java.util.Collections.synchronizedList(ArrayList<DiscoveredHost>())

            coroutineScope {
                (1..254).filter { it != selfHost }.map { octet ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val candidate = "$prefix.$octet"
                            for ((proto, port) in PROBE_PORTS) {
                                if (isPortOpen(candidate, port, 160)) {
                                    found.add(DiscoveredHost(candidate, proto, port))
                                }
                            }
                            scanned++
                            if (scanned % 12 == 0) {
                                onProgress(scanned / 253f)
                            }
                        }
                    }
                }.awaitAll()
            }
            onProgress(1f)
            found.sortedWith(compareBy({ it.ip }, { it.port }))
        }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean = try {
        Socket().use { sock ->
            sock.connect(InetSocketAddress(ip, port), timeoutMs)
            true
        }
    } catch (_: Exception) {
        false
    }
}
