package org.tasks.compose.reminders

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.tasks.data.db.Database
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task

class ReminderWorkspaceDataTest {
    private lateinit var db: Database
    private val zone = ZoneId.of("Australia/Sydney")
    private val start = LocalDate.of(2026, 10, 4).atStartOfDay(zone).toInstant().toEpochMilli()
    private val end = LocalDate.of(2026, 10, 5).atStartOfDay(zone).toInstant().toEpochMilli()

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder<Database>()
            .setDriver(BundledSQLiteDriver()).addCallback(Database.CALLBACK).build()
        val dao = db.caldavDao()
        dao.insert(CaldavAccount(uuid = "a", isCollapsed = true))
        dao.insert(CaldavAccount(uuid = "b"))
        dao.insert(CaldavCalendar(uuid = "work", account = "a", name = "Same"))
        dao.insert(CaldavCalendar(uuid = "home", account = "b", name = "Same"))
        dao.insert(CaldavCalendar(uuid = "empty", account = "b", name = "Empty"))
        Unit
    }

    @After fun close() = db.close()

    private suspend fun insert(title: String, due: Long = 0, list: String = "work", done: Long = 0,
                               deleted: Long = 0, hidden: Long = 0, linkDeleted: Long = 0): Task {
        val task = Task(title = title, dueDate = due, completionDate = done, deletionDate = deleted,
            hideUntil = hidden, notes = "not a title")
        db.taskDao().createNew(task)
        db.caldavDao().insert(CaldavTask(task = task.id, calendar = list, deleted = linkDeleted))
        return task
    }

    private fun ReminderWorkspaceData.expect(view: ReminderView, vararg ids: Long) {
        assertEquals(ids.toList(), groups(view).flatMap { group -> group.rows.map { it.id } })
        assertEquals(ids.size, count(view))
    }

    @Test fun projectsAllViewsFromOneLiveDatabaseIncludingCompletionAndRestore() = runBlocking {
        val late = insert("match overdue", start - 1)
        val a = insert("boundary", start)
        val b = insert("tied", start, "home")
        val last = insert("day end", end - 1)
        val later = insert("next day", end)
        val undated = insert("undated", list = "home")
        val done = insert("MATCH completed", list = "home", done = start)
        insert("deleted", deleted = start)
        insert("future start", hidden = end)
        insert("detached", list = "missing")
        insert("old membership", linkDeleted = start)
        db.caldavDao().insert(CaldavTask(task = late.id, calendar = "home", deleted = start))
        val states = Channel<ReminderWorkspaceData>(Channel.UNLIMITED)
        val job = launch { observeReminderWorkspace(db, { start }, { TimeZone.of(zone.id) }).collect { states.send(it) } }
        try {
            withTimeout(10_000) {
                val s = states.receive()
                s.expect(ReminderView.Today, late.id, a.id, b.id, last.id)
                s.expect(ReminderView.Planned, late.id, a.id, b.id, last.id, later.id)
                s.expect(ReminderView.All, late.id, a.id, b.id, last.id, later.id, undated.id)
                s.expect(ReminderView.Completed, done.id)
                s.expect(ReminderView.ListId("work"), late.id, a.id, last.id, later.id)
                s.expect(ReminderView.ListId("home"), b.id, undated.id)
                s.expect(ReminderView.Search(" MatCh "), late.id, done.id)
                s.expect(ReminderView.Search("not a title"))
                assertEquals(listOf("已逾期", "今天到期"), s.groups(ReminderView.Today).map { it.title })
                assertEquals(listOf(listOf(late.id), listOf(a.id, b.id, last.id), listOf(later.id)),
                    s.groups(ReminderView.Planned).map { group -> group.rows.map { it.id } })
                assertEquals(mapOf("work" to 4, "home" to 2, "empty" to 0), s.lists.associate { it.uuid to it.count })
                db.taskDao().setCompletionDate(listOf(late.uuid), start)
                val after = states.receive()
                after.expect(ReminderView.Completed, late.id, done.id)
                after.expect(ReminderView.Today, a.id, b.id, last.id)
                assertEquals(3, after.lists.single { it.uuid == "work" }.count)
                db.taskDao().setCompletionDate(listOf(late.uuid), 0)
                val restored = states.receive()
                restored.expect(ReminderView.Today, late.id, a.id, b.id, last.id)
                restored.expect(ReminderView.Completed, done.id)
                assertEquals(4, restored.lists.single { it.uuid == "work" }.count)
                val calendar = restored.lists.single { it.uuid == "work" }.calendar
                db.caldavDao().update(calendar.copy(name = "Renamed", access = CaldavCalendar.ACCESS_READ_ONLY))
                val renamed = states.receive()
                renamed.expect(ReminderView.ListId("work"), late.id, a.id, last.id, later.id)
                val filter = renamed.lists.single { it.uuid == "work" }
                assertEquals("Renamed", filter.title)
                assertEquals(true, filter.isReadOnly)
            }
        } finally { job.cancel() }
    }

    @Test fun crossesShortSydneyDayAndRevealsScheduledTaskWithoutDatabaseWrite() = runBlocking {
        val atMidnight = insert("tomorrow", end, hidden = end)
        val before = insert("last millisecond", end - 1)
        val clock = AtomicLong(end - 1)
        val states = Channel<ReminderWorkspaceData>(Channel.UNLIMITED)
        val job = launch { observeReminderWorkspace(db, { clock.getAndSet(end) }, { TimeZone.of(zone.id) })
            .collect { states.send(it) } }
        try {
            withTimeout(10_000) {
                states.receive().expect(ReminderView.Today, before.id)
                val after = states.receive()
                after.expect(ReminderView.Today, before.id, atMidnight.id)
                assertEquals(listOf(listOf(before.id), listOf(atMidnight.id)),
                    after.groups(ReminderView.Today).map { group -> group.rows.map { it.id } })
            }
        } finally { job.cancel() }
    }

    @Test fun systemZoneChangeRegroupsRowsWithoutReopeningTheWorkspace() = runBlocking {
        val utcMidnight = LocalDate.of(2026, 10, 5).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val due = insert("due at UTC midnight", utcMidnight)
        val states = Channel<ReminderWorkspaceData>(Channel.UNLIMITED)
        val first = AtomicBoolean(true)
        val job = launch {
            observeReminderWorkspace(db, { utcMidnight - 1 }, {
                if (first.getAndSet(false)) TimeZone.UTC else TimeZone.of(zone.id)
            }).collect { states.send(it) }
        }
        try {
            withTimeout(10_000) {
                states.receive().expect(ReminderView.Today)
                // At the same instant the current date is Oct 4 in UTC and Oct 5 in Sydney.
                val sydney = states.receive()
                sydney.expect(ReminderView.Today, due.id)
                assertEquals("今天到期", sydney.groups(ReminderView.Today).single().title)
            }
        } finally { job.cancel() }
    }
}
