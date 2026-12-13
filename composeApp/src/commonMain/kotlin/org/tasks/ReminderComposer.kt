package org.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.plus
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.koinInject
import org.tasks.api.ApiQueryEngine
import org.tasks.api.ApiWriter
import org.tasks.compose.components.SymbolIcon
import org.tasks.compose.pickers.QuickPickTimes
import org.tasks.compose.pickers.DatePickerDialog
import org.tasks.compose.pickers.TimePickerDialog
import org.tasks.compose.tasklist.ReminderInk
import org.tasks.compose.tasklist.ReminderLabel
import org.tasks.compose.tasklist.reminderLineBox
import org.tasks.compose.tasklist.reminderFocus
import org.tasks.themes.TasksIcons
import org.tasks.time.DateTimeUtils2.currentTimeMillis

private class ComposerSubmission(private val store: ReminderComposerStore, private val scope: CoroutineScope) {
    var saving by mutableStateOf(false)
        private set
    var uncertain by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
    val locked get() = saving || uncertain

    fun submit(draft: ReminderComposerDraft, onSaved: (Long, Long) -> Unit) {
        if (locked) return
        saving = true
        message = ""
        scope.launch {
            try {
                when (val result = store.create(draft)) {
                    is ReminderComposerResult.Saved -> onSaved(result.taskId, result.listId)
                    is ReminderComposerResult.Rejected -> message = result.message
                    is ReminderComposerResult.Unconfirmed -> {
                        uncertain = true
                        val id = result.taskId?.let { "（ID $it）" }.orEmpty()
                        message = "无法确认是否已保存$id，请先核对目标清单，不要重复添加"
                    }
                }
            } finally { saving = false }
        }
    }
}

@Composable
private fun rememberComposerSubmission(): ComposerSubmission {
    val engine = koinInject<ApiQueryEngine>()
    val writer = koinInject<ApiWriter>()
    val scope = rememberCoroutineScope()
    return remember(engine, writer, scope) { ComposerSubmission(ReminderComposerStore(engine, writer), scope) }
}

private fun Modifier.submitOnEnter(value: TextFieldValue, submit: () -> Unit) = onPreviewKeyEvent {
    if ((it.key == Key.Enter || it.key == Key.NumPadEnter) && it.type == KeyEventType.KeyDown && value.composition == null) {
        submit()
        true
    } else false
}

