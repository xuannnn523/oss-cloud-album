package com.xuan.osscloudalbum.util

/**
 * Builds deterministic cache keys for Coil (thumbnails / previews / originals) and
 * Media3 SimpleCache (videos / paired Live Photos).
 *
 * Incorporating the cleaned OSS ETag ensures:
 * 1. Unchanged objects hit cache permanently even after 1-hour presigned URLs rotate.
 * 2. Overwritten objects with a new ETag never serve stale data.
 * 3. Empty/missing ETags degrade gracefully without broken keys.
 */
object CacheKeyUtils {

    fun sanitizeETag(rawETag: String?): String {
        if (rawETag.isNullOrBlank()) return ""
        val trimmed = rawETag.trim()
            .removePrefix("W/")
            .removePrefix("w/")
            .trim()
            .trim('"')
            .trim()
        return trimmed.replace(Regex("""[^0-9A-Za-z._-]"""), "")
    }

    fun coilCacheKey(
        prefix: String,
        bucketName: String,
        objectKey: String,
        eTag: String?,
    ): String {
        val cleanTag = sanitizeETag(eTag)
        return if (cleanTag.isNotEmpty()) {
            "${prefix}_${bucketName}_${objectKey}_${cleanTag}"
        } else {
            "${prefix}_${bucketName}_${objectKey}"
        }
    }

    fun videoCacheKey(
        bucketName: String,
        objectKey: String,
        eTag: String?,
    ): String {
        val cleanTag = sanitizeETag(eTag)
        return if (cleanTag.isNotEmpty()) {
            "vid_${bucketName}_${objectKey}_${cleanTag}"
        } else {
            "vid_${bucketName}_${objectKey}"
        }
    }

    fun motionProbeCacheKey(
        bucketName: String,
        objectKey: String,
        eTag: String?,
    ): String {
        val cleanTag = sanitizeETag(eTag)
        return if (cleanTag.isNotEmpty()) {
            "mp_${bucketName}_${objectKey}_${cleanTag}"
        } else {
            "mp_${bucketName}_${objectKey}"
        }
    }
}
