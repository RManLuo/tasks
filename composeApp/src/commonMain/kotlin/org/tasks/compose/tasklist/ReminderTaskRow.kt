package org.tasks.compose.tasklist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Date formatting and persistence belong to the caller. Toggling the circle never opens the editor. */
@Composable
internal fun ReminderTaskRow(
    title: String,
    completed: Boolean,
    accent: Color,
    darkTheme: Boolean,
    onCompletedChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    notes: String? = null,
    dueLabel: String? = null,
    listLabel: String? = null,
    compact: Boolean = false,
    indexInGroup: Int = 0,
) {
    val ink = remember(darkTheme) { ReminderInk(darkTheme) }
    val inset = if (compact) 6.dp else 12.dp
    // Snap the CSS border down to whole physical pixels before Compose rounds it up.
    val outline = with(LocalDensity.current) { 1.6.dp.toPx().toInt().coerceAtLeast(1).toDp() }
    val check = remember { MutableInteractionSource() }
    val body = remember { MutableInteractionSource() }
    val hovering by check.collectIsHoveredAsState()
    Row(modifier.fillMaxWidth()) {
        Box(Modifier.width(35.dp).heightIn(min = 40.dp).reminderFocus(check, ink.focus, 5)
            .toggleable(completed, check, null, role = Role.Checkbox, onValueChange = onCompletedChange)
            .semantics { contentDescription = if (completed) "恢复 $title" else "完成 $title" }
            .padding(top = inset + 2.dp)) {
            Box(Modifier.size(23.dp).then(when {
                completed -> Modifier.background(accent, CircleShape)
                hovering -> Modifier.background(ink.side, CircleShape).border(outline, accent, CircleShape)
                else -> Modifier.border(outline, ink.muted, CircleShape)
            }), contentAlignment = Alignment.Center) {
                if (completed) ReminderNavigationGlyph(REMINDER_CHECK_PATH, Color.White)
            }
        }
        Column(Modifier.weight(1f)) {
            Layout(modifier = Modifier.fillMaxWidth().reminderFocus(body, ink.focus, 4)
                .clickable(body, null, role = Role.Button, onClick = onEdit), content = {
                Text(title, color = if (completed) ink.muted else ink.text, style = TextStyle(
                    fontSize = 17.sp, lineHeight = 25.5.sp, lineHeightStyle = reminderLineBox, fontWeight = FontWeight.Medium,
                    textDecoration = if (completed) TextDecoration.LineThrough else TextDecoration.None,
                ))
                if (!notes.isNullOrBlank()) ReminderLabel(notes, ink.muted, 15, Modifier.padding(top = 3.dp))
                val metadata = listOfNotNull(dueLabel, listLabel).filter { it.isNotBlank() }.joinToString(" · ")
                if (metadata.isNotEmpty()) Text(metadata, Modifier.padding(top = 3.dp), color = ink.muted,
                    style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.75.sp, lineHeightStyle = reminderLineBox))
            }) { children, constraints ->
                val boxes = children.map { it.measure(constraints.copy(minHeight = 0, minWidth = 0)) }
                val top = inset.roundToPx()
                val contentEnd = top + boxes.sumOf { it.height }
                val natural = contentEnd + top
                val height = if (boxes.size == 2 && notes.isNullOrBlank() && boxes.all { it[FirstBaseline] == it[LastBaseline] }) {
                    // Round successive row boundaries, not each CSS line box and gap separately.
                    val pitch = 2 * inset.toPx() + 25.5.sp.toPx() + 3.dp.toPx() + 18.75.sp.toPx() + 1.dp.toPx()
                    val end = ((indexInGroup + 1) * pitch.toDouble()).roundToInt()
                    val start = (indexInGroup * pitch.toDouble()).roundToInt()
                    (end - start - 1.dp.roundToPx()).coerceAtLeast(contentEnd)
                } else natural
                layout(constraints.maxWidth, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
                    var y = top
                    boxes.forEach { it.placeRelative(0, y); y += it.height }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ink.line)
        }
    }
}