internal fun nextPresetDate(now: LocalDateTime, time: LocalTime): LocalDate =
    if (time > now.time) now.date else now.date.plus(1, DateTimeUnit.DAY)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderInlineComposer(
    lists: List<ReminderComposerList>, initialListId: Long?, initialDate: LocalDate?, dark: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    quickTimes: QuickPickTimes = QuickPickTimes(),
    places: List<Pair<Long, String>> = emptyList(),
    onCreated: (taskId: Long, listId: Long) -> Unit,
) {
    val ink = remember(dark) { ReminderInk(dark) }
    val submission = rememberComposerSubmission()
    var title by remember { mutableStateOf(TextFieldValue()) }
    var notes by remember { mutableStateOf(TextFieldValue()) }
    var listId by remember { mutableStateOf(initialListId) }
    var dateText by remember { mutableStateOf(initialDate?.toString().orEmpty().replace('-', '/')) }
    var timeText by remember { mutableStateOf("") }
    var dateFromPreset by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf(ComposerPriority.Default) }
    var repeat by remember { mutableStateOf(ComposerRepeat.Never) }
    var savedPlace by remember { mutableStateOf<Long?>(null) }
    var newPlace by remember { mutableStateOf(false) }
    var placeName by remember { mutableStateOf("") }
    var latitude by remember { mutableStateOf("") }
    var longitude by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf<String?>(null) }
    var choosingDate by remember { mutableStateOf(false) }
    var choosingTime by remember { mutableStateOf(false) }
    val date = remember(dateText) { runCatching { LocalDate.parse(dateText.replace('/', '-')) }.getOrNull() }
    val time = remember(timeText) { if (Regex("[0-9]{2}:[0-9]{2}").matches(timeText)) runCatching { LocalTime.parse(timeText) }.getOrNull() else null }
    val focus = remember { FocusRequester() }
    val selected = lists.firstOrNull { it.id == listId }
    val onSubmit: () -> Unit = {
        when {
            submission.locked -> Unit
            title.text.isBlank() -> { submission.message = "请输入提醒事项标题"; focus.requestFocus() }
            selected == null -> submission.message = "请选择可写清单"
            dateText.isNotEmpty() && date == null -> submission.message = "请输入有效日期，例如 2026/11/24"
            timeText.isNotEmpty() && time == null -> submission.message = "请输入有效时间，例如 14:30"
            repeat != ComposerRepeat.Never && date == null -> submission.message = "请选择首次到期日期"
            newPlace && ((latitude.trim().toDoubleOrNull() ?: Double.NaN) !in -90.0..90.0 || (longitude.trim().toDoubleOrNull() ?: Double.NaN) !in -180.0..180.0) ->
                submission.message = "请输入有效的纬度（−90 至 90）和经度（−180 至 180）"
            else -> submission.submit(ReminderComposerDraft(title.text, selected.id, notes.text, date, time,
                tags = tags.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }, priority = priority, repeat = repeat,
                place = if (newPlace) ComposerPlace.New(placeName.trim(), latitude.trim().toDouble(), longitude.trim().toDouble())
                    else savedPlace?.let { ComposerPlace.Saved(it) }), onCreated)
        }
    }
    // Keep an open draft and its submission scope alive when the list scrolls it off screen.
    val container = LocalPinnableContainer.current
    DisposableEffect(container) {
        val handle = container?.pin()
        onDispose { handle?.release() }
    }
    val enabled = !submission.locked
    val placeLabel = if (newPlace) placeName.ifBlank { "新地点" } else places.firstOrNull { it.first == savedPlace }?.second
    Column(modifier.fillMaxWidth().onKeyEvent {
        if (it.key == Key.Escape && it.type == KeyEventType.KeyDown && !submission.saving &&
            title.composition == null && notes.composition == null) {
            if (panel == null) onDismiss() else panel = null
            true
        } else false
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SymbolIcon(TasksIcons.RADIO_BUTTON_UNCHECKED, null, Modifier.padding(top = 7.dp).size(20.dp), tint = ink.muted)
            Column(Modifier.weight(1f)) {
                ComposerField(title, { title = it; submission.message = "" }, ink, "标题", "提醒我…",
                    Modifier.focusRequester(focus).submitOnEnter(title, onSubmit), enabled, true)
                ComposerField(notes, { notes = it }, ink, "备注", "添加备注", Modifier, enabled, false)
                FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    ComposerChip("到期", listOf(dateText, timeText).filter { it.isNotBlank() }.joinToString(" "), TasksIcons.EVENT, ink, enabled) {
                        panel = if (panel == "到期") null else "到期"
                    }
                    ComposerChoice("重复", repeat.takeUnless { it == ComposerRepeat.Never }?.label, TasksIcons.REPEAT, ink, enabled) { close ->
                        ComposerRepeat.entries.forEach { item -> ComposerOption(item.label) {
                            repeat = item; panel = if (item != ComposerRepeat.Never && date == null) "到期" else null; close()
                        } }
                    }
                    ComposerChip("标签", tags, TasksIcons.LABEL, ink, enabled) { panel = if (panel == "标签") null else "标签" }
                    ComposerChoice("地点", placeLabel, TasksIcons.PLACE, ink, enabled) { close ->
                        ComposerOption("无地点") { savedPlace = null; newPlace = false; panel = null; close() }
                        places.forEach { (id, name) -> ComposerOption(name) { savedPlace = id; newPlace = false; panel = null; close() } }
                        ComposerOption("新建地点…") { newPlace = true; panel = "地点"; close() }
                    }
                    ComposerChoice("优先级", priority.takeUnless { it == ComposerPriority.Default }?.label, TasksIcons.FLAG, ink, enabled) { close ->
                        ComposerPriority.entries.forEach { item -> ComposerOption(item.label) { priority = item; close() } }
                    }
                    ComposerChoice("清单", selected?.title, TasksIcons.LIST, ink, enabled) { close ->
                        lists.forEach { list -> ComposerOption(list.title) { listId = list.id; submission.message = ""; close() } }
                    }
                }
                when (panel) {
                    "到期" -> Column(Modifier.widthIn(max = 360.dp)) {
                        ComposerRow("到期日期", ink) {
                            ComposerDateField(dateText, { dateFromPreset = false; dateText = it; if (it.isEmpty()) timeText = "" }, ink, "到期日期", "年/月/日",
                                TasksIcons.EVENT, !submission.locked, Modifier.width(148.dp)) { choosingDate = true }
                        }
                        Spacer(Modifier.fillMaxWidth().height(1.dp).background(ink.line))
                        ComposerRow("到期时间", ink) {
                            ComposerDateField(timeText, { timeText = it }, ink, "到期时间", "--:--", TasksIcons.SCHEDULE,
                                date != null && !submission.locked, Modifier.width(83.dp)) { choosingTime = true }
                        }
                        FlowRow(Modifier.fillMaxWidth().padding(bottom = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((label, millis) in listOf("上午" to quickTimes.morning, "下午" to quickTimes.afternoon, "晚上" to quickTimes.evening)) {
                                val preset = LocalTime.fromMillisecondOfDay(millis / 60000 * 60000)
                                ComposerButton("$label $preset", ink, enabled = !submission.locked && (dateText.isEmpty() || date != null), outlined = true) {
                                    if (dateText.isEmpty() || dateFromPreset) {
                                        dateFromPreset = true
                                        val now = Instant.fromEpochMilliseconds(currentTimeMillis()).toLocalDateTime(TimeZone.currentSystemDefault())
                                        dateText = nextPresetDate(now, preset).toString().replace('-', '/')
                                    }
                                    timeText = preset.toString()
                                    submission.message = ""
                                }
                            }
                        }
                    }
                    "标签" -> ComposerInput(tags, { tags = it }, "输入标签", "多个标签用逗号分隔", ink, enabled, Modifier.widthIn(max = 360.dp).fillMaxWidth())
                    "地点" -> Column(Modifier.widthIn(max = 360.dp)) {
                        ComposerInput(placeName, { placeName = it }, "地点名称", "地点名称（可选）", ink, !submission.locked, Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ComposerInput(latitude, { latitude = it }, "纬度", "纬度", ink, !submission.locked, Modifier.weight(1f))
                            ComposerInput(longitude, { longitude = it }, "经度", "经度", ink, !submission.locked, Modifier.weight(1f))
                        }
                    }
                }
                if (submission.message.isNotEmpty()) ReminderLabel(submission.message, ink.text, 13)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    ComposerButton("取消", ink, enabled = !submission.saving, onClick = onDismiss)
                    ComposerButton("添加", ink, enabled = enabled, primary = true, dark = dark, onClick = onSubmit)
                }
            }
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(ink.line))
        LaunchedEffect(Unit) { focus.requestFocus() }
        val zone = TimeZone.currentSystemDefault()
        if (choosingDate) DatePickerDialog(
            initialDate = date?.atStartOfDayIn(zone)?.toEpochMilliseconds() ?: currentTimeMillis(),
            displayMode = DisplayMode.Picker, setDisplayMode = {}, selected = {
                dateFromPreset = false
                dateText = Instant.fromEpochMilliseconds(it).toLocalDateTime(zone).date.toString().replace('-', '/')
                choosingDate = false
            }, dismiss = { choosingDate = false },
        )
        if (choosingTime) TimePickerDialog(
            state = rememberTimePickerState(initialHour = time?.hour ?: 12, initialMinute = time?.minute ?: 0, is24Hour = true),
            initialDisplayMode = DisplayMode.Picker, setDisplayMode = {}, selected = {
                timeText = LocalTime(it / 3600000, it / 60000 % 60).toString(); choosingTime = false
            }, dismiss = { choosingTime = false },
        )
    }
}

