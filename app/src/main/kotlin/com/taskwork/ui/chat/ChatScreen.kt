package com.taskwork.ui.chat

import com.taskwork.core.ui.components.PopChip
import com.taskwork.core.ui.components.WashiTag
import com.taskwork.core.ui.theme.PopPink
import com.taskwork.core.ui.theme.PopInk
import com.taskwork.core.ui.theme.PopShadow
import com.taskwork.core.ui.theme.PopCyan
import com.taskwork.core.ui.components.PopSendFab
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskwork.agent.AgentEvent
import com.taskwork.agent.AnswerEntry
import com.taskwork.agent.QuickTaskCatalog
import com.taskwork.agent.StopReason
import com.taskwork.agent.TaskStepStatus
import com.taskwork.agent.TaskStepView
import com.taskwork.agent.TaskPlanSummary
import com.taskwork.agent.TaskTimeline
import com.taskwork.agent.formatDuration
import com.taskwork.ai.provider.ChatHistoryWindow
import com.taskwork.ai.provider.ChatRole
import com.taskwork.core.di.appContainer
import com.taskwork.core.di.appViewModelFactory
import com.taskwork.core.share.IncomingDocumentBus
import com.taskwork.core.share.IncomingImageBus
import com.taskwork.core.share.IncomingTextShareBus
import com.taskwork.core.share.MessageBatchShareText
import com.taskwork.core.share.MessageShareText
import com.taskwork.core.ui.copyTextToClipboard
import com.taskwork.core.ui.components.MarkdownText
import com.taskwork.core.ui.components.CompanionMoment
import com.taskwork.core.ui.components.TaskCompanionPhase
import com.taskwork.core.ui.components.MascotAvatar
import com.taskwork.core.ui.components.MascotExpression
import com.taskwork.core.ui.components.MascotFullBody
import com.taskwork.core.ui.components.MascotPersona
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.brandBrush
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CoralRedSoft
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.GradientEnd
import com.taskwork.core.ui.theme.GradientStart
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.SakuraPinkSoft
import com.taskwork.core.ui.theme.SkyBlue
import com.taskwork.core.ui.theme.SkyBlueDeep
import com.taskwork.core.ui.theme.SoftOutline
import androidx.core.content.ContextCompat
import com.taskwork.data.chat.ChatImageAttachment
import com.taskwork.data.chat.ChatImageStore
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.MessageEntity
import com.taskwork.ui.schedule.ScheduleTaskSheet
import com.taskwork.voice.VoiceConversationPhase
import com.taskwork.voice.VoiceConversationState
import com.taskwork.voice.VoicePhase
import com.taskwork.voice.VoiceUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

private val MessageSelectionSaver = Saver<Set<Long>, ArrayList<Long>>(
    save = { ArrayList(it) },
    restore = { it.toSet() }
)

