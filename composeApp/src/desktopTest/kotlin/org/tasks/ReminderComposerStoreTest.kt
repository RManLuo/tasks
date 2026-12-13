package org.tasks

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tasks.api.ReminderQuery
import org.tasks.data.entity.CaldavCalendar
import org.tasks.mcp.McpGraphTestCase
import java.time.Instant
import java.time.ZoneId

class ReminderComposerStoreTest : McpGraphTestCase() {
    private val store get() = ReminderComposerStore(koin.get(), koin.get())

    @Test
    fun detailedCreatePersistsMetadataAndReusesPlacesAndTags() = runBlocking {
        val existing = api.createTag(org.tasks.api.TagWrite(name = "项目")).row.id
        val draft = ReminderComposerDraft("例会", defaultListId(), date = LocalDate(2030, 1, 7),
            tags = listOf("项目", "工作", "项目"), priority = ComposerPriority.High,
            repeat = ComposerRepeat.Weekly, place = ComposerPlace.New("办公室", -37.91, 145.13))
        val first = store.create(draft) as ReminderComposerResult.Saved
        val row = checkNotNull(api.getTask(first.taskId))
        val place = api.queryPlaces().rows.single { it.name == "办公室" }
        assertEquals(place.id, row.placeId)
        assertEquals("high", row.priority)
        assertEquals("FREQ=WEEKLY", row.recurrence)
        val newTag = api.queryTags().rows.single { it.name == "工作" }.id
        assertEquals(setOf(existing, newTag), row.tagIds.toSet())
        val second = store.create(draft.copy(place = ComposerPlace.Saved(place.id))) as ReminderComposerResult.Saved
        assertEquals(place.id, api.getTask(second.taskId)?.placeId)
        assertEquals(0, api.queryReminders(ReminderQuery(taskIds = listOf(first.taskId, second.taskId))).total)
        val count = api.countTasks()
        for (invalid in listOf(draft.copy(place = ComposerPlace.Saved(Long.MAX_VALUE)), draft.copy(date = null))) {
            assertTrue(store.create(invalid) is ReminderComposerResult.Rejected)
        }
        assertEquals(count, api.countTasks())
    }

    @Test
    fun quickAndDetailedCreatesReturnDistinctIdsWithTheRequestedLocalDueSemantics() = runBlocking {
        val list = defaultListId()
        val day = LocalDate(2026, 11, 24)
        val quick = ReminderComposerDraft("  核对样张  ", list)
        val allDay = quick.copy(date = day, notes = "  检查第二页图注\n保留末尾空格  ")
        val atMidnight = allDay.copy(time = LocalTime(0, 0))
        val initialCount = api.countTasks()

        val created = listOf(quick, allDay, atMidnight).map { store.create(it) as ReminderComposerResult.Saved }

        assertEquals(3, created.map { it.taskId }.distinct().size)
        assertEquals(initialCount + 3, api.countTasks())
        val (first, second, third) = created.map { checkNotNull(api.getTask(it.taskId)) }
        assertEquals("核对样张", first.title)
        assertNull(first.due)
        assertEquals(list, second.listId)
        assertEquals(allDay.notes, second.notes)
        assertTrue(second.dueAllDay)
        val zone = ZoneId.systemDefault()
        assertEquals("2026-11-24", Instant.ofEpochMilli(checkNotNull(second.due)).atZone(zone).toLocalDate().toString())
        assertFalse(third.dueAllDay)
        assertEquals("2026-11-24T00:00", Instant.ofEpochMilli(checkNotNull(third.due)).atZone(zone).toLocalDateTime().toString())
        assertEquals(0, api.queryReminders(ReminderQuery(taskIds = created.map { it.taskId })).total)
    }

    @Test
    fun unavailableDestinationAndWhitespaceNeverCreateInTheFallbackList() = runBlocking {
        val valid = defaultListId()
        val cal = checkNotNull(db.caldavDao().getCalendarById(valid))
        val locked = CaldavCalendar(uuid = "composer-locked", account = cal.account,
            name = cal.name, access = CaldavCalendar.ACCESS_READ_ONLY)
        db.caldavDao().insert(locked)
        assertNotEquals(valid, locked.id)
        val initialCount = api.countTasks()

        listOf(ReminderComposerDraft(" \t ", valid), ReminderComposerDraft("x", null),
            ReminderComposerDraft("x", Long.MAX_VALUE), ReminderComposerDraft("x", locked.id)).forEach {
            assertTrue(store.create(it) is ReminderComposerResult.Rejected)
        }

        assertEquals(initialCount, api.countTasks())
    }

    @Test
    fun nonexistentSydneyWallTimeIsRejectedInsteadOfMovingTheReminderAnHourLater() {
        val draft = ReminderComposerDraft("x", 1, date = LocalDate(2026, 10, 4), time = LocalTime(2, 30))
        val zone = TimeZone.of("Australia/Sydney")
        val rejected = runCatching { draft.toWrite(zone) }.exceptionOrNull()
        assertTrue(rejected is IllegalArgumentException)
        assertEquals(Instant.parse("2026-10-03T16:30:00Z").toEpochMilli(), draft.copy(time = LocalTime(3, 30)).toWrite(zone).due)
    }
}
