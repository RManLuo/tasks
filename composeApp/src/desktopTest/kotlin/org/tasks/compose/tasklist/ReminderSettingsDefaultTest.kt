package org.tasks.compose.tasklist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderSettingsDefaultTest {
    private val first = ReminderSettingsList("z", "work", "Zebra")
    private val second = ReminderSettingsList("a", "home", "Alpha")
    private val available = ReminderSettingsDirectory(listOf(first, second), emptyList())

    @Test fun noSavedUuidUsesFirstInDirectoryOrder() {
        assertEquals(first, available.effectiveDefault(null))
        assertEquals(second, available.copy(lists = listOf(second, first)).effectiveDefault(null))
    }

    @Test fun savedUuidWinsOverDirectoryOrder() {
        assertEquals(second, available.effectiveDefault(second.uuid))
    }

    @Test fun unavailableSavedListDoesNotFallBackToAnotherAccount() {
        val remaining = available.copy(lists = listOf(first.copy(label = second.label)))
        assertNull(remaining.effectiveDefault(second.uuid))
    }

    @Test fun emptyDirectoryHasNoEffectiveDefault() {
        val empty = available.copy(lists = emptyList())
        assertNull(empty.effectiveDefault(null))
        assertNull(empty.effectiveDefault(second.uuid))
    }
}
