package com.taskwork.phone.vision

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.ocr.CtcDecoder
import com.taskwork.phone.ocr.DbDetPostProcessor
import com.taskwork.phone.ocr.DecodedText
import com.taskwork.phone.ocr.DetBox
import com.taskwork.phone.ocr.OcrObservation
import com.taskwork.phone.ocr.OcrRecognizer
import com.taskwork.phone.ocr.OcrTextAssembler
import com.taskwork.phone.ocr.PpOcrCharset
import com.taskwork.phone.ocr.PpOcrPreprocessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer

/**
 * PP-OCRv5 (mobile det + mobile rec) running entirely on the device through ONNX Runtime.
 *
 * Why this exists: the product sees the phone screen, so the model must be able to read
 * homework pages, WebView quizzes and canvas UIs that expose no accessibility text. Sending a
 * screenshot to a vision model costs an upload, hundreds of image tokens and 1-3s of extra
 * latency per step; a local pass costs 150-500ms, works offline, and lets a text-only model
 * handle image screens.
 *
 * Design constraints that matter for latency:
 *  - one capture, one decode: the caller hands over the already-masked bitmap;
 *  - the detector runs at 960px long edge (PP-OCR default);
 *  - recogniser lines are batched by similar width, so a 30-line page is ~4-6 inferences,
 *    not 30;
 *  - sessions are created lazily once and reused; [warmUp] hides the 200-400ms first load;
 *  - every failure degrades silently to the UI tree.
 */
