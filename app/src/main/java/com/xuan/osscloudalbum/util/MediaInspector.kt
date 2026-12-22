package com.xuan.osscloudalbum.util

import android.content.Context
import android.location.Geocoder
import android.media.MediaMetadataRetriever
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import android.media.MediaDataSource
import com.xuan.osscloudalbum.OssCloudAlbumApp
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class MediaDetailedInfo(
    val fileName: String,
    val companionVideoName: String? = null,
    val bucketName: String,
    val objectKey: String,
    val mediaTypeLabel: String, // e.g. "实况照片 (Live)" / "照片 (JPEG)" / "视频 (MP4)"
    val primarySizeBytes: Long,
    val companionSizeBytes: Long = 0L,
    val dateTimeText: String,
    val deviceModel: String? = null, // e.g. "vivo X200s"
    val lensModel: String? = null,
    val dimensionsText: String? = null, // e.g. "4096 × 3072 (1258 万像素)"
    val focalLengthText: String? = null, // e.g. "23mm"
    val apertureText: String? = null, // e.g. "f/1.57"
    val shutterSpeedText: String? = null, // e.g. "1/125s"
    val isoText: String? = null, // e.g. "ISO 64"
    val flashAndWhiteBalance: String? = null,
    val videoDurationText: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMeters: Double? = null,
    val locationAddress: String? = null, // e.g. "浙江省杭州市西湖区..."
) {
    val hasGps: Boolean
        get() = latitude != null && longitude != null && !(latitude == 0.0 && longitude == 0.0)

    val formattedCoordinates: String?
        get() {
            val lat = latitude ?: return null
            val lng = longitude ?: return null
            if (lat == 0.0 && lng == 0.0) return null
            val latHem = if (lat >= 0) "N" else "S"
            val lngHem = if (lng >= 0) "E" else "W"
            return String.format(Locale.US, "%.5f° %s, %.5f° %s", abs(lat), latHem, abs(lng), lngHem)
        }
}

object MediaInspector {

    /**
     * Inspects EXIF / GPS / Camera parameters of a cloud photo, Live Photo, or video.
     * Uses fast 512KB HTTP Range header probing first for instant response (<100ms),
     * falling back to full cached file for HEIC/DNG/MP4 containers when needed.
     */
    suspend fun inspectCloudMedia(
        context: Context,
        fileName: String,
        bucketName: String,
        objectKey: String,
        isVideo: Boolean,
        isLivePhoto: Boolean,
        companionVideoName: String?,
        primarySizeBytes: Long,
        companionSizeBytes: Long,
        fallbackTakenMillis: Long,
        presignedOriginalUrl: String?,
        downloadFullFileFallback: suspend () -> File,
    ): MediaDetailedInfo = withContext(Dispatchers.IO) {
        val ext = fileName.substringAfterLast('.', "").uppercase(Locale.ROOT)
        val typeLabel = when {
            isLivePhoto -> "实况照片 (Live · $ext + MP4)"
            isVideo -> "视频 ($ext)"
            else -> "照片 ($ext)"
        }
        val defaultDate = FormatUtils.formatFullDateTime(fallbackTakenMillis)

        if (isVideo) {
            return@withContext inspectVideoMetadata(
                context = context,
                fileName = fileName,
                bucketName = bucketName,
                objectKey = objectKey,
                typeLabel = typeLabel,
                primarySizeBytes = primarySizeBytes,
                defaultDate = defaultDate,
                presignedOriginalUrl = presignedOriginalUrl,
            )
        }

        // 1. Try fast 512KB HTTP Range read for JPEG/WEBP/PNG
        var exif: ExifInterface? = null
        val canTryPartialRange = ext in setOf("JPG", "JPEG", "WEBP", "PNG") && !presignedOriginalUrl.isNullOrBlank()
        if (canTryPartialRange) {
            val headerBytes = runCatching { fetchRangeBytes(context, presignedOriginalUrl!!, 0, 512 * 1024) }.getOrNull()
            if (headerBytes != null && headerBytes.size > 128) {
                try {
                    val candidate = ExifInterface(ByteArrayInputStream(headerBytes))
                    if (candidate.getAttribute(ExifInterface.TAG_MAKE) != null ||
                        candidate.getAttribute(ExifInterface.TAG_MODEL) != null ||
                        candidate.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null ||
                        candidate.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0) > 0
                    ) {
                        exif = candidate
                    }
                } catch (_: Exception) {
                }
            }
        }

        // 2. Fallback to full cached file (covers HEIC, DNG, or JPEGs with non-standard header offset)
        if (exif == null) {
            try {
                val file = downloadFullFileFallback()
                exif = ExifInterface(file)
            } catch (_: Exception) {
            }
        }