@Composable
fun ChatScreen(
    /** Non-zero when another screen asks to resume a specific conversation. */
    initialConversationId: Long = 0L,
    /** One-shot task to start after switching to [initialConversationId]. */
    initialTask: String = "",
    /** Opens the composer on a blank conversation instead of restoring the last one. */
    initialNewChat: Boolean = false,
    /** Carries an explicit “continue last run” intent into the phone-task confirmation. */
    initialResumeSavedCheckpoint: Boolean = false,
    /** Lets the model switcher send users straight to Provider management. */
    onOpenSettings: () -> Unit = {},
    /** Persistent escape hatch; the bottom bar is also kept above the IME. */
    onOpenHome: () -> Unit = {}
) {
    val context = LocalContext.current
    val hostActivity = context as? Activity
    val viewModel: ChatViewModel = viewModel(factory = appViewModelFactory(context))
    val incomingTextShare by IncomingTextShareBus.share.collectAsStateWithLifecycle()
    val incomingDocumentShare by IncomingDocumentBus.share.collectAsStateWithLifecycle()
    val incomingImageShare by IncomingImageBus.share.collectAsStateWithLifecycle()

    LaunchedEffect(incomingTextShare?.id) {
        val shared = incomingTextShare ?: return@LaunchedEffect
        viewModel.importSharedText(shared.text, shared.subject)
        IncomingTextShareBus.consume(shared.id)
    }

    val launchHandled = rememberSaveable(
        initialConversationId,
        initialTask,
        initialNewChat,
        initialResumeSavedCheckpoint
    ) { mutableStateOf(false) }
    LaunchedEffect(
        initialConversationId,
        initialTask,
        initialNewChat,
        initialResumeSavedCheckpoint
    ) {
        if (initialNewChat && !launchHandled.value) {
            launchHandled.value = true
            viewModel.newConversation()
        } else if (initialConversationId > 0 && initialTask.isBlank()) {
            // Opening history is idempotent: every time this destination becomes visible it
            // must show the requested conversation, not whichever chat was open last.
            viewModel.openConversation(initialConversationId)
        } else if (!launchHandled.value && (initialConversationId > 0 || initialTask.isNotBlank())) {
            launchHandled.value = true
            viewModel.openConversationAndLaunch(
                initialConversationId,
                initialTask,
                resumeSavedCheckpoint = initialResumeSavedCheckpoint
            )
        }
    }

    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val selectedProvider by viewModel.selectedProvider.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val input by viewModel.input.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val shareRequest by viewModel.shareRequest.collectAsStateWithLifecycle()
    val isTaskRunning by viewModel.isTaskRunning.collectAsStateWithLifecycle()
    val taskEvents by viewModel.taskEvents.collectAsStateWithLifecycle()
    val taskRecordId by viewModel.taskRecordId.collectAsStateWithLifecycle()
    val savedTaskSummary by viewModel.savedTaskSummary.collectAsStateWithLifecycle()
    val taskPaused by viewModel.taskPaused.collectAsStateWithLifecycle()
    val taskStepMode by viewModel.taskStepMode.collectAsStateWithLifecycle()
    val taskStartedAt by viewModel.taskStartedAt.collectAsStateWithLifecycle()
    val taskAnswers by viewModel.taskAnswers.collectAsStateWithLifecycle()
    val taskRainClassroomPage by viewModel.taskRainClassroomPage.collectAsStateWithLifecycle()
    val taskHomeworkAudit by viewModel.taskHomeworkAudit.collectAsStateWithLifecycle()
    val taskHomeworkProgress by viewModel.taskHomeworkProgress.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val isRouting by viewModel.isRouting.collectAsStateWithLifecycle()
    val continuationSourceId by viewModel.continuationSourceId.collectAsStateWithLifecycle()
    val interruptedMessageId by viewModel.interruptedMessageId.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val archivedConversations by viewModel.archivedConversations.collectAsStateWithLifecycle()
    val historyQuery by viewModel.historyQuery.collectAsStateWithLifecycle()
    val historyArchivedOnly by viewModel.historyArchivedOnly.collectAsStateWithLifecycle()
    val historySearchResults by viewModel.historySearchResults.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val voiceConversation by viewModel.voiceConversation.collectAsStateWithLifecycle()
    val pendingImage by viewModel.pendingImage.collectAsStateWithLifecycle()
    val imageBusy by viewModel.imageBusy.collectAsStateWithLifecycle()
    val documentBusy by viewModel.documentBusy.collectAsStateWithLifecycle()

    LaunchedEffect(
        incomingDocumentShare?.id,
        documentBusy,
        streamingReply,
        isTaskRunning,
        voiceConversation.active
    ) {
        val shared = incomingDocumentShare ?: return@LaunchedEffect
        if (documentBusy || streamingReply != null || isTaskRunning || voiceConversation.active) {
            return@LaunchedEffect
        }
        viewModel.importDocumentFile(shared.uri, context.contentResolver)
        IncomingDocumentBus.consume(shared.id)
    }

    LaunchedEffect(
        incomingImageShare?.id,
        imageBusy,
        documentBusy,
        streamingReply,
        isTaskRunning,
        voiceConversation.active
    ) {
        val shared = incomingImageShare ?: return@LaunchedEffect
        if (imageBusy || documentBusy || streamingReply != null || isTaskRunning ||
            voiceConversation.active
        ) {
            return@LaunchedEffect
        }
        if (!shared.text.isNullOrBlank()) viewModel.importSharedText(shared.text)
        viewModel.attachImage(shared.uri, context.contentResolver)
        IncomingImageBus.consume(shared.id)
    }
    val promptTemplates by viewModel.promptTemplates.collectAsStateWithLifecycle()
    val imageStore = remember(context) { context.appContainer().chatImageStore }
    val haptic = LocalHapticFeedback.current
    val fontScale = LocalDensity.current.fontScale
    val inputFocusRequester = remember { FocusRequester() }
    var editTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var editLaterCount by remember { mutableIntStateOf(0) }
    var messageDeleteTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var messageDeleteCount by remember { mutableIntStateOf(0) }
    var selectedMessageIds by rememberSaveable(stateSaver = MessageSelectionSaver) {
        mutableStateOf(emptySet<Long>())
    }
    var batchDeleteConfirm by remember { mutableStateOf(false) }
    var batchShareText by remember { mutableStateOf("") }
    var batchShareCount by remember { mutableIntStateOf(0) }
    var batchExportText by remember { mutableStateOf("") }
    var batchExportCount by remember { mutableIntStateOf(0) }
    var viewerPath by rememberSaveable { mutableStateOf<String?>(null) }
    // Save the URI as a string so a camera capture survives a low-memory process recreation.
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }

    // Home's "新建任务" should land ready to type, not on restored history. The short
    // delay lets the navigation transition and ime padding settle before the field requests
    // focus; it is the only path that opens the keyboard automatically.
    LaunchedEffect(initialNewChat) {
        if (initialNewChat) {
            delay(280)
            runCatching { inputFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(shareRequest) {
        val request = shareRequest ?: return@LaunchedEffect
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, request.title)
            putExtra(Intent.EXTRA_TEXT, request.markdown)
        }
        runCatching {
            context.startActivity(Intent.createChooser(send, "分享对话"))
        }
        viewModel.clearShareRequest()
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.attachImage(uri, context.contentResolver)
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = cameraUri?.let(Uri::parse)
        cameraUri = null
        if (success && uri != null) {
            viewModel.attachImage(uri, context.contentResolver)
        }
    }
    fun launchCamera() {
        val directory = File(context.cacheDir, "camera").apply { mkdirs() }
        // Cancelled captures leave a small JPEG behind; prune stale ones on the next launch
        // instead of letting the cache grow for the life of the install.
        val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        runCatching {
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) file.delete()
            }
        }
        val output = File(directory, "taskwork-${System.currentTimeMillis()}.jpg")
        runCatching { output.createNewFile() }
        val uri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                output
            )
        }.getOrElse {
            Toast.makeText(context, "无法准备相机文件", Toast.LENGTH_SHORT).show()
            return
        }
        cameraUri = uri.toString()
        runCatching { cameraLauncher.launch(uri) }.onFailure {
            cameraUri = null
            runCatching { output.delete() }
            Toast.makeText(context, "没有可用的相机应用", Toast.LENGTH_SHORT).show()
        }
    }
    val textFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importDocumentFile(uri, context.contentResolver)
    }
    // The debounce protects DataStore from a write per keystroke; leaving the screen or
    // backgrounding the app is the moment to flush the latest text immediately.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onChatVisible()
                Lifecycle.Event.ON_STOP -> {
                    viewModel.onChatHidden()
                    viewModel.persistDraftNow()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.onChatVisible()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onChatHidden()
            viewModel.persistDraftNow()
        }
    }
    val canSend = (input.isNotBlank() || pendingImage != null) && !documentBusy && !imageBusy &&
        !isRouting

    var pendingVoiceAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingVoiceAction
        pendingVoiceAction = null
        if (granted) {
            if (action != null) action() else viewModel.startVoiceInput()
        } else {
            viewModel.onMicPermissionDenied()
        }
    }
    val requestMic: (() -> Unit) -> Unit = { action ->
        if (
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            pendingVoiceAction = action
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val onMicClick: () -> Unit = {
        if (!isRouting) {
            when {
                voiceState.active -> viewModel.toggleVoiceInput()
                voiceConversation.active -> requestMic { viewModel.startContinuousVoice() }
                else -> requestMic { viewModel.startVoiceInput() }
            }
        }
    }

    var exportTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    var messageShareTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var messageExportTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var messageExportContent by remember { mutableStateOf("") }
    val exportStamp = remember { SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date()) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val target = exportTarget
        exportTarget = null
        if (uri != null && target != null) {
            viewModel.exportConversationMarkdown(target.id, context.contentResolver, uri)
        }
    }
    val messageExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val target = messageExportTarget
        val content = messageExportContent
        messageExportTarget = null
        messageExportContent = ""
        if (uri != null && target != null) {
            viewModel.exportTextDocument(
                label = "消息",
                content = com.taskwork.core.share.MessageShareText.document(
                    target.role,
                    content,
                    target.createdAt
                ),
                resolver = context.contentResolver,
                uri = uri
            )
        }
    }
    val batchExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val content = batchExportText
        val count = batchExportCount
        batchExportText = ""
        batchExportCount = 0
        if (uri != null && content.isNotBlank()) {
            viewModel.exportTextDocument(
                label = "对话摘录",
                content = MessageBatchShareText.document(content, count),
                resolver = context.contentResolver,
                uri = uri
            )
            selectedMessageIds = emptySet()
        }
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var attachMenuExpanded by remember { mutableStateOf(false) }
    var promptTemplateSheetOpen by rememberSaveable { mutableStateOf(false) }
    var scheduleSheetOpen by rememberSaveable { mutableStateOf(false) }
    var schedulePrompt by rememberSaveable { mutableStateOf("") }
    var scheduleConversationId by rememberSaveable { mutableLongStateOf(0L) }
    var historyOpen by remember { mutableStateOf(false) }
    var messageSearchOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Keep the screen awake while the agent is driving the phone: a sleeping display makes
    // accessibility actions unreliable and aborts the run with a device error.
    val view = LocalView.current
    DisposableEffect(isTaskRunning) {
        view.keepScreenOn = isTaskRunning
        onDispose { view.keepScreenOn = false }
    }

    // Follow the bottom while the user is reading the latest turn. Once they scroll away,
    // streaming updates must not pull the conversation out from under them.
    var autoFollow by remember { mutableStateOf(true) }
    var scrollRequest by remember { mutableIntStateOf(0) }
    // Programmatic scrolls also flip isScrollInProgress. Suppressing that short
    // window keeps a streaming reply following the bottom instead of treating its
    // own scroll as a user gesture and switching auto-follow off.
    var suppressAutoFollowUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(messages.firstOrNull()?.id) {
        autoFollow = true
    }
    LaunchedEffect(listState) {
        // A real finger drag always wins over auto-follow, even if it happens
        // during the brief suppression window used by programmatic scrolling.
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) autoFollow = false
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) {
                if (SystemClock.elapsedRealtime() >= suppressAutoFollowUntil) {
                    autoFollow = false
                }
            } else {
                val info = listState.layoutInfo
                autoFollow = info.totalItemsCount == 0 ||
                    info.visibleItemsInfo.lastOrNull()?.index == info.totalItemsCount - 1
            }
        }
    }
    LaunchedEffect(
        messages.firstOrNull()?.id,
        messages.size,
        taskEvents.size,
        streamingReply?.length
    ) {
        if (autoFollow) {
            val lastIndex = listState.layoutInfo.totalItemsCount - 1
            if (lastIndex >= 0) {
                suppressAutoFollowUntil = SystemClock.elapsedRealtime() + 250L
                listState.scrollToItem(lastIndex)
            }
        }
    }
    LaunchedEffect(scrollRequest) {
        if (scrollRequest > 0) {
            val lastIndex = listState.layoutInfo.totalItemsCount - 1
            if (lastIndex >= 0) {
                suppressAutoFollowUntil = SystemClock.elapsedRealtime() + 250L
                listState.scrollToItem(lastIndex)
            }
        }
    }
    // The task timeline is item 0. Sending a task keeps the list at the bottom, so without
    // this one-shot reveal the opening beat and the live step card would be inserted above
    // the viewport and the user would only see the top-bar "stop" button.
    var taskCardRevealed by remember { mutableStateOf(false) }
    LaunchedEffect(isTaskRunning) {
        if (!isTaskRunning) {
            taskCardRevealed = false
            return@LaunchedEffect
        }
        if (taskCardRevealed) return@LaunchedEffect
        taskCardRevealed = true
        delay(260)
        if (listState.layoutInfo.totalItemsCount > 0) {
            autoFollow = false
            listState.animateScrollToItem(0)
        }
    }

    // Selection state lives at screen scope so the confirmation and share dialogs,
    // which render outside the message column, can read the same snapshot.
    val visibleMessages = remember(messages, continuationSourceId) {
        val source = continuationSourceId
        if (source == null) messages else messages.filterNot { it.id == source }
    }
    // The completion hero is a summary of the same result message below, not a second
    // source of truth. Keep the latest parsed result and use it only when it matches the
    // current plan's step count; otherwise the old result from a previous run could leak
    // into the new card for one frame.
    val latestTaskResultIndex = remember(visibleMessages) {
        visibleMessages.indexOfLast { message ->
            message.role != "USER" && parsePhoneTaskResult(message.content) != null
        }
    }
    val latestTaskResult = remember(visibleMessages, latestTaskResultIndex) {
        visibleMessages.getOrNull(latestTaskResultIndex)?.let { parsePhoneTaskResult(it.content) }
    }
    val latestTaskSourceTask = remember(visibleMessages, latestTaskResultIndex) {
        if (latestTaskResultIndex <= 0) {
            null
        } else {
            visibleMessages
                .take(latestTaskResultIndex)
                .lastOrNull { it.role == "USER" && it.content.isNotBlank() }
                ?.content
        }
    }
    val completionHeroOnScreen = !isTaskRunning &&
        taskEvents.isNotEmpty() &&
        latestTaskResult?.reason == "COMPLETED" &&
        listState.firstVisibleItemIndex == 0
    // The completion hero already carries the result and its own character beat. The
    // result notice is a full-width banner above the list; when both are present it
    // pushes the hero below the fold and makes the auto-reveal look broken.
    val completionNoticeSuppressed = !isTaskRunning &&
        taskEvents.isNotEmpty() &&
        latestTaskResult?.reason == "COMPLETED"
    // Reveal the task timeline once per finished task, keyed by the actual result message.
    // A boolean flag used to survive into the next task, so a short run could finish before
    // the flag was reset and land on the long result card instead of the completion hero.
    val latestTaskResultMessageId = visibleMessages.getOrNull(latestTaskResultIndex)?.id
    var completionRevealId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(isTaskRunning, taskEvents.size, latestTaskResultMessageId) {
        if (isTaskRunning) {
            completionRevealId = null
            return@LaunchedEffect
        }
        if (taskEvents.isEmpty() || latestTaskResultMessageId == null) return@LaunchedEffect
        if (completionRevealId == latestTaskResultMessageId) return@LaunchedEffect
        completionRevealId = latestTaskResultMessageId
        autoFollow = false
        suppressAutoFollowUntil = SystemClock.elapsedRealtime() + 1600L
        delay(260)
        if (listState.layoutInfo.totalItemsCount > 0) {
            listState.scrollToItem(0)
        }
    }
    val selectedMessages = remember(visibleMessages, selectedMessageIds) {
        visibleMessages.filter { it.id in selectedMessageIds }
    }
    val selectionMode = selectedMessages.isNotEmpty()
    val allMessagesSelected = selectionMode &&
        selectedMessages.size == visibleMessages.size
    val canSelectMessages = streamingReply == null &&
        !isTaskRunning &&
        !isRouting &&
        !voiceState.active &&
        !imageBusy &&
        !documentBusy
    BackHandler(enabled = selectionMode) {
        selectedMessageIds = emptySet()
        batchDeleteConfirm = false
    }
    LaunchedEffect(visibleMessages.firstOrNull()?.conversationId) {
        selectedMessageIds = emptySet()
    }

    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        // While the keyboard is up the conversation is the only thing worth screen
        // space. Keeping the model selector, five action chips and every banner above
        // the list pushed the actual messages out of view on 1080x1920 phones.
        if (imeVisible) {
            Spacer(Modifier.height(4.dp))
        } else {
        Spacer(Modifier.height(8.dp))

        Column {
            // Row one: the model selector gets the full width, so long provider/model
            // names stay legible instead of collapsing to a few characters.

            // Row two keeps primary actions at full 48dp touch targets. On narrow
            // phones or large system fonts the phone-control button moves to its own
            // line instead of clipping the five icon actions.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < 370.dp || fontScale > 1.5f
                val providerStrip: @Composable () -> Unit = {
            Box(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 34.dp)
                        .clip(CircleShape)
                        .background(CreamCard)
                        .border(1.dp, SoftOutline, CircleShape)
                        .clickable(
                            enabled = streamingReply == null && !isTaskRunning && !isRouting,
                            role = Role.Button
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                            menuExpanded = true
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedProvider?.let { "${it.name} · ${it.modelName}" } ?: "未配置 Provider",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            lineHeight = 16.sp
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.size(4.dp))
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "切换模型",
                        tint = InkSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (providers.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("未配置 Provider，点这里去设置添加") },
                            onClick = {
                                menuExpanded = false
                                onOpenSettings()
                            }
                        )
                    }
                    providers.forEach { provider ->
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${provider.name} · ${provider.modelName}" +
                                            if (provider.isDefault) "（默认）" else "",
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (selectedProvider?.id == provider.id) {
                                        Spacer(Modifier.size(8.dp))
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = "当前使用",
                                            tint = MintGreen,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            onClick = {
                                viewModel.selectProvider(provider.id)
                                menuExpanded = false
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("管理模型与 Provider") },
                        onClick = {
                            menuExpanded = false
                            onOpenSettings()
                        }
                    )
                }
            }

                }
                val toolIcons: @Composable () -> Unit = {
                    IconChip(Icons.Default.Home, "返回首页") { onOpenHome() }
                    IconChip(Icons.Default.History, "历史对话") { historyOpen = true }
                    IconChip(
                        Icons.Default.Add,
                        "新对话",
                        enabled = streamingReply == null && !isTaskRunning && !isRouting
                    ) { viewModel.newConversation() }
                    IconChip(
                        Icons.Default.Search,
                        "搜索当前对话",
                        enabled = messages.isNotEmpty()
                    ) { messageSearchOpen = true }
                    IconChip(
                        Icons.Default.DateRange,
                        "定时执行",
                        enabled = streamingReply == null && !isTaskRunning && !isRouting
                    ) {
                        schedulePrompt = ""
                        scheduleConversationId = 0L
                        scheduleSheetOpen = true
                    }
                }
                val phoneAction: @Composable () -> Unit = {
                    // There is no "手机操控" start button any more: a recognized phone task
                    // starts on its own. The only manual control left here is stopping the
                    // run that is already in flight.
                    if (isTaskRunning) {
                        SmallGradientButton(
                            text = "停止任务",
                            icon = Icons.Default.Stop,
                            enabled = true
                        ) {
                            viewModel.stopTask()
                        }
                    }
                }
                if (stacked) {
                    Column {
                        providerStrip()
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            toolIcons()
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            phoneAction()
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f)) { providerStrip() }
                        toolIcons()
                        phoneAction()
                    }
                }
            }
        }

        if (messages.isEmpty() && taskEvents.isEmpty() && savedTaskSummary == null &&
            input.isBlank() && pendingImage == null && !imageBusy && !documentBusy && !isTaskRunning &&
            !isRouting && streamingReply == null && !voiceState.active && !voiceConversation.active
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "continuous-voice") {
                    WashiTag(
                        tilt = -1.4f,
                        onClick = { requestMic { viewModel.startContinuousVoice() } },
                        label = { Text("连续语音") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
                item(key = "prompt-templates") {
                    WashiTag(
                        tilt = 1.2f,
                        onClick = { promptTemplateSheetOpen = true },
                        label = { Text("常用指令") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
                items(QuickTaskCatalog.tasks, key = { it.id }) { quick ->
                    WashiTag(
                        tilt = -1.0f,
                        onClick = { viewModel.requestPhoneTask(quick.instruction) },
                        label = { Text(quick.title) }
                    )
                }
            }
        }
        if (!completionNoticeSuppressed) notice?.let { msg ->
            Spacer(Modifier.height(12.dp))
            val canRetry = streamingReply == null &&
                !isTaskRunning &&
                messages.isNotEmpty() &&
                (msg.startsWith("模型未响应") || msg.startsWith("请求失败"))
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        msg,
                        modifier = Modifier.weight(1f),
                        color = InkSecondary,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    )
                    if (canRetry) {
                        Text(
                            "重试",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    autoFollow = true
                                    viewModel.regenerateLastReply()
                                }
                                .padding(horizontal = 10.dp, vertical = 14.dp)
                        )
                        Spacer(Modifier.size(2.dp))
                    }
                    Text(
                        "知道了",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { viewModel.clearNotice() }
                            .padding(horizontal = 10.dp, vertical = 14.dp)
                    )
                }
            }
        }

        if (messages.isNotEmpty()) {
            ContextBudgetStrip(messages = messages)
        }
        if (messages.isNotEmpty() && !isTaskRunning && taskEvents.isEmpty() &&
            savedTaskSummary == null
        ) {
            Spacer(Modifier.height(4.dp))
            CompanionPresenceBar(
                lastAssistantText = visibleMessages.lastOrNull {
                    it.role == ChatRole.ASSISTANT.name
                }?.content.orEmpty(),
                lastUserText = visibleMessages.lastOrNull {
                    it.role == ChatRole.USER.name
                }?.content.orEmpty(),
                thinking = streamingReply != null
            )
        }
        }

        val lastAssistantId = visibleMessages.lastOrNull()
            ?.takeIf { it.role == ChatRole.ASSISTANT.name }
            ?.id
        val messageDayLabels = remember(visibleMessages) {
            visibleMessages.map { chatDayLabel(it.createdAt) }
        }
        if (selectionMode) {
            SelectionToolbar(
                count = selectedMessages.size,
                allSelected = allMessagesSelected,
                onSelectAll = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    selectedMessageIds = if (allMessagesSelected) {
                        emptySet()
                    } else {
                        visibleMessages.map { it.id }.toSet()
                    }
                },
                onClear = { selectedMessageIds = emptySet() }
            )
            Spacer(Modifier.height(8.dp))
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 6.dp),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (taskEvents.isNotEmpty() || isTaskRunning || savedTaskSummary != null) {
                item(key = "timeline") {
                    TaskPlanPanel(
                        events = taskEvents,
                        savedSummary = if (!isTaskRunning && taskEvents.isEmpty()) {
                            savedTaskSummary
                        } else {
                            null
                        },
                        recordId = taskRecordId,
                        running = isTaskRunning,
                        paused = taskPaused,
                        stepMode = taskStepMode,
                        startedAt = taskStartedAt ?: 0L,
                        answers = taskAnswers,
                        rainClassroomPage = taskRainClassroomPage,
                        homeworkAudit = taskHomeworkAudit,
                        homeworkProgress = taskHomeworkProgress,
                        result = latestTaskResult,
                        onPause = viewModel::pauseTask,
                        onResume = {
                            // The agent must see the target app, not TaskWork, after resuming.
                            hostActivity?.moveTaskToBack(true)
                            viewModel.resumeTask()
                        },
                        onStep = viewModel::stepTask,
                        onStop = viewModel::stopTask,
                        onViewResult = {
                            if (latestTaskResultIndex >= 0) {
                                scope.launch {
                                    listState.animateScrollToItem(latestTaskResultIndex + 1)
                                }
                            }
                        },
                        onNewTask = { runCatching { inputFocusRequester.requestFocus() } },
                        onRerun = if (
                            latestTaskSourceTask != null &&
                            !isTaskRunning &&
                            streamingReply == null
                        ) {
                            {
                                autoFollow = true
                                viewModel.rerunPhoneTask(latestTaskSourceTask)
                            }
                        } else {
                            null
                        },
                        onSaveTemplate = latestTaskSourceTask?.let { task ->
                            { viewModel.savePhoneTaskAsTemplate(task) }
                        }
                    )
                }
            }
            if (messages.isEmpty() && streamingReply == null && taskEvents.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier.fillParentMaxHeight(0.92f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        ChatEmptyState()
                    }
                }
            }
            itemsIndexed(visibleMessages, key = { _, message -> message.id }) { index, message ->
                val assistant = message.role != "USER"
                val resultCard = if (assistant) parsePhoneTaskResult(message.content) else null
                val sourceTask = if (resultCard != null) {
                    visibleMessages
                        .take(index)
                        .lastOrNull { it.role == "USER" && it.content.isNotBlank() }
                        ?.content
                } else {
                    null
                }
                val taskActionsEnabled = streamingReply == null && !isTaskRunning
                Column {
                    if (index == 0 ||
                        messageDayLabels[index - 1] != messageDayLabels[index]
                    ) {
                        ChatDayDivider(message.createdAt)
                        Spacer(Modifier.height(7.dp))
                    }
                    MessageBubble(
                    isUser = !assistant,
                    text = message.content,
                    resultCard = resultCard,
                    attachmentPath = message.attachmentPath,
                    imageStore = imageStore,
                    onCopy = if (message.content.isNotBlank()) {
                        {
                            copyTextToClipboard(
                                context,
                                message.content,
                                successMessage = "消息已复制"
                            )
                        }
                    } else null,
                    onSpeak = if (assistant && message.content.isNotBlank()) {
                        { viewModel.speakMessage(message.content) }
                    } else null,
                    onShare = if (message.content.isNotBlank()) {
                        { messageShareTarget = message }
                    } else null,
                    onSchedule = if (message.content.isNotBlank()) {
                        {
                            schedulePrompt = message.content.take(20_000)
                            scheduleConversationId = message.conversationId
                            scheduleSheetOpen = true
                        }
                    } else {
                        null
                    },
                    onRegenerate = if (
                        assistant &&
                        resultCard == null &&
                        message.id == lastAssistantId &&
                        streamingReply == null &&
                        !isTaskRunning
                    ) {
                        {
                            autoFollow = true
                            viewModel.regenerateLastReply()
                        }
                    } else {
                        null
                    },
                    onRepeatTask = if (resultCard != null && sourceTask != null && taskActionsEnabled) {
                        {
                            autoFollow = true
                            viewModel.rerunPhoneTask(sourceTask)
                        }
                    } else {
                        null
                    },
                    onSaveTaskTemplate = if (resultCard != null && sourceTask != null) {
                        { viewModel.savePhoneTaskAsTemplate(sourceTask) }
                    } else {
                        null
                    },
                    onEdit = if (
                        !assistant &&
                        streamingReply == null &&
                        !isTaskRunning
                    ) {
                        {
                            editLaterCount = messages.size - index - 1
                            editTarget = message
                        }
                    } else {
                        null
                    },
                    onContinue = if (
                        assistant &&
                        message.id == interruptedMessageId &&
                        streamingReply == null &&
                        !isTaskRunning
                    ) {
                        {
                            autoFollow = true
                            viewModel.continueLastReply()
                        }
                    } else {
                        null
                    },
                    onDelete = if (streamingReply == null && !isTaskRunning) {
                        {
                            messageDeleteCount = messages.size - index
                            messageDeleteTarget = message
                        }
                    } else {
                        null
                    },
                    onImageClick = message.attachmentPath?.let { path ->
                        if (selectionMode) null else { { viewerPath = path } }
                    },
                    selectionMode = selectionMode,
                    selected = message.id in selectedMessageIds,
                    onToggleSelection = if (selectionMode) {
                        {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            selectedMessageIds = if (message.id in selectedMessageIds) {
                                selectedMessageIds - message.id
                            } else {
                                selectedMessageIds + message.id
                            }
                        }
                    } else {
                        null
                    },
                    onLongPress = if (canSelectMessages) {
                        {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            selectedMessageIds = setOf(message.id)
                        }
                    } else {
                        null
                    }
                )
                }
            }
            // Live bubble while the assistant's reply is still arriving.
            streamingReply?.let { draft ->
                item(key = "streaming") {
                    MessageBubble(
                        isUser = false,
                        text = draft.ifEmpty { "…" },
                        expression = MascotExpression.THINKING
                    )
                }
            }
        }

            if (!autoFollow && !completionHeroOnScreen &&
                (messages.isNotEmpty() || streamingReply != null || taskEvents.isNotEmpty())
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                        .heightIn(min = 48.dp)
                        .shadow(5.dp, CircleShape, clip = false)
                        .clip(CircleShape)
                        .background(CreamCard)
                        .border(1.dp, SoftOutline, CircleShape)
                        .clickable(role = Role.Button) {
                            haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                            autoFollow = true
                            scrollRequest += 1
                        }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = SkyBlueDeep
                    )
                    Text(
                        "回到最新",
                        style = MaterialTheme.typography.labelLarge,
                        color = InkPrimary
                    )
                }
            }
        }

        if (selectionMode) {
            BatchSelectionActionBar(
                count = selectedMessages.size,
                onCopy = {
                    val transcript = MessageBatchShareText.transcript(
                        selectedMessages.map { message ->
                            MessageBatchShareText.Entry(
                                role = message.role,
                                content = message.content,
                                createdAt = message.createdAt,
                                hasAttachment = message.attachmentPath != null
                            )
                        }
                    )
                    copyTextToClipboard(
                        context,
                        transcript,
                        successMessage = "已复制 ${selectedMessages.size} 条消息"
                    )
                    selectedMessageIds = emptySet()
                },
                onShare = {
                    batchShareText = MessageBatchShareText.transcript(
                        selectedMessages.map { message ->
                            MessageBatchShareText.Entry(
                                role = message.role,
                                content = message.content,
                                createdAt = message.createdAt,
                                hasAttachment = message.attachmentPath != null
                            )
                        }
                    )
                    batchShareCount = selectedMessages.size
                },
                onDelete = { batchDeleteConfirm = true }
            )
        } else {
        if (voiceState.active) {
            VoicePanel(
                state = voiceState,
                continuous = voiceConversation.active,
                onCancel = viewModel::cancelVoiceInput
            )
            Spacer(Modifier.height(8.dp))
        } else if (voiceConversation.active) {
            ContinuousVoiceCard(
                state = voiceConversation,
                onInterrupt = { requestMic { viewModel.startContinuousVoice() } },
                onRetry = { requestMic { viewModel.startContinuousVoice() } },
                onStop = { viewModel.stopContinuousVoice() }
            )
            Spacer(Modifier.height(8.dp))
        }

        pendingImage?.let { image ->
            PendingImageStrip(
                image = image,
                store = imageStore,
                onRemove = viewModel::clearPendingImage,
                onOpen = { viewerPath = image.path }
            )
            Spacer(Modifier.height(8.dp))
        }
        if (imageBusy) {
            Text(
                "正在读取并压缩图片…",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        if (documentBusy) {
            Text(
                "正在本地解析文档，扫描件会逐页 OCR，请稍候…",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        // General-purpose phone-agent shortcuts. Hidden while composing so they never
        // cover part of the conversation or the active run.
        Box(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(5.dp, RoundedCornerShape(24.dp), clip = false)
                .clip(RoundedCornerShape(24.dp))
                .background(CreamCard)
                .border(1.dp, SoftOutline, RoundedCornerShape(24.dp))
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MicButton(
                active = voiceState.active,
                loopActive = voiceConversation.active,
                speaking = voiceConversation.phase == VoiceConversationPhase.SPEAKING,
                loopError = voiceConversation.phase == VoiceConversationPhase.ERROR,
                onClick = onMicClick
            )
            Spacer(Modifier.size(6.dp))
            val attachEnabled = !imageBusy && !documentBusy && !isTaskRunning && !isRouting &&
                streamingReply == null && !voiceState.active && !voiceConversation.active
            Box {
                IconButton(
                    onClick = { attachMenuExpanded = true },
                    enabled = attachEnabled,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CreamCard)
                        .border(1.5.dp, PopInk, RoundedCornerShape(10.dp))
                ) {
                    Icon(
                        Icons.Default.AttachFile,
                        contentDescription = "添加附件",
                        tint = if (attachEnabled) PopCyan else InkSecondary.copy(alpha = 0.4f),
                        modifier = Modifier.size(19.dp)
                    )
                }
                DropdownMenu(
                    expanded = attachMenuExpanded,
                    onDismissRequest = { attachMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("从相册添加图片") },
                        leadingIcon = {
                            Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null)
                        },
                        onClick = {
                            attachMenuExpanded = false
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("拍照") },
                        leadingIcon = {
                            Icon(Icons.Default.CameraAlt, contentDescription = null)
                        },
                        onClick = {
                            attachMenuExpanded = false
                            launchCamera()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("常用指令") },
                        leadingIcon = {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null)
                        },
                        onClick = {
                            attachMenuExpanded = false
                            promptTemplateSheetOpen = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("导入文档 / 文本") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Description, contentDescription = null)
                        },
                        onClick = {
                            attachMenuExpanded = false
                            textFilePicker.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "application/vnd.oasis.opendocument.text",
                                    "application/vnd.oasis.opendocument.spreadsheet",
                                    "application/vnd.oasis.opendocument.presentation",
                                    "application/msword",
                                    "application/vnd.ms-excel",
                                    "application/vnd.ms-powerpoint",
                                    "text/*",
                                    "application/json",
                                    "application/xml",
                                    "application/javascript",
                                    "application/octet-stream"
                                )
                            )
                        }
                    )
                }
            }
            Spacer(Modifier.size(2.dp))
            OutlinedTextField(
                value = input,
                onValueChange = viewModel::updateInput,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(inputFocusRequester),
                placeholder = {
                    Text(
                        when {
                            isRouting -> "正在判断是否接管手机…"
                            voiceState.active && voiceConversation.active ->
                                "正在聆听，说完会自动发送…"
                            voiceState.active -> "正在听写…"
                            voiceConversation.phase == VoiceConversationPhase.SPEAKING ->
                                "正在朗读回复，点麦克风可以插话"
                            voiceConversation.phase == VoiceConversationPhase.THINKING ->
                                "正在生成回复…"
                            pendingImage != null -> "给这张图片补充问题，或直接发送"
                            else -> "发消息；手机任务会自动接管"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = InkSecondary,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    )
                },
                readOnly = voiceState.active,
                keyboardOptions = KeyboardOptions(
                    imeAction = if (streamingReply != null || isTaskRunning || isRouting) {
                        ImeAction.Default
                    } else {
                        ImeAction.Send
                    }
                ),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (canSend) {
                            haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                            autoFollow = true
                            viewModel.send()
                        }
                    }
                ),
                shape = RoundedCornerShape(18.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                maxLines = 4
            )
            Spacer(Modifier.width(40.dp))
        }
        Box(Modifier.align(Alignment.CenterEnd).offset(x = 10.dp)) {
            if (streamingReply != null || isRouting) {
                PopSendFab(
                    kind = 1,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                        viewModel.stopGeneration()
                    }
                )
            } else {
                PopSendFab(
                    enabled = canSend,
                    kind = 0,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                        // Sending from a scrolled-up position must reveal the new turn.
                        autoFollow = true
                        viewModel.send()
                    }
                )
            }
        }
        }
        }
    }

    if (scheduleSheetOpen) {
        val sourceConversationId = scheduleConversationId.takeIf { it > 0L }
        ScheduleTaskSheet(
            initialPrompt = schedulePrompt.ifBlank { input },
            providers = providers,
            initialProviderId = selectedProvider?.id,
            boundConversation = sourceConversationId != null,
            onDismiss = {
                scheduleSheetOpen = false
                schedulePrompt = ""
                scheduleConversationId = 0L
            },
            onConfirm = { prompt, triggerAt, repeat, provider ->
                scheduleSheetOpen = false
                schedulePrompt = ""
                scheduleConversationId = 0L
                viewModel.scheduleTask(
                    prompt = prompt,
                    triggerAt = triggerAt,
                    repeat = repeat,
                    provider = provider,
                    conversationId = sourceConversationId
                )
            }
        )
    }

    if (historyOpen) {
        ConversationHistoryDialog(
            activeConversations = conversations,
            archivedConversations = archivedConversations,
            searchResults = historySearchResults,
            query = historyQuery,
            archivedOnly = historyArchivedOnly,
            onQueryChange = viewModel::updateHistoryQuery,
            onArchivedOnlyChange = viewModel::setHistoryArchivedOnly,
            onOpen = { entity ->
                viewModel.openConversation(entity.id)
                historyOpen = false
            },
            onExport = { entity ->
                exportTarget = entity
                val safeTitle = entity.title
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    .take(24)
                    .ifBlank { "conversation" }
                exportLauncher.launch("TaskWork-$safeTitle-$exportStamp.md")
            },
            onShare = { entity -> viewModel.shareConversation(entity.id, entity.title) },
            onRename = { entity ->
                renameTarget = entity
                renameText = entity.title
            },
            onDelete = { entity -> deleteTarget = entity },
            onTogglePin = { entity -> viewModel.setPinned(entity.id, !entity.pinned) },
            onToggleArchive = { entity -> viewModel.setArchived(entity.id, entity.archivedAt == null) },
            onDismiss = {
                historyOpen = false
                viewModel.clearHistorySearch()
            }
        )
    }
    if (messageSearchOpen) {
        ChatMessageSearchDialog(
            messages = messages,
            onDismiss = { messageSearchOpen = false },
            onSelect = { target ->
                val messageIndex = messages.indexOfFirst { it.id == target.id }
                if (messageIndex >= 0) {
                    autoFollow = false
                    val headerItems = if (taskEvents.isNotEmpty() || isTaskRunning) 1 else 0
                    scope.launch {
                        listState.animateScrollToItem(
                            (headerItems + messageIndex).coerceAtLeast(0)
                        )
                    }
                }
            }
        )
    }

    if (promptTemplateSheetOpen) {
        PromptTemplateSheet(
            templates = promptTemplates,
            onDismiss = { promptTemplateSheetOpen = false },
            onInsert = { template ->
                viewModel.applyPromptTemplate(template)
                promptTemplateSheetOpen = false
                scope.launch {
                    delay(120)
                    runCatching { inputFocusRequester.requestFocus() }
                }
            },
            onCreate = viewModel::createPromptTemplate,
            onUpdate = viewModel::updatePromptTemplate,
            onDelete = viewModel::deletePromptTemplate
        )
    }

    if (batchDeleteConfirm && selectedMessages.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { batchDeleteConfirm = false },
            title = { Text("删除选中的 ${selectedMessages.size} 条消息？") },
            text = {
                Text(
                    "只删除选中的消息，不会连带删除后续内容。删除后当前对话的上下文可能不连续，消息使用的图片也会一并清理。此操作不可撤销。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSelectedMessages(
                        selectedMessages.map { it.id }.toSet()
                    )
                    batchDeleteConfirm = false
                    selectedMessageIds = emptySet()
                }) {
                    Text("删除", color = CoralRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { batchDeleteConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (batchShareText.isNotBlank()) {
        MessageShareDialog(
            role = "USER",
            text = batchShareText,
            title = "分享 $batchShareCount 条消息",
            onDismiss = {
                batchShareText = ""
                batchShareCount = 0
            },
            onCopy = { outgoing ->
                copyTextToClipboard(
                    context,
                    outgoing,
                    successMessage = "已复制 $batchShareCount 条消息"
                )
                batchShareText = ""
                batchShareCount = 0
                selectedMessageIds = emptySet()
            },
            onShare = { outgoing ->
                batchShareText = ""
                val count = batchShareCount
                batchShareCount = 0
                selectedMessageIds = emptySet()
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "TaskWork 对话摘录")
                    putExtra(Intent.EXTRA_TEXT, outgoing)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(send, "分享 $count 条消息"))
                }.onFailure {
                    Toast.makeText(context, "没有可用的分享应用", Toast.LENGTH_SHORT).show()
                }
            },
            onExport = { outgoing ->
                batchExportText = outgoing
                batchExportCount = batchShareCount
                batchShareText = ""
                batchShareCount = 0
                runCatching {
                    batchExportLauncher.launch(
                        MessageBatchShareText.fileName(System.currentTimeMillis())
                    )
                }.onFailure {
                    batchExportText = ""
                    batchExportCount = 0
                    Toast.makeText(context, "无法创建导出文件", Toast.LENGTH_SHORT).show()
                }
            },
            onSaveArtifact = { outgoing ->
                viewModel.saveMessageArtifact("assistant", outgoing)
                batchExportText = ""
                batchShareText = ""
                batchShareCount = 0
                selectedMessageIds = emptySet()
            }
        )
    }

    messageShareTarget?.let { target ->
        MessageShareDialog(
            role = target.role,
            text = target.content,
            onDismiss = { messageShareTarget = null },
            onCopy = { outgoing ->
                copyTextToClipboard(context, outgoing, "消息已复制")
                messageShareTarget = null
            },
            onShare = { outgoing ->
                messageShareTarget = null
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, outgoing)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(send, "分享消息"))
                }.onFailure {
                    Toast.makeText(context, "没有可用的分享应用", Toast.LENGTH_SHORT).show()
                }
            },
            onExport = { outgoing ->
                messageExportTarget = target
                messageExportContent = outgoing
                messageShareTarget = null
                runCatching {
                    messageExportLauncher.launch(
                        MessageShareText.fileName(target.role, target.createdAt)
                    )
                }.onFailure {
                    messageExportTarget = null
                    Toast.makeText(context, "无法创建导出文件", Toast.LENGTH_SHORT).show()
                }
            },
            onSaveArtifact = { outgoing ->
                viewModel.saveMessageArtifact(target.role, outgoing)
                messageShareTarget = null
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名对话") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    placeholder = { Text("对话名称") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameConversation(target.id, renameText)
                    renameTarget = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("取消") }
            }
        )
    }

    editTarget?.let { target ->
        EditQuestionDialog(
            target = target,
            laterMessageCount = editLaterCount,
            onDismiss = { editTarget = null },
            onConfirm = { newText ->
                editTarget = null
                autoFollow = true
                viewModel.editUserMessageAndRegenerate(target.id, newText)
            }
        )
    }

    viewerPath?.let { path ->
        ImageViewerDialog(
            store = imageStore,
            path = path,
            onDismiss = { viewerPath = null }
        )
    }

    messageDeleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { messageDeleteTarget = null },
            title = { Text("删除这条消息？") },
            text = {
                Text(
                    if (messageDeleteCount <= 1) {
                        "这条消息会被永久删除，包含的图片附件也会一起清理。"
                    } else {
                        "这条消息及之后的 $messageDeleteCount 条消息会被永久删除，包含的图片附件也会一起清理。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteMessageAndAfter(target.id)
                    messageDeleteTarget = null
                }) { Text("删除", color = CoralRed) }
            },
            dismissButton = {
                TextButton(onClick = { messageDeleteTarget = null }) { Text("取消") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这个对话？") },
            text = { Text("「${target.title}」及其中的全部消息会被永久删除。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteConversation(target.id)
                    deleteTarget = null
                }) { Text("删除", color = CoralRed) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }}

@Composable
private fun EditQuestionDialog(
    target: MessageEntity,
    laterMessageCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(target.id) { mutableStateOf(target.content) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(target.id) {
        delay(220)
        runCatching { focusRequester.requestFocus() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑这条提问") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(20_000) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    minLines = 3,
                    maxLines = 8,
                    placeholder = { Text("输入修改后的问题") }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    buildString {
                        if (!target.attachmentPath.isNullOrBlank()) append("这条提问包含图片，图片会保留。")
                        if (laterMessageCount > 0) {
                            append("保存后会删除这条提问之后的 $laterMessageCount 条消息，并重新请求一次。")
                        } else {
                            append("保存后会重新请求一次。")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (laterMessageCount > 0) CoralRed else InkSecondary
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = { onConfirm(text.trim()) }
            ) { Text("保存并重发") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun IconChip(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Box(modifier = Modifier.size(38.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(CreamCard)
                .border(1.5.dp, PopInk, CircleShape)
                .clickable(enabled = enabled, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) InkSecondary else InkSecondary.copy(alpha = 0.35f),
            modifier = Modifier.size(18.dp)
        )
        }
    }
}

@Composable
private fun SmallGradientButton(
    text: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Box {
        Box(Modifier.matchParentSize().offset(x = 3.dp, y = 3.dp).background(PopShadow, RoundedCornerShape(12.dp)))
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(brandBrush().let { brush ->
                if (enabled) brush
                else Brush.horizontalGradient(
                    listOf(
                        GradientStart.copy(alpha = 0.45f),
                        GradientEnd.copy(alpha = 0.45f)
                    )
                )
            })
            .border(2.dp, PopInk, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.7f),
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.size(5.dp))
        Text(
            text,
            color = Color.White.copy(alpha = if (enabled) 1f else 0.7f),
            style = MaterialTheme.typography.labelLarge
        )
    }
    }
}
@Composable
private fun TaskPlanPanel(
    events: List<AgentEvent>,
    savedSummary: TaskPlanSummary?,
    recordId: Long?,
    running: Boolean,
    paused: Boolean,
    stepMode: Boolean,
    startedAt: Long,
    answers: List<AnswerEntry>,
    rainClassroomPage: String?,
    homeworkAudit: String?,
    homeworkProgress: String?,
    result: PhoneTaskResultUi?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStep: () -> Unit,
    onStop: () -> Unit,
    onViewResult: () -> Unit,
    onNewTask: () -> Unit,
    onRerun: (() -> Unit)? = null,
    onSaveTemplate: (() -> Unit)? = null
) {
    val plan = remember(events, savedSummary) {
        if (events.isNotEmpty()) TaskTimeline.build(events)
        else savedSummary ?: TaskTimeline.build(emptyList())
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        // A finished plan keeps its one-line summary visible; details become opt-in
        // instead of permanently stealing half of the conversation viewport.
        if (!running && events.isNotEmpty()) expanded = false
        while (running) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val elapsedSec = if (startedAt > 0) {
        ((now - startedAt) / 1_000L).coerceAtLeast(0L)
    } else 0L
    // A completed run can contain a failed action that was retried and then verified.
    // The final accepted result decides the tone; the failure count is still shown in
    // the statistics line, but it must not turn the summary into a failed task.
    // A run that needed a detour but still landed is worth a small, proud look —
    // distinct from the plain "it worked" of a clean run.
    val mascotExpression = MascotPersona.expressionForTask(
        running = running,
        paused = paused,
        completed = plan.completed,
        failedCount = plan.failedCount,
        stopped = plan.stopped,
        replannedCount = plan.replannedCount,
        stepCount = plan.stepCount
    )
    val taskPhase = MascotPersona.phaseForTask(
        running = running,
        paused = paused,
        completed = plan.completed,
        failedCount = plan.failedCount,
        stopped = plan.stopped,
        replannedCount = plan.replannedCount,
        stepCount = plan.stepCount
    )
    val mascotQuote = MascotPersona.quote(
        mascotExpression,
        plan.lastStepNo.takeIf { it > 0 } ?: plan.stepCount
    )
    var taskBeat by remember { mutableStateOf<CompanionMoment?>(null) }
    var observedPhase by remember { mutableStateOf<TaskCompanionPhase?>(null) }
    // Step 1 can already exist the first time this panel composes, so waiting for a
    // STARTING frame would skip the opening beat entirely. A fresh run speaks once here.
    var observedRunning by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        val wasRunning = observedRunning
        observedRunning = running
        if (running && !wasRunning && plan.stepCount <= 1) {
            observedPhase = TaskCompanionPhase.STARTING
            taskBeat = MascotPersona.taskBeat(
                TaskCompanionPhase.STARTING,
                plan.stepCount + plan.replannedCount
            )
        }
    }
    LaunchedEffect(taskPhase) {
        val previous = observedPhase
        observedPhase = taskPhase
        // A restored history should not perform a fresh "started/finished" beat. A new run
        // enters as STARTING, which is the one initial phase allowed to speak proactively.
        if (previous == null && taskPhase != TaskCompanionPhase.STARTING) return@LaunchedEffect
        if (previous == taskPhase) return@LaunchedEffect
        if (taskPhase == TaskCompanionPhase.IDLE) {
            taskBeat = null
            return@LaunchedEffect
        }
        // Step 1 can arrive within a few hundred milliseconds. Do not let the first
        // RUNNING/REPLANNING update cut the opening "出发" beat before it can be read;
        // the separate clear effect below still gives it the full 2.8s lifetime.
        val keepStarting = taskBeat != null &&
            previous == TaskCompanionPhase.STARTING &&
            (taskPhase == TaskCompanionPhase.RUNNING ||
                taskPhase == TaskCompanionPhase.REPLANNING)
        if (keepStarting) return@LaunchedEffect
        taskBeat = MascotPersona.taskBeat(taskPhase, plan.stepCount + plan.replannedCount)
    }
    // Keep the lifetime independent from taskPhase: a phase change must not cancel the
    // pending clear and strand a beat on screen, while a new beat still restarts the timer.
    // Waiting/terminal phases hold their line: it describes the state the user is still in,
    // so it must not decay into a neutral quote while the card is waiting for them.
    LaunchedEffect(taskBeat) {
        val moment = taskBeat ?: return@LaunchedEffect
        if (MascotPersona.taskBeatHolds(taskPhase)) return@LaunchedEffect
        delay(2_800)
        if (taskBeat == moment) taskBeat = null
    }
    val displayMoment = taskBeat
    val displayExpression = displayMoment?.expression ?: mascotExpression
    val displayQuote = displayMoment?.text ?: mascotQuote

    // The reference-style "task table" is a running-state surface. Completed/stopped runs
    // keep the compact record card below so the result and the character share the viewport
    // without turning every history row into a large hero.
    if (running) {
        TaskRunPanel(
            plan = plan,
            paused = paused,
            stepMode = stepMode,
            elapsedSec = elapsedSec,
            expression = displayExpression,
            quote = displayQuote,
            recordId = recordId,
            showPreview = recordId != null,
            expanded = expanded,
            onToggleExpanded = { expanded = !expanded },
            onPause = onPause,
            onResume = onResume,
            onStep = onStep,
            onStop = onStop
        )
        return
    }

    // Completion is a state worth showing, but history should stay compact. Gate the
    // hero on live events so restored summaries do not turn every old task into a hero.
    if (plan.completed && events.isNotEmpty()) {
        TaskCompletionPanel(
            plan = plan,
            result = result?.takeIf {
                it.reason == "COMPLETED" &&
                    (it.steps == null || it.steps == plan.stepCount)
            },
            expression = displayExpression,
            quote = displayQuote,
            onViewResult = onViewResult,
            onNewTask = onNewTask,
            onRerun = onRerun,
            onSaveTemplate = onSaveTemplate
        )
        return
    }

    val avatarScale = remember { Animatable(1f) }
    val avatarTilt = remember { Animatable(0f) }
    val avatarLift = remember { Animatable(0f) }
    var animatedPhase by remember { mutableStateOf<TaskCompanionPhase?>(null) }
    LaunchedEffect(taskPhase) {
        val previous = animatedPhase
        animatedPhase = taskPhase
        if (previous == taskPhase) return@LaunchedEffect
        avatarScale.snapTo(1f)
        avatarTilt.snapTo(0f)
        avatarLift.snapTo(0f)
        when (taskPhase) {
            TaskCompanionPhase.COMPLETED,
            TaskCompanionPhase.DETOUR -> {
                avatarScale.animateTo(1.16f, tween(180))
                avatarTilt.animateTo(
                    if (taskPhase == TaskCompanionPhase.DETOUR) 7f else -3f,
                    tween(180)
                )
                avatarScale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 420f))
                avatarTilt.animateTo(0f, tween(240))
            }
            TaskCompanionPhase.FAILED,
            TaskCompanionPhase.FAILED_SEVERE,
            TaskCompanionPhase.STOPPED -> {
                avatarLift.animateTo(4f, tween(220))
                avatarScale.animateTo(0.93f, tween(220))
                avatarTilt.animateTo(-4f, tween(240))
                delay(350)
                avatarLift.animateTo(0f, tween(450))
                avatarScale.animateTo(1f, tween(450))
                avatarTilt.animateTo(0f, tween(450))
            }
            TaskCompanionPhase.STARTING,
            TaskCompanionPhase.RUNNING,
            TaskCompanionPhase.REPLANNING -> {
                avatarScale.animateTo(1.08f, tween(170))
                avatarScale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 500f))
            }
            TaskCompanionPhase.PAUSED -> {
                avatarTilt.animateTo(-5f, tween(220))
                delay(280)
                avatarTilt.animateTo(0f, tween(420))
            }
            TaskCompanionPhase.IDLE -> Unit
        }
    }

    SakuraCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                MascotAvatar(
                    modifier = Modifier
                        .offset(y = avatarLift.value.dp)
                        .graphicsLayer {
                            scaleX = avatarScale.value
                            scaleY = avatarScale.value
                            rotationZ = avatarTilt.value
                        },
                    size = 54.dp,
                    expression = displayExpression,
                    contentDescription = "任务状态：${displayExpression.name}"
                )
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(CreamCard)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                !running -> MintGreen
                                paused -> HoneyAmber
                                else -> SkyBlue
                            }
                        )
                )
            }
            Spacer(Modifier.size(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        paused -> "任务暂停中"
                        running -> "任务进行中"
                        else -> "任务记录"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    "“$displayQuote”",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (displayExpression == MascotExpression.SAD) CoralRed else InkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (rainClassroomPage != null) {
                    Text(
                        "雨课堂 · $rainClassroomPage",
                        style = MaterialTheme.typography.labelSmall,
                        color = SkyBlue
                    )
                }
                if (homeworkAudit != null) {
                    Text(
                        "作业核对 · $homeworkAudit",
                        style = MaterialTheme.typography.labelSmall,
                        color = MintGreen
                    )
                }
                if (homeworkProgress != null) {
                    Text(
                        "作业进度 · $homeworkProgress",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (homeworkProgress.contains("待补")) HoneyAmber else MintGreen
                    )
                }
                Text(
                    if (running) {
                        if (plan.lastStepNo == 0) { "正在准备 · 已用 " + elapsedSec + " 秒" } else { "第 " + plan.lastStepNo + " 步 · 已用 " + elapsedSec + " 秒" }
                    } else {
                        buildString {
                            append("共 ").append(plan.stepCount).append(" 步 · 完成 ")
                                .append(plan.doneCount)
                            if (plan.replannedCount > 0) {
                                append(" · 重试 ").append(plan.replannedCount)
                            }
                            if (plan.degradedCount > 0) {
                                append(" · 降级 ").append(plan.degradedCount)
                            }
                            if (plan.failedCount > 0) {
                                append(" · 失败 ").append(plan.failedCount)
                            }
                        }
                    },
                    // A once-per-second timer is visual-only. Publishing it to accessibility
                    // continuously invalidates in-flight screen captures and floods screen readers.
                    modifier = if (running) Modifier.clearAndSetSemantics {} else Modifier,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
            if (running) {
                IconButton(onClick = if (paused) onResume else onPause) {
                    Icon(
                        if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (paused) "继续任务" else "暂停任务",
                        tint = if (paused) MintGreen else InkSecondary
                    )
                }
                IconButton(onClick = onStep) {
                    Icon(Icons.Default.SkipNext, contentDescription = "单步执行", tint = InkSecondary)
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Stop, contentDescription = "停止任务", tint = CoralRed)
                }
            }
            IconButton(onClick = { expanded = !expanded }) {
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "收起步骤" else "展开步骤",
                    tint = InkSecondary
                )
            }
        }

        if (running && paused) {
            Spacer(Modifier.height(6.dp))
            Text(
                "已请求暂停：当前这一步结束后停住，不会打断正在进行的点击。点 ▶ 继续，或点 ⏭ 只执行一步。",
                style = MaterialTheme.typography.bodySmall,
                color = HoneyAmber
            )
        } else if (running && stepMode) {
            Spacer(Modifier.height(6.dp))
            Text(
                "单步模式：每执行一步会自动暂停，确认没问题后再继续。",
                style = MaterialTheme.typography.bodySmall,
                color = HoneyAmber
            )
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            if (plan.steps.isEmpty()) {
                Text(
                    if (plan.stepCount > 0) {
                        "历史任务只恢复了统计；逐步骤明细未持久化。"
                    } else {
                        "正在读取屏幕…"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
            plan.steps.forEachIndexed { index, step ->
                TaskStepRow(step = step, isLast = index == plan.steps.lastIndex)
            }
            if (plan.steps.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(InkSecondary.copy(alpha = 0.15f))
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "读屏 " + formatDuration(plan.observeMs) +
                        " · 模型 " + formatDuration(plan.modelMs) +
                        " · 执行 " + formatDuration(plan.executeMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
            if (answers.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(InkSecondary.copy(alpha = 0.15f))
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "答题记录 · ${answers.size} 题（本地保存，未上传）",
                    style = MaterialTheme.typography.titleSmall
                )
                answers.forEachIndexed { index, entry ->
                    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text(
                            "${index + 1}. ${entry.question}",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            entry.answer,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (entry.isLowConfidence) HoneyAmber else MaterialTheme.colorScheme.onSurface
                        )
                        if (entry.isLowConfidence) {
                            Text(
                                "低置信度，建议核对",
                                style = MaterialTheme.typography.labelSmall,
                                color = HoneyAmber
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TaskStepRow(step: TaskStepView, isLast: Boolean) {
    var detail by rememberSaveable(step.stepNo) { mutableStateOf(false) }
    val color = when (step.status) {
        TaskStepStatus.DONE -> MintGreen
        TaskStepStatus.FAILED -> CoralRed
        TaskStepStatus.REPLANNED, TaskStepStatus.DEGRADED -> HoneyAmber
        TaskStepStatus.RUNNING -> HoneyAmber
        TaskStepStatus.OBSERVING -> SkyBlue
    }
    val statusLabel = when (step.status) {
        TaskStepStatus.DONE -> "完成"
        TaskStepStatus.FAILED -> "失败"
        TaskStepStatus.REPLANNED -> "重试"
        TaskStepStatus.DEGRADED -> "降级"
        TaskStepStatus.RUNNING -> "执行中"
        TaskStepStatus.OBSERVING -> "读屏"
    }
    val hasDetail = !step.thought.isNullOrBlank() ||
        !step.message.isNullOrBlank() ||
        step.ocrText.isNotEmpty()

    Row(Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    step.stepNo.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = color
                )
            }
            if (!isLast) {
                Box(Modifier.size(1.dp, 26.dp).background(InkSecondary.copy(alpha = 0.2f)))
            }
        }
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f).padding(bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    step.actionLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.size(6.dp))
                Text(statusLabel, style = MaterialTheme.typography.labelSmall, color = color)
            }
            step.message?.takeIf { it.isNotBlank() }?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = when (step.status) {
                        TaskStepStatus.FAILED -> CoralRed
                        TaskStepStatus.REPLANNED, TaskStepStatus.DEGRADED -> HoneyAmber
                        else -> InkSecondary
                    },
                    maxLines = if (detail) 8 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (detail) {
                step.thought?.takeIf { it.isNotBlank() }?.let { thought ->
                    Text(
                        "想法：" + thought,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                if (step.ocrText.isNotEmpty()) {
                    Text(step.ocrText, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                }
                if (step.timingText.isNotEmpty()) {
                    Text(step.timingText, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                }
                if (step.checkpoint) {
                    Text("已记录回退点", style = MaterialTheme.typography.bodySmall, color = HoneyAmber)
                }
            } else if (step.timingText.isNotEmpty()) {
                Text(
                    step.timingText,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (hasDetail) {
                Text(
                    if (detail) "收起详情" else "查看详情",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { detail = !detail }
                        .padding(horizontal = 10.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun ChatDayDivider(millis: Long) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(SoftOutline.copy(alpha = 0.7f))
        )
        Text(
            chatDayLabel(millis),
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary,
            modifier = Modifier.padding(horizontal = 10.dp)
        )
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(SoftOutline.copy(alpha = 0.7f))
        )
    }
}

private fun chatDayLabel(millis: Long): String {
    val day = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(millis))
    val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault())
        .format(Date(System.currentTimeMillis()))
    val yesterday = SimpleDateFormat("yyyyMMdd", Locale.getDefault())
        .format(Date(System.currentTimeMillis() - 86_400_000L))
    val sameYear = SimpleDateFormat("yyyy", Locale.getDefault())
        .format(Date(millis)) == SimpleDateFormat("yyyy", Locale.getDefault())
        .format(Date())
    return when {
        day == today -> "今天"
        day == yesterday -> "昨天"
        sameYear -> SimpleDateFormat("M月d日", Locale.getDefault()).format(Date(millis))
        else -> SimpleDateFormat("yyyy年M月d日", Locale.getDefault()).format(Date(millis))
    }
}

@Composable
private fun CompanionPresenceBar(
    lastAssistantText: String,
    lastUserText: String,
    thinking: Boolean
) {
    val haptics = LocalHapticFeedback.current
    var extraQuote by rememberSaveable { mutableIntStateOf(0) }
    val semantic = when {
        thinking -> MascotExpression.THINKING
        lastAssistantText.isBlank() -> MascotExpression.NEUTRAL
        else -> MascotPersona.expressionForMessage(lastAssistantText)
    }
    // Ordinary chatter can answer the user's tone locally; task, failure and verification
    // semantics always win. This stays presentation-only and never reaches the model.
    val userReaction = if (!thinking && semantic == MascotExpression.PLAYFUL) {
        MascotPersona.reactionToUserMessage(lastUserText)
    } else {
        null
    }
    // Ordinary chatter rotates a small mood set so tapping the bar changes both face and line.
    // Failure / verification / takeover states are fixed and never rotate into a happier face.
    val expression = userReaction?.expression ?: if (semantic == MascotExpression.PLAYFUL) {
        MascotPersona.chatterExpression(extraQuote)
    } else {
        semantic
    }
    val quote = userReaction?.text ?: if (semantic == MascotExpression.PLAYFUL) {
        MascotPersona.companionQuote(
            expression,
            lastAssistantText.hashCode() + extraQuote * 7
        )
    } else {
        MascotPersona.quote(
            expression,
            lastAssistantText.hashCode() + extraQuote * 7
        )
    }
    val status = if (thinking) "正在想" else MascotPersona.statusLabel(expression)
    val statusColor = when {
        expression == MascotExpression.SAD ||
            expression == MascotExpression.ANGRY -> CoralRed
        thinking || expression == MascotExpression.SLEEPY ||
            expression == MascotExpression.COAX -> HoneyAmber
        else -> MintGreen
    }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(SakuraPinkSoft.copy(alpha = 0.4f), CreamCard)
                ),
                shape
            )
            .border(1.dp, CoralRed.copy(alpha = 0.14f), shape)
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                extraQuote += 1
            }
            .padding(start = 8.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            MascotAvatar(
                size = 38.dp,
                expression = expression,
                contentDescription = "TaskWork 小搭档，当前状态$status"
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(CreamCard)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(statusColor)
            )
        }
        Spacer(Modifier.size(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "TaskWork 小搭档",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkPrimary
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    "· $status",
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor
                )
            }
            Text(
                "“$quote”",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.size(6.dp))
        Icon(
            Icons.Default.Refresh,
            contentDescription = "换一个心情和台词",
            tint = CoralRed.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatEmptyState() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val animationsEnabled = remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) > 0f
    }
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val minute = remember { Calendar.getInstance().get(Calendar.MINUTE) }
    val greeting = remember(hour, minute) { MascotPersona.momentForHour(hour, minute) }
    // -1 means "the time-aware hello", so a fresh chat opens with a lived-in voice instead
    // of the same first neutral line every time.
    var quoteIndex by rememberSaveable { mutableIntStateOf(-1) }
    var patMoment by remember { mutableStateOf<CompanionMoment?>(null) }
    var patSeed by remember { mutableIntStateOf(0) }
    val idleExpressions = MascotPersona.idleExpressions
    val idleExpression = patMoment?.expression ?: if (quoteIndex < 0) {
        greeting.expression
    } else {
        idleExpressions[(quoteIndex and Int.MAX_VALUE) % idleExpressions.size]
    }
    val idleQuote = patMoment?.text ?: if (quoteIndex < 0) {
        greeting.text
    } else {
        MascotPersona.companionQuote(idleExpression, quoteIndex)
    }
    LaunchedEffect(patMoment) {
        val current = patMoment ?: return@LaunchedEffect
        delay(2_800)
        if (patMoment == current) patMoment = null
    }
    var blinking by remember { mutableStateOf(false) }
    LaunchedEffect(animationsEnabled) {
        if (!animationsEnabled) {
            blinking = false
            return@LaunchedEffect
        }
        while (true) {
            delay(Random.nextLong(5_200L, 9_200L))
            blinking = true
            delay(380)
            blinking = false
        }
    }
    val presence = rememberInfiniteTransition(label = "mascot-presence")
    val breathRaw by presence.animateFloat(
        initialValue = 1f,
        targetValue = 1.016f,
        animationSpec = infiniteRepeatable(
            animation = tween(2_300),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mascot-breath"
    )
    val swayRaw by presence.animateFloat(
        initialValue = -1.2f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(3_000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mascot-sway"
    )
    val breath = if (animationsEnabled) breathRaw else 1f
    val sway = if (animationsEnabled) swayRaw else 0f
    val shownExpression = if (animationsEnabled && blinking) {
        MascotExpression.WINK
    } else {
        idleExpression
    }
    val moodColor = if (patMoment != null) {
        HoneyAmber
    } else {
        when (idleExpression) {
            MascotExpression.SLEEPY,
            MascotExpression.COAX -> HoneyAmber
            else -> MintGreen
        }
    }
    val moodLabel = patMoment?.let { "被摸到了" } ?: if (quoteIndex < 0) {
        MascotPersona.greetingLabel(hour)
    } else {
        MascotPersona.statusLabel(idleExpression)
    }
    val advanceMood: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
        patMoment = null
        quoteIndex = if (quoteIndex < 0) {
            1
        } else {
            (quoteIndex + 1) % idleExpressions.size
        }
    }
    val patMood: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        patSeed = (patSeed + 1) and Int.MAX_VALUE
        patMoment = MascotPersona.patReaction(patSeed)
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    ) {
        val wide = maxWidth >= 600.dp
        val textAlign = if (wide) TextAlign.Start else TextAlign.Center
        val fillText = if (wide) Modifier else Modifier.fillMaxWidth()
        val copy: @Composable () -> Unit = {
            Text(
                "“$idleQuote”",
                style = MaterialTheme.typography.titleMedium,
                color = CoralRed,
                textAlign = textAlign,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(SakuraPinkSoft.copy(alpha = 0.5f))
                    .clickable(role = Role.Button) { advanceMood() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "今天想让我帮你做什么？",
                style = MaterialTheme.typography.titleLarge,
                textAlign = textAlign,
                modifier = fillText
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "聊一聊；手机任务先确认，再由我接管",
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary,
                textAlign = textAlign,
                modifier = fillText
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "点人物换表情和语录 · 任务确认后接管 · 语音输入",
                style = MaterialTheme.typography.labelSmall,
                color = SkyBlue,
                textAlign = textAlign,
                modifier = fillText
            )
        }
        val mascotShape = RoundedCornerShape(28.dp)
        val nameplate: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(moodColor)
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    "TaskWork 小搭档",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkPrimary
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    "· $moodLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = moodColor
                )
            }
        }
        val mascot: @Composable (Dp) -> Unit = { height ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .clip(mascotShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    SakuraPinkSoft.copy(alpha = 0.38f),
                                    CreamCard
                                )
                            ),
                            mascotShape
                        )
                        .border(1.dp, SoftOutline, mascotShape)
                        .combinedClickable(
                            role = Role.Button,
                            onClickLabel = "换表情和语录",
                            onLongClickLabel = "摸摸头",
                            onClick = { advanceMood() },
                            onLongClick = { patMood() }
                        )
                        .padding(10.dp)
                ) {
                    Crossfade(
                        targetState = shownExpression,
                        animationSpec = tween(if (animationsEnabled) 220 else 0),
                        label = "mascot-expression"
                    ) { expression ->
                        MascotFullBody(
                            expression = expression,
                            contentDescription = "TaskWork 小搭档，点击换表情和语录，长按摸摸头",
                            modifier = Modifier
                                .height(height)
                                .graphicsLayer {
                                    scaleX = breath
                                    scaleY = breath
                                    rotationZ = sway
                                }
                                .clip(RoundedCornerShape(20.dp))
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                nameplate()
            }
        }
        if (wide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Box(Modifier.weight(0.43f), contentAlignment = Alignment.Center) {
                    mascot(210.dp)
                }
                Column(Modifier.weight(0.57f)) { copy() }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                mascot(240.dp)
                Spacer(Modifier.height(14.dp))
                copy()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionIndicator(selected: Boolean) {
    Icon(
        imageVector = if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (selected) MintGreen else InkSecondary.copy(alpha = 0.7f),
        modifier = Modifier.size(26.dp)
    )
}

@Composable
private fun SelectionToolbar(
    count: Int,
    allSelected: Boolean,
    onSelectAll: () -> Unit,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(CreamCard)
            .border(1.dp, SoftOutline, RoundedCornerShape(18.dp))
            .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            tint = MintGreen,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.size(7.dp))
        Text(
            "已选 $count 条",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        TextButton(
            onClick = onSelectAll,
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) {
            Text(
                if (allSelected) "全不选" else "全选",
                style = MaterialTheme.typography.labelMedium,
                color = SkyBlueDeep,
                maxLines = 1
            )
        }
        IconButton(
            onClick = onClear,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = "退出多选",
                tint = InkSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun BatchSelectionActionBar(
    count: Int,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "批量操作",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "已选 $count 条",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(7.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BatchActionButton(
                label = "复制",
                icon = Icons.Default.ContentCopy,
                modifier = Modifier.weight(1f),
                onClick = onCopy
            )
            BatchActionButton(
                label = "分享",
                icon = Icons.Default.Share,
                modifier = Modifier.weight(1f),
                onClick = onShare
            )
            BatchActionButton(
                label = "删除",
                icon = Icons.Default.DeleteOutline,
                modifier = Modifier.weight(1f),
                danger = true,
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun BatchActionButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val role = if (danger) CoralRed else PopCyan
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .drawBehind {
                    drawRoundRect(
                        role.copy(alpha = 0.9f),
                        cornerRadius = CornerRadius(12.dp.toPx()),
                        style = Stroke(
                            width = 1.6.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.5.dp.toPx()))
                        )
                    )
                }
                .clickable(role = Role.Button) {
                    haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                    onClick()
                }
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = role, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = role,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    isUser: Boolean,
    text: String,
    resultCard: PhoneTaskResultUi? = null,
    expression: MascotExpression? = null,
    attachmentPath: String? = null,
    imageStore: ChatImageStore? = null,
    onCopy: (() -> Unit)? = null,
    onSpeak: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onSchedule: (() -> Unit)? = null,
    onRegenerate: (() -> Unit)? = null,
    onRepeatTask: (() -> Unit)? = null,
    onSaveTaskTemplate: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onContinue: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onImageClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelection: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = if (isUser) 20.dp else 6.dp,
        bottomEnd = if (isUser) 6.dp else 20.dp
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isUser) {
            MascotAvatar(
                size = 34.dp,
                expression = expression ?: MascotPersona.expressionForMessage(text),
                contentDescription = null
            )
            Spacer(Modifier.size(8.dp))
        }
        Column(modifier = Modifier.fillMaxWidth(if (isUser) 0.88f else 0.90f)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(if (isUser) 4.dp else 3.dp, shape, clip = false)
                .clip(shape)
                .background(if (isUser) brandBrush() else SolidColor(CreamCard))
                .then(
                    if (selected) {
                        Modifier.border(2.dp, MintGreen, shape)
                    } else if (isUser) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, SoftOutline, shape)
                    }
                )
                .then(
                    if (selectionMode) {
                        Modifier.semantics {
                            toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
                        }
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (selectionMode || onLongPress != null) {
                        Modifier.combinedClickable(
                            role = if (selectionMode) Role.Checkbox else Role.Button,
                            onClickLabel = if (selectionMode) "选择或取消选择这条消息" else null,
                            onLongClickLabel = if (onLongPress != null) "进入多选" else null,
                            onLongClick = onLongPress,
                            onClick = {
                                if (selectionMode) onToggleSelection?.invoke()
                            }
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(12.dp)
        ) {
            Column {
                if (selectionMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        SelectionIndicator(selected = selected)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (!isUser) {
                    Text(
                        "TaskWork 小搭档",
                        style = MaterialTheme.typography.labelSmall,
                        color = CoralRed.copy(alpha = 0.85f),
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                if (attachmentPath != null && imageStore != null) {
                    ChatAttachmentImage(
                        store = imageStore,
                        path = attachmentPath,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 280.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SoftOutline.copy(alpha = 0.2f)),
                        contentScale = ContentScale.Fit,
                        onClick = onImageClick
                    )
                    Spacer(Modifier.height(8.dp))
                }
                // The bubble owns long-press multi-select; disable child text selection so
                // SelectionContainer does not swallow the gesture. Copying stays available
                // through the per-message action row and code-block copy buttons.
                if (resultCard != null) {
                    PhoneTaskResultContent(
                        result = resultCard,
                        onRerun = onRepeatTask,
                        onSaveTemplate = onSaveTaskTemplate
                    )
                } else {
                    DisableSelection {
                        MarkdownText(
                            markdown = text,
                            color = if (isUser) Color.White else MaterialTheme.colorScheme.onSurface,
                            linkColor = if (isUser) Color.White else SkyBlueDeep
                        )
                    }
                }
            }
        }
        Box(Modifier.offset(y = (-12).dp).padding(horizontal = 12.dp)) {
                if (!selectionMode &&
                    (onCopy != null || onSpeak != null || onShare != null ||
                        onSchedule != null ||
                        onRegenerate != null || onEdit != null || onContinue != null ||
                        onDelete != null)
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                        onEdit?.let {
                            MessageActionChip(
                                label = "编辑",
                                icon = Icons.Default.Edit,
                                contentDescription = "编辑这条提问并重新回答",
                                onClick = it
                            )
                        }
                        onCopy?.let {
                            MessageActionChip(
                                label = "复制",
                                icon = Icons.Default.ContentCopy,
                                contentDescription = "复制这条消息",
                                onClick = it
                            )
                        }
                        onShare?.let {
                            MessageActionChip(
                                label = "分享",
                                icon = Icons.Default.Share,
                                contentDescription = "分享这条消息，可选择隐藏敏感信息",
                                onClick = it
                            )
                        }
                        onSchedule?.let {
                            MessageActionChip(
                                label = "定时执行",
                                icon = Icons.Default.DateRange,
                                contentDescription = "用这条消息创建定时任务",
                                onClick = it
                            )
                        }
                        onSpeak?.let {
                            MessageActionChip(
                                label = "朗读",
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "朗读这条回复",
                                onClick = it
                            )
                        }
                        onRegenerate?.let {
                            MessageActionChip(
                                label = "重试",
                                icon = Icons.Default.Refresh,
                                contentDescription = "重新生成这条回复",
                                onClick = it
                            )
                        }
                        onContinue?.let {
                            MessageActionChip(
                                label = "继续",
                                icon = Icons.Default.PlayArrow,
                                contentDescription = "从断点继续生成这条回复",
                                onClick = it
                            )
                        }
                        onDelete?.let {
                            MessageActionChip(
                                label = "删除",
                                icon = Icons.Default.DeleteOutline,
                                contentDescription = "删除这条消息及之后的内容",
                                danger = true,
                                onClick = it
                            )
                        }
                        }
                    }
                }
        }
        }
    }
}

@Composable
private fun MessageActionChip(
    label: String,
    icon: ImageVector,
    contentDescription: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val role = when {
        danger -> CoralRed
        label.contains("分享") -> PopPink
        label.contains("定时") -> HoneyAmber
        label.contains("重试") -> PopPink
        else -> PopCyan
    }
    Box {
        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .clip(CircleShape)
                .drawBehind {
                    drawRoundRect(
                        role.copy(alpha = 0.9f),
                        cornerRadius = CornerRadius(size.height / 2f),
                        style = Stroke(
                            width = 1.6.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.5.dp.toPx()))
                        )
                    )
                }
                .clickable(role = Role.Button) {
                    haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                    onClick()
                }
                .padding(horizontal = 7.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = role,
                modifier = Modifier.size(11.dp)
            )
            Spacer(Modifier.size(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp
                ),
                fontWeight = FontWeight.Bold,
                color = role
            )
        }
    }
}

/** Codex-like context budget hint: old turns are intentionally windowed before each request. */
@Composable
private fun ContextBudgetStrip(messages: List<com.taskwork.data.local.entity.MessageEntity>) {
    val used = remember(messages) { messages.sumOf { it.content.length } }
    val limit = ChatHistoryWindow.DEFAULT_MAX_CHARS
    val fraction = (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
    val overBudget = used >= limit
    val color = when {
        overBudget -> CoralRed
        fraction >= 0.8f -> HoneyAmber
        else -> SkyBlue
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (overBudget) {
                "上下文已满，旧消息会自动裁剪"
            } else {
                "上下文 ${used} / $limit 字符 · ${(fraction * 100).roundToInt()}%"
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = color,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .size(width = 64.dp, height = 4.dp)
                .clip(CircleShape)
                .background(SoftOutline)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (overBudget) 1f else fraction.coerceAtLeast(0.02f))
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
private fun PendingImageStrip(
    image: ChatImageAttachment,
    store: ChatImageStore,
    onRemove: () -> Unit,
    onOpen: () -> Unit
) {
    SakuraCard(corner = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChatAttachmentImage(
                store = store,
                path = image.path,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SoftOutline.copy(alpha = 0.2f)),
                contentScale = ContentScale.Crop,
                onClick = onOpen
            )
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("已附加图片", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${image.width} × ${image.height} · ${image.sizeLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
                Text(
                    "只会在发送这条消息时上传",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary.copy(alpha = 0.8f)
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "移除图片",
                    tint = InkSecondary
                )
            }
        }
    }
}

@Composable
private fun ImageViewerDialog(
    store: ChatImageStore,
    path: String,
    onDismiss: () -> Unit
) {
    val bitmap by produceState<Result<ImageBitmap?>?>(initialValue = null, path) {
        value = runCatching {
            withContext(Dispatchers.IO) {
                store.decodeThumbnail(path, maxEdge = 2048)?.asImageBitmap()
            }
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 5f)
        if (next == 1f) {
            offsetX = 0f
            offsetY = 0f
        } else {
            offsetX += panChange.x
            offsetY += panChange.y
        }
        scale = next
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clipToBounds()
        ) {
            val resolved = bitmap?.getOrNull()
            if (resolved != null) {
                Image(
                    bitmap = resolved,
                    contentDescription = "聊天图片，双指缩放",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .transformable(transformState)
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY
                        )
                )
            } else {
                Text(
                    if (bitmap == null) "加载中…" else "图片不可用",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
            ) {
                Icon(Icons.Default.Close, contentDescription = "关闭图片预览", tint = Color.White)
            }
            Text(
                "双指缩放，拖动查看",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
            )
        }
    }
}

@Composable
private fun ChatAttachmentImage(
    store: ChatImageStore,
    path: String,
    modifier: Modifier,
    contentScale: ContentScale,
    onClick: (() -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val decodeState by produceState<Result<ImageBitmap?>?>(initialValue = null, path) {
        value = runCatching {
            withContext(Dispatchers.IO) {
                store.decodeThumbnail(path)?.asImageBitmap()
            }
        }
    }
    val resolved = decodeState?.getOrNull()
    if (resolved != null) {
        Image(
            bitmap = resolved,
            contentDescription = if (onClick != null) "聊天图片，点按放大" else "聊天图片",
            modifier = modifier.then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button) {
                        haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                        onClick()
                    }
                } else {
                    Modifier
                }
            ),
            contentScale = contentScale
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                if (decodeState == null) "加载中…" else "图片不可用",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
    }
}
/** Microphone trigger in the composer. Turns into a stop target while recording. */
@Composable
private fun MicButton(
    active: Boolean,
    loopActive: Boolean,
    speaking: Boolean,
    loopError: Boolean,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val transition = rememberInfiniteTransition(label = "mic-pulse")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "mic-scale"
    )
    Box(modifier = Modifier.size(46.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (active) {
                        scaleX = pulse
                        scaleY = pulse
                    }
                }
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) CoralRed else CreamCard)
                .border(1.5.dp, PopInk, RoundedCornerShape(10.dp))
                .clickable(role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (active) Icons.Default.Stop else Icons.Default.Mic,
            contentDescription = when {
                active && loopActive -> "说完并发送"
                active -> "结束语音输入"
                speaking -> "打断朗读并说话"
                loopError -> "重新开始连续语音"
                loopActive -> "继续聆听"
                else -> "语音输入"
            },
            tint = when {
                active -> MaterialTheme.colorScheme.onError
                loopActive -> CoralRed
                else -> PopPink
            }
        )
        }
    }
}

