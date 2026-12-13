package org.tasks.compose.tasklist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.datastore.preferences.core.booleanPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.koin.compose.koinInject
import org.tasks.broadcast.RefreshBroadcaster
import org.tasks.data.dao.CaldavDao
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.Task
import org.tasks.di.Platform
import org.tasks.di.platform
import org.tasks.preferences.TasksPreferences
import org.tasks.themes.BaseTheme

internal enum class ReminderSettingsTheme(val label: String, val value: Int) {
    System("跟随系统", BaseTheme.SYSTEM_DEFAULT), Light("浅色", BaseTheme.LIGHT), Dark("深色", BaseTheme.DARK);

    companion object {
        fun fromStored(value: Int) = when (value) {
            BaseTheme.LIGHT -> Light
            BaseTheme.BLACK, BaseTheme.DARK, BaseTheme.WALLPAPER -> Dark
            else -> System
        }
    }
}

internal data class ReminderSettingsValues(val theme: Int, val compact: Boolean, val defaultListUuid: String?, val closeToTray: Boolean)
internal data class ReminderSettingsList(val uuid: String, val accountUuid: String, val label: String)
internal data class ReminderSettingsAccount(val label: String, val status: String)
internal data class ReminderSettingsDirectory(val lists: List<ReminderSettingsList>, val accounts: List<ReminderSettingsAccount>)

internal fun ReminderSettingsDirectory.effectiveDefault(uuid: String?): ReminderSettingsList? =
    if (uuid == null) lists.firstOrNull() else lists.singleOrNull { it.uuid == uuid }

internal val closeToTrayKey = booleanPreferencesKey("windows_reminder_close_to_tray")
private val compactRows = booleanPreferencesKey("windows_reminder_compact_rows")

/** Returns before resolving any services on other desktop platforms. */
@Composable
internal fun rememberReminderSettingsPreferences(): ReminderSettingsPreferences? {
    if (platform() != Platform.WINDOWS) return null
    val prefs = koinInject<TasksPreferences>()
    val dao = koinInject<CaldavDao>()
    val refresh = koinInject<RefreshBroadcaster>()
    return remember(prefs, dao, refresh) { ReminderSettingsPreferences(prefs, dao, refresh) }
}

internal class ReminderSettingsPreferences(
    private val preferences: TasksPreferences,
    private val calendars: CaldavDao,
    private val refresh: RefreshBroadcaster,
) {
    val values: Flow<ReminderSettingsValues> = combine(
        preferences.flow(TasksPreferences.theme, BaseTheme.DEFAULT),
        preferences.flow(compactRows, false),
        preferences.flow(TasksPreferences.defaultList, ""),
        preferences.flow(closeToTrayKey, false),
    ) { theme, compact, uuid, tray -> ReminderSettingsValues(theme, compact, uuid.takeIf { it.isNotBlank() }, tray) }
        .distinctUntilChanged()

    val directory = combine(calendars.subscribeToCalendars(), calendars.watchAccounts(), ::reminderSettingsDirectory)
        .distinctUntilChanged()

    suspend fun setTheme(theme: ReminderSettingsTheme) {
        preferences.set(TasksPreferences.theme, theme.value)
        refresh.broadcastRefresh()
    }

    suspend fun setCompact(compact: Boolean) = preferences.set(compactRows, compact)

    suspend fun setCloseToTray(enabled: Boolean) = preferences.set(closeToTrayKey, enabled)

    suspend fun setDefaultList(list: ReminderSettingsList): Boolean {
        val current = calendars.getCalendars().singleOrNull { it.uuid == list.uuid } ?: return false
        if (current.account != list.accountUuid || current.readOnly() || calendars.getAccountByUuid(list.accountUuid) == null) return false
        preferences.set(TasksPreferences.defaultList, list.uuid)
        refresh.broadcastRefresh()
        return true
    }
}

private fun reminderSettingsDirectory(calendars: List<CaldavCalendar>, accounts: List<CaldavAccount>): ReminderSettingsDirectory {
    val owners = accounts.associateBy { it.uuid }
    val identities = calendars.groupingBy { it.uuid }.eachCount()
    val choices = calendars.mapNotNull { calendar ->
        val uuid = calendar.uuid?.takeUnless { it.isBlank() || it == Task.NO_UUID } ?: return@mapNotNull null
        val owner = calendar.account?.takeUnless { it.isBlank() || it == Task.NO_UUID } ?: return@mapNotNull null
        if (calendar.readOnly() || owner !in owners || identities[uuid] != 1) return@mapNotNull null
        ReminderSettingsList(uuid, owner, calendar.name.orEmpty().ifBlank { "未命名清单" })
    }
    val names = choices.groupingBy { it.label }.eachCount()
    return ReminderSettingsDirectory(
        lists = choices.map { list ->
            if (names[list.label] == 1) list else list.copy(label = "${list.label} · ${owners.getValue(list.accountUuid).displayName()}")
        },
        accounts = accounts.map { account ->
            ReminderSettingsAccount(account.displayName(), when {
                account.isLocalList -> "本地"
                account.isLoggedOut() -> "未登录"
                account.hasError -> "同步异常"
                else -> "已配置"
            })
        },
    )
}

private fun CaldavAccount.displayName() = name.orEmpty().ifBlank { if (isLocalList) "本地账户" else "账户" }