        if (exif == null) {
            return@withContext MediaDetailedInfo(
                fileName = fileName,
                companionVideoName = companionVideoName,
                bucketName = bucketName,
                objectKey = objectKey,
                mediaTypeLabel = typeLabel,
                primarySizeBytes = primarySizeBytes,
                companionSizeBytes = companionSizeBytes,
                dateTimeText = defaultDate,
            )
        }

        val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim()
        val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()
        val deviceText = buildDeviceName(make, model)
        val lens = exif.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotEmpty() }

        val width = exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0)
            .takeIf { it > 0 } ?: exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
        val height = exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0)
            .takeIf { it > 0 } ?: exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
        val dimensionsText = if (width > 0 && height > 0) {
            val mp = (width.toLong() * height.toLong()) / 10_000.0
            val mpLabel = if (mp >= 100.0) {
                "${(mp / 100.0).roundToInt() * 100} 万像素"
            } else {
                String.format(Locale.CHINA, "%.0f 万像素", mp)
            }
            "$width × $height · $mpLabel"
        } else {
            null
        }

        val focal35 = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
        val focalRaw = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
        val focalText = when {
            focal35 > 0 -> "${focal35}mm"
            focalRaw > 0.0 -> String.format(Locale.US, "%.1fmm", focalRaw)
            else -> null
        }

        val fNumber = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
        val apertureText = if (fNumber > 0.0) {
            String.format(Locale.US, "f/%.2f", fNumber).trimEnd('0').trimEnd('.')
        } else {
            null
        }

        val exposureSec = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
        val shutterText = formatExposureTime(exposureSec)

        val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.trim()
        val isoText = if (!iso.isNullOrEmpty()) "ISO $iso" else null

        val rawExifDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
        val formattedDate = formatExifDateString(rawExifDate) ?: defaultDate

        val flashInt = exif.getAttributeInt(ExifInterface.TAG_FLASH, -1)
        val wbInt = exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)
        val extraCameraInfo = buildList {
            if (flashInt >= 0) {
                add(if ((flashInt and 1) != 0) "闪光灯已开启" else "未开闪光灯")
            }
            if (wbInt == ExifInterface.WHITE_BALANCE_AUTO.toInt()) add("自动白平衡")
            else if (wbInt == ExifInterface.WHITE_BALANCE_MANUAL.toInt()) add("手动白平衡")
        }.joinToString(" · ").takeIf { it.isNotEmpty() }

        val latLong = exif.latLong
        val lat = latLong?.getOrNull(0)
        val lng = latLong?.getOrNull(1)
        val alt = exif.getAltitude(Double.NaN).takeIf { !it.isNaN() }
        val address = if (lat != null && lng != null && !(lat == 0.0 && lng == 0.0)) {
            reverseGeocodeChina(context, lat, lng)
        } else {
            null
        }

        MediaDetailedInfo(
            fileName = fileName,
            companionVideoName = companionVideoName,
            bucketName = bucketName,
            objectKey = objectKey,
            mediaTypeLabel = typeLabel,
            primarySizeBytes = primarySizeBytes,
            companionSizeBytes = companionSizeBytes,
            dateTimeText = formattedDate,
            deviceModel = deviceText,
            lensModel = lens,
            dimensionsText = dimensionsText,
            focalLengthText = focalText,
            apertureText = apertureText,
            shutterSpeedText = shutterText,
            isoText = isoText,
            flashAndWhiteBalance = extraCameraInfo,
            latitude = lat,
            longitude = lng,
            altitudeMeters = alt,
            locationAddress = address,
        )
    }

    private fun inspectVideoMetadata(
        context: Context,
        fileName: String,
        bucketName: String,
        objectKey: String,
        typeLabel: String,
        primarySizeBytes: Long,
        defaultDate: String,
        presignedOriginalUrl: String?,
    ): MediaDetailedInfo {
        if (presignedOriginalUrl.isNullOrBlank()) {
            return MediaDetailedInfo(
                fileName = fileName,
                bucketName = bucketName,
                objectKey = objectKey,
                mediaTypeLabel = typeLabel,
                primarySizeBytes = primarySizeBytes,
                dateTimeText = defaultDate,
            )
        }

        val retriever = MediaMetadataRetriever()
        return try {
            // The platform URL retriever hides network reads. Serve its seeks from measured ranges.
            retriever.setDataSource(object : MediaDataSource() {
                private var start = -1L
                private var chunk = byteArrayOf()

                override fun getSize() = primarySizeBytes.takeIf { it > 0 } ?: -1L
                override fun close() = Unit

                @Synchronized
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (size == 0) return 0
                    if (primarySizeBytes > 0 && position >= primarySizeBytes) return -1
                    if (position !in start until start + chunk.size) {
                        chunk = fetchRangeBytes(context, presignedOriginalUrl, position, 128 * 1024)
                        start = position
                    }
                    val from = (position - start).toInt()
                    val length = minOf(size, chunk.size - from)
                    if (length <= 0) return -1
                    chunk.copyInto(buffer, offset, from, from + length)
                    return length
                }
            })
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val locStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
            val coords = parseIso6709Location(locStr)
            val address = if (coords != null) {
                reverseGeocodeChina(context, coords.first, coords.second)
            } else {
                null
            }

            MediaDetailedInfo(
                fileName = fileName,
                bucketName = bucketName,
                objectKey = objectKey,
                mediaTypeLabel = typeLabel,
                primarySizeBytes = primarySizeBytes,
                dateTimeText = defaultDate,
                dimensionsText = if (w > 0 && h > 0) "$w × $h" else null,
                videoDurationText = if (durMs > 0L) FormatUtils.formatDuration(durMs) else null,
                latitude = coords?.first,
                longitude = coords?.second,
                locationAddress = address,
            )
        } catch (_: Exception) {
            MediaDetailedInfo(
                fileName = fileName,
                bucketName = bucketName,
                objectKey = objectKey,
                mediaTypeLabel = typeLabel,
                primarySizeBytes = primarySizeBytes,
                dateTimeText = defaultDate,
            )
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun fetchRangeBytes(context: Context, url: String, start: Long, size: Int): ByteArray {
        val client = (context.applicationContext as OssCloudAlbumApp).container.traffic.mediaClient
        val request = Request.Builder().url(url).header("Range", "bytes=$start-${start + size - 1}").build()
        return client.newCall(request).execute().use { response ->
            if (response.code == 416) return@use byteArrayOf()
            if (response.code != 206 && !(response.code == 200 && start == 0L)) {
                throw IOException("Range request failed")
            }
            val input = response.body?.byteStream() ?: throw IOException("Missing response")
            val buffer = ByteArray(size)
            var offset = 0
            while (offset < size) {
                val read = input.read(buffer, offset, size - offset)
                if (read <= 0) break
                offset += read
            }
            buffer.copyOf(offset)
        }
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocodeChina(context: Context, lat: Double, lng: Double): String? {
        return try {
            if (!Geocoder.isPresent()) return null
            val geocoder = Geocoder(context, Locale.CHINA)
            val list = geocoder.getFromLocation(lat, lng, 1)
            val addr = list?.firstOrNull() ?: return null
            val fullLine = addr.getAddressLine(0)?.trim()
            if (!fullLine.isNullOrBlank()) {
                fullLine
            } else {
                buildList {
                    addr.adminArea?.let { add(it) }
                    addr.locality?.takeIf { it != addr.adminArea }?.let { add(it) }
                    addr.subLocality?.let { add(it) }
                    addr.thoroughfare?.let { add(it) }
                    addr.featureName?.takeIf { it != addr.thoroughfare }?.let { add(it) }
                }.joinToString("")
                    .takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildDeviceName(make: String?, model: String?): String? {
        if (make.isNullOrBlank() && model.isNullOrBlank()) return null
        if (make.isNullOrBlank()) return model
        if (model.isNullOrBlank()) return make
        return if (model.startsWith(make, ignoreCase = true)) {
            model
        } else {
            "$make $model"
        }
    }

    private fun formatExposureTime(seconds: Double): String? {
        if (seconds <= 0.0) return null
        return if (seconds >= 0.5) {
            String.format(Locale.US, "%.1fs", seconds).removeSuffix(".0s") +
                if (String.format(Locale.US, "%.1f", seconds).endsWith(".0")) "s" else ""
        } else {
            val denom = (1.0 / seconds).roundToInt().coerceAtLeast(1)
            "1/${denom}s"
        }
    }

    private fun formatExifDateString(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        // EXIF standard: "2026:12:18 11:38:14"
        val trimmed = raw.trim()
        return if (trimmed.length >= 19 && trimmed[4] == ':' && trimmed[7] == ':') {
            trimmed.substring(0, 10).replace(':', '-') + trimmed.substring(10)
        } else {
            trimmed
        }
    }

    // Parses ISO-6709 string like "+30.2741+120.1551/" from MP4 video metadata
    private val ISO6709_REGEX = Regex("""([+-]\d+\.\d+)([+-]\d+\.\d+)""")
    private fun parseIso6709Location(raw: String?): Pair<Double, Double>? {
        if (raw.isNullOrBlank()) return null
        val m = ISO6709_REGEX.find(raw) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lng = m.groupValues[2].toDoubleOrNull() ?: return null
        return lat to lng
    }
}
