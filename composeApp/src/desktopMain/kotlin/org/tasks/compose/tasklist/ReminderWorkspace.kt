package org.tasks.compose.tasklist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.catch
import kotlinx.datetime.LocalDate as KDate
import org.koin.compose.koinInject
import org.tasks.*
import org.tasks.compose.reminders.*
import org.tasks.compose.pickers.QuickPickTimes
import org.tasks.preferences.AppPreferences
import org.tasks.data.db.Database
import org.tasks.themes.isDarkTheme
import org.tasks.viewmodel.TaskListViewModel
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun ReminderWorkspace(model: TaskListViewModel, advanced: () -> Unit, edit: (TaskEditDestination) -> Unit, window: java.awt.Window) {
    val prefs = rememberReminderSettingsPreferences() ?: return
    val values by prefs.values.collectAsState(null)
    val directory by prefs.directory.collectAsState(null)
    val db = koinInject<Database>()
    var failed by remember(db) { mutableStateOf(false) }
    val data by remember(db) { observeReminderWorkspace(db).catch { failed = true } }.collectAsState(null)
    var selection by rememberSaveable { mutableStateOf("today") }
    var query by rememberSaveable { mutableStateOf("") }
    var settings by rememberSaveable { mutableStateOf(false) }
    var restoreSettingsFocus by remember { mutableStateOf(false) }
    var composer by remember { mutableStateOf(false) }
    val dark = isDarkTheme()
    val ink = remember(dark) { ReminderInk(dark) }
    val smart = listOf(Triple("today", ReminderSmartView.Today, ReminderView.Today), Triple("planned", ReminderSmartView.Scheduled, ReminderView.Planned), Triple("all", ReminderSmartView.All, ReminderView.All), Triple("completed", ReminderSmartView.Completed, ReminderView.Completed))
    val tile = smart.firstOrNull { it.first == selection }
    val lists = data?.lists.orEmpty()
    val byUuid = lists.associateBy { it.uuid }
    val current = byUuid[selection.removePrefix("list/")].takeIf { selection.startsWith("list/") }
    val searching = query.isNotBlank()
    val view = if (searching) ReminderView.Search(query) else tile?.third ?: ReminderView.ListId(selection.removePrefix("list/"))
    val accent = when { searching -> ink.focus; tile != null && dark -> listOf(Color(0xff72b7ff), Color(0xffff9791), Color(0xffc6ccda), Color(0xffacbbcc))[tile.second.ordinal]; tile != null -> tile.second.tint; current != null && current.tint != 0 -> reminderListAccent(current.tint, dark); else -> ink.focus }
    val writable = lists.filterNot { it.isReadOnly }
    val defaultUuid = values?.defaultListUuid
    val target = if (current != null) current.takeUnless { it.isReadOnly } else directory?.effectiveDefault(defaultUuid)?.let { choice -> writable.singleOrNull { it.uuid == choice.uuid && it.account.uuid == choice.accountUuid } }
    val canAdd = !failed && directory != null && values != null && data != null && !searching && view != ReminderView.Completed && (tile != null || current != null && !current.isReadOnly)
    val day = LocalDate.now()
    val date = if (view == ReminderView.Today || view == ReminderView.Planned) KDate.parse(day.toString()) else null
    val scroll = rememberLazyListState()
    val startDraft = { composer = true; scroll.requestScrollToItem(0) }
    val groups = data?.groups(view).orEmpty()
    val sync = rememberReminderSyncControl()
    ReminderHomeLayout(if (searching) "搜索结果" else tile?.second?.label ?: current?.title.orEmpty(), data?.count(view), day.format(DateTimeFormatter.ofPattern("M月d日EEEE", Locale.CHINA)), dark, accent, canAdd, startDraft, { narrow, close ->
        ReminderNavigation(smart.map { ReminderSmartTile(it.second, it.first, data?.count(it.third)) }, lists.map { ReminderListItem("list/" + it.uuid, it.title, it.count, if (it.tint == 0) ink.focus else Color(it.tint)) }, selection, query, dark, { query = it }, { selection = it; query = ""; close() }, { settings = true }, narrow = narrow,
            restoreSettingsFocus = restoreSettingsFocus, onSettingsFocusRestored = { restoreSettingsFocus = false })
    }, clientWidth = rememberReminderClientWidth(window), scroll = scroll, firstGroupHasHeading = !composer && !failed && !groups.firstOrNull()?.title.isNullOrEmpty(), sync = sync) { inset ->
        if (composer) item(key = "reminder-draft") {
            val appPreferences = koinInject<AppPreferences>()
            val times by produceState(QuickPickTimes(), appPreferences) { value = appPreferences.datePickerPreferences().quickPickTimes }
            val places by produceState(emptyList<Pair<Long, String>>(), db) {
                value = db.locationDao().getPlaces().map { it.id to it.displayName }.sortedBy { it.second }
            }
            ReminderInlineComposer(writable.map { ReminderComposerList(it.calendar.id, it.title) }, target?.calendar?.id, date, dark,
                { composer = false }, modifier = inset, quickTimes = times, places = places) { _, listId ->
                if (listId != target?.calendar?.id || searching || view == ReminderView.Completed) {
                    writable.singleOrNull { it.calendar.id == listId }?.let { selection = "list/" + it.uuid }; query = ""
                }
                composer = false
            }
        }
        if ((groups.isEmpty() && !composer) || failed) item { ReminderLabel(when { failed -> "无法读取提醒事项"; data == null -> "正在读取提醒事项…"; searching -> "没有找到匹配的提醒事项"; else -> "这里没有提醒事项" }, ink.muted, 15, inset.padding(vertical = 20.dp)) }
        groups.forEachIndexed { groupIndex, group ->
            if (group.title.isNotEmpty()) item { ReminderLabel(group.title, if (group.title == "已逾期") (if (dark) Color(0xffff9399) else Color(0xffb52d36)) else ink.text, 17, inset.reminderGroupBox(groupIndex), FontWeight.Bold) }
            itemsIndexed(group.rows, key = { _, task -> task.id }) { index, task ->
                val owner = byUuid[task.caldav]
                val writableTask = owner != null && !owner.isReadOnly && !task.isReadOnly
                val whenDue = if (!task.hasDueDate()) null else reminderRowDueLabel(
                    Instant.ofEpochMilli(task.dueDate).atZone(ZoneId.systemDefault()), day, task.hasDueTime()
                )
                ReminderTaskRow(task.title.orEmpty(),task.isCompleted,accent,dark,{ if (writableTask) model.onCompleteTask(task,it) },{ edit(TaskEditDestination(task.id, task.uuid)) },modifier=inset,notes=task.notes,dueLabel=whenDue,listLabel=owner?.title,compact=values?.compact == true,indexInGroup=index)
            }
        }
        if (canAdd && !composer) item(key = "reminder-quick-entry") {
            ReminderLabel("＋  添加提醒事项…", ink.muted, 15, inset.clickable(role = Role.Button, onClick = startDraft).padding(vertical = 17.dp))
        }
    }
    if (settings) ReminderSettings(prefs, { settings = false; restoreSettingsFocus = true }, { settings = false; advanced() })
}

private val rowTimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun reminderRowDueLabel(due: ZonedDateTime, today: LocalDate, hasTime: Boolean): String {
    val date = due.toLocalDate()
    return when {
        hasTime && date != today -> "$date ${due.format(rowTimeFormat)}"
        hasTime -> due.format(rowTimeFormat)
        date == today -> "今天"
        date == today.minusDays(1) -> "昨天"
        else -> date.toString()
    }
}

internal fun reminderListAccent(tint: Int, dark: Boolean): Color = if (!dark) Color(tint) else when (tint) {
    0xFF286CB5.toInt() -> Color(0xFF72B7FF)
    0xFF278366.toInt() -> Color(0xFF77D0AC)
    0xFF8851B2.toInt() -> Color(0xFFD1ABFF)
    else -> Color(tint)
}
