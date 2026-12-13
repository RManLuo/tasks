package org.tasks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import co.touchlab.kermit.Logger
import java.awt.Desktop
import java.awt.EventQueue
import java.awt.Frame

private const val TAG = "WindowForeground"

@Volatile
private var quitting = false

fun setQuitting(value: Boolean) {
    quitting = value
}

internal var hiddenInTray by mutableStateOf(false)

fun requestForeground() {
    EventQueue.invokeLater {
        if (quitting) return@invokeLater
        val restoringFromTray = hiddenInTray
        hiddenInTray = false
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().requestForeground(true)
            }
        } catch (e: Exception) {
            Logger.d(throwable = e, tag = TAG) { "requestForeground unavailable" }
        }

        appWindows().forEach { frame ->
            // Compose owns tray visibility. Showing the peer here can race a second close.
            if (!restoringFromTray && !frame.isVisible) {
                frame.isVisible = true
            }
            frame.extendedState = frame.extendedState and Frame.ICONIFIED.inv()
            frame.toFront()
            frame.requestFocus()
        }
    }
}

private fun appWindows(): List<Frame> =
    Frame.getFrames().filter { it::class.java.name == COMPOSE_WINDOW }

private const val COMPOSE_WINDOW = "androidx.compose.ui.awt.ComposeWindow"
