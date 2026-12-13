package org.tasks

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.awt.datatransfer.StringSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.mockito.kotlin.mock
import org.tasks.api.ApiQueryEngine
import org.tasks.api.ApiWriter

@OptIn(ExperimentalComposeUiApi::class)
class ReminderWindowsClipboardTest {
    private class FakeClipboard(val read: () -> ClipEntry?) : Clipboard {
        var reads = 0
        override suspend fun getClipEntry(): ClipEntry? {
            reads++
            return read()
        }
        override suspend fun setClipEntry(clipEntry: ClipEntry?) = error("unexpected write")
    }

    @Test
    fun sustainedContentionSkipsOnlyThisPaste() = runTest {
        var busy = true
        val entry = ClipEntry(StringSelection("fixture"))
        val source = FakeClipboard { if (busy) error("cannot open system clipboard") else entry }
        val clipboard = ReminderWindowsClipboard(source)
        assertNull(clipboard.getClipEntry())
        assertEquals(4, source.reads)
        busy = false
        assertSame(entry, clipboard.getClipEntry())
        assertEquals(5, source.reads)
    }

    @Test
    fun emptyClipboardIsNotRetried() = runTest {
        val source = FakeClipboard { null }
        assertNull(ReminderWindowsClipboard(source).getClipEntry())
        assertEquals(1, source.reads)
    }

    @Test
    fun unrelatedFailureAndCancellationAreNotRetried() {
        for (failure in listOf(IllegalStateException("other failure"), CancellationException("cannot open system clipboard"))) {
            val source = FakeClipboard { throw failure }
            assertSame(failure, assertThrows(IllegalStateException::class.java) {
                runTest { ReminderWindowsClipboard(source).getClipEntry() }
            })
            assertEquals(1, source.reads)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun sustainedContentionPreservesTheCandidateFieldSelectionForTheNextPaste() = runComposeUiTest {
        var busy = true
        val source = FakeClipboard {
            if (busy) error("cannot open system clipboard")
            ClipEntry(StringSelection("!"))
        }
        setContent {
            CompositionLocalProvider(LocalClipboard provides source) {
                ProvideReminderWindowsClipboard {
                    var text by remember { mutableStateOf(TextFieldValue("abc", TextRange(1, 2))) }
                    BasicTextField(text, onValueChange = { text = it })
                }
            }
        }
        val field = onNode(hasSetTextAction())
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        field.performSemanticsAction(SemanticsActions.PasteText)
        mainClock.advanceTimeBy(100)
        waitForIdle()
        field.assertTextEquals("abc")
        assertEquals(4, source.reads)

        busy = false
        field.performSemanticsAction(SemanticsActions.PasteText)
        waitUntil(timeoutMillis = 5_000) { field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text == "a!c" }
        field.assertTextEquals("a!c")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun inlineReminderPastesIntoNotesAfterTransientContention() = runComposeUiTest {
        var busy = true
        val source = FakeClipboard {
            if (busy) {
                busy = false
                error("cannot open system clipboard")
            }
            ClipEntry(StringSelection("fixture"))
        }
        val app = koinApplication {
            modules(module {
                single { mock<ApiQueryEngine>() }
                single { mock<ApiWriter>() }
            })
        }
        try {
            setContent {
                KoinIsolatedContext(app) {
                    CompositionLocalProvider(LocalClipboard provides source) {
                        ProvideReminderWindowsClipboard {
                            ReminderInlineComposer(emptyList(), null, null, false, {}) { _, _ -> }
                        }
                    }
                }
            }
            onNodeWithContentDescription("标题").assertIsFocused()
            val notes = onNodeWithContentDescription("备注")
            notes.performSemanticsAction(SemanticsActions.RequestFocus)
            notes.performSemanticsAction(SemanticsActions.PasteText)
            mainClock.advanceTimeBy(100)
            waitForIdle()
            assertEquals(2, source.reads)
            notes.assertTextEquals("fixture")
        } finally {
            app.close()
        }
    }
}
