package org.tasks.compose.tasklist

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.tasks.compose.components.SymbolIcon
import org.tasks.themes.TasksIcons
import kotlin.math.roundToInt

internal enum class ReminderSmartView(val label: String, val tint: Color) {
    Today("今天", Color(0xFF096BC9)),
    Scheduled("计划", Color(0xFFBA443C)),
    All("全部", Color(0xFF515969)),
    Completed("已完成", Color(0xFF546673)),
}

internal data class ReminderSmartTile<F : Any>(val view: ReminderSmartView, val filter: F, val count: Int?)
internal data class ReminderListItem<F : Any>(val filter: F, val label: String, val count: Int?, val tint: Color)

internal class ReminderInk(dark: Boolean) {
    val side = if (dark) Color(0xFF28292D) else Color(0xFFF2F3F5)
    val tile = if (dark) Color(0xFF36373D) else Color.White
    val text = if (dark) Color(0xFFF3F4F5) else Color(0xFF24252A)
    val muted = if (dark) Color(0xFFB1B4BF) else Color(0xFF636873)
    val line = if (dark) Color(0xFF424349) else Color(0xFFDEDFE4)
    val wash = if (dark) Color(0xFF393B42) else Color(0xFFE5E7EC)
    val focus = if (dark) Color(0xFF72B7FF) else Color(0xFF0968C9)
}

@Composable
internal fun Modifier.reminderFocus(source: MutableInteractionSource, color: Color, radius: Int): Modifier {
    val focused by source.collectIsFocusedAsState()
    return if (focused) border(2.dp, color, RoundedCornerShape(radius.dp)) else this
}

