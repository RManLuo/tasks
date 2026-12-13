package org.tasks.compose.tasklist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlin.math.roundToInt
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.tasks.themes.TasksIcons

// Keep the CSS line box independent of fallback font metrics, including wrapped list names.
internal fun Modifier.reminderLineHeight(height: TextUnit) = layout { measurable, constraints ->
    val text = measurable.measure(constraints)
    val wrapped = text[LastBaseline] - text[FirstBaseline]
    val box = (height.roundToPx() + wrapped).coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(text.width, box) { text.placeRelative(0, Math.floorDiv(box - text.height, 2)) }
}

// Keep successive 25.5sp headings and their margins on the same fractional grid.
internal fun Modifier.reminderGroupBox(index: Int) = layout { measurable, constraints ->
    val label = measurable.measure(constraints)
    val pitch = 27.dp.toPx() + 25.5.sp.toPx() + 3.dp.toPx()
    val unitHeight = ((index + 1) * pitch).roundToInt() - (index * pitch).roundToInt()
    val extraLines = label[LastBaseline] - label[FirstBaseline]
    val height = (unitHeight + extraLines).coerceIn(constraints.minHeight, constraints.maxHeight)
    val top = 27.dp.roundToPx() + Math.floorDiv(height - 30.dp.roundToPx() - label.height, 2)
    layout(label.width, height) { label.placeRelative(0, top) }
}

@OptIn(ExperimentalTextApi::class)
@Composable
internal fun ReminderHomeLayout(
    title: String,
    count: Int?,
    date: String,
    dark: Boolean,
    accent: Color,
    canAdd: Boolean,
    onAdd: () -> Unit,
    sidebar: @Composable (narrow: Boolean, dismiss: () -> Unit) -> Unit,
    clientWidth: androidx.compose.ui.unit.Dp?,
    firstGroupHasHeading: Boolean,
    scroll: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    sync: ReminderSyncControl? = null,
    content: LazyListScope.(Modifier) -> Unit,
) {
    val ink = remember(dark) { ReminderInk(dark) }
    val background = if (dark) Color(0xFF202124) else Color.White
    BoxWithConstraints(Modifier.fillMaxSize().background(background)) {
        val viewport = clientWidth?.coerceAtMost(maxWidth) ?: maxWidth
        val narrow = viewport <= 680.dp
        val edge = if (narrow) 20.dp else (viewport * .05f).coerceIn(25.dp, 84.dp)
        val inset = Modifier.padding(horizontal = edge)
        val titleSize = (viewport.value * .04f).coerceIn(32f, 46f)
        val headingFamily = remember { FontFamily("Microsoft YaHei UI") }
        val heading = TextStyle(fontFamily = headingFamily, fontSize = titleSize.sp, lineHeight = (titleSize * 1.2f).sp,
            lineHeightStyle = reminderLineBox, letterSpacing = (-.035f).em)
        var menuOpen by rememberSaveable(narrow) { mutableStateOf(false) }
        Row(Modifier.fillMaxSize()) {
            if (!narrow) sidebar(false) {}
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = scroll,
                contentPadding = PaddingValues(bottom = if (narrow) 20.dp else 50.dp)) {
                stickyHeader(key = "reminder-toolbar") {
                    Row(Modifier.fillMaxWidth().background(background).then(inset).padding(top = if (narrow) 20.dp else 30.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        if (narrow) ReminderNavButton("展开侧栏", TasksIcons.MENU, ink) { menuOpen = true }
                        ReminderLabel(date, ink.muted, 13, Modifier.weight(1f, fill = false))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            sync?.let { ReminderSyncButton(it, ink, showStatus = !narrow) }
                            if (canAdd) ReminderLabel("＋ 新提醒事项", ink.focus, 13,
                                Modifier.background(ink.side, RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onAdd)
                                    .padding(horizontal = 11.dp, vertical = 6.dp).reminderLineHeight(19.5.sp))
                        }
                    }
                }
                item(key = "reminder-heading") {
                    // The first group supplies the larger of the two adjacent CSS margins (27 vs 17).
                    Row(inset.fillMaxWidth().padding(top = if (narrow) 24.dp else 32.dp,
                        bottom = if (firstGroupHasHeading) 0.dp else 17.dp).reminderLineHeight(heading.lineHeight)) {
                        Text(title, Modifier.weight(1f).alignByBaseline(), color = accent, style = heading, fontWeight = FontWeight.Bold)
                        count?.let { Text(it.toString(), Modifier.alignByBaseline(), color = accent, style = heading, fontWeight = FontWeight(350)) }
                    }
                }
                content(inset)
            }
        }
        if (narrow && menuOpen) {
            val dismiss = { menuOpen = false }
            Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width((viewport - 44.dp).coerceIn(1.dp, 280.dp)).fillMaxHeight().background(ink.side)) {
                        ReminderNavButton("收起侧栏", TasksIcons.ARROW_BACK, ink, Modifier.padding(start = 18.dp, top = 16.dp), dismiss)
                        sidebar(true, dismiss)
                    }
                    Spacer(Modifier.weight(1f).fillMaxHeight().clickable(interactionSource = null, indication = null,
                        onClickLabel = "收起侧栏", onClick = dismiss))
                }
            }
        }
    }
}
