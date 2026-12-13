package org.tasks

import androidx.room3.Room
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import org.tasks.data.db.Database
import org.tasks.data.db.setBundledDriver
import org.tasks.data.entity.Task
import org.tasks.di.dataDir
import org.tasks.mcp.McpGraphTestCase
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalTestApi::class)
class ReminderComposerDetailsTest : McpGraphTestCase() {
    @Test
    fun addFromInlineRowKeepsAllFourDetails() = runComposeUiTest {
        val list = runBlocking { defaultListId() }
        val created = AtomicLong()
        setContent {
            ReminderInlineComposer(listOf(ReminderComposerList(list, "任务")), list, LocalDate(2030, 5, 12), true, {}) {
                id, _ -> created.set(id)
            }
        }
        onNodeWithContentDescription("标题").performTextInput("会议")
        onNode(isDialog()).assertDoesNotExist()
        onNodeWithContentDescription("备注").performTextInput("带上笔记")
        onNodeWithContentDescription("到期").performClick()
        onNodeWithText("下午 13:00").performClick()
        onNodeWithContentDescription("标签").performClick()
        onNodeWithContentDescription("输入标签").performTextInput("项目，工作")
        onNodeWithContentDescription("优先级").performClick()
        onNodeWithText("高").performClick()
        onNodeWithContentDescription("重复").performClick()
        onNodeWithText("每周").performClick()
        onNodeWithContentDescription("地点").performClick()
        onNodeWithText("新建地点…").performClick()
        onNodeWithContentDescription("地点名称").performTextInput("办公室")
        onNodeWithContentDescription("纬度").performTextInput("-37.91")
        onNodeWithContentDescription("经度").performTextInput("145.13")
        onNodeWithText("添加").assertIsDisplayed().performClick()
        waitUntil(timeoutMillis = 10000) { created.get() > 0 }
        runBlocking {
            val reopened = Room.databaseBuilder<Database>(name = dataDir.resolve(Database.NAME).absolutePath)
                .setBundledDriver().build()
            try {
                val id = created.get()
                val saved = checkNotNull(reopened.taskDao().fetch(id))
                assertEquals("会议", saved.title)
                assertEquals("带上笔记", saved.notes)
                val due = java.time.Instant.ofEpochMilli(saved.dueDate).atZone(java.time.ZoneId.systemDefault())
                assertEquals(java.time.LocalDateTime.of(2030, 5, 12, 13, 0), due.toLocalDateTime().withSecond(0).withNano(0))
                assertEquals(Task.Priority.HIGH, saved.priority)
                assertEquals("FREQ=WEEKLY", saved.recurrence)
                assertEquals(setOf("项目", "工作"), reopened.tagDataDao().getTagDataForTask(id).map { it.name }.toSet())
                assertEquals("办公室", reopened.locationDao().getPlaceForTask(id)?.name)
            } finally { reopened.close() }
        }
    }
}
