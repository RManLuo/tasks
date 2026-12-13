package org.tasks.compose.reminders

import androidx.room3.withReadTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DateTimeUnit
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.tasks.data.NO_ORDER
import org.tasks.data.TaskContainer
import org.tasks.data.db.Database
import org.tasks.filters.CaldavFilter
import org.tasks.time.DateTimeUtils2.currentTimeMillis

internal sealed interface ReminderView {
    data object Today : ReminderView
    data object Planned : ReminderView
    data object All : ReminderView
    data object Completed : ReminderView
    data class ListId(val uuid: String) : ReminderView
    data class Search(val query: String) : ReminderView
}

internal data class ReminderGroup(val title: String, val rows: List<TaskContainer>)

internal class ReminderWorkspaceData(
    filters: List<CaldavFilter>,
    private val rows: List<TaskContainer>,
    private val dayStart: Long,
    private val nextDayStart: Long,
) {
    private val all = rows.filterNot { it.isCompleted }
    private val completed = rows.filter { it.isCompleted }
    private val planned = all.filter { it.hasDueDate() }
    private val today = planned.filter { it.dueDate < nextDayStart }
    private val byList = all.groupBy { it.caldav }
    val lists = filters.map { it.copy(count = byList[it.uuid].orEmpty().size) }

    private fun rows(view: ReminderView): List<TaskContainer> = when (view) {
        ReminderView.Today -> today
        ReminderView.Planned -> planned
        ReminderView.All -> all
        ReminderView.Completed -> completed
        is ReminderView.ListId -> byList[view.uuid].orEmpty()
        is ReminderView.Search -> view.query.trim().let { term ->
            if (term.isEmpty()) emptyList() else rows.filter { it.title.orEmpty().contains(term, ignoreCase = true) }
        }
    }

    fun count(view: ReminderView): Int = rows(view).size

    fun groups(view: ReminderView): List<ReminderGroup> = rows(view).groupBy {
        when {
            view != ReminderView.Today && view != ReminderView.Planned -> ""
            it.dueDate < dayStart -> "已逾期"
            view == ReminderView.Today -> "今天到期"
            it.dueDate < nextDayStart -> "今天"
            else -> "稍后"
        }
    }.map { (title, tasks) -> ReminderGroup(title, tasks) }
}

private data class WorkspaceSnapshot(val lists: List<CaldavFilter>, val rows: List<TaskContainer>)

// Fetch every live list membership, independently of drawer expansion and list display preferences.
private suspend fun Database.workspaceSnapshot(): WorkspaceSnapshot = withReadTransaction {
    val dao = caldavDao()
    val lists = dao.getAccounts().flatMap { account ->
        account.uuid?.let { dao.getCalendarsByAccount(it) }.orEmpty()
            .filter { !it.uuid.isNullOrEmpty() }
            .map { CaldavFilter(it, account) }
            .sortedWith(compareBy({ it.order == NO_ORDER }, { it.order }, { it.title.lowercase() }, { it.uuid }))
    }
    val rows = taskDao().fetchTasks("""
        SELECT tasks.*, caldav_tasks.*, cda_account_type AS accountType
        FROM tasks JOIN caldav_tasks ON cd_task = _id
        JOIN caldav_lists ON cdl_uuid = cd_calendar
        JOIN caldav_accounts ON cda_uuid = cdl_account
        WHERE tasks.deleted = 0 AND cd_deleted = 0 AND cdl_uuid != ''
        ORDER BY dueDate <= 0, dueDate, _id, cd_id
    """.trimIndent()).distinctBy { it.id }
    WorkspaceSnapshot(lists, rows)
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun observeReminderWorkspace(
    database: Database,
    now: () -> Long = ::currentTimeMillis,
    timeZone: () -> TimeZone = { TimeZone.currentSystemDefault() },
): Flow<ReminderWorkspaceData> = database.invalidationTracker
    .createFlow("tasks", "caldav_tasks", "caldav_lists", "caldav_accounts")
    .map { database.workspaceSnapshot() }
    .flatMapLatest { snapshot -> flow {
        var previousStart = Long.MIN_VALUE
        var previousEnd = Long.MIN_VALUE
        var expiresAt = Long.MIN_VALUE
        var lastNow = Long.MIN_VALUE
        while (true) {
            val instant = now()
            val zone = timeZone()
            val day = Instant.fromEpochMilliseconds(instant).toLocalDateTime(zone).date
            val start = day.atStartOfDayIn(zone).toEpochMilliseconds()
            val end = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone).toEpochMilliseconds()
            if (start != previousStart || end != previousEnd || instant >= expiresAt || instant < lastNow) {
                val visible = snapshot.rows.filter { it.isCompleted || it.task.hideUntil <= instant }
                emit(ReminderWorkspaceData(snapshot.lists, visible, start, end))
                expiresAt = snapshot.rows.asSequence().filterNot { it.isCompleted }.map { it.task.hideUntil }
                    .filter { it > instant }.minOrNull()?.coerceAtMost(end) ?: end
                previousStart = start
                previousEnd = end
            }
            lastNow = instant
            // Also recheck wall time and system zone after sleep or a manual clock change.
            delay((expiresAt - instant).coerceIn(1L, 60_000L))
        }
    } }.flowOn(Dispatchers.Default)
