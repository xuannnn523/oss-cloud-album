package com.xuan.osscloudalbum.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

/**
 * Extracts the embedded MP4 video stream from vivo X200s (OriginOS 5) Motion Photos / Live Photos.
 * vivo Motion Photos store an XMP header (MicroVideoOffset or MotionPhoto Item:Length) and append
 * a standard ISO BMFF MP4 stream (`ftyp...`) at the tail of the JPEG/HEIC file.
 */
object MotionPhotoHelper {

    private val MICRO_VIDEO_OFFSET_REGEX = Regex("""MicroVideoOffset="(\d+)"""")
    private val MOTION_ITEM_LENGTH_REGEX =
        Regex("""Item:Semantic="MotionPhoto"[^>]*Item:Length="(\d+)"""")
    private val MOTION_ITEM_LENGTH_REV_REGEX =
        Regex("""Item:Length="(\d+)"[^>]*Item:Semantic="MotionPhoto"""")

    suspend fun extractEmbeddedVideoIfPresent(
        context: Context,
        imageFile: File,
        cacheKey: String,
    ): File? = withContext(Dispatchers.IO) {
        if (!imageFile.exists() || imageFile.length() < 64 * 1024L) return@withContext null

        val outDir = File(context.cacheDir, "motion_videos").apply { mkdirs() }
        val safeName = cacheKey.hashCode().toUInt().toString(16) + ".mp4"
        val outFile = File(outDir, safeName)
        if (outFile.exists() && outFile.length() > 1024L) {
            return@withContext outFile
        }

        val mp4StartOffset = findEmbeddedMp4StartOffset(imageFile) ?: return@withContext null
        val videoLength = imageFile.length() - mp4StartOffset
        if (videoLength < 4096L || videoLength >= imageFile.length()) return@withContext null

        try {
            RandomAccessFile(imageFile, "r").use { raf ->
                raf.seek(mp4StartOffset)
                FileOutputStream(outFile).use { fos ->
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
            if (outFile.length() > 1024L) outFile else null
        } catch (_: Exception) {
            outFile.delete()
            null
        }
    }

    private fun findEmbeddedMp4StartOffset(file: File): Long? {
        val totalLen = file.length()
        RandomAccessFile(file, "r").use { raf ->
            // 1. Check XMP header in the first 256 KB
            val headerLen = minOf(256 * 1024L, totalLen).toInt()
            val headerBytes = ByteArray(headerLen)
            raf.readFully(headerBytes)
            val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)

            val tailLenFromXmp = MICRO_VIDEO_OFFSET_REGEX.find(headerText)?.groupValues?.get(1)?.toLongOrNull()
                ?: MOTION_ITEM_LENGTH_REGEX.find(headerText)?.groupValues?.get(1)?.toLongOrNull()
                ?: MOTION_ITEM_LENGTH_REV_REGEX.find(headerText)?.groupValues?.get(1)?.toLongOrNull()

            if (tailLenFromXmp != null && tailLenFromXmp in 4096L until totalLen) {
                val candidateStart = totalLen - tailLenFromXmp
                if (hasMp4FtypAt(raf, candidateStart)) {
                    return candidateStart
                }
            }

            // 2. Fallback scan: search for `ftyp` MP4 box header in the last 24 MB of the file
            val scanWindow = minOf(24L * 1024L * 1024L, totalLen - 1024L)
            if (scanWindow <= 4096L) return null
            val scanStart = totalLen - scanWindow
            raf.seek(scanStart)
            val chunk = ByteArray(scanWindow.toInt())
            raf.readFully(chunk)

            // Look for "ftypmp4" or "ftypiso" or "ftypqt" starting after offset 16
            var i = 4
            while (i < chunk.size - 12) {
                if (chunk[i] == 'f'.code.toByte() &&
                    chunk[i + 1] == 't'.code.toByte() &&
                    chunk[i + 2] == 'y'.code.toByte() &&
                    chunk[i + 3] == 'p'.code.toByte()
                ) {
                    val boxStart = scanStart + i - 4
                    if (boxStart > 4096L && hasMp4FtypAt(raf, boxStart)) {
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
        val boxSize = ((header[0].toInt() and 0xFF) shl 24) or
            ((header[1].toInt() and 0xFF) shl 16) or
            ((header[2].toInt() and 0xFF) shl 8) or
            (header[3].toInt() and 0xFF)
        val type = String(header, 4, 4, StandardCharsets.US_ASCII)
        return type == "ftyp" && boxSize in 16..128
    }
}
