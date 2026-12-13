package org.tasks.compose.tasklist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.tasks.themes.BaseTheme
import org.tasks.themes.isDarkTheme

@Composable
internal fun ReminderSettings(settings: ReminderSettingsPreferences, onDismiss: () -> Unit, onManageAccounts: () -> Unit) {
    var state by remember(settings) { mutableStateOf<Pair<ReminderSettingsValues, ReminderSettingsDirectory>?>(null) }
    var readFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(settings, attempt) {
        readFailed = false
        try {
            combine(settings.values, settings.directory, ::Pair).collect { state = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state = null
            readFailed = true
        }
    }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun save(action: suspend () -> Boolean) {
        if (saving) return
        saving = true
        error = null
        scope.launch {
            try {
                if (!action()) error = "清单已不可用，请重新选择。"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "未能保存设置，请重试。"
            } finally {
                saving = false
            }
        }
    }
    val dark = isDarkTheme(state?.first?.theme ?: BaseTheme.DEFAULT)
    val ink = remember(dark) { ReminderInk(dark) }
    Dialog(onDismissRequest = { if (!saving) onDismiss() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, scrimColor = Color(0x3B171B24),
    )) {
        val focus = remember { FocusRequester() }
        val shape = RoundedCornerShape(17.dp)
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            Column(Modifier.padding(horizontal = 14.dp).widthIn(max = 480.dp).fillMaxWidth()
                .heightIn(max = maxHeight * .9f).reminderDialogShadow(shape).clip(shape)
                .background(ink.side).border(1.dp, ink.line, shape).verticalScroll(rememberScrollState()).padding(24.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    ReminderLabel("设置", ink.text, 22, weight = FontWeight.Bold)
                    val source = remember { MutableInteractionSource() }
                    val focused by source.collectIsFocusedAsState()
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    val buttonShape = RoundedCornerShape(7.dp)
                    ReminderLabel("完成", if (dark) Color(0xFF202124) else Color.White, 15,
                        Modifier.focusRequester(focus).drawBehind {
                            if (focused) {
                                val gap = 3.dp.toPx()
                                drawRoundRect(ink.focus, Offset(-gap, -gap), Size(size.width + 2 * gap, size.height + 2 * gap),
                                    CornerRadius(10.dp.toPx()), style = Stroke(2.dp.toPx()))
                            }
                        }
                            .background(ink.focus, buttonShape).clip(buttonShape)
                            .clickable(source, null, enabled = !saving, role = Role.Button, onClick = onDismiss)
                            .padding(horizontal = 12.dp, vertical = 5.dp))
                }
                val snapshot = state
                if (snapshot == null) {
                    if (readFailed) {
                        ReminderLabel("无法读取设置", ink.text, 15)
                        ReminderLabel("重试", ink.focus, 15, Modifier.clickable(role = Role.Button) { attempt++ })
                    } else ReminderLabel("正在读取设置…", ink.muted, 15)
                } else {
                    val (values, directory) = snapshot
                    val theme = ReminderSettingsTheme.fromStored(values.theme)
                    SettingsGroup("外观", ink) {
                        SettingsSelect("主题", theme.label, ReminderSettingsTheme.entries, theme, { it.label }, ink, !saving) {
                            if (it != theme) save { settings.setTheme(it); true }
                        }
                        HorizontalDivider(color = ink.line)
                        SettingsToggle("紧凑任务行", values.compact, ink, dark, !saving) { save { settings.setCompact(it); true } }
                    }
                    SettingsGroup("后台运行", ink) {
                        SettingsToggle("关闭窗口时隐藏到系统托盘", values.closeToTray, ink, dark, !saving) { save { settings.setCloseToTray(it); true } }
                    }
                    SettingsHint("开启后，关闭窗口仍会保留提醒。右键托盘图标可重新打开或退出。", ink)
                    val list = directory.effectiveDefault(values.defaultListUuid)
                    SettingsGroup("新提醒事项", ink) {
                        SettingsSelect("默认清单", list?.label ?: "请选择清单", directory.lists, list, { it.label }, ink, !saving) {
                            save { settings.setDefaultList(it) }
                        }
                    }
                    val hint = when {
                        directory.lists.isEmpty() -> "没有可写清单，请先创建或获取可写清单。"
                        values.defaultListUuid != null && list == null -> "原默认清单已不可用，请重新选择。"
                        else -> "从智能列表添加时使用默认清单。在具体清单中添加时使用当前清单。"
                    }
                    SettingsHint(hint, ink)
                    SettingsGroup("账户", ink) {
                        if (directory.accounts.isEmpty()) AccountRow("账户", "未连接", ink, !saving, onManageAccounts)
                        directory.accounts.forEachIndexed { i, account ->
                            if (i > 0) HorizontalDivider(color = ink.line)
                            AccountRow(account.label, account.status, ink, !saving, onManageAccounts)
                        }
                    }
                    SettingsHint("选择账户可打开账户管理。", ink)
                    error?.let { SettingsHint(it, ink) }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, ink: ReminderInk, content: @Composable ColumnScope.() -> Unit) {
    ReminderLabel(title, ink.muted, 13, Modifier.padding(start = 8.dp, top = 20.dp, bottom = 6.dp), FontWeight.SemiBold)
    val shape = RoundedCornerShape(11.dp)
    Column(Modifier.fillMaxWidth().background(ink.tile, shape).border(1.dp, ink.line, shape)
        .padding(horizontal = 14.dp, vertical = 1.dp), content = content)
}

@Composable
private fun SettingsToggle(label: String, checked: Boolean, ink: ReminderInk, dark: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth()
        .toggleable(checked, source, null, enabled = enabled, role = Role.Checkbox) {
            onChange(it)
        }.padding(vertical = 11.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        ReminderLabel(label, ink.text, 15)
        val square = RoundedCornerShape(2.dp)
        Box(Modifier.padding(end = 3.dp).size(18.dp).reminderFocus(source, ink.focus, 2).background(if (checked) ink.focus else ink.tile, square)
            .border(1.dp, if (checked) ink.focus else ink.muted, square), contentAlignment = Alignment.Center) {
            if (checked) ReminderNavigationGlyph(REMINDER_CHECK_PATH, if (dark) Color.Black else Color.White)
        }
    }
}

@Composable
private fun SettingsHint(text: String, ink: ReminderInk) =
    ReminderLabel(text, ink.muted, 13, Modifier.padding(start = 3.dp, end = 3.dp, top = 12.dp), lineHeight = 19f)

@Composable
private fun AccountRow(label: String, status: String, ink: ReminderInk, enabled: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().reminderFocus(source, ink.focus, 4)
        .clickable(source, null, enabled = enabled, role = Role.Button, onClickLabel = "管理账户", onClick = onClick)
        .padding(vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ReminderLabel(label, ink.text, 15, Modifier.weight(1f))
        ReminderLabel(status, ink.muted, 13)
    }
}

@Composable
private fun <T> SettingsSelect(label: String, value: String, options: List<T>, current: T?, name: (T) -> String,
                               ink: ReminderInk, enabled: Boolean, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ReminderLabel(label, ink.text, 15)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Box {
                Row(Modifier.reminderFocus(source, ink.focus, 6).border(1.dp, ink.line, RoundedCornerShape(6.dp))
                    .clickable(source, null, enabled = enabled && options.isNotEmpty(), role = Role.DropdownList) { open = true }
                    .semantics { contentDescription = "$label，$value" }.padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ReminderLabel(value, ink.text, 15, Modifier.weight(1f, fill = false))
                    ReminderNavigationGlyph("M7 10l5 5 5-5", ink.text)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = ink.tile) {
                    options.forEach { option ->
                        DropdownMenuItem(text = { ReminderLabel(name(option), ink.text, 15) },
                            modifier = Modifier.semantics { selected = option == current },
                            trailingIcon = if (option == current) ({ ReminderNavigationGlyph(REMINDER_CHECK_PATH, ink.focus) }) else null,
                            onClick = { open = false; onSelect(option) })
                    }
                }
            }
        }
    }
}
