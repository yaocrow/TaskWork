package com.taskwork.navigation

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector

object Routes {
    const val HOME = "home"
    const val CHAT = "chat"
    const val SETTINGS = "settings"
    const val USAGE_STATS = "usage_stats"
    const val BACKUP = "backup"
    const val ARTIFACTS = "artifacts"
    const val MEMORY = "memory"
    const val SCHEDULED_TASKS = "scheduled_tasks"
    const val SCHEDULED_TASK_DETAIL = "scheduled_task_detail"
    const val SCHEDULED_TASK_ID_ARG = "taskId"
    const val SCHEDULED_TASK_DETAIL_ROUTE =
        "$SCHEDULED_TASK_DETAIL?$SCHEDULED_TASK_ID_ARG={$SCHEDULED_TASK_ID_ARG}"

    fun scheduledTaskDetail(id: Long): String =
        "$SCHEDULED_TASK_DETAIL?$SCHEDULED_TASK_ID_ARG=$id"

    const val TASK_RECORD_DETAIL = "task_record_detail"
    const val TASK_RECORD_ID_ARG = "recordId"
    const val TASK_RECORD_DETAIL_ROUTE = "$TASK_RECORD_DETAIL/{$TASK_RECORD_ID_ARG}"

    fun taskRecordDetail(id: Long): String = "$TASK_RECORD_DETAIL/$id"

    /**
     * Chat accepts an optional conversation and one-shot task so a saved flow can resume
     * in the exact conversation it belongs to. [newChat] makes "新建任务" genuinely blank
     * instead of restoring the last conversation saved by the chat tab.
     */
    const val CHAT_ROUTE =
        "$CHAT?conversationId={conversationId}&task={task}&newChat={newChat}&resumeSavedCheckpoint={resumeSavedCheckpoint}"
    const val CHAT_CONVERSATION_ARG = "conversationId"
    const val CHAT_TASK_ARG = "task"
    const val CHAT_NEW_ARG = "newChat"
    const val CHAT_RESUME_ARG = "resumeSavedCheckpoint"

    fun chat(
        conversationId: Long = 0L,
        task: String = "",
        newChat: Boolean = false,
        resumeSavedCheckpoint: Boolean = false
    ): String =
        "$CHAT?$CHAT_CONVERSATION_ARG=$conversationId" +
            "&$CHAT_TASK_ARG=${Uri.encode(task)}" +
            "&$CHAT_NEW_ARG=$newChat" +
            "&$CHAT_RESUME_ARG=$resumeSavedCheckpoint"

    const val MCP_SERVERS = "mcp_servers"
    const val MCP_SERVER_EDIT = "mcp_server_edit"
    const val MCP_SERVER_ID_ARG = "id"
    const val MCP_SERVER_TEMPLATE_ARG = "template"

    fun mcpServerEdit(id: Long = 0L, template: String = ""): String =
        "$MCP_SERVER_EDIT?$MCP_SERVER_ID_ARG=$id&$MCP_SERVER_TEMPLATE_ARG=${Uri.encode(template)}"

    const val PROVIDER_EDIT = "provider_edit"
    const val PROVIDER_EDIT_ARG = "id"
    const val PROVIDER_PRESET_ARG = "preset"
    fun providerEdit(id: Long = 0L, preset: String = ""): String =
        "$PROVIDER_EDIT?$PROVIDER_EDIT_ARG=$id&$PROVIDER_PRESET_ARG=$preset"
}

data class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
)

val topLevelDestinations = listOf(
    TopLevelDestination(Routes.HOME, "首页", Icons.Outlined.Home),
    TopLevelDestination(Routes.CHAT, "对话", Icons.Outlined.ChatBubbleOutline),
    TopLevelDestination(Routes.SETTINGS, "设置", Icons.Outlined.Settings)
)