class LocalOcrEngine(
    context: Context? = null,
    private val assetDir: String = DEFAULT_ASSET_DIR,
    /** Test seam: loads an asset without an Android Context (JVM end-to-end model tests). */
    private val assetReader: ((String) -> ByteArray)? = null
) : OcrRecognizer {

    private val appContext: Context? = context?.applicationContext
    private val mutex = Mutex()

    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var charset: PpOcrCharset? = null
    private var detInputName: String = "x"
    private var recInputName: String = "x"
    private var recClassDimIndex: Int = 2
    private var recMaxBatch: Int = 1
    private var recFixedWidth: Int = 0
    private var recHeight: Int = 48
    private var loadFailure: String? = null

    @Volatile
    private var ready: Boolean = false

    /** True once both sessions and the dictionary are loaded. */
    val isReady: Boolean get() = ready

    /** Human-readable reason the engine could not start, or null when it is fine. */
    val failure: String? get() = loadFailure

    /**
     * Loads the models and runs a warm-up inference so the first real observation does not pay
     * the graph-optimisation cost.
     */
    suspend fun warmUp(): Boolean = withContext(Dispatchers.Default) {
        try {
            mutex.withLock {
                ensureLoaded()
                warmInference()
            }
            ready
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            loadFailure = e.message ?: e.javaClass.simpleName
            false
        }
    }

    override suspend fun recognize(
        bitmap: Bitmap,
        displayBounds: ScreenRect,
        treeTexts: List<String>,
        timeoutMs: Long
    ): OcrObservation = withContext(Dispatchers.Default) {
        val started = now()
        if (bitmap.isRecycled) {
            return@withContext OcrObservation(error = "截图已被回收")
        }
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return@withContext OcrObservation(error = "截图画幅无效")
        }
        val pixels = IntArray(width * height)
        try {
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        } catch (e: Throwable) {
            return@withContext OcrObservation(error = "读取截图像素失败")
        }
        try {
            mutex.withLock {
                ensureLoaded()
                runPass(pixels, width, height, displayBounds, treeTexts, started)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            OcrObservation(elapsedMs = now() - started, error = "内存不足，已跳过本地 OCR")
        } catch (e: Throwable) {
            OcrObservation(
                elapsedMs = now() - started,
                error = e.message?.take(120) ?: e.javaClass.simpleName
            )
        }
    }

    /**
     * Blocking, Android-free entry point used by the JVM end-to-end model test. Input is ARGB
     * pixels exactly as [Bitmap.getPixels] returns them.
     */
    fun recognizePixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        displayBounds: ScreenRect,
        treeTexts: List<String> = emptyList()
    ): OcrObservation {
        val started = now()
        return try {
            ensureLoaded()
            runPass(pixels, width, height, displayBounds, treeTexts, started)
        } catch (e: OutOfMemoryError) {
            OcrObservation(elapsedMs = now() - started, error = "内存不足，已跳过本地 OCR")
        } catch (e: Throwable) {
            OcrObservation(
                elapsedMs = now() - started,
                error = e.message?.take(120) ?: e.javaClass.simpleName
            )
        }
    }

    private fun ensureLoaded() {
        if (ready) return
        loadFailure?.let { throw IllegalStateException(it) }

        val env = OrtEnvironment.getEnvironment()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
        }

        val detBytes = readAsset("$assetDir/$DET_MODEL")
        val recBytes = readAsset("$assetDir/$REC_MODEL")
        val dictLines = readAsset("$assetDir/$DICT_FILE")
            .toString(Charsets.UTF_8)
            .split('\n')

        val det = env.createSession(detBytes, options)
        val rec = env.createSession(recBytes, options)
        detInputName = det.inputNames.firstOrNull() ?: "x"
        recInputName = rec.inputNames.firstOrNull() ?: "x"

        val recShape = runCatching {
            ((rec.inputInfo[recInputName]?.info) as? TensorInfo)?.shape
        }.getOrNull()
        if (recShape != null && recShape.size == 4) {
            if (recShape[0] > 0) recMaxBatch = recShape[0].toInt().coerceIn(1, 16)
            if (recShape[2] > 0) recHeight = recShape[2].toInt()
            if (recShape[3] > 0) recFixedWidth = recShape[3].toInt()
        }
        recClassDimIndex = runCatching {
            ((rec.outputInfo.values.firstOrNull()?.info) as? TensorInfo)?.shape
                ?.let { if (it.size == 3 && it[2] > 0 && it[2] > it[1]) 2 else 1 }
        }.getOrNull() ?: 2

        detSession = det
        recSession = rec
        charset = PpOcrCharset.load(dictLines)
        ready = true
    }

    /**
     * One tiny recogniser inference so ONNX Runtime allocates its arenas and resolves kernels
     * before the first real screen. Costs ~50-150ms once, and removes that cost from step 1.
     */
    private fun warmInference() {
        val env = OrtEnvironment.getEnvironment()
        val session = recSession ?: return
        val width = if (recFixedWidth > 0) recFixedWidth else 64
        val input = FloatArray(3 * recHeight * width) { -1f }
        OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(input),
            longArrayOf(1, 3, recHeight.toLong(), width.toLong())
        ).use { tensor ->
            session.run(mapOf(recInputName to tensor)).use { /* discard */ }
        }
        // Detector: 320x320 blank image, enough to allocate its feature-map arenas.
        val det = detSession ?: return
        val detInput = FloatArray(3 * 320 * 320)
        OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(detInput),
            longArrayOf(1, 3, 320L, 320L)
        ).use { tensor ->
            det.run(mapOf(detInputName to tensor)).use { /* discard */ }
        }
    }
    private fun readAsset(name: String): ByteArray =
        assetReader?.invoke(name)
            ?: appContext?.assets?.open(name)?.use { it.readBytes() }
            ?: throw IllegalStateException("OCR 资源不可用：缺少 Context")

    private fun runPass(
        pixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        displayBounds: ScreenRect,
        treeTexts: List<String>,
        elapsedBefore: Long
    ): OcrObservation {
        val env = OrtEnvironment.getEnvironment()
        val det = detSession ?: return OcrObservation(error = "检测模型未加载")
        val rec = recSession ?: return OcrObservation(error = "识别模型未加载")
        val table = charset ?: return OcrObservation(error = "字典未加载")

        // --- detector ---------------------------------------------------------------------
        val detSize = PpOcrPreprocessor.detInputSize(srcWidth, srcHeight)
        val detTensorData = PpOcrPreprocessor.toDetTensor(
            pixels, srcWidth, srcHeight, detSize.width, detSize.height
        )

        val detections = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(detTensorData),
            longArrayOf(1, 3, detSize.height.toLong(), detSize.width.toLong())
        ).use { input ->
            det.run(mapOf(detInputName to input)).use { result ->
                val output = result.get(0) as OnnxTensor
                val shape = output.info.shape
                val mapHeight = shape[shape.size - 2].toInt()
                val mapWidth = shape[shape.size - 1].toInt()
                val buffer = output.floatBuffer
                val values = FloatArray(mapWidth * mapHeight)
                buffer.get(values)
                DbDetPostProcessor.detect(values, mapWidth, mapHeight)
            }
        }

        if (detections.isEmpty()) {
            return OcrObservation(
                elapsedMs = now() - elapsedBefore,
                imageWidth = srcWidth,
                imageHeight = srcHeight
            )
        }

        // Map detector-space boxes back to the bitmap we actually crop from.
        val toBitmapX = srcWidth.toFloat() / detSize.width
        val toBitmapY = srcHeight.toFloat() / detSize.height
        val boxes = detections.map { box ->
            DetBox(
                left = (box.left * toBitmapX).toInt().coerceIn(0, srcWidth),
                top = (box.top * toBitmapY).toInt().coerceIn(0, srcHeight),
                right = (box.right * toBitmapX).toInt().coerceIn(0, srcWidth),
                bottom = (box.bottom * toBitmapY).toInt().coerceIn(0, srcHeight),
                score = box.score
            )
        }.filter { it.width >= 4 && it.height >= 4 }

        val decoded = recognizeLines(env, rec, table, pixels, srcWidth, srcHeight, boxes)

        val observation = OcrTextAssembler.assemble(
            detections = boxes,
            decoded = decoded,
            imageWidth = srcWidth,
            imageHeight = srcHeight,
            displayBounds = displayBounds,
            treeTexts = treeTexts
        )
        return observation.copy(elapsedMs = now() - elapsedBefore)
    }

    private fun recognizeLines(
        env: OrtEnvironment,
        session: OrtSession,
        table: PpOcrCharset,
        pixels: IntArray,
        imageWidth: Int,
        imageHeight: Int,
        boxes: List<DetBox>
    ): List<DecodedText> {
        if (boxes.isEmpty()) return emptyList()
        val results = arrayOfNulls<DecodedText>(boxes.size)
        val crops = boxes.map { box -> crop(pixels, imageWidth, imageHeight, box) }
        val widths = crops.map { crop ->
            if (recFixedWidth > 0) recFixedWidth
            else PpOcrPreprocessor.textLineSize(crop.width, crop.height, recHeight).width
        }
        val order = widths.indices.sortedBy { widths[it] }
        val maxBatch = recMaxBatch.coerceAtLeast(1)
        var index = 0
        while (index < order.size) {
            val batchIndices = ArrayList<Int>(maxBatch)
            var batchWidth = 0
            while (index < order.size && batchIndices.size < maxBatch) {
                val candidate = order[index]
                val candidateWidth = widths[candidate]
                val nextWidth = maxOf(batchWidth, candidateWidth)
                // Keep a batch homogeneous: a very wide outlier would pad every other line.
                if (batchIndices.isNotEmpty() && nextWidth > batchWidth * 2) break
                batchIndices += candidate
                batchWidth = nextWidth
                index++
            }
            val paddedWidth = if (recFixedWidth > 0) recFixedWidth else roundUp(batchWidth, 32)
            runBatch(env, session, table, crops, batchIndices, paddedWidth, results)
        }
        return results.map { it ?: DecodedText("", 0f) }
    }

    private fun runBatch(
        env: OrtEnvironment,
        session: OrtSession,
        table: PpOcrCharset,
        crops: List<Crop>,
        indices: List<Int>,
        paddedWidth: Int,
        results: Array<DecodedText?>
    ) {
        if (indices.isEmpty()) return
        val height = recHeight
        val lineWidths = indices.map { cropIndex ->
            val crop = crops[cropIndex]
            if (recFixedWidth > 0) recFixedWidth
            else PpOcrPreprocessor.textLineSize(crop.width, crop.height, height).width
        }
        val tensors = indices.mapIndexed { position, cropIndex ->
            val crop = crops[cropIndex]
            PpOcrPreprocessor.toRecTensor(
                crop.pixels, crop.width, crop.height, lineWidths[position], height
            )
        }
        val batch = PpOcrPreprocessor.padBatch(tensors, height, lineWidths, paddedWidth)

        OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(batch),
            longArrayOf(
                indices.size.toLong(),
                3,
                height.toLong(),
                paddedWidth.toLong()
            )
        ).use { input ->
            session.run(mapOf(recInputName to input)).use { output ->
                val tensor = output.get(0) as OnnxTensor
                val shape = tensor.info.shape
                val buffer = tensor.floatBuffer
                val total = FloatArray(buffer.remaining())
                buffer.get(total)
                val classes = if (recClassDimIndex == 2) shape[2].toInt() else shape[1].toInt()
                val timesteps = if (recClassDimIndex == 2) shape[1].toInt() else shape[2].toInt()
                for ((position, cropIndex) in indices.withIndex()) {
                    results[cropIndex] = decodeOne(total, position, timesteps, classes, table)
                }
            }
        }
    }

    private fun decodeOne(
        buffer: FloatArray,
        batchIndex: Int,
        timesteps: Int,
        classes: Int,
        table: PpOcrCharset
    ): DecodedText {
        if (timesteps <= 0 || classes <= 0) return DecodedText("", 0f)
        val steps = Array(timesteps) { t -> FloatArray(classes) }
        if (recClassDimIndex == 2) {
            val base = batchIndex * timesteps * classes
            if (base + timesteps * classes > buffer.size) return DecodedText("", 0f)
            for (t in 0 until timesteps) {
                buffer.copyInto(
                    destination = steps[t],
                    destinationOffset = 0,
                    startIndex = base + t * classes,
                    endIndex = base + t * classes + classes
                )
            }
        } else {
            // Channel-major [batch, class, time]: gather one timestep across all classes.
            val batchBase = batchIndex * classes * timesteps
            for (t in 0 until timesteps) {
                for (c in 0 until classes) {
                    steps[t][c] = buffer[batchBase + c * timesteps + t]
                }
            }
        }
        return CtcDecoder.decode(steps, table, classes)
    }

    private data class Crop(val pixels: IntArray, val width: Int, val height: Int)

    private fun crop(pixels: IntArray, imageWidth: Int, imageHeight: Int, box: DetBox): Crop {
        val margin = ((box.height * 0.06f).toInt()).coerceIn(1, 6)
        val left = (box.left - margin).coerceIn(0, imageWidth - 1)
        val top = (box.top - margin).coerceIn(0, imageHeight - 1)
        val right = (box.right + margin).coerceIn(left + 1, imageWidth)
        val bottom = (box.bottom + margin).coerceIn(top + 1, imageHeight)
        val width = right - left
        val height = bottom - top
        val out = IntArray(width * height)
        for (y in 0 until height) {
            pixels.copyInto(
                destination = out,
                destinationOffset = y * width,
                startIndex = (top + y) * imageWidth + left,
                endIndex = (top + y) * imageWidth + right
            )
        }
        return Crop(out, width, height)
    }

    private fun roundUp(value: Int, multiple: Int): Int =
        ((value + multiple - 1) / multiple) * multiple

    /** Android's uptime clock, with a JVM fallback so the pipeline is testable off-device. */
    private fun now(): Long = try {
        SystemClock.uptimeMillis()
    } catch (e: Throwable) {
        System.nanoTime() / 1_000_000L
    }

    companion object {
        const val DEFAULT_ASSET_DIR = "models/ocr"
        private const val DET_MODEL = "det_ppocrv5_mobile.onnx"
        private const val REC_MODEL = "rec_ppocrv5_mobile.onnx"
        private const val DICT_FILE = "ppocrv5_dict.txt"
    }
}


