package com.taskwork.ui.settings

import com.taskwork.core.ui.theme.PopInk
import com.taskwork.core.ui.theme.PopShadow
import com.taskwork.core.ui.theme.PopCyan
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import com.taskwork.core.ui.components.PopChip
import com.taskwork.core.ui.components.FolderTab
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskwork.BuildConfig
import com.taskwork.agent.AgentToolMode
import com.taskwork.agent.PhoneRunDiagnostics
import com.taskwork.agent.ScreenshotMode
import com.taskwork.agent.TakeoverDiagnosticsEvaluator
import com.taskwork.agent.ToolProtocolCache
import com.taskwork.ai.model.ProviderType
import com.taskwork.core.di.appContainer
import com.taskwork.core.di.appViewModelFactory
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.components.MascotAvatar
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CreamBackground
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.Lavender
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.SoftOutline
import com.taskwork.core.ui.theme.ThemeMode
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.phone.accessibility.AccessibilityBridge
import com.taskwork.phone.accessibility.AccessibilityStatus
import com.taskwork.phone.stream.ScreenStreamActivity
import com.taskwork.ui.security.AppLockSettingsCard
import com.taskwork.voice.VoiceInputMode
import com.taskwork.voice.VoiceModelStatus
import kotlinx.coroutines.launch

/**
 * One ordered index for the long settings page. Keeping the labels, search terms and
 * LazyColumn positions together makes a deliberate card reorder update one place instead
 * of scattering magic numbers between the quick chips and a future search dialog.
 */
private data class SettingsNavTarget(
    val label: String,
    val searchHint: String,
    val index: Int,
    val quickLabel: String? = null
)

private val settingsNavTargets = listOf(
    SettingsNavTarget("外观与主题", "深色 夜间 浅色 跟随系统 主题", 2, "外观"),
    SettingsNavTarget("模型与 Provider", "API Key 默认模型 服务商 协议", 3, "模型"),
    SettingsNavTarget("MCP 插件", "联网搜索 GitHub 浏览器 远程工具", 4, "插件"),
    SettingsNavTarget("Token 用量", "消耗 趋势 请求 统计", 5, "用量"),
    SettingsNavTarget("备份与导出", "Markdown JSON 恢复 本地文件", 6, "备份"),
    SettingsNavTarget("文件产物", "Agent 报告 表格 代码 产物库", 7, "产物"),
    SettingsNavTarget("长期记忆", "偏好 常用入口 记忆库", 8, "记忆"),
    SettingsNavTarget("手机接管自检", "手机操控 接管 权限 无障碍 诊断 实时屏幕 预览", 9, "接管"),
    SettingsNavTarget("视觉通道自检", "截图 脱敏 屏幕 诊断", 10, "诊断"),
    SettingsNavTarget("设备端到端自检", "点击 长按 输入 滑动 真机", 11),
    SettingsNavTarget("自动执行预算", "最大动作数 API 请求数", 12),
    SettingsNavTarget("Agent 决策协议", "Tool Calling JSON 原生工具", 13, "Agent"),
    SettingsNavTarget("自定义指令", "聊天 system 提示 语气 格式", 14),
    SettingsNavTarget("屏幕截图上传", "每一步 按需 视觉 隐私", 15, "隐私"),
    SettingsNavTarget("本地 OCR", "离线 文字识别 PP-OCRv5", 16),
    SettingsNavTarget("语音输入与朗读", "麦克风 离线模型 自动朗读 连续对话", 17, "语音"),
    SettingsNavTarget("高风险确认", "支付 发送 删除 安全", 18, "安全"),
    SettingsNavTarget("应用锁与数据库加密", "PIN 解锁 自动锁定 SQLCipher 密文 密钥", 19),
    SettingsNavTarget("版本信息", "versionCode 构建", 20)
)

@Composable
private fun SettingsHeader() {
    SakuraCard(corner = 26.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotAvatar(size = 70.dp, contentDescription = null)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("设置", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "模型、插件与偏好，都整理在这里",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
            PillBadge("v${BuildConfig.VERSION_NAME}", Lavender)
        }
    }
}

@Composable
private fun SettingsQuickNav(
    onJump: (Int) -> Unit,
    onSearch: () -> Unit
) {
    // A compact index keeps the long settings page navigable without hiding any
    // existing switches or turning the screen into a second-level IA.
    val targets = settingsNavTargets.filter { it.quickLabel != null }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CreamBackground.copy(alpha = 0.97f))
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.size(48.dp)) {
        Box(Modifier.matchParentSize().offset(x = 3.dp, y = 3.dp).background(PopShadow, CircleShape))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(CreamCard)
                .border(2.dp, PopInk, CircleShape)
                .clickable(role = Role.Button, onClick = onSearch),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = "搜索设置项",
                tint = InkPrimary,
                modifier = Modifier.size(21.dp)
            )
        }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            targets.forEach { target ->
                FolderTab(
                    selected = false,
                    onClick = { onJump(target.index) },
                    label = target.quickLabel ?: target.label
                )
            }
        }
    }
}

