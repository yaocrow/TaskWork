package com.taskwork.core.document

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.taskwork.phone.ocr.OcrRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale

/** Text extracted from a user-picked file; all parsing happens locally. */
data class DocumentExtraction(
    val name: String,
    val format: String,
    val text: String,
    val codeLike: Boolean,
    val note: String = ""
)

/**
 * Turns a SAF document URI into model-readable text.
 *
 * Supported formats:
 *  - PDF: text layer first, offline OCR for scan-only pages;
 *  - DOCX / PPTX / XLSX: local OOXML zip + XML extraction;
 *  - ODT / ODS / ODP: local OpenDocument content.xml extraction;
 *  - plain text, Markdown, CSV, JSON, XML, HTML and source-code files.
 *
 * Legacy binary .doc/.xls/.ppt are rejected with a clear "save as" message instead of guessed
 * at; the app never uploads the file or asks for storage permission.
 */
class DocumentAttachmentReader(
    context: Context,
    private val ocrEngine: OcrRecognizer?
) {

    private val appContext = context.applicationContext
    private val pdfReader = PdfDocumentTextExtractor(appContext, ocrEngine)

    suspend fun read(
        uri: Uri,
        resolver: ContentResolver,
        onProgress: (String) -> Unit = {}
    ): DocumentExtraction = withContext(Dispatchers.IO) {
        val meta = readMetadata(uri, resolver)
        val name = sanitizeName(meta.name)
        val mime = meta.mime.lowercase(Locale.ROOT)
        val extension = extensionOf(name, mime)

        when (extension) {
            "pdf" -> {
                val bytes = readBytes(uri, resolver, MAX_PDF_BYTES, meta.size)
                val extraction = pdfReader.extract(bytes, onProgress)
                if (!extraction.hasUsableText) {
                    throw IllegalArgumentException("PDF 中没有可读取的文字，可能是加密文件、空白页或扫描页 OCR 失败")
                }
                val notes = buildList {
                    if (extraction.usedOcr) {
                        add("第 ${extraction.ocrPageCount} 页没有文本层，已用本地 OCR 识别")
                    }
                    if (extraction.skippedOcrPages > 0) {
                        add("${extraction.skippedOcrPages} 页扫描内容未识别")
                    }
                }
                DocumentExtraction(
                    name = name,
                    format = "PDF · ${extraction.pageCount} 页",
                    text = extraction.text,
                    codeLike = false,
                    note = notes.joinToString("；")
                )
            }

            "doc", "xls", "ppt" -> throw IllegalArgumentException(
                "旧版 .$extension 是二进制 Office 格式，暂不支持。请用 Office/WPS 另存为 .docx、.xlsx、.pptx 或 PDF 后再导入。"
            )

            "docx", "pptx", "xlsx", "odt", "ods", "odp" -> {
                val bytes = readBytes(uri, resolver, MAX_OFFICE_BYTES, meta.size)
                val office = OfficeDocumentTextExtractor.extract(extension, bytes)
                    ?: throw IllegalArgumentException("无法解析这个 Office 文档")
                if (office.text.isBlank()) throw IllegalArgumentException("文档中没有可读取的文字")
                DocumentExtraction(
                    name = name,
                    format = office.label,
                    text = office.text,
                    codeLike = false,
                    note = ""
                )
            }

            else -> {
                if (extension in LEGACY_TEXT_EXTENSIONS || mime.startsWith("text/")) {
                    textExtraction(name, uri, resolver)
                } else {
                    // Unknown extension or generic octet-stream: accept it only when the
                    // bytes look like text. This keeps arbitrary binaries out of the prompt.
                    textExtraction(name, uri, resolver)
                }
            }
        }
    }

    private fun textExtraction(
        name: String,
        uri: Uri,
        resolver: ContentResolver
    ): DocumentExtraction {
        val bytes = readBytes(uri, resolver, MAX_TEXT_BYTES)
        if (bytes.isEmpty()) throw IllegalArgumentException("文件是空的")
        if (bytes.any { it == 0.toByte() }) throw IllegalArgumentException("这不是可读取的文本或支持的文档格式")
        val controlBytes = bytes.count { byte ->
            val value = byte.toInt() and 0xFF
            value < 0x20 && value != 0x09 && value != 0x0A && value != 0x0D
        }
        if (controlBytes * 10 > bytes.size) {
            throw IllegalArgumentException("这不是可读取的文本或支持的文档格式")
        }
        val text = bytes.toString(Charsets.UTF_8)
            .replace("\r\n", "\n")
            .removePrefix("\uFEFF")
            .replace('\u0000', ' ')
            .trim()
        if (text.isBlank()) throw IllegalArgumentException("文件中没有可读取的文字")
        return DocumentExtraction(
            name = name,
            format = "文本 / 代码",
            text = text,
            codeLike = true
        )
    }

    private fun readMetadata(uri: Uri, resolver: ContentResolver): Metadata {
        val mime = runCatching { resolver.getType(uri).orEmpty() }.getOrDefault("")
        val displayName = runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                Metadata(
                    name = if (nameColumn >= 0) cursor.getString(nameColumn).orEmpty() else "",
                    size = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) {
                        cursor.getLong(sizeColumn)
                    } else {
                        null
                    },
                    mime = mime
                )
            }
        }.getOrNull()
        return Metadata(
            name = displayName?.name.orEmpty(),
            size = displayName?.size,
            mime = mime
        )
    }

    private fun readBytes(
        uri: Uri,
        resolver: ContentResolver,
        limit: Int,
        knownSize: Long? = null
    ): ByteArray {
        if (knownSize != null && knownSize > limit) {
            throw IllegalArgumentException("文件超过 ${limit / (1024 * 1024)} MB，无法在手机上解析")
        }
        resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > limit) {
                    throw IllegalArgumentException("文件超过 ${limit / (1024 * 1024)} MB，无法在手机上解析")
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        } ?: throw IllegalArgumentException("无法打开这个文件")
    }

    private fun extensionOf(name: String, mime: String): String {
        val fromName = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (fromName.isNotBlank()) return fromName
        return when (mime) {
            "application/pdf" -> "pdf"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            "application/vnd.oasis.opendocument.text" -> "odt"
            "application/vnd.oasis.opendocument.spreadsheet" -> "ods"
            "application/vnd.oasis.opendocument.presentation" -> "odp"
            "application/msword" -> "doc"
            "application/vnd.ms-excel" -> "xls"
            "application/vnd.ms-powerpoint" -> "ppt"
            else -> ""
        }
    }

    private fun sanitizeName(raw: String): String = raw
        .replace(Regex("[\\r\\n\\u0000`]"), " ")
        .take(100)
        .trim()
        .ifBlank { "导入的文件" }

    private data class Metadata(
        val name: String,
        val size: Long?,
        val mime: String
    )

    companion object {
        private const val MAX_TEXT_BYTES = 8 * 1024 * 1024
        private const val MAX_OFFICE_BYTES = 32 * 1024 * 1024
        private const val MAX_PDF_BYTES = 48 * 1024 * 1024

        private val LEGACY_TEXT_EXTENSIONS = setOf(
            "txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm",
            "yaml", "yml", "log", "ini", "toml", "properties", "gradle", "kts",
            "kt", "java", "c", "h", "cpp", "cc", "hpp", "cs", "py", "js", "ts",
            "tsx", "jsx", "go", "rs", "swift", "php", "rb", "sh", "bat", "ps1",
            "sql", "css", "scss", "vue", "dart", "lua", "m", "mm"
        )
    }
}
