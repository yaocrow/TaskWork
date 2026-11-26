package com.taskwork.core.artifact

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What kind of document an artifact represents; drives the icon and MIME type. */
enum class ArtifactKind(val label: String) {
    MARKDOWN("Markdown"),
    TEXT("文本"),
    CSV("表格"),
    CODE("代码"),
    JSON("JSON"),
    HTML("HTML"),
    OTHER("文件")
}

/**
 * Metadata for one artifact. Files are stored by name in the app-private artifact directory;
 * [id] is the exact file name and is never a path. The body is loaded lazily, so listing a
 * library with many large reports does not read every file on the main thread.
 */
data class Artifact(
    val id: String,
    val fileName: String,
    val extension: String,
    val mimeType: String,
    val kind: ArtifactKind,
    val sizeBytes: Long,
    val modifiedAt: Long
) {
    val baseName: String
        get() = if (extension.isBlank()) fileName else fileName.removeSuffix(".$extension")
}

object ArtifactFormats {
    const val MAX_CHARS = 400_000

    private val codeExtensions = setOf(
        "kt", "kts", "java", "py", "js", "ts", "jsx", "tsx",
        "css", "xml", "yaml", "yml", "sql", "sh", "bash", "c", "h", "cpp", "hpp", "cs", "go", "rs", "swift"
    )
    private val supportedExtensions = codeExtensions + setOf(
        "md", "markdown", "txt", "csv", "json", "html", "htm", "log", "ini", "toml", "gradle", "properties"
    )

    fun isSupported(extension: String): Boolean =
        extension.lowercase(Locale.US) in supportedExtensions

    fun kindFor(extension: String): ArtifactKind = when (extension.lowercase(Locale.US)) {
        "md", "markdown" -> ArtifactKind.MARKDOWN
        "txt", "log", "ini", "toml", "gradle", "properties" -> ArtifactKind.TEXT
        "csv" -> ArtifactKind.CSV
        "json" -> ArtifactKind.JSON
        "html", "htm" -> ArtifactKind.HTML
        in codeExtensions -> ArtifactKind.CODE
        else -> ArtifactKind.OTHER
    }

    fun mimeFor(extension: String): String = when (extension.lowercase(Locale.US)) {
        "md", "markdown" -> "text/markdown"
        "txt", "log", "ini", "toml", "gradle", "properties" -> "text/plain"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "html", "htm" -> "text/html"
        in codeExtensions -> "text/plain"
        else -> "application/octet-stream"
    }

    /** Maps a Markdown fenced-code language to a safe file suffix, or null when unknown. */
    fun extensionForLanguage(language: String): String? = when (language.lowercase(Locale.US)) {
        "kotlin", "kt", "kts" -> "kt"
        "java" -> "java"
        "python", "py" -> "py"
        "javascript", "js" -> "js"
        "jsx" -> "jsx"
        "typescript", "ts" -> "ts"
        "tsx" -> "tsx"
        "json" -> "json"
        "html", "htm" -> "html"
        "css" -> "css"
        "xml" -> "xml"
        "yaml", "yml" -> "yaml"
        "sql" -> "sql"
        "shell", "bash", "sh", "zsh" -> "sh"
        "c" -> "c"
        "cpp", "c++" -> "cpp"
        "csharp", "cs", "c#" -> "cs"
        "go", "golang" -> "go"
        "rust", "rs" -> "rs"
        "swift" -> "swift"
        "markdown", "md" -> "md"
        "text", "txt", "plaintext" -> "txt"
        else -> null
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1_024 -> "$bytes B"
        bytes < 1_024 * 1_024 -> String.format(Locale.US, "%.1f KB", bytes / 1_024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1_024.0 * 1_024.0))
    }
}

/**
 * App-private artifact library. It deliberately has no database dependency: a file is the
 * source of truth, so artifacts survive process restarts, can be renamed or deleted safely,
 * and never require a storage permission or a media-store entry.
 */
class ArtifactStore(private val root: File) {

    private val lock = Any()
    private val _artifacts = MutableStateFlow<List<Artifact>>(emptyList())
    val artifacts: StateFlow<List<Artifact>> = _artifacts.asStateFlow()

    init {
        // A missing or read-only directory must not take down the chat screen; saves will
        // surface their own error through the normal notice path.
        runCatching {
            root.mkdirs()
            refresh()
        }
    }

