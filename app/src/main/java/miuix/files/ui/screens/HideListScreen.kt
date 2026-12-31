package miuix.files.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import miuix.files.R
import miuix.files.core.model.FileItem
import miuix.files.core.storage.StorageManager
import miuix.files.ui.components.EsCardColor
import miuix.files.ui.components.EsTextPrimary
import miuix.files.ui.components.EsTextSecondary
import miuix.files.ui.theme.MiuiXFilesPreferences
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File

/** Lista de Ocultos 1:1 estilo ES File Explorer (HideListActivity). */
@Composable
fun HideListScreen(
    onBack: () -> Unit,
    onOpenDir: (File) -> Unit,
    onOpenFile: (File) -> Unit
) {
    val context = LocalContext.current
    var unlocked by remember {
        mutableStateOf(!MiuiXFilesPreferences.hasPassword(context))
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    val hiddenPaths = remember(refreshTick) {
        MiuiXFilesPreferences.getHideList(context).sorted()
    }

    BackHandler(onBack = onBack)

    if (!unlocked) {
        EsSubScreen("Lista de Ocultos", onBack) {
            LockScreen(onUnlocked = { unlocked = true })
        }
        return
    }

    EsSubScreen("Lista de Ocultos", onBack) {
        if (hiddenPaths.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Nenhum arquivo oculto", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = EsTextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Selecione arquivos no Explorador e toque em Mais → Ocultar para protegê-los aqui.",
                        fontSize = 12.5.sp,
                        color = EsTextSecondary
                    )
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${hiddenPaths.size} item(ns) oculto(s)", fontSize = 13.sp, color = EsTextSecondary)
                TextButton(
                    text = "Restaurar Todos",
                    onClick = {
                        MiuiXFilesPreferences.clearHideList(context)
                        StorageManager.invalidateCaches()
                        refreshTick++
                        Toast.makeText(context, "Todos os itens restaurados", Toast.LENGTH_SHORT).show()
                    }
                )
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().overScrollVertical(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(hiddenPaths, key = { it }) { path ->
                    val file = File(path)
                    val exists = file.exists()
                    val item = if (exists) FileItem(file) else null
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EsCardColor)
                            .clickable(enabled = exists) {
                                if (file.isDirectory) onOpenDir(file) else onOpenFile(file)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painterResource(
                                when {
                                    !exists -> R.drawable.format_unkown
                                    file.isDirectory -> R.drawable.format_folder
                                    else -> iconFor(item!!)
                                }
                            ),
                            null,
                            Modifier.size(34.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                file.name.ifBlank { path },
                                fontSize = 14.sp,
                                color = EsTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (exists) path else "$path (removido)",
                                fontSize = 11.sp,
                                color = EsTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            text = "Restaurar",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            onClick = {
                                MiuiXFilesPreferences.removeFromHideList(context, path)
                                StorageManager.invalidateCaches()
                                refreshTick++
                                Toast.makeText(context, "${file.name} visível novamente", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            }
        }
    }
}
