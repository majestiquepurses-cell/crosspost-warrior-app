package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class InspectedVideo(
    val title: String,
    val filename: String,
    val localUri: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val width: Long,
    val height: Long,
    val aspectRatio: AspectRatioPreset,
    val sha256Hash: String,
    val thumbnailBase64: String?
)

/**
 * Memory-safe media inspector designed for mid-range Android 14 devices (e.g., Galaxy A52 8 GB).
 * Computes partial/streaming SHA-256 fingerprint for duplicate detection without loading
 * entire video binaries into RAM.
 */
object MediaInspector {
    private const val TAG = "MediaInspector"
    private const val MAX_HASH_BYTES = 16L * 1024L * 1024L // Stream up to first 16 MB + file size
    private const val THUMB_MAX_WIDTH = 320

    suspend fun inspectUri(context: Context, uri: Uri): InspectedVideo = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = "video_${System.currentTimeMillis()}.mp4"
        var fileSize = 0L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) cursor.getString(nameIdx)?.let { displayName = it }
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) fileSize = cursor.getLong(sizeIdx)
            }
        }

        val mimeType = resolver.getType(uri)?.takeIf { SafeUrlValidator.isAllowedMimeType(it) } ?: "video/mp4"
        var durationMs = 0L
        var width = 0L
        var height = 0L
        var thumbBase64: String? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toLongOrNull() ?: 0L
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toLongOrNull() ?: 0L
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
            val frame = retriever.getFrameAtTime(minOf(1_000_000L, (durationMs * 500L)), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (frame != null) {
                thumbBase64 = encodeThumbnail(frame)
                frame.recycle()
            }
        } catch (e: Exception) {
            Log.w(TAG, "MediaMetadataRetriever failed for $uri: ${e.message}")
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }

        val hash = computeStreamFingerprint(context, uri, fileSize)
        val cleanTitle = displayName.substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { "Untitled Video" }
            .take(180)

        InspectedVideo(
            title = cleanTitle,
            filename = displayName.take(250),
            localUri = uri.toString(),
            mimeType = mimeType,
            fileSizeBytes = fileSize,
            durationMs = durationMs.coerceAtLeast(0L),
            width = width.coerceAtLeast(0L),
            height = height.coerceAtLeast(0L),
            aspectRatio = AspectRatioPreset.detect(width.toInt(), height.toInt()),
            sha256Hash = hash,
            thumbnailBase64 = thumbBase64
        )
    }

    suspend fun inspectFile(
        context: Context,
        file: File,
        localUriString: String = Uri.fromFile(file).toString(),
        mimeHint: String? = null,
        displayFilename: String = file.name
    ): InspectedVideo = withContext(Dispatchers.IO) {
        val fileSize = file.length()
        val mimeType = mimeHint?.substringBefore(';')?.trim()?.lowercase()
            ?.takeIf { SafeUrlValidator.isAllowedMimeType(it) } ?: "video/mp4"
        var durationMs = 0L
        var width = 0L
        var height = 0L
        var thumbBase64: String? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toLongOrNull() ?: 0L
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toLongOrNull() ?: 0L
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
            val frame = retriever.getFrameAtTime(minOf(1_000_000L, (durationMs * 500L)), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (frame != null) {
                thumbBase64 = encodeThumbnail(frame)
                frame.recycle()
            }
        } catch (e: Exception) {
            Log.w(TAG, "MediaMetadataRetriever failed for file ${file.name}: ${e.message}")
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }

        val hash = computeFileFingerprint(file, fileSize)
        val cleanTitle = displayFilename.substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { "Downloaded Video" }
            .take(180)

        InspectedVideo(
            title = cleanTitle,
            filename = displayFilename.take(250),
            localUri = localUriString,
            mimeType = mimeType,
            fileSizeBytes = fileSize,
            durationMs = durationMs.coerceAtLeast(0L),
            width = width.coerceAtLeast(0L),
            height = height.coerceAtLeast(0L),
            aspectRatio = AspectRatioPreset.detect(width.toInt(), height.toInt()),
            sha256Hash = hash,
            thumbnailBase64 = thumbBase64
        )
    }

    suspend fun extractFrameThumbnailBase64(context: Context, uriString: String, timeUs: Long): String? =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                val parsed = Uri.parse(uriString)
                if (parsed.scheme == "file" && !parsed.path.isNullOrBlank()) {
                    retriever.setDataSource(parsed.path)
                } else {
                    retriever.setDataSource(context, parsed)
                }
                val frame = retriever.getFrameAtTime(timeUs.coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    val encoded = encodeThumbnail(frame)
                    frame.recycle()
                    encoded
                } else null
            } catch (e: Exception) {
                Log.w(TAG, "Frame extraction failed: ${e.message}")
                null
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
        }

    private fun encodeThumbnail(source: Bitmap): String? {
        return try {
            val scale = if (source.width > THUMB_MAX_WIDTH) {
                THUMB_MAX_WIDTH.toFloat() / source.width.toFloat()
            } else 1f
            val targetW = (source.width * scale).toInt().coerceAtLeast(1)
            val targetH = (source.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
            if (scaled !== source) scaled.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.w(TAG, "Thumbnail compression failed: ${e.message}")
            null
        }
    }

    private fun computeFileFingerprint(file: File, fileSize: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(fileSize.toString().toByteArray(Charsets.UTF_8))
        return try {
            FileInputStream(file).use { stream ->
                val buffer = ByteArray(64 * 1024)
                var readTotal = 0L
                while (readTotal < MAX_HASH_BYTES) {
                    val n = stream.read(buffer)
                    if (n <= 0) break
                    digest.update(buffer, 0, n)
                    readTotal += n
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            digest.update(file.name.toByteArray(Charsets.UTF_8))
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private fun computeStreamFingerprint(context: Context, uri: Uri, fileSize: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(fileSize.toString().toByteArray(Charsets.UTF_8))
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(64 * 1024)
                var readTotal = 0L
                while (readTotal < MAX_HASH_BYTES) {
                    val n = stream.read(buffer)
                    if (n <= 0) break
                    digest.update(buffer, 0, n)
                    readTotal += n
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            digest.update(uri.toString().toByteArray(Charsets.UTF_8))
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
