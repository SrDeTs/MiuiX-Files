package miuix.files.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import miuix.files.R
import miuix.files.core.model.FileCategory
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.SinkFeedback
import top.yukonga.miuix.kmp.utils.pressable

enum class EsSearchCategory(val label: String, val fileCategory: FileCategory?) {
    ALL("Tudo", null),
    IMAGES("Fotografias", FileCategory.IMAGES),
    AUDIO("Música", FileCategory.AUDIO),
    VIDEOS("Filmes", FileCategory.VIDEOS),
    APPS("APP", FileCategory.APPS),
    DOCUMENTS("Livros", FileCategory.DOCUMENTS)
}

data class EsWindowTab(
    val id: String,
    val title: String,
    val iconRes: Int,
    val tintIcon: Boolean = true,
    val closable: Boolean = true
)

@Composable
fun EsTopHeader(
    tabTitle: String = "Página Inicial",
    onMenuClick: () -> Unit,
    onTabCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
    menuIconRes: Int = R.drawable.toolbar_menu,
    tabs: List<EsWindowTab> = emptyList(),
    activeTabId: String = "",
    onTabSelect: (EsWindowTab) -> Unit = {},
    onTabClose: (EsWindowTab) -> Unit = {},
    onAddTab: (() -> Unit)? = null,
    isSelectionMode: Boolean = false,
    selectedCount: Int = 0,
    totalCount: Int = 0,
    onSelectAll: (() -> Unit)? = null,
    onSelectInterval: (() -> Unit)? = null
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(activeTabId, tabs.size) {
        if (tabs.size > 1) {
            val activeIdx = tabs.indexOfFirst { it.id == activeTabId }
            if (activeIdx == 0) {
                scrollState.animateScrollTo(0)
            } else if (activeIdx == tabs.lastIndex) {
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }
    }

    val activePillBg = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surfaceContainerHighest
    val primaryText = EsTextPrimary
    val secondaryText = EsTextSecondary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(EsTopColor)
            .statusBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!isSelectionMode) {
        // Hamburger Menu Icon (☰) ou Cancelar Seleção (✕)
        val menuInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .pressable(
                    interactionSource = menuInteraction,
                    indication = SinkFeedback()
                )
                .clickable(
                    interactionSource = menuInteraction,
                    indication = null,
                    onClick = onMenuClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(menuIconRes),
                contentDescription = "Menu",
                modifier = Modifier.size(24.dp),
                colorFilter = ColorFilter.tint(primaryText)
            )
        }

        Spacer(modifier = Modifier.width(8.dp))
        }

        if (isSelectionMode) {
            // 1:1 Selection Header: contagem à esquerda; Selecionar Tudo, intervalo e Cancelar à direita
            Text(
                text = if (totalCount > 0) "$selectedCount/$totalCount" else "$selectedCount",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = primaryText,
                modifier = Modifier.weight(1f).padding(start = 4.dp)
            )
            if (onSelectAll != null) {
                val allSelected = totalCount > 0 && selectedCount == totalCount
                SelectionAction(if (allSelected) "Desmarcar" else "Selecionar Tudo", R.drawable.toolbar_checkall, onSelectAll)
            }
            if (onSelectInterval != null) {
                SelectionAction("Selecionar intervalo", R.drawable.toolbar_check_interval, onSelectInterval)
            }
            SelectionAction("Cancelar", R.drawable.toolbar_cancel, onMenuClick)
        } else if (tabs.isEmpty()) {
            // Fallback single Tab Pill Capsule
            val tabInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(activePillBg)
                    .pressable(
                        interactionSource = tabInteraction,
                        indication = SinkFeedback()
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.icon_home_tab_home),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    colorFilter = ColorFilter.tint(primaryText)
                )

                Spacer(modifier = Modifier.width(6.dp))

                Text(
                    text = tabTitle,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = primaryText
                )

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTabCloseClick),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "✕",
                        fontSize = 11.sp,
                        color = secondaryText
                    )
                }
            }
        } else {
            // 1:1 Multi-tab strip matching original ES File Explorer:
            // Active tab shows full pill [icon + title + ✕]; inactive tabs show ONLY standalone icon without pill or label!
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEach { tab ->
                    val isActive = tab.id == activeTabId
                    val tabInteraction = remember { MutableInteractionSource() }
                    if (isActive) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(activePillBg)
                                .pressable(
                                    interactionSource = tabInteraction,
                                    indication = SinkFeedback()
                                )
                                .clickable(
                                    interactionSource = tabInteraction,
                                    indication = null,
                                    onClick = { onTabSelect(tab) }
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(tab.iconRes),
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                colorFilter = if (tab.tintIcon) ColorFilter.tint(primaryText) else null
                            )

                            Spacer(modifier = Modifier.width(6.dp))

                            Text(
                                text = tab.title,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = primaryText
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .clickable { onTabClose(tab) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "✕",
                                    fontSize = 11.sp,
                                    color = secondaryText
                                )
                            }
                        }
                    } else {
                        // 1:1 ES File Explorer inactive tab: standalone icon only (no pill background, no text label)
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .pressable(
                                    interactionSource = tabInteraction,
                                    indication = SinkFeedback()
                                )
                                .clickable(
                                    interactionSource = tabInteraction,
                                    indication = null,
                                    onClick = { onTabSelect(tab) }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(tab.iconRes),
                                contentDescription = tab.title,
                                modifier = Modifier.size(18.dp),
                                colorFilter = if (tab.tintIcon) ColorFilter.tint(secondaryText) else null
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionAction(label: String, iconRes: Int, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = label,
            modifier = Modifier.size(24.dp),
            colorFilter = ColorFilter.tint(EsTextPrimary)
        )
        Text(
            text = label,
            fontSize = 9.sp,
            lineHeight = 10.sp,
            color = EsTextSecondary,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/**
 * 1:1 ES File Explorer Top Search Header:
 * Replaces EsTopHeader when "Procurar" is tapped!
 * [ ☑️◢ ] [ ________input________ ] [ 🔍 ] [ 🌐🔍 ]
 * Tapping [ ☑️◢ ] opens the "Seleccionar uma categoria" dropdown with the 6 icons:
 * [All (dashed check)] [Images] [Music] [Video] [Apps] [Books]
 */
@Composable
fun EsSearchTopHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    selectedCategory: EsSearchCategory,
    onCategorySelect: (EsSearchCategory) -> Unit,
    onSubmitSearch: () -> Unit,
    onWebSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCategoryDropdown by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val primaryColor = EsTextPrimary
    val secondaryLineColor = EsTextSecondary.copy(alpha = 0.85f)
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EsTopColor)
                .statusBarsPadding()
                .padding(start = 10.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Category Selector Button + bottom-right corner triangle indicator (◢)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { showCategoryDropdown = !showCategoryDropdown },
                contentAlignment = Alignment.Center
            ) {
                EsSearchCategoryIcon(
                    category = selectedCategory,
                    tint = primaryColor,
                    modifier = Modifier.size(24.dp)
                )
                // Small bottom-right corner triangle (◢) exactly like original ES
                Canvas(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 1.dp, bottom = 1.dp)
                        .size(7.dp)
                ) {
                    val tri = Path().apply {
                        moveTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        lineTo(0f, size.height)
                        close()
                    }
                    drawPath(tri, color = primaryColor)
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Dark inset text field with bottom bracket/underline [|_____|]
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .background(Color.Black.copy(alpha = 0.18f), RoundedCornerShape(2.dp))
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = primaryColor,
                        fontSize = 15.sp
                    ),
                    cursorBrush = SolidColor(Color(0xFF2CE5F6)),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                        .focusRequester(focusRequester)
                )
                // Classic Android/ES bracketed underline at the bottom of the input box
                Canvas(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(5.dp)
                ) {
                    val lineColor = secondaryLineColor
                    val sw = 1.2.dp.toPx()
                    // Left vertical tick
                    drawLine(lineColor, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = sw)
                    // Bottom horizontal line
                    drawLine(lineColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = sw)
                    // Right vertical tick
                    drawLine(lineColor, Offset(size.width, 0f), Offset(size.width, size.height), strokeWidth = sw)
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Magnifying Glass Icon (🔍)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onSubmitSearch),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.toolbar_search),
                    contentDescription = "Procurar",
                    modifier = Modifier.size(26.dp),
                    colorFilter = ColorFilter.tint(EsTextPrimary)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Globe + Magnifying Glass Icon (🌐🔍)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onWebSearch),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.toolbar_web_search),
                    contentDescription = "Busca Web",
                    modifier = Modifier.size(26.dp),
                    colorFilter = ColorFilter.tint(EsTextPrimary)
                )
            }
        }

        // Dropdown popup "Seleccionar uma categoria" with speech-bubble pointer at top-left
        if (showCategoryDropdown) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val topOffsetPx = WindowInsets.statusBars.getTop(density) + with(density) { 48.dp.roundToPx() }
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, topOffsetPx),
                onDismissRequest = { showCategoryDropdown = false },
                properties = PopupProperties(focusable = true)
            ) {
                val popupSurface = MiuixTheme.colorScheme.surfaceContainerHigh
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                ) {
                    // Upward pointer triangle aligned under the top-left category icon
                    Canvas(
                        modifier = Modifier
                            .padding(start = 20.dp)
                            .size(width = 18.dp, height = 9.dp)
                    ) {
                        val pointer = Path().apply {
                            moveTo(size.width / 2f, 0f)
                            lineTo(size.width, size.height)
                            lineTo(0f, size.height)
                            close()
                        }
                        drawPath(pointer, color = popupSurface)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(popupSurface)
                            .border(0.8.dp, EsDividerColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = "Seleccionar uma categoria",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            color = EsTextPrimary
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EsSearchCategory.entries.forEach { cat ->
                                val isSelected = cat == selectedCategory
                                val iconTint = if (isSelected) Color(0xFF2F9BFF) else EsTextSecondary
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            onCategorySelect(cat)
                                            showCategoryDropdown = false
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    EsSearchCategoryIcon(
                                        category = cat,
                                        tint = iconTint,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EsSearchCategoryIcon(
    category: EsSearchCategory,
    tint: Color,
    modifier: Modifier = Modifier
) {
    when (category) {
        EsSearchCategory.ALL -> {
            // 1:1 Dashed rounded square with checkmark in center
            Canvas(modifier = modifier) {
                val strokeW = 2.dp.toPx()
                val dashLen = 4.5.dp.toPx()
                val gapLen = 3.dp.toPx()
                val inset = strokeW / 2f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokeW, size.height - strokeW),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    style = Stroke(
                        width = strokeW,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashLen, gapLen), 0f)
                    )
                )
                val checkPath = Path().apply {
                    moveTo(size.width * 0.26f, size.height * 0.52f)
                    lineTo(size.width * 0.44f, size.height * 0.70f)
                    lineTo(size.width * 0.75f, size.height * 0.34f)
                }
                drawPath(
                    path = checkPath,
                    color = tint,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
        EsSearchCategory.IMAGES -> {
            Image(
                painter = painterResource(R.drawable.toolbar_image),
                contentDescription = category.label,
                modifier = modifier,
                colorFilter = ColorFilter.tint(tint)
            )
        }
        EsSearchCategory.AUDIO -> {
            Image(
                painter = painterResource(R.drawable.toolbar_music),
                contentDescription = category.label,
                modifier = modifier,
                colorFilter = ColorFilter.tint(tint)
            )
        }
        EsSearchCategory.VIDEOS -> {
            Image(
                painter = painterResource(R.drawable.toolbar_video),
                contentDescription = category.label,
                modifier = modifier,
                colorFilter = ColorFilter.tint(tint)
            )
        }
        EsSearchCategory.APPS -> {
            Image(
                painter = painterResource(R.drawable.toolbar_app),
                contentDescription = category.label,
                modifier = modifier,
                colorFilter = ColorFilter.tint(tint)
            )
        }
        EsSearchCategory.DOCUMENTS -> {
            // 1:1 Open Book icon matching screenshot 4
            Canvas(modifier = modifier) {
                val w = size.width
                val h = size.height
                val leftPage = Path().apply {
                    moveTo(w * 0.10f, h * 0.18f)
                    quadraticTo(w * 0.28f, h * 0.14f, w * 0.47f, h * 0.23f)
                    lineTo(w * 0.47f, h * 0.84f)
                    quadraticTo(w * 0.28f, h * 0.75f, w * 0.10f, h * 0.79f)
                    close()
                }
                val rightPage = Path().apply {
                    moveTo(w * 0.90f, h * 0.18f)
                    quadraticTo(w * 0.72f, h * 0.14f, w * 0.53f, h * 0.23f)
                    lineTo(w * 0.53f, h * 0.84f)
                    quadraticTo(w * 0.72f, h * 0.75f, w * 0.90f, h * 0.79f)
                    close()
                }
                drawPath(leftPage, color = tint)
                drawPath(rightPage, color = tint)
            }
        }
    }
}
