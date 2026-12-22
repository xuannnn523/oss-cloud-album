package com.xuan.osscloudalbum.data.local

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.xuan.osscloudalbum.data.oss.OssDirectClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class LocalMediaItem(
    val id: Long,
    val contentUri: Uri,
    val displayName: String,
    val relativePath: String, // e.g. "DCIM/Camera/"
    val bucketName: String,
    val sizeBytes: Long,
    val dateTakenMillis: Long,
    val dateModifiedSec: Long,
    val mimeType: String,
    val isVideo: Boolean,
    val durationMillis: Long,
    val companionLiveVideo: LocalMediaItem? = null,
) {
    val isPairedLivePhoto: Boolean
        get() = !isVideo && companionLiveVideo != null

    val totalPairSizeBytes: Long
        get() = sizeBytes + (companionLiveVideo?.sizeBytes ?: 0L)
}

data class LocalAlbumFolder(
    val relativePath: String, // e.g. "DCIM/Camera/"
    val friendlyName: String,
    val items: List<LocalMediaItem>,
    val totalSizeBytes: Long,
)

class LocalMediaScanner(private val appContext: Context) {

    /**
     * Scans all local photos & videos and pairs dual-file Live Photos (such as vivo OriginOS
     * `IMG_xxxx.jpg + IMG_xxxx.mp4` or iOS `IMG_xxxx.HEIC + IMG_xxxx.MOV` in the same folder)
     * into unified Live Photo entries so companion clips aren't displayed as standalone videos.
     */
    @Suppress("DEPRECATION")
    suspend fun scanAllMedia(): List<LocalMediaItem> = withContext(Dispatchers.IO) {
        val rawItems = ArrayList<LocalMediaItem>(4096)
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }

