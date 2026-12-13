package org.tasks

import androidx.compose.runtime.*
import co.touchlab.kermit.Logger
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon

@Composable
internal fun ReminderWindowsTray(enabled: Boolean, onQuit: () -> Unit): Boolean {
    var installed by remember { mutableStateOf(false) }
    val quit by rememberUpdatedState(onQuit)
    DisposableEffect(enabled) {
        val icon = if (enabled && SystemTray.isSupported()) {
            try {
                val menu = PopupMenu().apply {
                    add(MenuItem("打开 ${ReminderBrand.name}").apply { addActionListener { requestForeground() } })
                    addSeparator()
                    add(MenuItem("退出").apply { addActionListener { quit() } })
                }
                TrayIcon(ReminderBrand.icon, ReminderBrand.name, menu).apply {
                    isImageAutoSize = true
                    addActionListener { requestForeground() }
                    SystemTray.getSystemTray().add(this)
                }
            } catch (e: Exception) {
                Logger.w(e) { "Unable to install tray icon; closing the window will quit" }
                null
            }
        } else null
        installed = icon != null
        onDispose {
            icon?.let { SystemTray.getSystemTray().remove(it) }
            hiddenInTray = false
        }
    }
    return enabled && installed
}