@Composable
private fun ComposerField(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, ink: ReminderInk,
                          label: String, hint: String, modifier: Modifier, enabled: Boolean, heading: Boolean) {
    val source = remember { MutableInteractionSource() }
    val size = if (heading) 17 else 14
    val weight = if (heading) FontWeight.SemiBold else FontWeight.Normal
    val lineBox = if (heading) Modifier.height(with(androidx.compose.ui.platform.LocalDensity.current) { (size * 1.5f).sp.toDp() }) else Modifier
    BasicTextField(value, onChange, modifier.fillMaxWidth().semantics { contentDescription = label }
        .padding(vertical = 2.dp).then(lineBox), readOnly = !enabled, singleLine = heading,
        interactionSource = source, cursorBrush = SolidColor(ink.focus), textStyle = TextStyle(color = ink.text,
            fontSize = size.sp, lineHeight = (size * 1.5f).sp, lineHeightStyle = reminderLineBox, fontWeight = weight),
        decorationBox = { inner -> Box { if (value.text.isEmpty()) ReminderLabel(hint, ink.muted, size, weight = weight); inner() } })
}

@Composable
private fun ComposerRow(label: String, ink: ReminderInk, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) { ReminderLabel(label, ink.text, 15); content() }
}

@Composable
private fun ComposerDateField(value: String, change: (String) -> Unit, ink: ReminderInk, label: String, hint: String,
                              icon: String, enabled: Boolean, modifier: Modifier, choose: () -> Unit) {
    val color = if (enabled) ink.text else ink.muted
    val source = remember { MutableInteractionSource() }
    Row(modifier.border(1.dp, ink.line, RoundedCornerShape(6.dp)).reminderFocus(source, ink.focus, 6)
        .heightIn(min = 34.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(value, change, Modifier.weight(1f).semantics { contentDescription = label }, enabled = enabled,
            singleLine = true, interactionSource = source, textStyle = TextStyle(color = color, fontSize = 15.sp),
            cursorBrush = SolidColor(ink.focus), decorationBox = { inner -> Box { if (value.isEmpty()) ReminderLabel(hint, ink.muted, 15); inner() } })
        val button = remember { MutableInteractionSource() }
        SymbolIcon(icon, "选择$label", Modifier.size(17.dp).reminderFocus(button, ink.focus, 3)
            .clickable(button, null, enabled = enabled, role = Role.Button, onClick = choose), tint = color)
    }
}

@Composable
private fun ComposerInput(value: String, change: (String) -> Unit, label: String, hint: String,
                          ink: ReminderInk, enabled: Boolean, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    BasicTextField(value, change, modifier.border(1.dp, ink.line, RoundedCornerShape(6.dp)).reminderFocus(source, ink.focus, 6)
        .semantics { contentDescription = label }.padding(8.dp), singleLine = true, enabled = enabled, interactionSource = source,
        textStyle = TextStyle(color = ink.text, fontSize = 15.sp), cursorBrush = SolidColor(ink.focus),
        decorationBox = { inner -> Box { if (value.isEmpty()) ReminderLabel(hint, ink.muted, 14); inner() } })
}

@Composable
private fun ComposerChip(label: String, value: String?, icon: String, ink: ReminderInk, enabled: Boolean, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val tint = if (value.isNullOrBlank()) ink.muted else ink.focus
    Row(Modifier.clip(RoundedCornerShape(16.dp)).background(ink.side).reminderFocus(source, ink.focus, 16)
        .clickable(source, null, enabled = enabled, role = Role.Button, onClick = click)
        .semantics { contentDescription = label }.padding(horizontal = 9.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        SymbolIcon(icon, null, Modifier.size(15.dp), tint = tint)
        androidx.compose.material3.Text(value?.takeIf { it.isNotBlank() } ?: label, color = tint, fontSize = 13.sp,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
private fun ComposerChoice(label: String, value: String?, icon: String, ink: ReminderInk, enabled: Boolean,
                           options: @Composable (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ComposerChip(label, value, icon, ink, enabled) { open = true }
        DropdownMenu(open, { open = false }) { options { open = false } }
    }
}

@Composable
private fun ComposerOption(label: String, select: () -> Unit) =
    DropdownMenuItem(text = { androidx.compose.material3.Text(label) }, onClick = select)

@Composable
private fun ComposerButton(label: String, ink: ReminderInk, enabled: Boolean, outlined: Boolean = false,
                           primary: Boolean = false, dark: Boolean = false,
                           onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val shape = RoundedCornerShape(if (outlined) 6.dp else 7.dp)
    val bg = when { primary -> ink.focus; hover && enabled -> ink.wash; else -> Color.Transparent }
    val fg = when { !enabled -> ink.muted; primary && dark -> Color(0xFF202124); primary -> Color.White; else -> ink.text }
    Row(Modifier.clip(shape).background(bg).then(if (outlined) Modifier.border(1.dp, ink.line, shape) else Modifier)
        .reminderFocus(source, ink.focus, 7).clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
        .then(if (outlined) Modifier.padding(start = 7.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
              else Modifier.padding(horizontal = 12.dp, vertical = 5.dp)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ReminderLabel(label, fg, 15, Modifier.weight(1f, fill = false))
    }
}
