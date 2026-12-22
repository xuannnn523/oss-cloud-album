package com.xuan.osscloudalbum.util

/**
 * Lightweight local MediaStore reference indexed by OSS objectKey for zero-traffic
 * local playback/rendering of already-synced or still-on-device media.
 */
data class LocalMediaRef(
    val uriString: String,
    val sizeBytes: Long,
    val isVideo: Boolean,
)

object LocalMediaReuseIndex {

    /**
     * Returns the local MediaStore URI string if and only if:
     * 1. [objectKey] has not been marked invalid (e.g., deleted on device or unreadable).
     * 2. A local entry exists for [objectKey].
     * 3. [expectedSizeBytes] matches the local file size (when both are positive).
     */
    fun resolveLocalUriIfMatched(
        objectKey: String,
        expectedSizeBytes: Long,
        localIndex: Map<String, LocalMediaRef>,
        invalidatedKeys: Set<String>,
    ): String? {
        if (objectKey.isBlank() || objectKey in invalidatedKeys) return null
        val ref = localIndex[objectKey] ?: return null
        if (ref.uriString.isBlank()) return null
        if (expectedSizeBytes > 0L && ref.sizeBytes > 0L && ref.sizeBytes != expectedSizeBytes) {
            return null
        }
        return ref.uriString
    }
}