/** Live transcript strip shown while the microphone is open. */
@Composable
private fun VoicePanel(state: VoiceUiState, continuous: Boolean, onCancel: () -> Unit) {
    SakuraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(CoralRed.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                val dot by animateFloatAsState(
                    targetValue = 8f + 20f * state.level.coerceIn(0f, 1f),
                    animationSpec = tween(120),
                    label = "voice-dot"
                )
                Box(
                    Modifier
                        .size(dot.dp)
                        .clip(CircleShape)
                        .background(CoralRed)
                )
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        state.phase == VoicePhase.PREPARING -> state.message
                        continuous -> "连续对话 · 正在聆听（${state.engineLabel}）"
                        else -> "正在聆听（${state.engineLabel}）"
                    },
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    state.partial.ifBlank {
                        when {
                            state.phase == VoicePhase.PREPARING -> "首次使用需要解包模型，请稍候…"
                            continuous -> "说完会自动发送；回复朗读完后自动继续聆听"
                            else -> "请说出你要做的事，停顿约 2 秒会自动结束"
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onCancel) { Text(if (continuous) "结束" else "取消") }
        }
    }
}

/** Status card while a hands-free loop is thinking or reading the reply aloud. */
@Composable
private fun ContinuousVoiceCard(
    state: VoiceConversationState,
    onInterrupt: () -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit
) {
    val title = when (state.phase) {
        VoiceConversationPhase.THINKING -> "连续对话 · 正在生成回复"
        VoiceConversationPhase.SPEAKING -> "连续对话 · 正在朗读回复"
        VoiceConversationPhase.ERROR -> "连续对话已暂停"
        VoiceConversationPhase.LISTENING -> "连续对话 · 正在重新开麦"
        VoiceConversationPhase.OFF -> ""
    }
    val detail = when (state.phase) {
        VoiceConversationPhase.THINKING -> "回复完成后会自动朗读，读完继续开麦。"
        VoiceConversationPhase.SPEAKING -> "读完会自动继续聆听；也可以直接插话。"
        VoiceConversationPhase.LISTENING -> state.message.ifBlank {
            "马上继续听你说，也可以点「结束」退出。"
        }
        VoiceConversationPhase.ERROR -> state.message
        VoiceConversationPhase.OFF -> ""
    }
    SakuraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(CoralRed.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Mic,
                    contentDescription = null,
                    tint = CoralRed,
                    modifier = Modifier.size(21.dp)
                )
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.phase == VoiceConversationPhase.SPEAKING) {
                TextButton(onClick = onInterrupt) { Text("打断并说话") }
            }
            if (state.phase == VoiceConversationPhase.ERROR) {
                TextButton(onClick = onRetry) { Text("重新开始") }
            }
            TextButton(onClick = onStop) {
                Text(if (state.phase == VoiceConversationPhase.ERROR) "关闭" else "结束")
            }
        }
    }
}
private fun formatConversationTime(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}

