package org.tasks

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.tasks.compose.tasklist.*
import org.tasks.data.entity.CaldavAccount
import org.tasks.sync.SyncRunner
import java.time.ZoneId

@OptIn(ExperimentalTestApi::class)
class ReminderSyncControlTest {
    private val sydney = ZoneId.of("Australia/Sydney")
    private val caldav = CaldavAccount(uuid = "server", accountType = CaldavAccount.TYPE_CALDAV)
    private val local = CaldavAccount(uuid = "local", accountType = CaldavAccount.TYPE_LOCAL)

    @Test
    fun hiddenWithoutASyncableAccount() {
        assertNull(reminderSyncControl(SyncRunner.Status(), listOf(local), sydney) {})
        assertNull(reminderSyncControl(SyncRunner.Status(), null, sydney) {})
    }

    @Test
    fun showsTheLastFinishTimeInLocalTime() {
        // 2026-12-04T03:05:00Z is 14:05 in Sydney.
        val control = reminderSyncControl(SyncRunner.Status(lastFinishedAt = 1_796_353_500_000L), listOf(local, caldav), sydney) {}!!
        assertEquals("已同步 14:05", control.status)
        assertEquals(false, control.failed)
    }

    @Test
    fun reportsAnAccountErrorOnlyOnceThePassHasEnded() {
        val broken = caldav.copy(error = "unreachable")
        val idle = reminderSyncControl(SyncRunner.Status(lastFinishedAt = 1L), listOf(broken), sydney) {}!!
        assertEquals("同步失败", idle.status)
        assertEquals(true, idle.failed)
        val running = reminderSyncControl(SyncRunner.Status(running = true), listOf(broken), sydney) {}!!
        assertNull(running.status)
        assertEquals(false, running.failed)
    }

    @Test
    fun syncButtonRequestsASyncAndIsDisabledWhileRunning() = runComposeUiTest {
        var requests = 0
        val control = androidx.compose.runtime.mutableStateOf(ReminderSyncControl(false, "已同步 14:05", false) { requests++ })
        setContent {
            ReminderHomeLayout("今天", 0, "星期五", false, Color.Blue, true, {}, { _, _ -> }, 900.dp, false,
                sync = control.value) {}
        }
        onNodeWithText("已同步 14:05").assertIsDisplayed()
        onNodeWithText("同步").assertIsEnabled().performClick()
        assertEquals(1, requests)
        control.value = control.value.copy(syncing = true, status = null)
        onNodeWithText("同步中…").assertIsNotEnabled().performClick()
        assertEquals(1, requests)
    }
}
