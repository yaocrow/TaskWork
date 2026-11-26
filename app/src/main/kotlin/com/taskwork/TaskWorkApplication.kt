package com.taskwork

import android.app.Application
import com.taskwork.core.di.AppContainer
import com.taskwork.voice.VoiceInputMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TaskWorkApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        // A process death during a task leaves a RUNNING history row behind. Close it so the
        // user does not see a task that looks live forever.
        background.launch {
            runCatching { container.taskRecordRepository.markInterrupted() }
        }
        // Recover a scheduled row left RUNNING by process death, then re-project every
        // waiting task onto WorkManager/ExactAlarm (WorkManager already persists, but this
        // heals database restores and alarm permission changes after a restart).
        background.launch {
            runCatching { container.scheduledTaskRepository.recoverInterrupted() }
            runCatching { container.scheduledTaskRepository.rescheduleAll(replaceExisting = false) }
        }
        background.launch {
            runCatching { container.scheduledTaskNotifier.ensureChannels() }
        }
        // A process death while a photo is being imported can leave an unreferenced file.
        background.launch {
            runCatching {
                container.chatImageStore.pruneOrphans(
                    container.conversationRepository.getAttachmentPaths()
                )
            }
        }
        // Warm the 68MB offline speech model once startup has settled so the first microphone
        // tap is instant. Skipped when the vendor recogniser is the explicit choice.
        background.launch {
            delay(5_000)
            val mode = runCatching { container.preferences.voiceInputMode.first() }.getOrNull()
            if (mode != null && mode != VoiceInputMode.SYSTEM) {
                container.voiceInput.prewarm()
            }
        }
    }
}