        val projectionList = mutableListOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Images.ImageColumns.DATE_TAKEN,
            MediaStore.Video.VideoColumns.DURATION,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projectionList.add(MediaStore.Files.FileColumns.RELATIVE_PATH)
            projectionList.add(MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME)
        } else {
            projectionList.add(MediaStore.MediaColumns.DATA)
        }

        val selection = buildString {
            append("(")
            append("${MediaStore.Files.FileColumns.MEDIA_TYPE} = ${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}")
            append(" OR ")
            append("${MediaStore.Files.FileColumns.MEDIA_TYPE} = ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}")
            append(")")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                append(" AND ${MediaStore.MediaColumns.IS_PENDING} = 0")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                append(" AND ${MediaStore.MediaColumns.IS_TRASHED} = 0")
            }
            append(" AND ${MediaStore.Files.FileColumns.SIZE} > 0")
        }

        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        val extRootPrefix = try {
            Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
        } catch (_: Exception) {
            "/storage/emulated/0/"
        }

        appContext.contentResolver.query(
            collection,
            projectionList.toTypedArray(),
            selection,
            null,
            sortOrder,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
            val typeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val takenCol = cursor.getColumnIndex(MediaStore.Images.ImageColumns.DATE_TAKEN)
            val durCol = cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
            val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
            } else -1
            val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME)
            } else -1
            val dataCol = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            } else -1

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val size = cursor.getLong(sizeCol)
                if (size <= 0L) continue

                val legacyDataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                val name = (if (nameCol >= 0) cursor.getString(nameCol) else null)
                    ?: legacyDataPath?.let { File(it).name }
                    ?: continue

                val rawRelPath = when {
                    relPathCol >= 0 -> cursor.getString(relPathCol)
                    !legacyDataPath.isNullOrBlank() -> {
                        val parent = File(legacyDataPath).parent?.replace('\\', '/') ?: ""
                        if (parent.startsWith(extRootPrefix)) {
                            parent.removePrefix(extRootPrefix)
                        } else {
                            parent.substringAfter("/0/", "DCIM/Camera")
                        }
                    }
                    else -> "DCIM/Camera/"
                }
                val normalizedPath = normalizeRelativePath(rawRelPath ?: "DCIM/Camera/")
                val bucket = (if (bucketCol >= 0) cursor.getString(bucketCol) else null)
                    ?: normalizedPath.trimEnd('/').substringAfterLast('/')

                val modSec = cursor.getLong(modCol)
                val rawTaken = if (takenCol >= 0) cursor.getLong(takenCol) else 0L
                val takenMillis = resolveAccurateLocalTakenMillis(
                    rawMediaStoreTaken = rawTaken,
                    dateModifiedSec = modSec,
                    fileName = name,
                )
                val mediaType = cursor.getInt(typeCol)
                val isVideo = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null)
                    ?: if (isVideo) "video/mp4" else "image/jpeg"
                val duration = if (isVideo && durCol >= 0) cursor.getLong(durCol) else 0L

                val uri = if (isVideo) {
                    ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                } else {
                    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                }

                rawItems.add(
                    LocalMediaItem(
                        id = id,
                        contentUri = uri,
                        displayName = name,
                        relativePath = normalizedPath,
                        bucketName = bucket,
                        sizeBytes = size,
                        dateTakenMillis = takenMillis,
                        dateModifiedSec = modSec,
                        mimeType = mime,
                        isVideo = isVideo,
                        durationMillis = duration,
                    )
                )
            }
        }

        pairLivePhotos(rawItems).sortedWith(
            compareByDescending<LocalMediaItem> { it.dateTakenMillis }
                .thenByDescending { it.dateModifiedSec }
                .thenByDescending { it.id }
        )
    }

    private fun resolveAccurateLocalTakenMillis(
        rawMediaStoreTaken: Long,
        dateModifiedSec: Long,
        fileName: String,
    ): Long {
        val maxAllowed = System.currentTimeMillis() + 86_400_000L
        val minAllowed = 631_152_000_000L // 1990-01-01
        val modMillis = (dateModifiedSec * 1000L).coerceIn(minAllowed, maxAllowed)

        val normalizedStoreTaken: Long? = when {
            rawMediaStoreTaken in minAllowed..maxAllowed -> rawMediaStoreTaken
            rawMediaStoreTaken in 631_152_000L..4_102_444_800L -> {
                (rawMediaStoreTaken * 1000L).takeIf { it <= maxAllowed }
            }
            else -> null
        }

        val nameParsed = OssDirectClient.parseTakenTimestampFromName(fileName)

        return when {
            normalizedStoreTaken != null && nameParsed != null -> {
                // If MediaStore DATE_TAKEN was just set to file copy/transfer DATE_MODIFIED
                // while the filename preserves an older real shooting timestamp, honor the real shooting date.
                val storeLooksLikeFileCopyTime = kotlin.math.abs(normalizedStoreTaken - modMillis) <= 3_000L
                if (storeLooksLikeFileCopyTime && nameParsed + 86_400_000L < normalizedStoreTaken) {
                    nameParsed
                } else {
                    normalizedStoreTaken
                }
            }
            normalizedStoreTaken != null -> normalizedStoreTaken
            nameParsed != null -> nameParsed
            else -> modMillis
        }
    }

    private fun pairLivePhotos(rawItems: List<LocalMediaItem>): List<LocalMediaItem> {
        // Index candidate companion short videos (.mp4 / .mov) by normalized "folder|stem"
        val videoByFolderStem = HashMap<String, LocalMediaItem>()
        for (item in rawItems) {
            if (!item.isVideo) continue
            val ext = item.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext != "mp4" && ext != "mov") continue
            // Live Photo clips are short (~1.5-5s, or duration 0 if unindexed, and < 45MB)
            val isPlausibleLiveClip = (item.durationMillis in 0L..15_000L) &&
                item.sizeBytes <= 45L * 1024L * 1024L
            if (!isPlausibleLiveClip) continue
            val stemKey = buildPairKey(item.relativePath, item.displayName)
            videoByFolderStem.putIfAbsent(stemKey, item)
        }

        if (videoByFolderStem.isEmpty()) return rawItems

        val consumedVideoIds = HashSet<Long>()
        val pairedImagesAndPhotos = ArrayList<LocalMediaItem>(rawItems.size)

        // First pass: attach matching companion videos onto still images
        for (item in rawItems) {
            if (!item.isVideo) {
                val ext = item.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext in LIVE_PHOTO_IMAGE_EXTS) {
                    val stemKey = buildPairKey(item.relativePath, item.displayName)
                    val matchedVideo = videoByFolderStem[stemKey]
                    if (matchedVideo != null && consumedVideoIds.add(matchedVideo.id)) {
                        pairedImagesAndPhotos.add(item.copy(companionLiveVideo = matchedVideo))
                        continue
                    }
                }
                pairedImagesAndPhotos.add(item)
            }
        }

        // Second pass: include all standalone videos that were NOT paired as Live Photo companions
        for (item in rawItems) {
            if (item.isVideo && item.id !in consumedVideoIds) {
                pairedImagesAndPhotos.add(item)
            }
        }

        return pairedImagesAndPhotos
    }

    fun groupIntoFolders(items: List<LocalMediaItem>): List<LocalAlbumFolder> {
        return items
            .groupBy { it.relativePath }
            .map { (path, list) ->
                val sortedList = list.sortedWith(
                    compareByDescending<LocalMediaItem> { it.dateTakenMillis }
                        .thenByDescending { it.dateModifiedSec }
                        .thenByDescending { it.id }
                )
                LocalAlbumFolder(
                    relativePath = path,
                    friendlyName = friendlyFolderLabel(path),
                    items = sortedList,
                    totalSizeBytes = sortedList.sumOf { it.totalPairSizeBytes },
                )
            }
            .sortedWith(
                compareByDescending<LocalAlbumFolder> { it.relativePath.equals("DCIM/Camera/", ignoreCase = true) }
                    .thenByDescending { it.items.size }
            )
    }

    companion object {
        private val LIVE_PHOTO_IMAGE_EXTS = setOf("jpg", "jpeg", "heic", "heif", "webp")

        fun buildPairKey(folderPath: String, fileName: String): String {
            val cleanFolder = folderPath.trim().trim('/').lowercase(Locale.ROOT)
            val stem = fileName.substringBeforeLast('.', fileName).lowercase(Locale.ROOT)
            return "$cleanFolder|$stem"
        }

        fun normalizeRelativePath(raw: String): String {
            val cleaned = raw.trim().replace('\\', '/').trim('/')
            return if (cleaned.isEmpty()) "DCIM/Camera/" else "$cleaned/"
        }

        fun friendlyFolderLabel(relativePath: String): String {
            val trimmed = relativePath.trimEnd('/')
            return when {
                trimmed.equals("DCIM/Camera", ignoreCase = true) -> "相机"
                trimmed.equals("DCIM/Screenshots", ignoreCase = true) ||
                    trimmed.equals("Pictures/Screenshots", ignoreCase = true) -> "截屏"
                trimmed.equals("DCIM/ScreenRecorder", ignoreCase = true) ||
                    trimmed.equals("Movies/ScreenRecorder", ignoreCase = true) ||
                    trimmed.equals("DCIM/Screen recordings", ignoreCase = true) -> "录屏"
                trimmed.contains("WeiXin", ignoreCase = true) ||
                    trimmed.contains("WeChat", ignoreCase = true) -> "微信"
                trimmed.contains("QQ_Images", ignoreCase = true) -> "QQ"
                trimmed.contains("Douyin", ignoreCase = true) -> "抖音"
                trimmed.contains("RedNote", ignoreCase = true) ||
                    trimmed.contains("小红书", ignoreCase = true) -> "小红书"
                else -> trimmed.substringAfterLast('/')
            }
        }
    }
}
