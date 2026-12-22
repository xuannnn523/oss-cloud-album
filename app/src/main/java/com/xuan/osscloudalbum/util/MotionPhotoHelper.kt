package com.xuan.osscloudalbum.util

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.Locale

data class MotionPhotoProbeResult(
    val isMotionPhoto: Boolean,
    val tailVideoLength: Long? = null,
)

/**
 * Probes and extracts the embedded MP4 video stream from single-file Motion Photos / Live Photos
 * (vivo/Xiaomi/Samsung/Pixel).
 *
 * Uses lightweight 256 KB header XMP probing to avoid downloading full original images on viewer swipes.
 * Only fetches the tail MP4 byte range on demand when the user explicitly plays a confirmed Motion Photo.
 */
object MotionPhotoHelper {

    const val HEADER_PROBE_BYTES = 256 * 1024 // 256 KB
    private const val MIN_MOTION_FILE_BYTES = 64 * 1024L
    private const val MIN_MP4_BYTES = 4096L

    private val CANDIDATE_EXTENSIONS = setOf("jpg", "jpeg", "heic", "heif")

    private val MICRO_VIDEO_OFFSET_REGEX = Regex("""MicroVideoOffset="(\d+)"""")
    private val MOTION_ITEM_LENGTH_REGEX =
        Regex("""Item:Semantic="MotionPhoto"[^>]*Item:Length="(\d+)"""")
    private val MOTION_ITEM_LENGTH_REV_REGEX =
        Regex("""Item:Length="(\d+)"[^>]*Item:Semantic="MotionPhoto"""")
    private val MOTION_MARKER_REGEX = Regex(
        """(?:GCamera:MotionPhoto="1"|GCamera:MicroVideo="1"|MotionPhoto="1"|MicroVideo="1"|Item:Semantic="MotionPhoto")""",
    )

    fun isCandidateFileName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in CANDIDATE_EXTENSIONS
    }

    /**
     * Pure header XMP probe over the first ~256 KB of a JPEG/HEIC file.
     * Returns whether the file is a single-file Motion Photo and, when present in XMP,
     * the tail MP4 byte length from the end of the file.
     */
    fun probeHeaderBytes(headerBytes: ByteArray): MotionPhotoProbeResult {
        if (headerBytes.isEmpty()) return MotionPhotoProbeResult(isMotionPhoto = false)
        val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)
        val tailLenFromXmp = MICRO_VIDEO_OFFSET_REGEX.find(headerText)?.groupValues?.get(1)?.toLongOrNull()
            ?: MOTION_ITEM_LENGTH_REGEX.find(headerText)?.groupValues?.get(1)?.toLongOrNull()
            ?: MOTION_ITEM_LENGTH_REV_REGEX.find(headerText)?.groupValues?.get(1)?.toLongOrNull()

        if (tailLenFromXmp != null && tailLenFromXmp >= MIN_MP4_BYTES) {
            return MotionPhotoProbeResult(isMotionPhoto = true, tailVideoLength = tailLenFromXmp)
        }
        if (MOTION_MARKER_REGEX.containsMatchIn(headerText)) {
            return MotionPhotoProbeResult(isMotionPhoto = true, tailVideoLength = null)
        }
        return MotionPhotoProbeResult(isMotionPhoto = false, tailVideoLength = null)
    }

    /**
     * Computes the inclusive HTTP Range `start..end` for the embedded MP4 tail segment.
     */
    fun calculateTailByteRange(totalSizeBytes: Long, tailVideoLength: Long): LongRange? {
        if (totalSizeBytes < MIN_MOTION_FILE_BYTES) return null
        if (tailVideoLength < MIN_MP4_BYTES || tailVideoLength >= totalSizeBytes) return null
        val start = totalSizeBytes - tailVideoLength
        val end = totalSizeBytes - 1L
        return if (start in 1L..end) start..end else null
    }

    /**
     * Verifies whether [bytes] begins with a valid ISO BMFF `ftyp` box header.
     */
    fun hasMp4FtypPrefix(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val boxSize = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        val type = String(bytes, 4, 4, StandardCharsets.US_ASCII)
        return type == "ftyp" && boxSize in 16..128
    }

    fun isValidMp4File(file: File): Boolean {
        if (!file.exists() || file.length() < MIN_MP4_BYTES) return false
        return try {
            val prefix = ByteArray(12)
            FileInputStream(file).use { fis ->
                if (fis.read(prefix) != 12) return false
            }
            hasMp4FtypPrefix(prefix)
        } catch (_: Exception) {
            false
        }
    }

    fun motionVideoCacheFile(context: Context, cacheKey: String): File {
        val outDir = File(context.cacheDir, "motion_videos").apply { mkdirs() }
        val safeName = cacheKey.hashCode().toUInt().toString(16) + ".mp4"
        return File(outDir, safeName)
    }

    fun getCachedMotionVideoFile(context: Context, cacheKey: String): File? {
        val outFile = motionVideoCacheFile(context, cacheKey)
        return if (outFile.exists() && outFile.length() > 1024L && isValidMp4File(outFile)) {
            outFile
        } else {
            null
        }
    }

    suspend fun probeLocalFile(imageFile: File): MotionPhotoProbeResult = withContext(Dispatchers.IO) {
        if (!imageFile.exists() || imageFile.length() < MIN_MOTION_FILE_BYTES) {
            return@withContext MotionPhotoProbeResult(isMotionPhoto = false)
        }
        try {
            val headerLen = minOf(HEADER_PROBE_BYTES.toLong(), imageFile.length()).toInt()
            val headerBytes = ByteArray(headerLen)
            FileInputStream(imageFile).use { fis ->
                var offset = 0
                while (offset < headerLen) {
                    val read = fis.read(headerBytes, offset, headerLen - offset)
                    if (read <= 0) break
                    offset += read
                }
                probeHeaderBytes(if (offset == headerLen) headerBytes else headerBytes.copyOf(offset))
            }
        } catch (_: Exception) {
            MotionPhotoProbeResult(isMotionPhoto = false)
        }
    }

    suspend fun probeLocalUri(context: Context, uri: Uri): MotionPhotoProbeResult? = withContext(Dispatchers.IO) {
        val targetUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
        } else {
            uri
        }
        val stream = runCatching { context.contentResolver.openInputStream(targetUri) }.getOrNull()
            ?: runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            ?: return@withContext null
        try {
            stream.use { input ->
                val buffer = ByteArray(HEADER_PROBE_BYTES)
                var offset = 0
                while (offset < buffer.size) {
                    val read = input.read(buffer, offset, buffer.size - offset)
                    if (read <= 0) break
                    offset += read
                }
                if (offset <= 0) null else probeHeaderBytes(buffer.copyOf(offset))
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun extractEmbeddedVideoFromUri(
        context: Context,
        uri: Uri,
        cacheKey: String,
    ): File? = withContext(Dispatchers.IO) {
        getCachedMotionVideoFile(context, cacheKey)?.let { return@withContext it }

        val targetUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
        } else {
            uri
        }
        val stream = runCatching { context.contentResolver.openInputStream(targetUri) }.getOrNull()
            ?: runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            ?: return@withContext null

        val tmpSource = File(context.cacheDir, "motion_uri_tmp_${cacheKey.hashCode().toUInt().toString(16)}.bin")
        try {
            stream.use { input ->
                FileOutputStream(tmpSource).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            extractEmbeddedVideoIfPresent(context, tmpSource, cacheKey)
        } catch (_: Exception) {
            null
        } finally {
            tmpSource.delete()
        }
    }

    suspend fun extractEmbeddedVideoIfPresent(
        context: Context,
        imageFile: File,
        cacheKey: String,
    ): File? = withContext(Dispatchers.IO) {
        if (!imageFile.exists() || imageFile.length() < MIN_MOTION_FILE_BYTES) return@withContext null

        val outFile = motionVideoCacheFile(context, cacheKey)
        if (outFile.exists() && outFile.length() > 1024L && isValidMp4File(outFile)) {
            return@withContext outFile
        }

        val mp4StartOffset = findEmbeddedMp4StartOffset(imageFile) ?: return@withContext null
        val videoLength = imageFile.length() - mp4StartOffset
        if (videoLength < MIN_MP4_BYTES || videoLength >= imageFile.length()) return@withContext null

        val tmpOut = File(outFile.parentFile, "${outFile.name}.tmp")
        try {
            RandomAccessFile(imageFile, "r").use { raf ->
                raf.seek(mp4StartOffset)
                FileOutputStream(tmpOut).use { fos ->
                    val buffer = ByteArray(64 * 1024)
                    var remaining = videoLength
                    while (remaining > 0) {
                        val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                        val read = raf.read(buffer, 0, toRead)
                        if (read <= 0) break
                        fos.write(buffer, 0, read)
                        remaining -= read
                    }
                }
            }
            if (isValidMp4File(tmpOut)) {
                outFile.delete()
                if (!tmpOut.renameTo(outFile)) {
                    tmpOut.copyTo(outFile, overwrite = true)
                    tmpOut.delete()
                }
                outFile
            } else {
                tmpOut.delete()
                null
            }
        } catch (_: Exception) {
            tmpOut.delete()
            null
        }
    }

    internal fun findEmbeddedMp4StartOffset(file: File): Long? {
        val totalLen = file.length()
        RandomAccessFile(file, "r").use { raf ->
            // 1. Check XMP header in the first 256 KB
            val headerLen = minOf(HEADER_PROBE_BYTES.toLong(), totalLen).toInt()
            val headerBytes = ByteArray(headerLen)
            raf.readFully(headerBytes)
            val probe = probeHeaderBytes(headerBytes)
            val tailLenFromXmp = probe.tailVideoLength

            if (tailLenFromXmp != null && tailLenFromXmp in MIN_MP4_BYTES until totalLen) {
                val candidateStart = totalLen - tailLenFromXmp
                if (hasMp4FtypAt(raf, candidateStart)) {
                    return candidateStart
                }
            }

            // 2. Fallback scan: search for `ftyp` MP4 box header in the last 24 MB of the file
            val scanWindow = minOf(24L * 1024L * 1024L, totalLen - 1024L)
            if (scanWindow <= MIN_MP4_BYTES) return null
            val scanStart = totalLen - scanWindow
            raf.seek(scanStart)
            val chunk = ByteArray(scanWindow.toInt())
            raf.readFully(chunk)

            var i = 4
            while (i < chunk.size - 12) {
                if (chunk[i] == 'f'.code.toByte() &&
                    chunk[i + 1] == 't'.code.toByte() &&
                    chunk[i + 2] == 'y'.code.toByte() &&
                    chunk[i + 3] == 'p'.code.toByte()
                ) {
                    val boxStart = scanStart + i - 4
                    if (boxStart > MIN_MP4_BYTES && hasMp4FtypAt(raf, boxStart)) {
                        return boxStart
                    }
                }
                i++
            }
        }
        return null
    }

    private fun hasMp4FtypAt(raf: RandomAccessFile, offset: Long): Boolean {
        if (offset < 0 || offset + 12 > raf.length()) return false
        raf.seek(offset)
        val header = ByteArray(12)
        raf.readFully(header)
        return hasMp4FtypPrefix(header)
    }
}
