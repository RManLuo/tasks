package org.tasks.compose.tasklist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.koin.compose.koinInject
import org.tasks.data.dao.CaldavDao
import org.tasks.data.entity.CaldavAccount
import org.tasks.sync.SyncRunner
import org.tasks.sync.SyncSource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** [status] is a short note shown beside the button, such as the last sync time or a failure. */
internal data class ReminderSyncControl(
    val syncing: Boolean,
    val status: String?,
    val failed: Boolean,
    val onSync: () -> Unit,
)

private val SYNCABLE_TYPES = setOf(
    CaldavAccount.TYPE_CALDAV,
    CaldavAccount.TYPE_TASKS,
    CaldavAccount.TYPE_ETEBASE,
    CaldavAccount.TYPE_GOOGLE_TASKS,
    CaldavAccount.TYPE_MICROSOFT,
)

internal fun reminderSyncControl(
    status: SyncRunner.Status,
    accounts: List<CaldavAccount>?,
    zone: ZoneId,
    onSync: () -> Unit,
): ReminderSyncControl? {
    val syncable = accounts?.filter { it.accountType in SYNCABLE_TYPES }.orEmpty()
    if (syncable.isEmpty()) return null
    val failed = !status.running && syncable.any { it.hasError }
    val note = when {
        status.running -> null
        failed -> "同步失败"
        else -> status.lastFinishedAt?.let {
            "已同步 " + DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(it).atZone(zone))
        }
    }
    return ReminderSyncControl(status.running, note, failed, onSync)
}

@Composable
internal fun rememberReminderSyncControl(): ReminderSyncControl? {
    val runner = koinInject<SyncRunner>()
    val dao = koinInject<CaldavDao>()
    val status by runner.status.collectAsState()
    val accounts by remember(dao) { dao.watchAccounts() }.collectAsState(null)
    return reminderSyncControl(status, accounts, ZoneId.systemDefault()) {
        runner.sync(SyncSource.USER_INITIATED)
    }
}

@Composable
internal fun ReminderSyncButton(control: ReminderSyncControl, ink: ReminderInk, showStatus: Boolean) {
    if (showStatus) control.status?.let {
        ReminderLabel(it, if (control.failed) Color(0xFFD93025) else ink.muted, 12)
    }
    ReminderLabel(if (control.syncing) "同步中…" else "同步", if (control.syncing) ink.muted else ink.focus, 13,
        Modifier.background(ink.side, RoundedCornerShape(8.dp))
            .clickable(enabled = !control.syncing, role = Role.Button, onClick = control.onSync)
            .padding(horizontal = 11.dp, vertical = 6.dp).reminderLineHeight(19.5.sp))
}
