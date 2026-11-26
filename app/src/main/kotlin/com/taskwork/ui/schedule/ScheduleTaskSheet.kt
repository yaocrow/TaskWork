package com.taskwork.ui.schedule

import com.taskwork.core.ui.components.PopChip
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.SakuraPinkSoft
import com.taskwork.core.ui.theme.SoftOutline
import com.taskwork.data.local.entity.ScheduleRepeat
import com.taskwork.data.local.entity.ScheduledTaskEntity
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Shared creation sheet for the scheduled-task feature. It deliberately uses the platform
 * date/time dialogs: they respect the user's clock format, locale, and accessibility settings
 * without maintaining a second custom picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleTaskSheet(
    initialPrompt: String,
    providers: List<ProviderConfig>,
    initialProviderId: Long?,
    onDismiss: () -> Unit,
    onConfirm: (prompt: String, triggerAt: Long, repeat: ScheduleRepeat, provider: ProviderConfig) -> Unit,
    editingTask: ScheduledTaskEntity? = null,
    boundConversation: Boolean = false,
    onUpdate: (
        task: ScheduledTaskEntity,
        prompt: String,
        triggerAt: Long,
        repeat: ScheduleRepeat,
        provider: ProviderConfig
    ) -> Unit = { _, prompt, triggerAt, repeat, provider ->
        onConfirm(prompt, triggerAt, repeat, provider)
    }
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var prompt by rememberSaveable(editingTask?.id, initialPrompt) {
        mutableStateOf(editingTask?.prompt ?: initialPrompt)
    }
    var repeat by rememberSaveable(editingTask?.id) {
        mutableStateOf(editingTask?.repeat ?: ScheduleRepeat.NONE)
    }
    var triggerAt by rememberSaveable(editingTask?.id) {
        mutableStateOf(editingTask?.triggerAt ?: defaultTriggerAt())
    }
    val requestedProviderId = editingTask?.providerId ?: initialProviderId
    val initialProvider = remember(providers, requestedProviderId) {
        providers.firstOrNull { it.id == requestedProviderId }
            ?: providers.firstOrNull { it.isDefault }
            ?: providers.firstOrNull()
    }
    var providerId by rememberSaveable(editingTask?.id, requestedProviderId) {
        mutableStateOf(initialProvider?.id ?: 0L)
    }
    val selectedProvider = providers.firstOrNull { it.id == providerId } ?: initialProvider
    var providerMenuOpen by remember { mutableStateOf(false) }
    var timeNotice by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(editingTask?.id, initialPrompt) {
        if (editingTask == null && initialPrompt.isBlank()) {
            delay(320)
            runCatching { focusRequester.requestFocus() }
        }
    }

    fun openDatePicker() {
        val calendar = Calendar.getInstance().apply { timeInMillis = triggerAt }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply {
                    timeInMillis = triggerAt
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, month)
                    set(Calendar.DAY_OF_MONTH, day)
                }
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        picked.set(Calendar.HOUR_OF_DAY, hour)
                        picked.set(Calendar.MINUTE, minute)
                        picked.set(Calendar.SECOND, 0)
                        picked.set(Calendar.MILLISECOND, 0)
                        val candidate = picked.timeInMillis
                        val safe = candidate.coerceAtLeast(
                            System.currentTimeMillis() + 60_000L
                        )
                        if (safe != candidate) {
                            timeNotice = "已调整到至少 1 分钟之后"
                        }
                        triggerAt = safe
                    },
                    calendar.get(Calendar.HOUR_OF_DAY),
                    calendar.get(Calendar.MINUTE),
                    true
                ).show()
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CreamCard
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (editingTask == null) "安排定时任务" else "编辑定时任务",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (editingTask == null) {
                            if (boundConversation) {
                                "到点后由 Agent 自动接管手机执行，结果会追加到这条历史对话。"
                            } else {
                                "到点后由 Agent 自动接管手机执行，结果会回到对话里。"
                            }
                        } else {
                            "修改后按新时间重新排队；历史结果和对话会保留。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }
            Spacer(Modifier.height(18.dp))

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it.take(20_000) },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                label = { Text("要 Agent 做什么") },
                placeholder = { Text("例如：打开课程表，把今天的作业安排发到群里") },
                minLines = 4,
                maxLines = 8,
                shape = RoundedCornerShape(18.dp)
            )
            Spacer(Modifier.height(14.dp))

            Text("执行模型", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SakuraPinkSoft)
                    .clickable(enabled = providers.isNotEmpty(), role = androidx.compose.ui.semantics.Role.Button) {
                        providerMenuOpen = true
                    }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    selectedProvider?.let { "${it.name} · ${it.modelName}" }
                        ?: "未配置 Provider，请先到设置添加",
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium
                )
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = InkSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(
                expanded = providerMenuOpen,
                onDismissRequest = { providerMenuOpen = false }
            ) {
                providers.forEach { provider ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                "${provider.name} · ${provider.modelName}" +
                                    if (provider.isDefault) "（默认）" else ""
                            )
                        },
                        onClick = {
                            providerId = provider.id
                            providerMenuOpen = false
                        }
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            Text("执行时间", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SakuraPinkSoft)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                        openDatePicker()
                    }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.DateRange,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    formatScheduleDate(triggerAt),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text("修改", style = MaterialTheme.typography.labelSmall, color = InkSecondary)
            }
            timeNotice?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = InkSecondary)
            }
            if (triggerAt <= System.currentTimeMillis()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "请选择晚于当前时间，否则无法保存。",
                    style = MaterialTheme.typography.labelSmall,
                    color = CoralRed
                )
            }
            Spacer(Modifier.height(14.dp))

            Text("重复", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScheduleRepeat.entries.forEach { rule ->
                    PopChip(
                        selected = repeat == rule,
                        onClick = { repeat = rule },
                        label = { Text(rule.label) }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SoftOutline.copy(alpha = 0.55f))
                    .padding(14.dp)
            ) {
                Text(
                    "后台执行说明",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "任务到点会接管屏幕，请保持无障碍服务开启、手机已解锁且屏幕点亮。" +
                        "系统省电策略可能让执行稍微延后；高风险操作仍会弹出确认通知。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
            Spacer(Modifier.height(18.dp))

            GradientButton(
                text = if (editingTask == null) "创建定时任务" else "保存修改",
                enabled = prompt.isNotBlank() &&
                    selectedProvider != null &&
                    triggerAt > System.currentTimeMillis(),
                onClick = {
                    val provider = selectedProvider ?: return@GradientButton
                    if (editingTask == null) {
                        onConfirm(prompt.trim(), triggerAt, repeat, provider)
                    } else {
                        onUpdate(editingTask, prompt.trim(), triggerAt, repeat, provider)
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("取消")
            }
        }
    }
}

private fun defaultTriggerAt(): Long =
    Calendar.getInstance().apply {
        add(Calendar.MINUTE, 10)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

fun formatScheduleDate(epochMillis: Long): String =
    SimpleDateFormat("yyyy 年 M 月 d 日 HH:mm", Locale.CHINA)
        .format(Date(epochMillis))

fun formatScheduleDateShort(epochMillis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
        .format(Date(epochMillis))
