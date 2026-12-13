package org.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val READ_ATTEMPTS = 4
private const val RETRY_DELAY_MS = 25L

internal class ReminderWindowsClipboard(private val delegate: Clipboard) : Clipboard by delegate {
    override suspend fun getClipEntry(): ClipEntry? {
        repeat(READ_ATTEMPTS) { attempt ->
            try {
                return delegate.getClipEntry()
            } catch (e: IllegalStateException) {
                if (e is CancellationException || e.message != "cannot open system clipboard") throw e
                if (attempt < READ_ATTEMPTS - 1) delay(RETRY_DELAY_MS)
            }
        }
        return null // The clipboard is still busy. Leave the selection unchanged.
    }
}

@Composable
internal fun ProvideReminderWindowsClipboard(content: @Composable () -> Unit) {
    val delegate = LocalClipboard.current
    val clipboard = remember(delegate) { ReminderWindowsClipboard(delegate) }
    CompositionLocalProvider(LocalClipboard provides clipboard, content = content)
}
