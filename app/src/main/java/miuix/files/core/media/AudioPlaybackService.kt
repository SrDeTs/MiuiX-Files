package miuix.files.core.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import miuix.files.MainActivity
import miuix.files.R
import java.io.File

data class AudioPlaybackState(
    val playlist: List<File> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    val currentFile: File? get() = playlist.getOrNull(currentIndex)
}

/**
 * Serviço de áudio em segundo plano 1:1 estilo ES AudioPlayerService:
 * mantém reprodução com notificação persistente, fila/playlist da pasta, próximo/anterior e controles.
 */
class AudioPlaybackService : Service() {

    private var player: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val exo = ExoPlayer.Builder(this).build().apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    syncState()
                    updateNotification()
                }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    syncState()
                    updateNotification()
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    syncState()
                }
            })
        }
        player = exo
        activeInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_LIST -> {
                val paths = intent.getStringArrayListExtra(EXTRA_PATHS).orEmpty()
                val startIdx = intent.getIntExtra(EXTRA_INDEX, 0)
                val files = paths.map(::File).filter { it.exists() }
                if (files.isNotEmpty()) {
                    playlistFiles = files
                    player?.apply {
                        setMediaItems(files.map { MediaItem.fromUri(Uri.fromFile(it)) }, startIdx.coerceIn(0, files.lastIndex), 0L)
                        prepare()
                        play()
                    }
                    syncState()
                    startForeground(NOTIFICATION_ID, buildNotification())
                }
            }
            ACTION_TOGGLE -> {
                player?.let { if (it.isPlaying) it.pause() else it.play() }
                syncState()
                updateNotification()
            }
            ACTION_NEXT -> {
                player?.seekToNextMediaItem()
                syncState()
                updateNotification()
            }
            ACTION_PREV -> {
                player?.seekToPreviousMediaItem()
                syncState()
                updateNotification()
            }
            ACTION_STOP -> {
                player?.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    fun seekTo(ms: Long) {
        player?.seekTo(ms)
        syncState()
    }

    fun playIndex(index: Int) {
        player?.seekTo(index.coerceIn(0, (playlistFiles.size - 1).coerceAtLeast(0)), 0L)
        player?.play()
        syncState()
        updateNotification()
    }

    fun toggleRepeat() {
        val exo = player ?: return
        exo.repeatMode = when (exo.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        syncState()
    }

    fun toggleShuffle() {
        val exo = player ?: return
        exo.shuffleModeEnabled = !exo.shuffleModeEnabled
        syncState()
    }

    fun pollProgress() {
        syncState()
    }

    private fun syncState() {
        val exo = player ?: return
        _state.value = AudioPlaybackState(
            playlist = playlistFiles,
            currentIndex = exo.currentMediaItemIndex.coerceIn(0, (playlistFiles.size - 1).coerceAtLeast(0)),
            isPlaying = exo.isPlaying,
            repeatMode = exo.repeatMode,
            shuffle = exo.shuffleModeEnabled,
            positionMs = exo.currentPosition.coerceAtLeast(0L),
            durationMs = exo.duration.coerceAtLeast(0L)
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Reprodutor de Áudio", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    private fun servicePendingIntent(action: String, code: Int): PendingIntent {
        val i = Intent(this, AudioPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildNotification(): Notification {
        val st = _state.value
        val title = st.currentFile?.nameWithoutExtension ?: "Reprodutor de Áudio"
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.format_music)
            .setContentTitle(title)
            .setContentText(if (st.isPlaying) "Reproduzindo em segundo plano" else "Pausado")
            .setContentIntent(openIntent)
            .setOngoing(st.isPlaying)
            .addAction(android.R.drawable.ic_media_previous, "Anterior", servicePendingIntent(ACTION_PREV, 1))
            .addAction(
                if (st.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (st.isPlaying) "Pausar" else "Tocar",
                servicePendingIntent(ACTION_TOGGLE, 2)
            )
            .addAction(android.R.drawable.ic_media_next, "Próxima", servicePendingIntent(ACTION_NEXT, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Fechar", servicePendingIntent(ACTION_STOP, 4))
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        activeInstance = null
        player?.release()
        player = null
        _state.value = AudioPlaybackState()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "miuix_audio_player"
        private const val NOTIFICATION_ID = 4402
        const val ACTION_PLAY_LIST = "miuix.files.audio.PLAY_LIST"
        const val ACTION_TOGGLE = "miuix.files.audio.TOGGLE"
        const val ACTION_NEXT = "miuix.files.audio.NEXT"
        const val ACTION_PREV = "miuix.files.audio.PREV"
        const val ACTION_STOP = "miuix.files.audio.STOP"
        const val EXTRA_PATHS = "paths"
        const val EXTRA_INDEX = "index"

        private var playlistFiles: List<File> = emptyList()
        @Volatile
        var activeInstance: AudioPlaybackService? = null
            private set

        private val _state = MutableStateFlow(AudioPlaybackState())
        val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

        fun play(context: Context, files: List<File>, startIndex: Int) {
            val i = Intent(context, AudioPlaybackService::class.java).apply {
                action = ACTION_PLAY_LIST
                putStringArrayListExtra(EXTRA_PATHS, ArrayList(files.map { it.absolutePath }))
                putExtra(EXTRA_INDEX, startIndex)
            }
            ContextCompat.startForegroundService(context, i)
        }

        fun sendAction(context: Context, action: String) {
            val i = Intent(context, AudioPlaybackService::class.java).setAction(action)
            context.startService(i)
        }
    }
}
