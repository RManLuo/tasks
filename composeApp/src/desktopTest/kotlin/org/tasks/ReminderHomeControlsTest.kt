package org.tasks

import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalTime
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalDate
import org.junit.Test
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.mockito.kotlin.mock
import org.tasks.api.ApiQueryEngine
import org.tasks.api.ApiWriter
import org.tasks.compose.tasklist.*

@OptIn(ExperimentalTestApi::class)
class ReminderHomeControlsTest {
    @Test
    fun undatedShortcutUsesTheNextOccurrenceInLocalTime() {
        val now = LocalDateTime(2026, 12, 31, 13, 0)
        org.junit.Assert.assertEquals(LocalDate(2027, 1, 1), nextPresetDate(now, LocalTime(9, 0)))
        org.junit.Assert.assertEquals(LocalDate(2027, 1, 1), nextPresetDate(now, LocalTime(13, 0)))
        org.junit.Assert.assertEquals(now.date, nextPresetDate(now, LocalTime(17, 0)))
    }

    @Test
    fun drawerCanBeClosedAndListsSelectedWithoutResizing() = runComposeUiTest {
        var settingsOpened = false
        var selected = ""
        setContent {
            ReminderHomeLayout("任务", 0, "星期三", true, Color.Blue, true, {}, { narrow, close ->
                ReminderNavigation(emptyList(), listOf(ReminderListItem("work", "工作", 0, Color.Blue)),
                    selected, "", true, {}, { selected = it; close() }, { settingsOpened = true }, narrow = narrow)
            }, 520.dp, false) {}
        }
        onNodeWithText("展开侧栏").performClick()
        onNodeWithText("设置").performClick()
        org.junit.Assert.assertTrue(settingsOpened)
        onNodeWithText("收起侧栏").performClick()
        onNodeWithText("工作").assertDoesNotExist()
        onNodeWithText("展开侧栏").performClick()
        onNodeWithText("工作").performClick()
        onNodeWithText("工作").assertDoesNotExist()
        org.junit.Assert.assertEquals("work", selected)
    }

    @Test
    fun narrowListCreatesAndCancelsDraftInPlace() = runComposeUiTest {
        val app = koinApplication { modules(module { single { mock<ApiQueryEngine>() }; single { mock<ApiWriter>() } }) }
        val open = androidx.compose.runtime.mutableStateOf(false)
        try {
            setContent { KoinIsolatedContext(app) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(360.dp)) {
                    ReminderHomeLayout("今天", 0, "星期三", false, Color.Blue, true, { open.value = true }, { _, _ -> }, 360.dp, false) { inset ->
                        if (open.value) item { ReminderInlineComposer(emptyList(), null, null, false, { open.value = false }, inset) { _, _ -> error("unexpected save") } }
                    }
                }
            } }
            onNodeWithText("＋ 新提醒事项").performClick()
            onNodeWithContentDescription("标题").assertIsFocused().performTextInput("临时提醒")
            onNodeWithContentDescription("标签").performClick()
            onNodeWithContentDescription("输入标签").performTextInput("项目")
            onNodeWithContentDescription("清单").assertIsDisplayed()
            onNodeWithText("取消").performClick()
            onNodeWithContentDescription("标题").assertDoesNotExist()
            onNodeWithText("＋ 新提醒事项").performClick()
            val title = onNodeWithContentDescription("标题").assertIsFocused().fetchSemanticsNode()
            org.junit.Assert.assertEquals("", title.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
        } finally { app.close() }
    }

    @Test
    fun listPickerShowsJustTheNameAndUpdatesAfterSelection() = runComposeUiTest {
        val app = koinApplication { modules(module { single { mock<ApiQueryEngine>() }; single { mock<ApiWriter>() } }) }
        try {
            setContent { KoinIsolatedContext(app) {
                ReminderInlineComposer(listOf(ReminderComposerList(1, "任务"), ReminderComposerList(2, "工作")),
                    1, null, true, {}) { _, _ -> }
            } }
            onNodeWithText("任务").assertHasClickAction().performClick()
            onNodeWithText("工作").performClick()
            onNodeWithText("工作").assertHasClickAction()
            onNodeWithText("任务").assertDoesNotExist()
        } finally { app.close() }
    }

    @Test
    fun shortcutsFillTheEditableTimeAndRespectAnExplicitDate() = runComposeUiTest {
        val app = koinApplication { modules(module { single { mock<ApiQueryEngine>() }; single { mock<ApiWriter>() } }) }
        try {
            setContent { KoinIsolatedContext(app) {
                ReminderInlineComposer(emptyList(), null, LocalDate(2030, 5, 12), false, {}) { _, _ -> }
            } }
            onNodeWithContentDescription("到期").performClick()
            val date = onNodeWithContentDescription("到期日期")
            val time = onNodeWithContentDescription("到期时间")
            for ((label, expected) in listOf("上午" to "09:00", "下午" to "13:00", "晚上" to "17:00")) {
                onNodeWithText("$label $expected").performClick()
                date.assertTextEquals("2030/05/12")
                time.assertTextEquals(expected)
            }
            time.performTextReplacement("19:45")
            time.assertTextEquals("19:45")
            date.performTextClearance()
            onNodeWithText("上午 09:00").performClick()
            date.assertTextContains("/", substring = true)
            time.assertTextEquals("09:00")
        } finally { app.close() }
    }
}
