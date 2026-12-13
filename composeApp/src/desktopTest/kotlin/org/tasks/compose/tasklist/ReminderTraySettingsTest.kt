package org.tasks.compose.tasklist

import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.tasks.InMemoryDataStore
import org.tasks.data.dao.CaldavDao
import org.tasks.preferences.TasksPreferences

@OptIn(ExperimentalTestApi::class)
class ReminderTraySettingsTest {
    @Test fun closeToTrayIsOptInAndCanBeDisabledAgain() = runComposeUiTest {
        val prefs = TasksPreferences(InMemoryDataStore())
        val calendars = mock<CaldavDao>()
        whenever(calendars.subscribeToCalendars()).thenReturn(flowOf(emptyList()))
        whenever(calendars.watchAccounts()).thenReturn(flowOf(emptyList()))
        val settings = ReminderSettingsPreferences(prefs, calendars, mock())
        setContent { ReminderSettings(settings, {}, {}) }
        val toggle = onNodeWithText("关闭窗口时隐藏到系统托盘")
        toggle.assertIsOff().performClick()
        toggle.assertIsOn()
        assertTrue(runBlocking { settings.values.first().closeToTray })
        toggle.performClick().assertIsOff()
        assertFalse(runBlocking { settings.values.first().closeToTray })
    }
}
