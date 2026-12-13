package org.tasks

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.tasks.api.ApiQueryEngine
import org.tasks.api.ApiWriter
import org.tasks.api.PlaceWrite
import org.tasks.api.TagWrite
import org.tasks.api.editTaskTags
import org.tasks.api.TaskRow
import org.tasks.api.TaskWrite
import org.tasks.api.TasksContract
import org.tasks.api.taskRow
import org.tasks.api.toListRow

internal data class ReminderComposerList(val id: Long, val title: String)

internal enum class ComposerPriority(val label: String, val value: String?) {
    Default("默认", null), None("无", TasksContract.Tasks.PRIORITY_NONE), Low("低", TasksContract.Tasks.PRIORITY_LOW),
    Medium("中", TasksContract.Tasks.PRIORITY_MEDIUM), High("高", TasksContract.Tasks.PRIORITY_HIGH),
}

internal enum class ComposerRepeat(val label: String, val rule: String?) {
    Never("不重复", null), Daily("每天", "FREQ=DAILY"), Weekly("每周", "FREQ=WEEKLY"),
    Monthly("每月", "FREQ=MONTHLY"), Yearly("每年", "FREQ=YEARLY"),
}

internal sealed interface ComposerPlace {
    data class Saved(val id: Long) : ComposerPlace
    data class New(val name: String, val latitude: Double, val longitude: Double) : ComposerPlace
}

internal data class ReminderComposerDraft(
    val title: String,
    val listId: Long?,
    val notes: String = "",
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val tags: List<String> = emptyList(),
    val priority: ComposerPriority = ComposerPriority.Default,
    val repeat: ComposerRepeat = ComposerRepeat.Never,
    val place: ComposerPlace? = null,
) {
    fun toWrite(zone: TimeZone): TaskWrite {
        require(title.isNotBlank()) { "请输入提醒事项标题" }
        require(listId != null && listId > 0) { "请选择可写清单" }
        require(time == null || date != null) { "请先选择到期日期" }
        require(repeat == ComposerRepeat.Never || date != null) { "请选择首次到期日期" }
        val instant = date?.let {
            if (time == null) it.atStartOfDayIn(zone) else LocalDateTime(it, time).toInstant(zone)
        }
        if (instant != null) {
            val local = instant.toLocalDateTime(zone)
            require(instant.toEpochMilliseconds() > 0 && local.date == date && (time == null || local.time == time)) {
                "请选择有效的本地日期和时间"
            }
        }
        return TaskWrite(title = title.trim(), listId = listId, notes = notes, priority = priority.value, recurrence = repeat.rule,
            due = instant?.toEpochMilliseconds(), dueAllDay = date != null && time == null)
    }

    fun matches(row: TaskRow?, zone: TimeZone, placeId: Long?, tagIds: Set<Long>): Boolean {
        if (row == null || row.listId != listId || row.title != title.trim() || row.notes.orEmpty() != notes) return false
        if (priority.value != null && row.priority != priority.value || repeat.rule != null && row.recurrence != repeat.rule ||
            placeId != null && row.placeId != placeId || !row.tagIds.containsAll(tagIds)) return false
        val local = row.due?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(zone) }
        return local?.date == date && row.dueAllDay == (date != null && time == null) &&
                (time == null || local?.time == time)
    }
}

internal sealed interface ReminderComposerResult {
    data class Saved(val taskId: Long, val listId: Long) : ReminderComposerResult
    data class Rejected(val message: String) : ReminderComposerResult
    data class Unconfirmed(val taskId: Long?) : ReminderComposerResult
}

internal class ReminderComposerStore(private val engine: ApiQueryEngine, private val writer: ApiWriter) {
    suspend fun create(draft: ReminderComposerDraft): ReminderComposerResult = withContext(Dispatchers.IO) {
        val zone = TimeZone.currentSystemDefault()
        val write = try { draft.toWrite(zone) } catch (e: IllegalArgumentException) {
            return@withContext ReminderComposerResult.Rejected(e.message ?: "请检查输入")
        }
        val listId = requireNotNull(write.listId)
        var readyToCommitId: Long? = null
        var placeId: Long? = null
        var tagIds: Set<Long> = emptySet()
        try {
            val id = engine.transaction {
                val list = engine.queryById(TasksContract.Lists.PATH, listId).firstOrNull()?.toListRow()
                if (list == null || list.isReadOnly) return@transaction null
                placeId = when (val place = draft.place) {
                    null -> null
                    is ComposerPlace.Saved -> place.id
                    is ComposerPlace.New -> writer.insertPlace(PlaceWrite(name = place.name,
                        latitude = place.latitude, longitude = place.longitude).toValues()).id
                }
                writer.insertTask(write.copy(placeId = placeId).toValues()).also { newId ->
                    tagIds = draft.tags.distinct().map { writer.insertTag(TagWrite(name = it).toValues()).id }.toSet()
                    if (tagIds.isNotEmpty()) writer.editTaskTags(newId, emptySet(), tagIds.toList(), emptyList())
                    check(newId > 0 && draft.matches(engine.taskRow(newId), zone, placeId, tagIds))
                    readyToCommitId = newId
                }
            } ?: return@withContext ReminderComposerResult.Rejected("清单不可写，请重新选择")
            if (draft.matches(engine.taskRow(id), zone, placeId, tagIds)) ReminderComposerResult.Saved(id, listId)
            else ReminderComposerResult.Unconfirmed(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            readyToCommitId?.let { ReminderComposerResult.Unconfirmed(it) }
                ?: ReminderComposerResult.Rejected("未保存，请检查清单后重试")
        }
    }
}
