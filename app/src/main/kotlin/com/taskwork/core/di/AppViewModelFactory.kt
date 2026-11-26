package com.taskwork.core.di

import android.content.Context
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.taskwork.ui.chat.ChatViewModel
import com.taskwork.ui.home.HomeViewModel
import com.taskwork.ui.home.TaskRecordDetailViewModel
import com.taskwork.ui.schedule.ScheduledTaskDetailViewModel
import com.taskwork.ui.schedule.ScheduledTasksViewModel
import com.taskwork.ui.settings.SettingsViewModel

/** Shared factory for the three top-level ViewModels. */
fun appViewModelFactory(context: Context) = viewModelFactory {
    val container = context.appContainer()

    initializer {
        HomeViewModel(
            appContext = context.applicationContext,
            providerRepository = container.providerRepository,
            taskRecordRepository = container.taskRecordRepository,
            conversationRepository = container.conversationRepository,
            scheduledTaskRepository = container.scheduledTaskRepository
        )
    }
    initializer {
        TaskRecordDetailViewModel(
            appContext = context.applicationContext,
            repository = container.taskRecordRepository,
            providerRepository = container.providerRepository,
            coordinator = container.agentRunCoordinator,
            checkpointStore = container.runCheckpointStore
        )
    }
    initializer {
        ChatViewModel(
            appContext = context.applicationContext,
            conversationRepository = container.conversationRepository,
            providerRepository = container.providerRepository,
            providerFactory = container.providerFactory,
            agentRunCoordinator = container.agentRunCoordinator,
            usageRepository = container.usageRepository,
            preferences = container.preferences,
            promptTemplateRepository = container.promptTemplateRepository,
            voiceInput = container.voiceInput,
            speechOutput = container.speechOutput,
            homeworkCheckpointStore = container.homeworkCheckpointStore,
            backupRepository = container.backupRepository,
            memoryRepository = container.memoryRepository,
            chatImageStore = container.chatImageStore,
            documentReader = container.documentReader,
            artifactStore = container.artifactStore,
            taskRecordRepository = container.taskRecordRepository,
            scheduledTaskRepository = container.scheduledTaskRepository,
        )
    }
    initializer {
        SettingsViewModel(
            appContext = context.applicationContext,
            providerRepository = container.providerRepository,
            settingsRepository = container.settingsRepository,
            accessibilityController = container.accessibilityController,
            voiceInput = container.voiceInput,
            speechOutput = container.speechOutput,
            providerFactory = container.providerFactory,
            agentRunCoordinator = container.agentRunCoordinator,
            taskRecordRepository = container.taskRecordRepository
        )
    }
    initializer {
        ScheduledTasksViewModel(
            scheduledTaskRepository = container.scheduledTaskRepository,
            providerRepository = container.providerRepository,
            coordinator = container.agentRunCoordinator
        )
    }
    initializer {
        ScheduledTaskDetailViewModel(
            scheduledTaskRepository = container.scheduledTaskRepository,
            coordinator = container.agentRunCoordinator
        )
    }
}
