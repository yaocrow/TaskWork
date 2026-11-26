package com.taskwork.agent

import java.io.File
import java.util.Base64

/** One retained capture, with the identity encoded in its file name. */
data class TaskEvidence(
    val file: File,
    val observationId: Long?,
    val capturedAtMillis: Long?
)

/**
 * Local, per-task store for the already-masked screenshots captured during a phone run.
 *
 * Only masked JPEG payloads are written: the same bytes the model received, after
 * [com.taskwork.phone.vision.PrivacyMask] painted over secret fields. Nothing here can
 * reintroduce an unmasked frame.
 *
 * The store is deliberately independent of the Room schema. Evidence is a derived audit
 * artifact, so adding it must not force a database migration. Files are keyed by the task
 * record id and pruned to [maxPerTask] newest images, keeping disk use bounded.
 */
class TaskEvidenceStore(
    private val root: File = File("task-evidence"),
    private val maxPerTask: Int = DEFAULT_MAX_PER_TASK
) {
    init {
        require(maxPerTask > 0) { "maxPerTask must be positive" }
    }

    /** Saves one base64 JPEG and returns the file, or null when it is empty/undecodable. */
    fun save(taskKey: Long, step: Long, jpegBase64: String): File? {
        if (taskKey <= 0L || jpegBase64.isBlank()) return null
        val bytes = runCatching { Base64.getDecoder().decode(jpegBase64) }.getOrNull()
            ?: return null
        if (bytes.isEmpty()) return null

        val directory = File(root, taskKey.toString())
        if (!directory.isDirectory && !directory.mkdirs()) return null
        val name = "step-%05d-%d.jpg".format(step.coerceAtLeast(0L), System.currentTimeMillis())
        val temp = File(directory, "$name.tmp")
        val target = File(directory, name)
        return try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                temp.delete()
                null
            } else {
                prune(directory)
                target
            }
        } catch (e: Exception) {
            runCatching { temp.delete() }
            null
        }
    }

    /** Newest-first screenshot files for a task, limited to the retained window. */
    fun files(taskKey: Long): List<File> {
        if (taskKey <= 0L) return emptyList()
        val directory = File(root, taskKey.toString())
        if (!directory.isDirectory) return emptyList()
        return newestFirst(
            directory.listFiles()
                ?.filter { it.isFile && it.extension.equals("jpg", ignoreCase = true) }
                .orEmpty()
        ).take(maxPerTask)
    }

    /**
     * Newest-first captures with the observation number and capture time parsed from the
     * file name. A name that does not match still yields an item; its metadata stays null
     * rather than hiding the file from the audit list.
     */
    fun items(taskKey: Long): List<TaskEvidence> =
        files(taskKey).map { file ->
            val match = FILE_NAME_PATTERN.matchEntire(file.name)
            TaskEvidence(
                file = file,
                observationId = match?.groupValues?.getOrNull(1)?.toLongOrNull(),
                capturedAtMillis = match?.groupValues?.getOrNull(2)?.toLongOrNull()
                    ?: file.lastModified().takeIf { it > 0L }
            )
        }

    /** Most recent retained screenshot, or null when this task has none. */
    fun latest(taskKey: Long): File? = files(taskKey).firstOrNull()

    /**
     * Removes every retained screenshot for one task. Used when the user deletes that task
     * record, so the audit images do not outlive the record that references them.
     *
     * @return true when a task directory existed and was removed.
     */
    fun delete(taskKey: Long): Boolean {
        if (taskKey <= 0L) return false
        val directory = File(root, taskKey.toString())
        return directory.isDirectory && directory.deleteRecursively()
    }

    private fun prune(directory: File) {
        val all = directory.listFiles()
            ?.filter { it.isFile && it.extension.equals("jpg", ignoreCase = true) }
            ?: return
        newestFirst(all).drop(maxPerTask).forEach { runCatching { it.delete() } }
    }

    /**
     * File names carry both the capture time and the observation number, so ordering is
     * deterministic even when two captures land in the same millisecond.
     */
    private fun newestFirst(files: List<File>): List<File> =
        files.sortedWith(
            compareByDescending<File> { stampedObservation(it).capturedAtMillis ?: 0L }
                .thenByDescending { stampedObservation(it).observationId ?: 0L }
        )

    private fun stampedObservation(file: File): TaskEvidence {
        val match = FILE_NAME_PATTERN.matchEntire(file.name)
        return TaskEvidence(
            file = file,
            observationId = match?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L,
            capturedAtMillis = match?.groupValues?.getOrNull(2)?.toLongOrNull()
                ?: file.lastModified()
        )
    }

    companion object {
        const val DEFAULT_MAX_PER_TASK = 4
        private val FILE_NAME_PATTERN = Regex("""^step-(\d+)-(\d+)\.jpg${'$'}""")
    }
}