@Composable
internal fun ReminderNavigationGlyph(path: String, tint: Color) {
    val outline = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            drawPath(outline, tint, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

internal const val REMINDER_CHECK_PATH = "M4 12l5 5L20 6"
private const val CALENDAR = "M4 9h16 M7 3v4m10-4v4 M4 5h16v15H4z "
private val ReminderSmartView.path get() = when (this) {
    ReminderSmartView.Today -> CALENDAR + "M10 13h4"
    ReminderSmartView.Scheduled -> CALENDAR + "M8 13h1m3 0h1m3 0h1"
    ReminderSmartView.All -> "M3 13l3-7h12l3 7v6H3z M3 13h5l2 3h4l2-3h5"
    ReminderSmartView.Completed -> REMINDER_CHECK_PATH
}

internal val reminderLineBox = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

@Composable
internal fun ReminderLabel(text: String, color: Color, size: Int, modifier: Modifier = Modifier,
                          weight: FontWeight = FontWeight.Normal, lineHeight: Float = size * 1.5f) {
    Text(text, modifier, color = color, style = TextStyle(fontSize = size.sp, lineHeight = lineHeight.sp, lineHeightStyle = reminderLineBox, fontWeight = weight))
}

@Composable
internal fun ReminderNavButton(label: String, icon: String, ink: ReminderInk, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovering by source.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    Row(modifier.clip(shape).background(if (hovering) ink.wash else ink.tile).border(1.dp, ink.line, shape)
        .reminderFocus(source, ink.focus, 8).clickable(source, null, role = Role.Button, onClick = onClick)
        .heightIn(min = 32.dp).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        SymbolIcon(icon, null, Modifier.size(16.dp), tint = ink.text)
        ReminderLabel(label, ink.text, 13)
    }
}

/** The parent supplies stable filter keys and counts (null when unknown), and owns search and navigation. */
@Composable
internal fun <F : Any> ReminderNavigation(
    smartTiles: List<ReminderSmartTile<F>>,
    lists: List<ReminderListItem<F>>,
    selectedFilter: F?,
    query: String,
    darkTheme: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectFilter: (F) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    narrow: Boolean = false,
    restoreSettingsFocus: Boolean = false,
    onSettingsFocusRestored: () -> Unit = {},
) {
    val ink = remember(darkTheme) { ReminderInk(darkTheme) }
    val width = if (narrow) Modifier.fillMaxWidth() else Modifier.width(270.dp).fillMaxHeight()
    Column(modifier.then(width).background(ink.side).drawBehind {
        val x = size.width - 0.5.dp.toPx()
        drawLine(ink.line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
    }.verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 19.dp, top = 28.dp, bottom = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.background(ink.tile, RoundedCornerShape(8.dp)).border(1.dp, ink.line, RoundedCornerShape(8.dp))
                .padding(horizontal = 7.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (color in listOf(Color(0xFFEC5A50), Color(0xFF3484DE), Color(0xFFE5A027))) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Spacer(Modifier.size(4.dp).background(color, CircleShape))
                        Spacer(Modifier.size(10.dp, 4.dp).background(ink.line, RoundedCornerShape(2.dp)))
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            ReminderLabel("提醒事项", ink.text, 16, Modifier.weight(1f), FontWeight.Bold)
            val opener = remember { FocusRequester() }
            LaunchedEffect(restoreSettingsFocus) {
                if (restoreSettingsFocus && opener.requestFocus()) onSettingsFocusRestored()
            }
            ReminderNavButton("设置", TasksIcons.SETTINGS, ink, Modifier.focusRequester(opener), onSettings)
        }
        Spacer(Modifier.height(if (narrow) 10.dp else 24.dp))
        val search = remember { MutableInteractionSource() }
        BasicTextField(query, onQueryChange, modifier = Modifier.fillMaxWidth().background(ink.wash, RoundedCornerShape(8.dp))
            .reminderFocus(search, ink.focus, 8).semantics { contentDescription = "搜索所有提醒事项" },
            singleLine = true, interactionSource = search, cursorBrush = SolidColor(ink.focus),
            textStyle = TextStyle(color = ink.text, fontSize = 15.sp, lineHeight = 22.5.sp), decorationBox = { input ->
                Row(Modifier.heightIn(min = 39.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ReminderNavigationGlyph("M16 10a6 6 0 1 1-12 0a6 6 0 1 1 12 0 M15 15l5 5", ink.muted)
                    Spacer(Modifier.width(7.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) ReminderLabel("搜索提醒事项", ink.muted, 15)
                        input()
                    }
                }
            })
        Spacer(Modifier.height(if (narrow) 14.dp else 23.dp))
        val ordered = remember(smartTiles) { smartTiles.sortedBy { it.view.ordinal }.chunked(2) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((rowIndex, pair) in ordered.withIndex()) {
                // Snap the grid track once instead of accumulating rounding from both text rows.
                val bottomInset = with(LocalDensity.current) {
                    val header = maxOf(28.dp.toPx(), 28.75.sp.toPx())
                    val pitch = 27.dp.toPx() + header + 22.5.sp.toPx()
                    val height = ((rowIndex + 1) * pitch).roundToInt() - (rowIndex * pitch).roundToInt()
                    (height - 11.dp.roundToPx() - header.roundToInt() - 5.dp.roundToPx() - 22.5.sp.roundToPx()).coerceAtLeast(0).toDp()
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tile in pair) {
                        val active = query.isBlank() && selectedFilter == tile.filter
                        val source = remember(tile.filter) { MutableInteractionSource() }
                        val foreground = if (active) Color.White else ink.text
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (active) tile.view.tint else ink.tile)
                            .reminderFocus(source, if (active) Color.White else ink.focus, 11)
                            .selectable(active, source, null, role = Role.Button) { onSelectFilter(tile.filter) }
                            .padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = bottomInset)) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Box(Modifier.size(28.dp).background(if (active) Color.White else tile.view.tint, CircleShape), contentAlignment = Alignment.Center) {
                                    ReminderNavigationGlyph(tile.view.path, if (active) tile.view.tint else Color.White)
                                }
                                tile.count?.let { ReminderLabel(it.toString(), foreground, 23, weight = FontWeight.Bold, lineHeight = 28.75f) }
                            }
                            Spacer(Modifier.height(5.dp))
                            ReminderLabel(tile.view.label, foreground, 15, weight = FontWeight.SemiBold)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(if (narrow) 14.dp else 32.dp))
        ReminderLabel("我的清单", ink.muted, 13, Modifier.padding(horizontal = 10.dp), FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        for (item in lists) {
            val source = remember(item.filter) { MutableInteractionSource() }
            val hovering by source.collectIsHoveredAsState()
            val active = query.isBlank() && item.filter == selectedFilter
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (active || hovering) ink.wash else Color.Transparent)
                .reminderFocus(source, ink.focus, 8).selectable(active, source, null, role = Role.Button) { onSelectFilter(item.filter) }
                .padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(24.dp).background(item.tint, CircleShape), contentAlignment = Alignment.Center) {
                    ReminderNavigationGlyph("M9 6h11M9 12h11M9 18h11M4 6h.1M4 12h.1M4 18h.1", Color.White)
                }
                ReminderLabel(item.label, ink.text, 15, Modifier.weight(1f))
                item.count?.let { ReminderLabel(it.toString(), ink.muted, 13) }
            }
        }
    }
}