    fun save(baseName: String, extension: String, content: String): Artifact {
        require(content.isNotBlank()) { "产物内容不能为空" }
        require(content.length <= ArtifactFormats.MAX_CHARS) {
            "产物超过 ${ArtifactFormats.MAX_CHARS} 字"
        }
        val ext = extension.lowercase(Locale.US).trim().removePrefix(".")
        require(ArtifactFormats.isSupported(ext)) { "不支持保存 .$ext 文件" }

        synchronized(lock) {
            ensureRoot()
            val safeBase = sanitizeBaseName(baseName, ext)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            var file = File(root, "$stamp-$safeBase.$ext")
            var suffix = 2
            while (file.exists()) {
                file = File(root, "$stamp-$safeBase-${suffix++}.$ext")
            }
            writeAtomically(file, content)
            refreshLocked()
            return artifactFor(file) ?: error("产物写入后无法读取")
        }
    }

    fun rename(id: String, requestedBaseName: String): Artifact? = synchronized(lock) {
        val old = resolve(id) ?: return null
        val ext = old.name.substringAfterLast('.', "").lowercase(Locale.US)
        val safeBase = sanitizeBaseName(requestedBaseName, ext)
        val targetName = "$safeBase.$ext"
        if (old.name == targetName) return artifactFor(old)
        var target = File(root, targetName)
        var suffix = 2
        while (target.exists()) {
            target = File(root, "$safeBase-${suffix++}.$ext")
        }
        val moved = runCatching {
            if (!old.renameTo(target)) {
                old.copyTo(target, overwrite = false)
                old.delete()
            }
            true
        }.getOrDefault(false)
        if (!moved) return null
        refreshLocked()
        artifactFor(target)
    }

    fun delete(id: String): Boolean = synchronized(lock) {
        val file = resolve(id) ?: return false
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        if (deleted) refreshLocked()
        deleted
    }

    /** Returns a canonical file only when [id] names a direct child of the artifact root. */
    fun fileFor(id: String): File? = synchronized(lock) { resolve(id) }

    /**
     * Reads at most [maxChars] characters. Only text artifacts are stored by this class, so
     * UTF-8 is the single encoding and no binary sniffing is needed.
     */
    fun read(id: String, maxChars: Int = 20_000): String? = synchronized(lock) {
        val file = resolve(id) ?: return null
        runCatching { file.readText(Charsets.UTF_8).take(maxChars) }.getOrNull()
    }

    fun refresh() = synchronized(lock) { refreshLocked() }

    private fun ensureRoot() {
        if (!root.exists()) root.mkdirs()
        require(root.isDirectory) { "产物目录不可用" }
    }

    private fun refreshLocked() {
        ensureRoot()
        _artifacts.value = root.listFiles()
            .orEmpty()
            .asSequence()
            .filter { it.isFile && !it.name.startsWith(".") }
            .mapNotNull { artifactFor(it) }
            .sortedByDescending { it.modifiedAt }
            .toList()
    }

    private fun artifactFor(file: File): Artifact? {
        val ext = file.name.substringAfterLast('.', "").lowercase(Locale.US)
        if (!ArtifactFormats.isSupported(ext)) return null
        return Artifact(
            id = file.name,
            fileName = file.name,
            extension = ext,
            mimeType = ArtifactFormats.mimeFor(ext),
            kind = ArtifactFormats.kindFor(ext),
            sizeBytes = file.length(),
            modifiedAt = file.lastModified()
        )
    }

    private fun resolve(id: String): File? {
        if (id.isBlank() || id.contains('/') || id.contains('\\')) return null
        val rootPath = runCatching { root.canonicalPath }.getOrNull() ?: return null
        val candidate = File(root, id)
        val candidatePath = runCatching { candidate.canonicalPath }.getOrNull() ?: return null
        if (File(candidatePath).parentFile?.canonicalPath != rootPath) return null
        return candidate.takeIf { it.isFile }
    }

    private fun sanitizeBaseName(raw: String, extension: String): String {
        var clean = raw.trim()
        if (clean.endsWith(".$extension", ignoreCase = true)) {
            clean = clean.dropLast(extension.length + 1)
        }
        clean = clean
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.', '_', '-')
            .take(48)
        return clean.ifBlank { "任务产物" }
    }

    private fun writeAtomically(target: File, content: String) {
        val temp = File(root, ".${target.name}.part")
        try {
            temp.writeText(content, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }
}
