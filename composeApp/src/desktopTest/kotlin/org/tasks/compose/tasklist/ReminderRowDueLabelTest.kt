package org.tasks.compose.tasklist

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderRowDueLabelTest {
    private val today = LocalDate.of(2026, 11, 25)
    private val zone = ZoneId.of("Australia/Sydney")

    @Test fun timedRowsRetainHoursAndMinutesOutsideToday() {
        for (offset in listOf(-1L, 1L)) {
            val date = today.plusDays(offset)
            val due = date.atTime(0, 7, 1).atZone(zone)
            assertEquals("$date 00:07", reminderRowDueLabel(due, today, true))
        }
    }

    @Test fun dateOnlyAndTodayRowsKeepTheirExistingLabels() {
        val noon = today.atTime(12, 0).atZone(zone)
        assertEquals("今天", reminderRowDueLabel(noon, today, false))
        assertEquals("12:00", reminderRowDueLabel(noon, today, true))
        assertEquals("昨天", reminderRowDueLabel(noon.minusDays(1), today, false))
        assertEquals("2026-11-26", reminderRowDueLabel(noon.plusDays(1), today, false))
    }
}
