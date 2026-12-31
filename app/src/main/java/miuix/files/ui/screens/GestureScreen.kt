package miuix.files.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import miuix.files.ui.components.EsCardColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import miuix.files.ui.theme.MiuiXFilesPreferences
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.hypot

enum class GestureAction(val label: String) {
    DOWNLOADS("Abrir Downloads"),
    IMAGES("Abrir Fotografias"),
    CLEANER("Abrir Cleaner"),
    ANALYZER("Abrir Analis. de Espaço"),
    HIDE_LIST("Abrir Lista de Ocultos"),
    DOWNLOADER("Abrir Downloader"),
    SENDER("Abrir Remetente P2P"),
    SETTINGS("Abrir Configurações")
}

object GestureStore {
    private const val KEY = "es_gesture_bindings"

    fun list(context: Context): Map<String, GestureAction> {
        val raw = MiuiXFilesPreferences.prefs(context).getString(KEY, null)
        if (raw.isNullOrBlank()) {
            return mapOf(
                "D" to GestureAction.DOWNLOADS,
                "R" to GestureAction.ANALYZER,
                "L" to GestureAction.HIDE_LIST,
                "U" to GestureAction.CLEANER
            )
        }
        val out = LinkedHashMap<String, GestureAction>()
        raw.split(';').forEach { entry ->
            val parts = entry.split('=')
            if (parts.size == 2) {
                runCatching { GestureAction.valueOf(parts[1]) }.getOrNull()?.let { out[parts[0]] = it }
            }
        }
        return out
    }

    fun save(context: Context, signature: String, action: GestureAction) {
        val map = list(context).toMutableMap()
        map[signature] = action
        persist(context, map)
    }

    fun remove(context: Context, signature: String) {
        val map = list(context).toMutableMap()
        map.remove(signature)
        persist(context, map)
    }

    private fun persist(context: Context, map: Map<String, GestureAction>) {
        val encoded = map.entries.joinToString(";") { "${it.key}=${it.value.name}" }
        MiuiXFilesPreferences.prefs(context).edit().putString(KEY, encoded).apply()
    }

    /** Converte um traço desenhado em assinatura direcional simples (ex: "R", "L", "DR", "UR", "O"). */
    fun recognizeSignature(points: List<Offset>): String {
        if (points.size < 4) return ""
        val first = points.first()
        val last = points.last()
        var totalLen = 0f
        for (i in 1 until points.size) {
            totalLen += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        }
        if (totalLen < 60f) return ""
        val closeDist = hypot(last.x - first.x, last.y - first.y)
        if (closeDist < totalLen * 0.25f && totalLen > 240f) return "O"

        val dirs = ArrayList<Char>()
        var anchor = points.first()
        for (p in points) {
            val dx = p.x - anchor.x
            val dy = p.y - anchor.y
            if (hypot(dx, dy) >= 55f) {
                val c = if (abs(dx) > abs(dy)) {
                    if (dx > 0) 'R' else 'L'
                } else {
                    if (dy > 0) 'D' else 'U'
                }
                if (dirs.lastOrNull() != c) dirs.add(c)
                anchor = p
            }
        }
        return dirs.take(3).joinToString("")
    }

    fun prettySignature(sig: String): String = sig.map {
        when (it) {
            'R' -> "→"
            'L' -> "←"
            'U' -> "↑"
            'D' -> "↓"
            'O' -> "◯"
            else -> it.toString()
        }
    }.joinToString(" ")
}

/** Gestos 1:1 estilo ES GestureManageActivity: desenhe gestos para executar ações rápidas ou cadastre novos. */
@Composable
fun GestureScreen(
    onBack: () -> Unit,
    onExecuteAction: (GestureAction) -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val bindings = remember(tick) { GestureStore.list(context) }
    val currentStroke = remember { mutableStateListOf<Offset>() }
    var lastSignature by remember { mutableStateOf<String?>(null) }
    var bindDialogSig by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onBack)

    EsSubScreen("Gestos", onBack) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Desenhe um gesto na área abaixo para executar ou cadastrar um atalho:",
                fontSize = 12.5.sp,
                color = EsTextSecondary
            )

            val strokeColor = MiuixTheme.colorScheme.primary
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(EsCardColor)
                    .pointerInput(bindings) {
                        detectDragGestures(
                            onDragStart = { start ->
                                currentStroke.clear()
                                currentStroke.add(start)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                currentStroke.add(change.position)
                            },
                            onDragEnd = {
                                val sig = GestureStore.recognizeSignature(currentStroke.toList())
                                if (sig.isNotEmpty()) {
                                    lastSignature = sig
                                    val mapped = bindings[sig]
                                    if (mapped != null) {
                                        Toast.makeText(context, "Gesto ${GestureStore.prettySignature(sig)} → ${mapped.label}", Toast.LENGTH_SHORT).show()
                                        onExecuteAction(mapped)
                                    } else {
                                        bindDialogSig = sig
                                    }
                                }
                            }
                        )
                    }
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    if (currentStroke.size > 1) {
                        val path = Path().apply {
                            moveTo(currentStroke.first().x, currentStroke.first().y)
                            for (i in 1 until currentStroke.size) lineTo(currentStroke[i].x, currentStroke[i].y)
                        }
                        drawPath(path, strokeColor, style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                Text(
                    lastSignature?.let { "Último gesto: ${GestureStore.prettySignature(it)} ($it)" }
                        ?: "Área de desenho (ex: →, ←, ↑, ↓, ◯, ↓→)",
                    fontSize = 12.sp,
                    color = EsTextSecondary,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp)
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Gestos configurados (${bindings.size})", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = EsTextPrimary)
                if (lastSignature != null) {
                    TextButton(
                        text = "Associar último",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = { bindDialogSig = lastSignature }
                    )
                }
            }

            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(bindings.entries.toList(), key = { it.key }) { (sig, action) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EsCardColor)
                            .clickable { onExecuteAction(action) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            GestureStore.prettySignature(sig),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.width(64.dp)
                        )
                        Text(action.label, fontSize = 13.5.sp, color = EsTextPrimary, modifier = Modifier.weight(1f))
                        TextButton(
                            text = "✕",
                            onClick = {
                                GestureStore.remove(context, sig)
                                tick++
                            }
                        )
                    }
                }
            }
        }
    }

    bindDialogSig?.let { sig ->
        OverlayDialog(
            show = true,
            title = "Associar gesto ${GestureStore.prettySignature(sig)}",
            onDismissRequest = { bindDialogSig = null }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GestureAction.entries.forEach { act ->
                    Text(
                        act.label,
                        fontSize = 14.sp,
                        color = EsTextPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                GestureStore.save(context, sig, act)
                                tick++
                                bindDialogSig = null
                                Toast.makeText(context, "Gesto salvo!", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 8.dp, vertical = 12.dp)
                    )
                }
            }
        }
    }
}
