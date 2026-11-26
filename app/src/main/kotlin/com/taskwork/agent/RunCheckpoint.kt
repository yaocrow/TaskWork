package com.taskwork.agent

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** The last durable boundary of a general phone run, before or after real side effects. */
enum class RunCheckpointPhase {
    OBSERVED,
    PLANNED,
    EXECUTING,
    OUTCOME
}

/**
 * Android-free recovery state for one conversation + original task.
 *
 * This is not a serialized UI tree and never contains screenshots or secrets. Recovery always
 * starts with a fresh observation; history is only context for the model.
 */
@Serializable
data class RunCheckpoint(
    val version: Int = 1,
    val runId: Long,
    val task: String,
    val conversationId: Long,
    val startedAt: Long,
    val savedAt: Long,
    val stepNo: Int,
    val phase: RunCheckpointPhase,
    val history: List<String> = emptyList(),
    val pendingActions: List<String> = emptyList(),
    val lastOutcome: String = "",
    val answers: List<AnswerEntry> = emptyList()
) {
    fun recoveryFeedback(): String = buildString {
        append("这是用户显式重试后恢复的本地断点。先读取当前屏幕，不要直接执行旧计划。")
        append("上次已进行到第 ").append(stepNo).append(" 步，断点阶段：").append(phase.name).append("。")
        when (phase) {
            RunCheckpointPhase.EXECUTING -> {
                append("进程在设备/MCP 动作执行期间结束，最后动作结果未知：")
                append(pendingActions.joinToString("；").ifBlank { "未记录动作名称" })
                append("。不要假设它成功或失败，更不要盲目重复；必须先根据当前页面核对结果。")
            }
            RunCheckpointPhase.PLANNED -> {
                append("上次只完成了动作规划，保存断点时还没有开始执行：")
                append(pendingActions.joinToString("；").ifBlank { "无" })
                append("。当前元素编号可能已经变化，必须重新规划。")
            }
            RunCheckpointPhase.OUTCOME -> {
                append("上次最后已记录结果：").append(lastOutcome.ifBlank { "无" })
                append("。该结果可能已经过时，以当前页面为准。")
            }
            RunCheckpointPhase.OBSERVED -> {
                append("上次只保存了读屏状态，尚未保存后续设备动作结果。")
            }
        }
    }
}

/** A checkpoint older than this belongs to an abandoned conversation. */
const val RUN_CHECKPOINT_RESUME_WINDOW_MS = 10L * 60L * 1000L

/**
 * Automatic, no-UI recovery is restricted to EXECUTING: the process may have died between
 * dispatching a side-effecting action and learning its result. OBSERVED, PLANNED and OUTCOME
 * describe a screen the user has already left; without an explicit tap they must not hijack a
 * fresh task with stale step numbers and element ids.
 */
fun RunCheckpoint.canResumeAutomatically(now: Long = System.currentTimeMillis()): Boolean =
    phase == RunCheckpointPhase.EXECUTING && savedAt in (now - RUN_CHECKPOINT_RESUME_WINDOW_MS)..now

/**
 * An explicit “continue last run” tap carries the user's intent, so it may also use OBSERVED or
 * PLANNED checkpoints. Both describe a known step before any uncertain side effect. OUTCOME is
 * excluded: that run already produced a result and belongs to “重新执行”, not “继续”.
 */
fun RunCheckpoint.canResumeExplicitly(now: Long = System.currentTimeMillis()): Boolean =
    phase != RunCheckpointPhase.OUTCOME && savedAt in (now - RUN_CHECKPOINT_RESUME_WINDOW_MS)..now

/**
 * A normal send is a new task even when the wording is identical to an abandoned one. Only an
 * explicit resume entry may pass [resumeSavedCheckpoint] = true.
 */
fun RunCheckpoint.canResumeForRun(
    resumeSavedCheckpoint: Boolean,
    now: Long = System.currentTimeMillis()
): Boolean = resumeSavedCheckpoint && canResumeExplicitly(now)

/** Couples the current writer with the explicitly resumed checkpoint for one run. */
data class RunCheckpointSession(
    val store: RunCheckpointStore,
    val runId: Long,
    val conversationId: Long,
    val startedAt: Long,
    val resume: RunCheckpoint? = null
)

interface RunCheckpointStore {
    suspend fun load(conversationId: Long, task: String): RunCheckpoint?
    suspend fun save(checkpoint: RunCheckpoint)
    suspend fun clear(conversationId: Long, task: String)
}

/**
 * Small app-private JSON store. Writes are fsynced and atomically renamed before any action is
 * attempted. If the platform cannot provide an atomic same-directory rename, the write fails and
 * PhoneAgent must not enter the unrecorded device-action boundary.
 */
class FileRunCheckpointStore(private val directory: File) : RunCheckpointStore {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun load(conversationId: Long, task: String): RunCheckpoint? {
        val file = fileFor(conversationId, task)
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString(RunCheckpoint.serializer(), file.readText(Charsets.UTF_8))
        }.getOrNull()?.takeIf {
            it.version == 1 && it.conversationId == conversationId && it.task == task
        }
    }

    override suspend fun save(checkpoint: RunCheckpoint) {
        directory.mkdirs()
        val target = fileFor(checkpoint.conversationId, checkpoint.task)
        val temp = File(directory, "${target.name}.tmp")
        FileOutputStream(temp, false).use { output ->
            output.write(json.encodeToString(RunCheckpoint.serializer(), checkpoint).toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        Files.move(
            temp.toPath(),
            target.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
    }

    override suspend fun clear(conversationId: Long, task: String) {
        val target = fileFor(conversationId, task)
        Files.deleteIfExists(target.toPath())
        Files.deleteIfExists(File(directory, "${target.name}.tmp").toPath())
    }

    private fun fileFor(conversationId: Long, task: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$conversationId\u0000$task".toByteArray(Charsets.UTF_8))
        val key = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(directory, "$key.json")
    }
}
