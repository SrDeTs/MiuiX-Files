package miuix.files.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import miuix.files.R
import miuix.files.core.model.SortOption
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Menu flutuante do botão "Mais", ancorado acima da barra inferior. */
@Composable
fun EsPopupMenu(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val bottomBarPx = with(density) { 60.dp.roundToPx() } + WindowInsets.navigationBars.getBottom(density)
    val endPx = with(density) { 12.dp.roundToPx() }
    Popup(
        alignment = Alignment.BottomEnd,
        offset = IntOffset(-endPx, -bottomBarPx),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        Column(
            Modifier
                .width(250.dp)
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            content = content
        )
    }
}

@Composable
fun EsMenuRow(text: String, iconRes: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(painterResource(iconRes), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(EsTextPrimary.copy(alpha = 0.85f)))
        Spacer(Modifier.width(12.dp))
        Text(text.uppercase(), fontSize = 13.sp, color = EsTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Diálogo de lista simples, como o "Novo" do original. */
@Composable
fun EsListDialog(title: String, items: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    OverlayDialog(show = true, title = title, onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            items.forEachIndexed { index, (label, action) ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(EsDividerColor))
                Text(
                    label,
                    fontSize = 15.sp,
                    color = EsTextPrimary,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = action).padding(horizontal = 4.dp, vertical = 15.dp)
                )
            }
        }
    }
}

private val VIEW_MODES = listOf(
    "Ícone Grande" to R.drawable.toolbar_view_icon_l,
    "Ícone Médio" to R.drawable.toolbar_view_icon_m,
    "Ícone Pequeno" to R.drawable.toolbar_view_icon_s,
    "Lista Grande" to R.drawable.toolbar_view_list_l,
    "Lista Média" to R.drawable.toolbar_view_list_m,
    "Lista Pequena" to R.drawable.toolbar_view_list_s,
    "Detalhes Grandes" to R.drawable.toolbar_view_detail_l,
    "Detalhes Médios" to R.drawable.toolbar_view_detail_m,
    "Detalhes Pequenos" to R.drawable.toolbar_view_detail_s
)

private class SortColumn(val label: String, val asc: Pair<SortOption, Int>, val desc: Pair<SortOption, Int>)

private val SORT_COLUMNS = listOf(
    SortColumn(
        "Nome",
        SortOption.NAME_ASC to R.drawable.toolbar_sort_name_ascending,
        SortOption.NAME_DESC to R.drawable.toolbar_sort_name_descending
    ),
    SortColumn(
        "Tipo",
        SortOption.TYPE_ASC to R.drawable.toolbar_sort_type_ascending,
        SortOption.TYPE_DESC to R.drawable.toolbar_sort_type_descending
    ),
    SortColumn(
        "Tamanho",
        SortOption.SIZE_ASC to R.drawable.toolbar_sort_size_ascending,
        SortOption.SIZE_DESC to R.drawable.toolbar_sort_size_descending
    ),
    SortColumn(
        "Modificado",
        SortOption.DATE_ASC to R.drawable.toolbar_sort_time_ascending,
        SortOption.DATE_DESC to R.drawable.toolbar_sort_time_descending
    )
)

/** "Visualizar": nove modos de exibição e ordenação por coluna, como no original. */
@Composable
fun EsViewDialog(
    viewMode: Int,
    sort: SortOption,
    onViewMode: (Int) -> Unit,
    onSort: (SortOption) -> Unit,
    onDismiss: () -> Unit
) {
    OverlayDialog(show = true, title = "Visualizar", onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            VIEW_MODES.chunked(3).forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEachIndexed { columnIndex, (label, icon) ->
                        val index = rowIndex * 3 + columnIndex
                        SelectableCell(index == viewMode, Modifier.weight(1f), onClick = { onViewMode(index) }) {
                            ViewIcon(icon)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                label,
                                fontSize = 10.5.sp,
                                color = EsTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            Text(
                "Ordenar",
                fontSize = 12.sp,
                color = EsTextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
            Row(Modifier.fillMaxWidth()) {
                SORT_COLUMNS.forEach { column ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(column.label, fontSize = 11.5.sp, color = EsTextPrimary, maxLines = 1)
                        Spacer(Modifier.height(6.dp))
                        listOf(column.asc, column.desc).forEach { (option, icon) ->
                            SelectableCell(option == sort, Modifier.fillMaxWidth(), onClick = { onSort(option) }) {
                                ViewIcon(icon)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewIcon(iconRes: Int) {
    Image(painterResource(iconRes), null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(EsTextPrimary.copy(alpha = 0.85f)))
}

@Composable
private fun SelectableCell(
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier
            .clip(shape)
            .then(if (selected) Modifier.border(1.dp, MiuixTheme.colorScheme.primary, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}
