package com.taskwork.data.chat

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import com.taskwork.ai.provider.ImageRef
import com.taskwork.phone.vision.ImageScaling
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID

/** A local chat image after source decoding, downscaling and JPEG re-encoding. */
data class ChatImageAttachment(
    val path: String,
    val width: Int,
    val height: Int,
    val bytes: Long
) {
    val sizeLabel: String
        get() = when {
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> "${bytes / 1024L} KB"
            else -> "$bytes B"
        }
}

/**
 * Owns images selected from the Android photo picker.
 *
 * The picker returns a temporary content URI, so the source is copied immediately into the
 * app-private directory. Only a downscaled JPEG is kept: this keeps chat history usable while
 * avoiding both URI-permission expiry and multi-megabyte originals in every model request.
 *
 * Paths in the database are treated as untrusted input. Every read/delete is checked against
 * this store's canonical root before touching the filesystem.
 */
class ChatImageStore(private val root: File) {

    suspend fun importImage(resolver: ContentResolver, uri: Uri): ChatImageAttachment =
        withContext(Dispatchers.IO) {
            val mime = runCatching { resolver.getType(uri) }.getOrNull()
            require(mime == null || mime.startsWith("image/", ignoreCase = true)) {
                "只能选择图片文件"
            }
            val sourceBytes = runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull()
            require(sourceBytes == null || sourceBytes <= MAX_SOURCE_BYTES) {
                "图片过大，请选择小于 40 MB 的图片"
            }

            val source = ImageDecoder.createSource(resolver, uri)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val target = ImageScaling.targetSize(info.size.width, info.size.height, MAX_EDGE)
                if (target.width > 0 && target.height > 0) {
                    decoder.setTargetSize(target.width, target.height)
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
            }
            try {
                val encoded = encodeJpeg(bitmap)
                root.mkdirs()
                require(root.isDirectory) { "无法创建聊天图片目录" }
                val target = File(root, "${UUID.randomUUID()}.jpg")
                val temp = File(root, "${target.name}.tmp")
                temp.writeBytes(encoded)
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                ChatImageAttachment(
                    path = target.absolutePath,
                    width = bitmap.width,
                    height = bitmap.height,
                    bytes = encoded.size.toLong()
                )
            } finally {
                bitmap.recycle()
            }
        }

    /** Loads the saved JPEG for one multimodal request. Missing or invalid files fail closed. */
    suspend fun loadImageRef(path: String): ImageRef? = withContext(Dispatchers.IO) {
        val file = managedFile(path) ?: return@withContext null
        if (!file.isFile) return@withContext null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@withContext null
        if (bytes.isEmpty() || bytes.size > MAX_PAYLOAD_BYTES) return@withContext null
        ImageRef(
            base64Jpeg = Base64.encodeToString(bytes, Base64.NO_WRAP),
            mimeType = "image/jpeg"
        )
    }

    suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        managedFile(path)?.let { runCatching { it.delete() } }
        Unit
    }

    suspend fun deleteAll(paths: Collection<String>) = withContext(Dispatchers.IO) {
        paths.forEach { path -> managedFile(path)?.let { runCatching { it.delete() } } }
    }

    /**
     * Removes interrupted imports and attachments whose database rows no longer exist.
     * Called once at process startup; only direct .jpg/.tmp files under this store are touched.
     */
    suspend fun pruneOrphans(referencedPaths: Collection<String>) = withContext(Dispatchers.IO) {
        val directory = runCatching { root.canonicalFile }.getOrNull() ?: return@withContext
        if (!directory.isDirectory) return@withContext
        val referenced = referencedPaths.mapNotNull { path ->
            runCatching { File(path).canonicalPath }.getOrNull()
        }.toSet()
        directory.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val candidate = file.name.endsWith(".jpg", ignoreCase = true) ||
                file.name.endsWith(".tmp", ignoreCase = true)
            if (!candidate) return@forEach
            val canonical = runCatching { file.canonicalFile.path }.getOrNull()
            if (canonical != null && canonical !in referenced) {
                runCatching { file.delete() }
            }
        }
    }

    /** Used by Compose to render a bounded preview without keeping the full JPEG in memory. */
    fun decodeThumbnail(path: String, maxEdge: Int = THUMBNAIL_MAX_EDGE): Bitmap? {
        val file = managedFile(path) ?: return null
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val target = ImageScaling.targetSize(bounds.outWidth, bounds.outHeight, maxEdge)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target.width &&
            bounds.outHeight / (sample * 2) >= target.height
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }.getOrNull()
    }

    private fun managedFile(path: String): File? {
        if (!ChatImagePathPolicy.isManagedPath(root, path)) return null
        return runCatching { File(path).canonicalFile }.getOrNull()
    }

    private fun encodeJpeg(bitmap: Bitmap): ByteArray {
        for (quality in JPEG_QUALITIES) {
            val output = ByteArrayOutputStream()
            val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
            if (!ok) continue
            val bytes = output.toByteArray()
            if (bytes.size <= MAX_PAYLOAD_BYTES) return bytes
        }
        error("图片压缩后仍然过大，请换一张尺寸更小的图片")
    }

    companion object {
        const val MAX_EDGE = 1400
        const val THUMBNAIL_MAX_EDGE = 640
        const val MAX_SOURCE_BYTES = 40L * 1024L * 1024L
        const val MAX_PAYLOAD_BYTES = 4 * 1024 * 1024
        private val JPEG_QUALITIES = intArrayOf(84, 72, 60)
    }
}
