package miuix.files.core.net

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import miuix.files.R
import miuix.files.ui.theme.MiuiXFilesPreferences
import java.net.BindException
import java.net.Inet4Address
import java.net.NetworkInterface

sealed interface FtpServerStatus {
    data object Stopped : FtpServerStatus
    data class Running(val address: String) : FtpServerStatus
    data class Failed(val message: String) : FtpServerStatus
}

/** Primeiro plano do servidor FTP e das transferências: sem ele, o Android congela o app em segundo plano. */
class NetworkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var server: LocalFtpServer? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Rede", NotificationManager.IMPORTANCE_LOW)
        )
        scope.launch {
            TransferManager.transfers.sample(NOTIFICATION_INTERVAL_MS).collectLatest { refresh() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Precisa vir antes de qualquer falha: o sistema encerra o app se o serviço não entrar em primeiro plano
        goForeground()
        when (intent?.action) {
            ACTION_START_FTP -> startServer()
            ACTION_STOP_FTP -> stopServer()
        }
        refresh()
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startServer() {
        if (server != null) return
        val prefs = MiuiXFilesPreferences.prefs(this)
        val port = prefs.getInt(MiuiXFilesPreferences.KEY_FTP_PORT, MiuiXFilesPreferences.DEFAULT_FTP_PORT)
        val netLock = prefs.getBoolean(MiuiXFilesPreferences.KEY_NET_LOCK, false) && MiuiXFilesPreferences.hasPassword(this)
        val instance = LocalFtpServer(
            root = MiuiXFilesPreferences.ftpServerRoot(this),
            port = port,
            username = prefs.getString(MiuiXFilesPreferences.KEY_FTP_USERNAME, null),
            password = ConnectionStore.ftpServerPassword(this),
            allowAnonymous = !netLock && prefs.getBoolean(MiuiXFilesPreferences.KEY_FTP_ANONYMOUS, false)
        )
        try {
            instance.start()
        } catch (e: BindException) {
            _ftpStatus.value = FtpServerStatus.Failed("Porta $port indisponível")
            return
        } catch (e: Exception) {
            _ftpStatus.value = FtpServerStatus.Failed(describeError(e))
            return
        }
        server = instance
        @Suppress("DEPRECATION")
        wifiLock = getSystemService(WifiManager::class.java)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "miuix:ftp")
            ?.apply { acquire() }
        _ftpStatus.value = FtpServerStatus.Running("ftp://${localIpv4Address()}:$port")
    }

    private fun stopServer() {
        server?.close()
        server = null
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
        _ftpStatus.value = FtpServerStatus.Stopped
    }

    private fun refresh() {
        if (server == null && TransferManager.transfers.value.none { it.isActive }) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val active = TransferManager.transfers.value.filter { it.isActive }
        val status = _ftpStatus.value as? FtpServerStatus.Running
        // Mesmo intent do launcher: volta à tarefa aberta em vez de criar outra Activity
        val open = PendingIntent.getActivity(
            this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ethernet)
            .setContentIntent(open)
            .setOngoing(true)
            .setContentTitle(if (status != null) "Servidor FTP ativo" else "Transferindo arquivos")
        val current = active.firstOrNull()
        when {
            status != null && active.isNotEmpty() -> builder.setContentText("${status.address} • ${active.size} transferência(s)")
            status != null -> builder.setContentText(status.address)
            current != null -> builder.setContentText("${current.name} • ${active.size} na fila")
                .setProgress(100, (current.progress * 100).toInt(), current.total <= 0)
        }
        if (status != null) {
            val stop = PendingIntent.getService(
                this, 1, Intent(this, NetworkService::class.java).setAction(ACTION_STOP_FTP), PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(Notification.Action.Builder(null, "Parar", stop).build())
        }
        return builder.build()
    }

    /** Sair pelas Recentes não chama o onDestroy da Activity. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (closeOnExit(this)) {
            stopServer()
            refresh()
        }
    }

    /** Android 15+: limite de 6 horas para serviços dataSync. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopServer()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (server != null) stopServer()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "network"
        private const val NOTIFICATION_ID = 7001
        private const val NOTIFICATION_INTERVAL_MS = 1_000L
        private const val ACTION_START_FTP = "miuix.files.action.START_FTP"
        private const val ACTION_STOP_FTP = "miuix.files.action.STOP_FTP"

        private val _ftpStatus = MutableStateFlow<FtpServerStatus>(FtpServerStatus.Stopped)
        val ftpStatus: StateFlow<FtpServerStatus> = _ftpStatus

        private fun start(context: Context, action: String?) {
            ContextCompat.startForegroundService(
                context, Intent(context, NetworkService::class.java).setAction(action)
            )
        }

        fun startFtp(context: Context) = start(context, ACTION_START_FTP)

        fun stopFtp(context: Context) {
            if (_ftpStatus.value is FtpServerStatus.Running) start(context, ACTION_STOP_FTP)
            else _ftpStatus.value = FtpServerStatus.Stopped
        }

        /** Chamar logo após enfileirar, com o app em primeiro plano. */
        fun keepTransfersAlive(context: Context) = start(context, null)

        fun closeOnExit(context: Context): Boolean =
            MiuiXFilesPreferences.prefs(context).getBoolean(MiuiXFilesPreferences.KEY_FTP_CLOSE_ON_EXIT, true)
    }
}

/** IPv4 da rede local, com preferência pelo Wi-Fi. */
fun localIpv4Address(): String {
    var fallback: String? = null
    runCatching {
        for (intf in NetworkInterface.getNetworkInterfaces()) {
            for (addr in intf.inetAddresses) {
                if (addr.isLoopbackAddress || addr !is Inet4Address) continue
                val host = addr.hostAddress ?: continue
                if (intf.name.startsWith("wlan") || intf.name.startsWith("ap")) return host
                fallback = fallback ?: host
            }
        }
    }
    return fallback ?: "127.0.0.1"
}
