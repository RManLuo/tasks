package org.tasks.compose.tasklist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.RECT
import java.awt.Window

@Composable
internal fun rememberReminderClientWidth(window: Window): Dp? {
    val canvas = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    // AWT can round decorated insets and paint outside the visible Win32 client area.
    return remember(window, canvas, density) {
        if (!window.isShowing) null else {
            val rect = RECT()
            val hwnd = HWND(Native.getComponentPointer(window))
            if (User32.INSTANCE.GetClientRect(hwnd, rect) && rect.right > rect.left) {
                with(density) { (rect.right - rect.left).toDp() }
            } else null
        }
    }
}
