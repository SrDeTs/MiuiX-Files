package miuix.files.ui.screens

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import java.io.File
import java.util.Locale

private val VIDEO_EXTS = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v", "flv", "ts")

/**
 * ES Video Player (PopVideoPlayer 1:1):
 * ExoPlayer integrado com gestos de brilho (esquerda), volume (direita), seek horizontal,
 * velocidade de reprodução, trava de tela e navegação entre vídeos da mesma pasta.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(file: File, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val playlist = remember(file.path) {
        val siblings = file.parentFile?.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in VIDEO_EXTS }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
        if (siblings.isEmpty()) listOf(file) else siblings
    }
    var currentIndex by remember(file.path) {
        mutableIntStateOf(playlist.indexOfFirst { it.absolutePath == file.absolutePath }.coerceAtLeast(0))
    }
    val currentFile = playlist.getOrElse(currentIndex) { file }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var screenLocked by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var osdText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(currentFile.path) {
        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(currentFile)))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(isPlaying) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            delay(350)
        }
    }

    LaunchedEffect(osdText) {
        if (osdText != null) {
            delay(1100)
            osdText = null
        }
    }

    BackHandler {
        exoPlayer.stop()
        onBack()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(screenLocked) {
                detectTapGestures(
                    onTap = { showControls = !showControls },
                    onDoubleTap = { offset ->
                        if (screenLocked) return@detectTapGestures
                        if (offset.x < size.width / 2f) {
                            val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                            exoPlayer.seekTo(target)
                            osdText = "⏪ -10s"
                        } else {
                            val target = (exoPlayer.currentPosition + 10_000L).coerceAtMost(exoPlayer.duration.coerceAtLeast(0L))
                            exoPlayer.seekTo(target)
                            osdText = "⏩ +10s"
                        }
                    }
                )
            }
            .pointerInput(screenLocked) {
                var dragMode = 0 // 1 = brightness, 2 = volume, 3 = seek
                var startX = 0f
                detectDragGestures(
                    onDragStart = { start ->
                        if (screenLocked) return@detectDragGestures
                        dragMode = 0
                        startX = start.x
                    },
                    onDrag = { change, dragAmount ->
                        if (screenLocked) return@detectDragGestures
                        change.consume()
                        if (dragMode == 0) {
                            dragMode = if (kotlin.math.abs(dragAmount.x) > kotlin.math.abs(dragAmount.y)) {
                                3
                            } else if (startX < size.width / 2f) {
                                1
                            } else {
                                2
                            }
                        }
                        when (dragMode) {
                            1 -> {
                                val lp = activity?.window?.attributes ?: return@detectDragGestures
                                val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                val next = (cur - dragAmount.y / size.height).coerceIn(0.05f, 1.0f)
                                lp.screenBrightness = next
                                activity.window.attributes = lp
                                osdText = "☀ Brilho ${(next * 100).toInt()}%"
                            }
                            2 -> {
                                val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                val delta = if (dragAmount.y < -18f) 1 else if (dragAmount.y > 18f) -1 else 0
                                if (delta != 0) {
                                    val next = (cur + delta).coerceIn(0, maxVolume)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                    osdText = "🔊 Volume ${(next * 100 / maxVolume)}%"
                                }
                            }
                            3 -> {
                                val deltaMs = (dragAmount.x * 120f).toLong()
                                val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, exoPlayer.duration.coerceAtLeast(0L))
                                exoPlayer.seekTo(target)
                                osdText = "${formatVideoTime(target)} / ${formatVideoTime(durationMs)}"
                            }
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exoPlayer
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (osdText != null) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xBB000000))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(osdText!!, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (showControls) {
            if (!screenLocked) {
                // Top bar
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Color(0x99000000))
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "←",
                        color = Color.White,
                        fontSize = 20.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                exoPlayer.stop()
                                onBack()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        currentFile.name,
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x55FFFFFF))
                            .clickable {
                                val speeds = listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f)
                                val next = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
                                speed = next
                                exoPlayer.playbackParameters = PlaybackParameters(next)
                                osdText = "Velocidade ${next}x"
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("${speed}x", color = Color.White, fontSize = 12.sp)
                    }
                }

                // Bottom bar
                Column(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Color(0x99000000))
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatVideoTime(positionMs), color = Color.White, fontSize = 11.5.sp)
                        Slider(
                            value = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                            onValueChange = { frac ->
                                val target = (frac * durationMs).toLong()
                                exoPlayer.seekTo(target)
                                positionMs = target
                            },
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                        )
                        Text(formatVideoTime(durationMs), color = Color.White, fontSize = 11.5.sp)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "🔒",
                            color = Color.White,
                            fontSize = 18.sp,
                            modifier = Modifier.clickable { screenLocked = true }.padding(8.dp)
                        )
                        Text(
                            "⏮",
                            color = if (currentIndex > 0) Color.White else Color.Gray,
                            fontSize = 22.sp,
                            modifier = Modifier.clickable(enabled = currentIndex > 0) { currentIndex-- }.padding(8.dp)
                        )
                        Text(
                            if (isPlaying) "⏸" else "▶",
                            color = Color.White,
                            fontSize = 26.sp,
                            modifier = Modifier.clickable {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            }.padding(8.dp)
                        )
                        Text(
                            "⏭",
                            color = if (currentIndex < playlist.lastIndex) Color.White else Color.Gray,
                            fontSize = 22.sp,
                            modifier = Modifier.clickable(enabled = currentIndex < playlist.lastIndex) { currentIndex++ }.padding(8.dp)
                        )
                    }
                }
            } else {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(16.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xAA000000))
                        .clickable { screenLocked = false }
                        .padding(12.dp)
                ) {
                    Text("🔓 Desbloquear", color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun formatVideoTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