@Composable
private fun SettingsSearchDialog(
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(160)
        runCatching { focusRequester.requestFocus() }
    }
    val normalized = query.trim()
    val results = remember(normalized) {
        if (normalized.isBlank()) {
            settingsNavTargets
        } else {
            val lower = normalized.lowercase()
            settingsNavTargets.filter { target ->
                target.label.lowercase().contains(lower) ||
                    target.searchHint.lowercase().contains(lower)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("搜索设置") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(40) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null)
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "清空搜索",
                                    tint = InkSecondary
                                )
                            }
                        }
                    } else {
                        null
                    },
                    placeholder = { Text("例如：API、记忆、语音、隐私") }
                )
                Spacer(Modifier.height(10.dp))
                if (results.isEmpty()) {
                    Text(
                        "没有找到相关设置",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {
                        items(results, key = { it.index }) { target ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(role = Role.Button) {
                                        onJump(target.index)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        target.label,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        target.searchHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkSecondary
                                    )
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = InkSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    onEditProvider: (Long) -> Unit,
    onAddPreset: (String) -> Unit,
    onManageMcp: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenArtifacts: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val viewModel: SettingsViewModel = viewModel(factory = appViewModelFactory(context))

    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val maxActions by viewModel.maxActions.collectAsStateWithLifecycle()
    val maxApiRequests by viewModel.maxApiRequests.collectAsStateWithLifecycle()
    val maxRunSeconds by viewModel.maxRunSeconds.collectAsStateWithLifecycle()
    val customSystemPrompt by viewModel.customSystemPrompt.collectAsStateWithLifecycle()
    val screenshotMode by viewModel.screenshotMode.collectAsStateWithLifecycle()
    val highRiskApproval by viewModel.highRiskApprovalEnabled.collectAsStateWithLifecycle()
    val localOcrEnabled by viewModel.localOcrEnabled.collectAsStateWithLifecycle()
    val voiceInputMode by viewModel.voiceInputMode.collectAsStateWithLifecycle()
    val autoSpeakReplies by viewModel.autoSpeakReplies.collectAsStateWithLifecycle()
    val continuousVoiceEnabled by viewModel.continuousVoiceEnabled.collectAsStateWithLifecycle()
    val voiceModelStatus by viewModel.voiceModelStatus.collectAsStateWithLifecycle()
    val voiceEngineSummary by viewModel.voiceEngineSummary.collectAsStateWithLifecycle()
    val speechNotice by viewModel.speechNotice.collectAsStateWithLifecycle()
    val agentToolMode by viewModel.agentToolMode.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val executionProviderId by viewModel.executionProviderId.collectAsStateWithLifecycle()
    val fastProviderId by viewModel.fastProviderId.collectAsStateWithLifecycle()
    val verificationProviderId by viewModel.verificationProviderId.collectAsStateWithLifecycle()
    val accessibilityEnabled by viewModel.accessibilityEnabled.collectAsStateWithLifecycle()
    val accessibilityConnected by AccessibilityBridge.connected.collectAsStateWithLifecycle()
    val latestPhoneRun by viewModel.latestPhoneRun.collectAsStateWithLifecycle()
    val recentPhoneTask by viewModel.recentPhoneTask.collectAsStateWithLifecycle()
    val providerTest by viewModel.providerTest.collectAsStateWithLifecycle()
    val selectedProvider = providers.firstOrNull { it.isDefault } ?: providers.firstOrNull()
    val takeoverDiagnostics = TakeoverDiagnosticsEvaluator.evaluate(
        serviceEnabled = accessibilityEnabled,
        serviceConnected = accessibilityConnected,
        provider = selectedProvider,
        toolMode = agentToolMode,
        toolProtocolUnsupported = selectedProvider?.let { ToolProtocolCache.isUnsupported(it) } == true,
        screenshotMode = screenshotMode,
        ocrEnabled = localOcrEnabled
    )
    val visionCheck = viewModel.visionCheck
    val appLockController = remember { context.appContainer().appLockController }
    val databaseEncrypted = remember { context.appContainer().databaseEncryptionEnabled }
    val deviceCredentialAvailable = remember {
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    }
    var pendingDelete by remember { mutableStateOf<Long?>(null) }
    var showPresetPicker by remember { mutableStateOf(false) }
    var settingsSearchOpen by remember { mutableStateOf(false) }
    var showRunTimeline by remember(latestPhoneRun?.runId) { mutableStateOf(false) }
    val deviceTest = viewModel.deviceTest
    val deviceTestRunning = viewModel.deviceTestRunning
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Leave the pinned quick index visible above the destination instead of letting
    // the sticky header cover the first line of the card we just jumped to.
    val stickyHeaderOffset = with(LocalDensity.current) { (-68).dp.roundToPx() }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Box(Modifier.fillMaxWidth()) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        state = listState,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = if (landscape) 152.dp else 18.dp, end = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { SettingsHeader() }

        // The quick index stays pinned while scanning the 17 sections, so search and
        // jumps remain reachable without scrolling back to the top.
        stickyHeader {
            if (!landscape) SettingsQuickNav(
                onJump = { index ->
                    scope.launch {
                        listState.animateScrollToItem(index, scrollOffset = stickyHeaderOffset)
                    }
                },
                onSearch = { settingsSearchOpen = true }
            )
        }

        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("外观与主题", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    ThemeMode.entries.forEach { mode ->
                        FolderTab(
                            selected = themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = mode.label
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "选择界面配色。跟随系统时，Android 打开深色模式后 App 会自动切换；手动选择会忽略系统设置。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    themeMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        item {
            SakuraCard {
                Text("AI Provider 管理", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "执行模型负责手机任务决策；快模型处理路由和明确的单步任务；复核模型独立验收。未指定时自动沿用默认 Provider。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Spacer(Modifier.height(4.dp))
                providers.forEach { provider ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(provider.name, style = MaterialTheme.typography.titleMedium)
                                if (provider.isDefault) {
                                    Spacer(Modifier.size(6.dp))
                                    PillBadge("默认", HoneyAmber)
                                }
                            }
                            Text(
                                "${provider.type.displayName} · ${provider.protocol.shortName} · ${provider.modelName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkSecondary
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                PopChip(
                                    selected = executionProviderId == provider.id,
                                    onClick = { viewModel.toggleExecutionRole(provider.id) },
                                    label = { Text("执行") }
                                )
                                PopChip(
                                    selected = fastProviderId == provider.id,
                                    onClick = { viewModel.toggleFastRole(provider.id) },
                                    label = { Text("快模型") }
                                )
                                PopChip(
                                    selected = verificationProviderId == provider.id,
                                    onClick = { viewModel.toggleVerificationRole(provider.id) },
                                    label = { Text("复核") }
                                )
                            }
                            if (provider.needsApiKey && !provider.hasApiKey) {
                                Text(
                                    "未配置 API Key",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CoralRed
                                )
                            }
                        }
                        IconButton(onClick = { viewModel.setDefault(provider.id) }) {
                            Icon(Icons.Default.Star, contentDescription = "设为默认")
                        }
                        IconButton(onClick = { onEditProvider(provider.id) }) {
                            Text("编辑", style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = { pendingDelete = provider.id }) {
                            Icon(Icons.Default.Delete, contentDescription = "删除", tint = CoralRed)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                GradientButton(
                    "添加 Provider",
                    leadingIcon = { Icon(Icons.Default.Add, null, tint = androidx.compose.ui.graphics.Color.White) }
                ) { showPresetPicker = true }
            }
        }

        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("MCP 插件", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "接入联网搜索、文档查询、GitHub、浏览器等远程 MCP 服务器。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    TextButton(onClick = onManageMcp) { Text("管理") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("统一安全门", MintGreen)
                    PillBadge("写操作需确认", HoneyAmber)
                }
            }
        }
        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Token 用量", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "查看各 Provider 的 token 消耗、近 7 天趋势和最近请求；只保存在本机。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    TextButton(onClick = onOpenUsage) { Text("查看") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("本地统计", MintGreen)
                    PillBadge("不保存正文", Lavender)
                }
            }
        }
        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("备份与导出", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "把会话导出为 Markdown，或把全部本地数据备份为 JSON 后在新设备恢复。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    TextButton(onClick = onOpenBackup) { Text("管理") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("本地文件", MintGreen)
                    PillBadge("不含密钥", Lavender)
                }
            }
        }
        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("文件产物", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "把 Agent 回复里的报告、表格和代码存成 Markdown、CSV 或源码文件，随时预览、重命名、分享或导出。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    TextButton(onClick = onOpenArtifacts) { Text("管理") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("应用私有目录", MintGreen)
                    PillBadge("不进入媒体库", Lavender)
                }
            }
        }
        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("长期记忆", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "保存常用入口、操作偏好和稳定信息，让 Agent 在聊天和手机任务中参考。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    TextButton(onClick = onOpenMemory) { Text("管理") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("仅本机", MintGreen)
                    PillBadge("可随时关闭", Lavender)
                }
            }
        }
        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("手机接管自检", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "逐项检查普通聊天接管手机所需条件。红项必须先处理；工具协议和视觉项有本地兜底，不会阻塞纯文字页面。" +
                                "「测试当前接口」会真实发一次最小请求，并显示最近一次手机任务的结果。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    PillBadge(
                        if (takeoverDiagnostics.canTakeOver) "基础条件已满足" else "还有条件未满足",
                        if (takeoverDiagnostics.canTakeOver) MintGreen else CoralRed
                    )
                }
                Spacer(Modifier.height(8.dp))

                DiagnosticRow(
                    level = if (accessibilityEnabled) DiagnosticLevel.PASS else DiagnosticLevel.FAIL,
                    title = "无障碍服务开关",
                    detail = if (accessibilityEnabled) {
                        "系统设置中已开启"
                    } else {
                        "未开启；普通聊天不会进入手机执行器"
                    }
                )
                DiagnosticRow(
                    level = if (accessibilityConnected) DiagnosticLevel.PASS else DiagnosticLevel.FAIL,
                    title = "服务连接",
                    detail = if (accessibilityConnected) {
                        "已连接到 TaskWork，可以读取屏幕"
                    } else if (accessibilityEnabled) {
                        "已开启但未连接，请到系统设置关闭再开启一次"
                    } else {
                        "服务未开启，无法连接"
                    }
                )
                DiagnosticRow(
                    level = if (selectedProvider != null) DiagnosticLevel.PASS else DiagnosticLevel.FAIL,
                    title = "默认模型",
                    detail = selectedProvider?.summary ?: "还没有默认 Provider"
                )
                DiagnosticRow(
                    level = if (takeoverDiagnostics.providerReady) DiagnosticLevel.PASS else DiagnosticLevel.FAIL,
                    title = "API Key",
                    detail = when {
                        selectedProvider == null -> "先添加 Provider"
                        !selectedProvider.needsApiKey -> "当前协议不需要 Key"
                        selectedProvider.hasApiKey -> "已配置"
                        else -> "未配置，手机任务无法请求模型"
                    }
                )
                DiagnosticRow(
                    level = if (
                        takeoverDiagnostics.nativeTools &&
                        selectedProvider?.capabilities?.supportsToolCalling == true
                    ) DiagnosticLevel.PASS else DiagnosticLevel.WARN,
                    title = "工具协议",
                    detail = when {
                        selectedProvider == null -> "先添加 Provider"
                        takeoverDiagnostics.nativeTools &&
                            selectedProvider.capabilities.supportsToolCalling ->
                            "原生 Tool Calling 可用"
                        agentToolMode == AgentToolMode.NATIVE ->
                            "已强制原生工具；接口可能拒绝，随后自动回退 JSON"
                        agentToolMode == AgentToolMode.JSON ->
                            "已选择兼容 JSON，仍可接管"
                        else -> "将使用兼容 JSON 兜底，仍可接管"
                    }
                )
                DiagnosticRow(
                    level = if (takeoverDiagnostics.visionReady) DiagnosticLevel.PASS else DiagnosticLevel.WARN,
                    title = "视觉与 OCR",
                    detail = when {
                        takeoverDiagnostics.visionReady -> "模型支持图片输入"
                        takeoverDiagnostics.ocrFallbackReady ->
                            "模型不支持图片，已启用本地 OCR 兜底"
                        else ->
                            "模型不支持图片且 OCR 未开启；图片类页面可能失败"
                    }
                )
                DiagnosticRow(
                    level = if (screenshotMode.allowsUpload) DiagnosticLevel.PASS else DiagnosticLevel.WARN,
                    title = "屏幕截图上传",
                    detail = when (screenshotMode) {
                        ScreenshotMode.OFF ->
                            if (takeoverDiagnostics.visionReady) {
                                "已关闭：模型支持图片，但截图不会发送；look 请求会以“需要视觉能力”停止"
                            } else {
                                "已关闭：只使用无障碍文字与本地 OCR，图片类页面可能失败"
                            }
                        ScreenshotMode.ON_DEMAND ->
                            "按需：首步与文字稀疏界面自动附图，其余步骤由 look 索取"
                        ScreenshotMode.ALWAYS ->
                            "每步：每一步都附图，视觉证据最完整，也最慢、最费额度"
                    }
                )
                latestPhoneRun?.let { run ->
                    val result = run.result
                    val diagnosis = PhoneRunDiagnostics.summarize(run)
                    val level = when {
                        run.isRunning -> DiagnosticLevel.WARN
                        result?.completed == true -> DiagnosticLevel.PASS
                        else -> DiagnosticLevel.FAIL
                    }
                    DiagnosticRow(
                        level = level,
                        title = "最近一次手机任务",
                        detail = "${run.task.take(60)} · ${diagnosis.headline}"
                    )
                    Text(
                        "定位：${diagnosis.location}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (level == DiagnosticLevel.PASS) MintGreen else InkSecondary
                    )
                    Text(
                        diagnosis.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    if (diagnosis.timeline.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { showRunTimeline = !showRunTimeline },
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) {
                                Text(if (showRunTimeline) "收起最近步骤" else "展开最近步骤")
                            }
                            TextButton(
                                onClick = {
                                    clipboard?.setPrimaryClip(
                                        ClipData.newPlainText(
                                            "TaskWork 手机任务诊断",
                                            PhoneRunDiagnostics.formatForClipboard(run, diagnosis)
                                        )
                                    )
                                    Toast.makeText(context, "诊断已复制", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Text("复制诊断")
                            }
                        }
                        if (showRunTimeline) {
                            diagnosis.timeline.forEach { item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        "第${item.stepNo}步",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkSecondary,
                                        modifier = Modifier.width(52.dp)
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            item.kind,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (item.failed) CoralRed else InkPrimary
                                        )
                                        Text(
                                            item.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = InkSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (latestPhoneRun == null) {
                    recentPhoneTask?.let { task -> PersistedPhoneRunSummary(task) }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { context.startActivity(AccessibilityStatus.settingsIntent()) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text(if (accessibilityEnabled) "管理无障碍权限" else "去系统设置开启")
                    }
                    TextButton(onClick = { viewModel.refreshAccessibility() }) {
                        Text("重新检测")
                    }
                }
                Spacer(Modifier.height(8.dp))
                GradientButton(
                    if (providerTest.running) "取消测试" else "测试当前接口",
                    enabled = providerTest.running || selectedProvider != null
                ) {
                    if (providerTest.running) viewModel.cancelProviderTest()
                    else viewModel.testProviderConnection()
                }
                providerTest.report?.let { report ->
                    DiagnosticRow(
                        level = if (report.connected) DiagnosticLevel.PASS else DiagnosticLevel.FAIL,
                        title = "接口实测",
                        detail = "${report.message} · ${report.latencyMs} ms"
                    )
                    report.toolProtocol?.let { tool ->
                        DiagnosticRow(
                            level = if (tool.ok) DiagnosticLevel.PASS else DiagnosticLevel.WARN,
                            title = "工具协议实测",
                            detail = tool.message
                        )
                    }
                    report.vision?.let { vision ->
                        DiagnosticRow(
                            level = if (vision.supported) DiagnosticLevel.PASS else DiagnosticLevel.WARN,
                            title = "视觉能力实测",
                            detail = buildString {
                                append(vision.message)
                                if (vision.latencyMs > 0) append(" · ").append(vision.latencyMs).append(" ms")
                            }
                        )
                    }
                }
                providerTest.notice?.let { notice ->
                    Text(
                        notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(context, ScreenStreamActivity::class.java))
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text("打开实时屏幕预览")
                }
                Text(
                    "P2.1：用 MediaProjection 在本机实时查看手机画面，并把同一路 JPEG 关键帧供 AI 观察步骤使用；动作仍由无障碍执行器完成。仅绑定本机回环地址，不上传查看器画面。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        item {
            SakuraCard {
                Text("视觉通道自检", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "在本机截取一张屏幕并即时做敏感区域遮挡，用于确认截图通道在真机上确实可用。" +
                        "截图仅留在本机，不会因为这次自检而上传。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(12.dp))
                GradientButton(
                    if (visionCheck?.running == true) "正在截图…" else "运行视觉自检",
                    enabled = visionCheck?.running != true
                ) { viewModel.runVisionSelfCheck() }

                val result = visionCheck
                if (result != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        result.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (result.ok) MintGreen else CoralRed
                    )
                    if (result.ok) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "尺寸 ${result.widthPx}×${result.heightPx} · 遮挡 ${result.maskedRegions} 处 · 耗时 ${result.elapsedMs} ms",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                    result.preview?.let { bitmap ->
                        Spacer(Modifier.height(10.dp))
                        Text("脱敏后预览（黑块即被遮挡的敏感区域）", color = InkSecondary,
                            style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        Image(
                            bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                            contentDescription = "脱敏后的截图预览",
                            modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                }
            }
        }

        item {
            SakuraCard {
                Text("设备端到端自检", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "先打开「TaskWork 测试目标」应用并让它停留在前台，再运行本自检。" +
                        "它会真实读取屏幕、点击、长按、输入、上滑并截图，逐项记录耗时。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(12.dp))
                GradientButton(
                    if (deviceTestRunning) "正在自检…（约十几秒）" else "运行端到端自检",
                    enabled = !deviceTestRunning
                ) { viewModel.runDeviceSelfTest() }

                deviceTest?.let { report ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (report.allPassed) "全部 ${report.steps.size} 项通过 · 总耗时 ${report.totalMs} ms"
                        else "${report.passed}/${report.steps.size} 项通过 · 总耗时 ${report.totalMs} ms",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (report.allPassed) MintGreen else CoralRed
                    )
                    Spacer(Modifier.height(8.dp))
                    report.steps.forEach { step ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(
                                if (step.passed) "PASS" else "FAIL",
                                color = if (step.passed) MintGreen else CoralRed,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(48.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text("${step.name} · ${step.elapsedMs} ms",
                                    style = MaterialTheme.typography.bodyMedium)
                                Text(step.detail, style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary)
                            }
                        }
                    }
                }
            }
        }

        item {
            SakuraCard {
                Text("自动执行预算", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                NumberField("每任务最大动作数", maxActions, viewModel::setMaxActions)
                Spacer(Modifier.height(10.dp))
                NumberField("每任务最大 API 请求数", maxApiRequests, viewModel::setMaxApiRequests)
                Spacer(Modifier.height(10.dp))
                NumberField("每任务最长运行秒数", maxRunSeconds, viewModel::setMaxRunSeconds)
                Spacer(Modifier.height(4.dp))
                Text(
                    "默认 50 个动作 / 60 次 API 请求；识别为作业/答题任务且三项预算仍为默认值时，自动放宽到 360 个动作 / 360 次 API、最长 30 分钟。手动设置的值不会被覆盖。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "范围 60–1800 秒；只计算任务活跃时间，暂停时间不计入。默认 600 秒；作业任务在默认预算下自动放宽到 1800 秒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        item {
            SakuraCard {
                Text("Agent 决策协议", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    when (agentToolMode) {
                        AgentToolMode.AUTO -> "推荐。模型声明支持时使用原生 Tool Calling，接口拒绝时自动回退到 JSON。"
                        AgentToolMode.NATIVE -> "强制使用原生 Tool Calling；主要用于能力标记不准的网关。"
                        AgentToolMode.JSON -> "始终使用结构化 JSON 动作协议，兼容性最好。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgentToolMode.entries.forEach { mode ->
                        PopChip(
                            selected = agentToolMode == mode,
                            onClick = { viewModel.setAgentToolMode(mode) },
                            label = {
                                Text(
                                    when (mode) {
                                        AgentToolMode.AUTO -> "自动"
                                        AgentToolMode.NATIVE -> "原生工具"
                                        AgentToolMode.JSON -> "JSON"
                                    }
                                )
                            }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "原生工具模式把动作 schema 交给模型服务解析，减少格式错误；" +
                        "Claude 的系统提示和工具清单会在多步任务中自动缓存，以降低后续步骤延迟。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        item {
            SakuraCard {
                Text("自定义指令（聊天）", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "作为 system 提示注入聊天请求，用来固定语气、输出格式或领域背景。" +
                        "它不会进入手机操控提示词，也不会绕过任何安全规则。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(8.dp))
                var draft by remember(customSystemPrompt) { mutableStateOf(customSystemPrompt) }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 8000) draft = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("例如：回答尽量简洁；代码使用 Kotlin；先给结论再解释。") },
                    minLines = 4,
                    maxLines = 10
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${draft.length}/8000",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { viewModel.setCustomSystemPrompt(draft) }) {
                        Text("保存指令")
                    }
                }
            }
        }
        item {
            SakuraCard {
                Text("屏幕截图上传", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    when (screenshotMode) {
                        ScreenshotMode.OFF -> "不发送任何截图，只使用无障碍读出的屏幕文字。"
                        ScreenshotMode.ON_DEMAND ->
                            "推荐。首步和文字很少的界面自动附带截图；其余步骤由模型用 look 工具按需索取。" +
                                "每步少传一张图，单步通常快 0.3–1 秒。"
                        ScreenshotMode.ALWAYS -> "每一步都上传截图。适合图片题、画布类应用，但每步都会更慢、更费额度。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScreenshotMode.entries.forEach { mode ->
                        PopChip(
                            selected = screenshotMode == mode,
                            onClick = { viewModel.setScreenshotMode(mode) },
                            label = { Text(mode.displayName) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "屏幕内容只发送到你当前选定的 AI 服务商；密码框、验证码等敏感区域在上传前已在本机涂黑，" +
                        "安全窗口不会被绕过。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        item {
            SakuraCard {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("本地 OCR（离线，PP-OCRv5）", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (localOcrEnabled) "已开启：图片题/画布界面会在本机识别文字，不上传图片也能作答"
                            else "已关闭：只读取无障碍文字，图片题需要截图上传或 look 工具",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    Switch(
                        checked = localOcrEnabled,
                        onCheckedChange = viewModel::setLocalOcrEnabled
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "识别在本机完成：先对密码、验证码、支付区域涂黑，再交给小模型。正常文字界面会自动跳过 OCR，" +
                        "不会给每一步平白增加延迟；只有无障碍文字不足、或模型调用 look 时才运行。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { viewModel.runOcrSelfCheck() },
                    enabled = visionCheck?.running != true && accessibilityEnabled
                ) {
                    Text(if (visionCheck?.running == true) "正在识别…" else "识别当前屏幕（离线）")
                }
                if (visionCheck?.ocrText?.isNotBlank() == true) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "识别到 ${visionCheck.ocrMs}ms 的结果：",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkSecondary
                    )
                    Text(
                        visionCheck.ocrText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.heightIn(max = 160.dp)
                    )
                }
            }
        }

        item {
            SakuraCard {
                Text("语音输入与朗读", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "说出任务，Agent 会把它写进输入框；识别在本机完成，录音不上传。" +
                        "回复也可以让手机直接读出来。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoiceInputMode.entries.forEach { mode ->
                        PopChip(
                            selected = voiceInputMode == mode,
                            onClick = { viewModel.setVoiceInputMode(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(voiceInputMode.summary, style = MaterialTheme.typography.bodySmall, color = InkSecondary)

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("离线语音模型", style = MaterialTheme.typography.titleSmall)
                        val statusText = when (voiceModelStatus) {
                            VoiceModelStatus.READY -> "已就绪，可直接说话"
                            VoiceModelStatus.PREPARING -> "正在解包/加载模型…"
                            VoiceModelStatus.FAILED -> "加载失败，可改用系统识别"
                            VoiceModelStatus.UNKNOWN -> "尚未加载（首次说话时自动准备）"
                        }
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (voiceModelStatus) {
                                VoiceModelStatus.READY -> MintGreen
                                VoiceModelStatus.FAILED -> CoralRed
                                else -> InkSecondary
                            }
                        )
                        if (voiceEngineSummary.isNotBlank()) {
                            Text(voiceEngineSummary, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        }
                    }
                    OutlinedButton(
                        onClick = viewModel::prewarmVoiceModel,
                        enabled = voiceModelStatus != VoiceModelStatus.PREPARING
                    ) {
                        Text(if (voiceModelStatus == VoiceModelStatus.PREPARING) "准备中…" else "预加载")
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("自动朗读回复", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "回复结束后用系统中文语音读出来（最长约 600 字）",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                    Switch(checked = autoSpeakReplies, onCheckedChange = viewModel::setAutoSpeakReplies)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("连续语音对话", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "按下麦克风后，说完自动发送；回复会朗读，读完自动重新开麦。" +
                                "聊天页也有「连续语音」快捷入口。",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                    Switch(
                        checked = continuousVoiceEnabled,
                        onCheckedChange = viewModel::setContinuousVoiceEnabled
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = viewModel::testSpeech) { Text("试听朗读") }
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "每条回复下方也有单独的「朗读」按钮",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
                speechNotice?.let { notice ->
                    Spacer(Modifier.height(6.dp))
                    Text(notice, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "离线模型为 Vosk small-cn（Apache-2.0）。首次使用会把约 68MB 的解包到应用私有目录，" +
                        "之后无论是否联网都能识别。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        item {
            SakuraCard {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("高风险操作需要人工确认", style = MaterialTheme.typography.titleMedium)
                        Text("关闭后，带明确标签的支付/发送/删除/拨号会直接执行；坐标盲点和无可读标签控件仍会逐次确认。",
                            style = MaterialTheme.typography.bodyMedium, color = InkSecondary)
                    }
                    Switch(
                        checked = highRiskApproval,
                        onCheckedChange = viewModel::setHighRiskApproval
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "新安装默认开启：支付/发送/删除/拨号先等你确认；关闭后只自动执行带明确标签的高危步骤。" +
                        "坐标盲点和无可读标签控件始终逐次确认；密码、验证码、银行卡、系统权限弹窗、恢复出厂设置等动作始终禁止，不会因为关闭开关而被放行。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
        }

        item {
            AppLockSettingsCard(
                controller = appLockController,
                deviceCredentialAvailable = deviceCredentialAvailable,
                databaseEncrypted = databaseEncrypted
            )
        }

        item {
            SakuraCard {
                Text("版本信息", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "TaskWork v${BuildConfig.VERSION_NAME}（versionCode ${BuildConfig.VERSION_CODE}）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "聊天页支持系统截图。Provider / MCP 密钥编辑页为保护密钥会暂时禁止截屏，返回后自动恢复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }


        item { Spacer(Modifier.height(10.dp)) }
    }
    if (landscape) {
        SettingsRail(
            modifier = Modifier.align(Alignment.CenterStart),
            onJump = { index ->
                scope.launch {
                    listState.animateScrollToItem(index, scrollOffset = stickyHeaderOffset)
                }
            },
            onSearch = { settingsSearchOpen = true }
        )
    }
    }

    // Re-check the accessibility service whenever the user comes back from system settings.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshAccessibility()
        onPauseOrDispose { }
    }

    if (settingsSearchOpen) {
        SettingsSearchDialog(
            onDismiss = { settingsSearchOpen = false },
            onJump = { index ->
                scope.launch {
                    listState.animateScrollToItem(index, scrollOffset = stickyHeaderOffset)
                }
            }
        )
    }

    if (showPresetPicker) {
        AlertDialog(
            onDismissRequest = { showPresetPicker = false },
            title = { Text("选择厂商预设") },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    ProviderType.grouped().forEach { (group, types) ->
                        Text(
                            group,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                        )
                        types.forEach { type ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showPresetPicker = false
                                        onAddPreset(type.name)
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(type.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${type.protocol.shortName} · ${type.defaultModel.ifEmpty { "模型可稍后获取" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showPresetPicker = false
                    onEditProvider(0L)
                }) { Text("空白自定义") }
            },
            dismissButton = {
                TextButton(onClick = { showPresetPicker = false }) { Text("取消") }
            }
        )
    }
    pendingDelete?.let { id ->
        val target = providers.firstOrNull { it.id == id }
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除 Provider") },
            text = { Text("确定删除「${target?.name ?: "该 Provider"}」吗？此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteProvider(id)
                    pendingDelete = null
                }) { Text("删除", color = CoralRed) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun NumberField(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            raw.toIntOrNull()?.let(onChange)
        },
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(16.dp),
        singleLine = true
    )
}

private enum class DiagnosticLevel(val label: String) {
    PASS("通过"),
    WARN("注意"),
    FAIL("待处理")
}

@Composable
private fun DiagnosticLevel.color(): Color = when (this) {
    DiagnosticLevel.PASS -> MintGreen
    DiagnosticLevel.WARN -> HoneyAmber
    DiagnosticLevel.FAIL -> CoralRed
}

@Composable
private fun DiagnosticRow(level: DiagnosticLevel, title: String, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            level.label,
            style = MaterialTheme.typography.labelMedium,
            color = level.color(),
            modifier = Modifier.width(56.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = InkPrimary)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
        }
    }
}

/**
 * Room-backed fallback shown after the process is restarted. It deliberately avoids
 * pretending to be a live coordinator state: the label says "已保存", and the detail comes
 * from the task record's diagnosis fields rather than from a reconstructed event stream.
 */
@Composable
private fun PersistedPhoneRunSummary(task: TaskRecordEntity) {
    val status = when (task.status) {
        "COMPLETED" -> "完成"
        "NOT_FOUND" -> "未找到"
        "RUNNING" -> "进行中"
        "INTERRUPTED" -> "中断"
        "FAILED" -> "失败"
        "CANCELLED" -> "已停止"
        "TIMEOUT" -> "超时"
        else -> task.status
    }
    val level = when (task.status) {
        "COMPLETED" -> DiagnosticLevel.PASS
        "NOT_FOUND" -> DiagnosticLevel.WARN
        "RUNNING", "INTERRUPTED" -> DiagnosticLevel.WARN
        else -> DiagnosticLevel.FAIL
    }
    DiagnosticRow(
        level = level,
        title = "最近一次手机任务（已保存）",
        detail = "${task.title.take(60)} · $status"
    )
    Text(
        "定位：${task.diagnosisLocation ?: "未记录"}",
        style = MaterialTheme.typography.bodySmall,
        color = if (level == DiagnosticLevel.PASS) MintGreen else InkSecondary
    )
    Text(
        task.diagnosisDetail ?: task.summary ?: "没有留下细节",
        style = MaterialTheme.typography.bodySmall,
        color = InkSecondary
    )
    Text(
        "来自本地任务记录 #${task.id}；进程重启后仍保留，截图证据可在任务详情中逐张回看。",
        style = MaterialTheme.typography.labelSmall,
        color = InkSecondary
    )
}

@Composable
private fun SettingsRail(
    modifier: Modifier = Modifier,
    onJump: (Int) -> Unit,
    onSearch: () -> Unit
) {
    val targets = settingsNavTargets.filter { it.quickLabel != null }
    Column(
        modifier = modifier
            .width(140.dp)
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp, horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(CreamCard)
                .border(2.dp, PopInk, CircleShape)
                .clickable(role = Role.Button, onClick = onSearch),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Search, contentDescription = "搜索设置项", tint = InkPrimary, modifier = Modifier.size(20.dp))
        }
        targets.forEach { target ->
            FolderTab(
                selected = false,
                onClick = { onJump(target.index) },
                label = target.quickLabel ?: target.label,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
