package com.taskwork.navigation

import com.taskwork.core.ui.theme.PopYellow
import com.taskwork.core.ui.components.hazardStripes
import com.taskwork.core.ui.components.comicDots
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import com.taskwork.core.ui.theme.PopPink
import com.taskwork.core.ui.theme.PopInk
import com.taskwork.core.ui.theme.PopPaper
import com.taskwork.core.ui.theme.PopShadow
import com.taskwork.core.ui.components.PopGlyph
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import com.taskwork.core.share.IncomingDocumentBus
import com.taskwork.core.share.IncomingImageBus
import com.taskwork.core.share.IncomingTextShareBus
import com.taskwork.core.ui.components.CompanionWidget
import com.taskwork.core.ui.components.brandBrush
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.ui.chat.ChatScreen
import com.taskwork.ui.artifacts.ArtifactsScreen
import com.taskwork.ui.home.HomeScreen
import com.taskwork.ui.home.TaskRecordDetailScreen
import com.taskwork.ui.schedule.ScheduledTaskDetailScreen
import com.taskwork.ui.schedule.ScheduledTasksScreen
import com.taskwork.ui.settings.BackupScreen
import com.taskwork.ui.settings.McpServerEditScreen
import com.taskwork.ui.settings.MemoryScreen
import com.taskwork.ui.settings.McpServersScreen
import com.taskwork.ui.settings.ProviderEditScreen
import com.taskwork.ui.settings.SettingsScreen
import com.taskwork.ui.settings.UsageStatsScreen

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskWorkNavHost(
    newChatRequest: Int = 0,
    continueChatRequest: Int = 0,
    openConversationRequest: Long = 0L
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    // Chat is registered with optional query arguments, so compare only the path part.
    val currentBaseRoute = currentRoute?.substringBefore('?')

    val imeVisible = WindowInsets.isImeVisible
    // While the IME is open, the content needs the whole area above the keyboard for the
    // conversation. Keeping the tab bar there both shortens the chat area and leaves the
    // keyboard gap looking empty, so hide it only for the duration of typing.
    val showBottomBar = topLevelDestinations.any { it.route == currentBaseRoute } && !imeVisible
    // Retrying from task history pushes Chat on top of TaskRecordDetail. Restoring the
    // Home tab in that stack could bring the old Chat entry back, which made the persistent
    // “返回首页” button look dead. Pop straight to Home first; navigation is only a fallback
    // for entry points that were not launched from the Home graph (for example a share intent).
    val navigateHome: () -> Unit = {
        val popped = navController.popBackStack(Routes.HOME, inclusive = false)
        if (!popped) {
            navController.navigate(Routes.HOME) {
                launchSingleTop = true
            }
        }
    }
    val navigateTopLevel: (String) -> Unit = { route ->
        if (route == Routes.HOME) {
            navigateHome()
        } else {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    val incomingTextShare by IncomingTextShareBus.share.collectAsStateWithLifecycle()
    val incomingImageShare by IncomingImageBus.share.collectAsStateWithLifecycle()
    val incomingDocumentShare by IncomingDocumentBus.share.collectAsStateWithLifecycle()

    // A system share can arrive while the app is already open on any screen. Navigate to chat,
    // where the payload is consumed into the composer; it is never auto-sent.
    LaunchedEffect(
        incomingTextShare?.id,
        incomingImageShare?.id,
        incomingDocumentShare?.id,
        currentBaseRoute
    ) {
        val hasShare = incomingTextShare != null || incomingImageShare != null ||
            incomingDocumentShare != null
        if (hasShare && currentBaseRoute != null && currentBaseRoute != Routes.CHAT) {
            navController.navigate(Routes.CHAT) { launchSingleTop = true }
        }
    }

    // A launcher shortcut, home widget or Quick Settings tile asks for a blank composer.
    LaunchedEffect(newChatRequest) {
        if (newChatRequest > 0) {
            // Wait until NavHost has installed its graph before navigating into chat.
            navController.currentBackStackEntryFlow.first()
            navController.navigate(Routes.chat(newChat = true)) {
                launchSingleTop = true
            }
        }
    }

    // "继续上次" simply opens the regular chat destination; ChatViewModel restores the most
    // recent conversation there unless the caller explicitly asked for a new chat.
    LaunchedEffect(continueChatRequest) {
        if (continueChatRequest > 0) {
            navController.currentBackStackEntryFlow.first()
            navController.navigate(Routes.chat()) {
                launchSingleTop = true
            }
        }
    }

    // A scheduled-task result notification opens the exact conversation that just ran.
    LaunchedEffect(openConversationRequest) {
        val conversationId = kotlin.math.abs(openConversationRequest)
        if (conversationId > 0L) {
            navController.currentBackStackEntryFlow.first()
            navController.navigate(Routes.chat(conversationId)) {
                launchSingleTop = true
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            // fillMaxSize must come before imePadding(): the Scaffold has to occupy the
            // full visible area above the keyboard. Padding alone let the Scaffold wrap
            // its content and left a keyboard-height blank strip at the bottom.
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            containerColor = Color.Transparent,
            contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onBackground,
            bottomBar = {
                if (showBottomBar) {
                    AnimeBottomBar(
                        currentRoute = currentBaseRoute,
                        onNavigate = navigateTopLevel
                    )
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
                modifier = Modifier.padding(innerPadding),
                enterTransition = {
                    fadeIn(tween(180)) +
                        slideInHorizontally(tween(220)) { it / 18 }
                },
                exitTransition = { fadeOut(tween(120)) },
                popEnterTransition = {
                    fadeIn(tween(160)) +
                        slideInHorizontally(tween(200)) { -it / 18 }
                },
                popExitTransition = {
                    fadeOut(tween(110)) +
                        slideOutHorizontally(tween(180)) { it / 18 }
                }
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        onNewTask = { navController.navigate(Routes.chat(newChat = true)) },
                        onOpenConversation = { id -> navController.navigate(Routes.chat(id)) },
                        onOpenTaskRecord = { id ->
                            navController.navigate(Routes.taskRecordDetail(id))
                        },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenScheduledTasks = { navController.navigate(Routes.SCHEDULED_TASKS) }
                    )
                }
                composable(
                    route = Routes.TASK_RECORD_DETAIL_ROUTE,
                    arguments = listOf(
                        navArgument(Routes.TASK_RECORD_ID_ARG) {
                            type = NavType.LongType
                            defaultValue = 0L
                        }
                    )
                ) { entry ->
                    TaskRecordDetailScreen(
                        recordId = entry.arguments?.getLong(Routes.TASK_RECORD_ID_ARG) ?: 0L,
                        onBack = { navController.popBackStack() },
                        onOpenConversation = { id -> navController.navigate(Routes.chat(id)) },
                        onRetryTask = { task, conversationId ->
                            navController.navigate(
                                Routes.chat(
                                    conversationId = conversationId,
                                    task = task
                                )
                            )
                        },
                        onResumeTask = { task, conversationId ->
                            navController.navigate(
                                Routes.chat(
                                    conversationId = conversationId,
                                    task = task,
                                    resumeSavedCheckpoint = true
                                )
                            )
                        }
                    )
                }
                composable(
                    route = Routes.CHAT_ROUTE,
                    arguments = listOf(
                        navArgument(Routes.CHAT_CONVERSATION_ARG) {
                            type = NavType.LongType
                            defaultValue = 0L
                        },
                        navArgument(Routes.CHAT_TASK_ARG) {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                        navArgument(Routes.CHAT_NEW_ARG) {
                            type = NavType.BoolType
                            defaultValue = false
                        },
                        navArgument(Routes.CHAT_RESUME_ARG) {
                            type = NavType.BoolType
                            defaultValue = false
                        }
                    )
                ) { entry ->
                    ChatScreen(
                        initialConversationId =
                            entry.arguments?.getLong(Routes.CHAT_CONVERSATION_ARG) ?: 0L,
                        initialTask = entry.arguments?.getString(Routes.CHAT_TASK_ARG).orEmpty(),
                        initialNewChat =
                            entry.arguments?.getBoolean(Routes.CHAT_NEW_ARG) ?: false,
                        initialResumeSavedCheckpoint =
                            entry.arguments?.getBoolean(Routes.CHAT_RESUME_ARG) ?: false,
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenHome = { navigateTopLevel(Routes.HOME) }
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        onEditProvider = { id -> navController.navigate(Routes.providerEdit(id)) },
                        onAddPreset = { preset -> navController.navigate(Routes.providerEdit(preset = preset)) },
                        onManageMcp = { navController.navigate(Routes.MCP_SERVERS) },
                        onOpenUsage = { navController.navigate(Routes.USAGE_STATS) },
                        onOpenBackup = { navController.navigate(Routes.BACKUP) },
                        onOpenMemory = { navController.navigate(Routes.MEMORY) },
                        onOpenArtifacts = { navController.navigate(Routes.ARTIFACTS) }
                    )
                }
                composable(Routes.USAGE_STATS) {
                    UsageStatsScreen(onBack = { navController.popBackStack() })
                }
                composable(Routes.BACKUP) {
                    BackupScreen(onBack = { navController.popBackStack() })
                }
                composable(Routes.MEMORY) {
                    MemoryScreen(onBack = { navController.popBackStack() })
                }
                composable(Routes.ARTIFACTS) {
                    ArtifactsScreen(onBack = { navController.popBackStack() })
                }
                composable(Routes.SCHEDULED_TASKS) {
                    ScheduledTasksScreen(
                        onBack = { navController.popBackStack() },
                        onOpenConversation = { id -> navController.navigate(Routes.chat(id)) },
                        onOpenDetail = { id ->
                            navController.navigate(Routes.scheduledTaskDetail(id))
                        },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                    )
                }
                composable(
                    route = Routes.SCHEDULED_TASK_DETAIL_ROUTE,
                    arguments = listOf(
                        navArgument(Routes.SCHEDULED_TASK_ID_ARG) {
                            type = NavType.LongType
                            defaultValue = 0L
                        }
                    )
                ) { entry ->
                    ScheduledTaskDetailScreen(
                        taskId = entry.arguments?.getLong(Routes.SCHEDULED_TASK_ID_ARG) ?: 0L,
                        onBack = { navController.popBackStack() },
                        onOpenConversation = { id -> navController.navigate(Routes.chat(id)) }
                    )
                }
                composable(Routes.MCP_SERVERS) {
                    McpServersScreen(
                        onEdit = { id -> navController.navigate(Routes.mcpServerEdit(id = id)) },
                        onAddTemplate = { template ->
                            navController.navigate(Routes.mcpServerEdit(template = template))
                        },
                        onBack = { navController.popBackStack() }
                    )
                }
                composable(
                    route = "${Routes.MCP_SERVER_EDIT}?${Routes.MCP_SERVER_ID_ARG}={${Routes.MCP_SERVER_ID_ARG}}" +
                        "&${Routes.MCP_SERVER_TEMPLATE_ARG}={${Routes.MCP_SERVER_TEMPLATE_ARG}}",
                    arguments = listOf(
                        navArgument(Routes.MCP_SERVER_ID_ARG) {
                            type = NavType.LongType
                            defaultValue = 0L
                        },
                        navArgument(Routes.MCP_SERVER_TEMPLATE_ARG) {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    )
                ) {
                    McpServerEditScreen(onDone = { navController.popBackStack() })
                }
                composable(
                    route = "${Routes.PROVIDER_EDIT}?${Routes.PROVIDER_EDIT_ARG}={${Routes.PROVIDER_EDIT_ARG}}" +
                        "&${Routes.PROVIDER_PRESET_ARG}={${Routes.PROVIDER_PRESET_ARG}}",
                    arguments = listOf(
                        navArgument(Routes.PROVIDER_EDIT_ARG) {
                            type = androidx.navigation.NavType.LongType
                            defaultValue = 0L
                        },
                        navArgument(Routes.PROVIDER_PRESET_ARG) {
                            type = androidx.navigation.NavType.StringType
                            defaultValue = ""
                        }
                    )
                ) {
                    ProviderEditScreen(
                        onDone = { navController.popBackStack() }
                    )
                }
            }
        }
        // Chat already keeps the mascot in the empty state, message bubbles and task panel.
        // Settings already has the same character in its header; a second draggable overlay
        // there covers Provider copy at 360dp. Home draws its own companion only when the feed
        // is scrolled to the end, so the avatar neither hides a card nor leaves a blank dock.
        if (
            showBottomBar &&
            !imeVisible &&
            currentBaseRoute != Routes.CHAT &&
            currentBaseRoute != Routes.SETTINGS &&
            currentBaseRoute != Routes.HOME
        ) {
            CompanionWidget(
                bottomReserved = 112.dp,
                autoGreeting = companionAutoGreetingEnabled(currentBaseRoute),
                bubbleInDock = companionBubbleDocked(currentBaseRoute)
            )
        }
    }
}

@Composable
private fun AnimeBottomBar(currentRoute: String?, onNavigate: (String) -> Unit) {
    val view = LocalView.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(PopShadow)
            .border(2.dp, PopInk, RoundedCornerShape(16.dp))
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            topLevelDestinations.forEachIndexed { idx, destination ->
                val selected = currentRoute == destination.route
                if (idx > 0) {
                    Box(
                        Modifier
                            .width(2.dp)
                            .height(34.dp)
                            .background(PopPaper.copy(alpha = 0.85f))
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = {
                                if (!selected) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                    onNavigate(destination.route)
                                }
                            }
                        )
                        .semantics(mergeDescendants = true) {},
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .padding(2.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(PopPink)
                                .comicDots()
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PopGlyph(
                            kind = when (destination.route) {
                                Routes.HOME -> 0
                                Routes.CHAT -> 1
                                else -> 2
                            },
                            tint = if (selected) Color.White else PopPaper.copy(alpha = 0.8f),
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            destination.label,
                            color = if (selected) Color.White else PopPaper.copy(alpha = 0.8f),
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Black else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
/**
 * Home docks the companion in the empty band under its feed. There the avatar must stay quiet:
 * an automatic greeting bubble would sit on top of a task card or badge. Explicit taps,
 * double taps and long presses still make her speak.
 */
internal fun companionAutoGreetingEnabled(baseRoute: String?): Boolean =
    baseRoute != Routes.HOME
/** Home draws the companion's line beside her inside the reserved dock band. */
internal fun companionBubbleDocked(baseRoute: String?): Boolean =
    baseRoute == Routes.HOME