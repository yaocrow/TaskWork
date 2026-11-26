package com.taskwork.core.document

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.ocr.OcrRecognizer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class PdfExtraction(
    val text: String,
    val pageCount: Int,
    val usedOcr: Boolean,
    val ocrPageCount: Int,
    val skippedOcrPages: Int,
    val hasUsableText: Boolean
)

/**
 * Reads a PDF's text layer with PDFBox. Pages that contain only a scan are rendered with
 * Android's [PdfRenderer] and passed to the app's existing offline PP-OCR engine, so a scanned
 * textbook page still becomes model input without uploading the PDF anywhere.
 */
class PdfDocumentTextExtractor(
    context: Context,
    private val ocr: OcrRecognizer?
) {

    private val appContext = context.applicationContext

    init {
        PDFBoxResourceLoader.init(appContext)
    }

    suspend fun extract(
        bytes: ByteArray,
        onProgress: (String) -> Unit = {}
    ): PdfExtraction = withContext(Dispatchers.IO) {
        val document = PDDocument.load(bytes)
        document.use { doc ->
            val pageCount = doc.numberOfPages
            if (pageCount <= 0) throw IllegalArgumentException("PDF 没有页面")
            val pagesToRead = pageCount.coerceAtMost(MAX_PAGES)
            val stripper = PDFTextStripper().apply {
                sortByPosition = true
            }
            val pageTexts = LinkedHashMap<Int, String>()
            val pagesWithoutText = mutableListOf<Int>()
            for (page in 1..pagesToRead) {
                onProgress("正在读取 PDF 第 $page / $pagesToRead 页…")
                val text = runCatching {
                    stripper.startPage = page
                    stripper.endPage = page
                    stripper.getText(doc)
                }.getOrDefault("")
                val cleaned = cleanPage(text)
                pageTexts[page] = cleaned
                if (cleaned.length < MIN_TEXT_LAYER_CHARS) pagesWithoutText += page
            }

            val ocrTexts = if (pagesWithoutText.isNotEmpty()) {
                ocrPages(bytes, pagesWithoutText, onProgress)
            } else {
                emptyMap()
            }

            val out = StringBuilder()
            var contentChars = 0
            for (page in 1..pagesToRead) {
                out.append("\n\n[第 ").append(page).append(" 页]\n")
                val text = pageTexts[page].orEmpty()
                val ocrText = ocrTexts[page].orEmpty()
                when {
                    text.isNotBlank() -> {
                        out.append(text)
                        contentChars += text.length
                    }
                    ocrText.isNotBlank() -> {
                        out.append("[本地 OCR]\n").append(ocrText)
                        contentChars += ocrText.length
                    }
                    else -> out.append("（本页没有可提取文字）")
                }
            }
            if (pageCount > pagesToRead) {
                out.append("\n\n（PDF 共 ").append(pageCount)
                    .append(" 页，仅解析前 ").append(pagesToRead).append(" 页。）")
            }

            val skipped = (pagesWithoutText.size - ocrTexts.size).coerceAtLeast(0)
            PdfExtraction(
                text = out.toString().replace(Regex("\n{3,}"), "\n\n").trim(),
                pageCount = pageCount,
                usedOcr = ocrTexts.isNotEmpty(),
                ocrPageCount = ocrTexts.size,
                skippedOcrPages = skipped,
                hasUsableText = contentChars > 0
            )
        }
    }

    private suspend fun ocrPages(
        bytes: ByteArray,
        pages: List<Int>,
        onProgress: (String) -> Unit
    ): Map<Int, String> {
        val engine = ocr ?: return emptyMap()
        val candidates = pages.take(MAX_OCR_PAGES)
        if (candidates.isEmpty()) return emptyMap()
        val temp = File.createTempFile("taskwork-pdf-", ".pdf", appContext.cacheDir)
        return try {
            temp.writeBytes(bytes)
            val result = LinkedHashMap<Int, String>()
            ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    for ((ordinal, pageNumber) in candidates.withIndex()) {
                        if (pageNumber > renderer.pageCount) continue
                        onProgress("正在识别扫描页 ${ordinal + 1} / ${candidates.size}…")
                        // pagesWithoutText stores 1-based PDF page numbers; PdfRenderer
                        // opens pages with a 0-based index.
                        renderer.openPage(pageNumber - 1).use { page ->
                            val longEdge = maxOf(page.width, page.height).coerceAtLeast(1)
                            val scale = (OCR_LONG_EDGE.toFloat() / longEdge).coerceIn(0.5f, 3f)
                            val width = (page.width * scale).toInt().coerceAtLeast(1)
                            val height = (page.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = createBitmap(width, height)
                            try {
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val observation = engine.recognize(
                                    bitmap = bitmap,
                                    displayBounds = ScreenRect(0, 0, width, height),
                                    treeTexts = emptyList(),
                                    timeoutMs = OCR_TIMEOUT_MS
                                )
                                val text = observation.text.trim()
                                if (text.isNotBlank()) result[pageNumber] = text
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A broken page, encrypted document or missing OCR model degrades to the text
            // layer that was already extracted; the notice reports the skipped pages.
            emptyMap()
        } finally {
            runCatching { temp.delete() }
        }
    }

    private fun cleanPage(text: String): String = text
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace('\u0000', ' ')
        .replace(Regex("[ \t]+\n"), "\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    companion object {
        private const val MAX_PAGES = 100
        private const val MAX_OCR_PAGES = 10
        private const val MIN_TEXT_LAYER_CHARS = 12
        private const val OCR_LONG_EDGE = 1400
        private const val OCR_TIMEOUT_MS = 25_000L
    }
}
