package com.xuan.osscloudalbum.util

import com.xuan.osscloudalbum.data.oss.OssDirectClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CacheAndTrafficOptTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sanitizeETagAndBuildCacheKeysHandleQuotesAndEmptyETag() {
        assertEquals("ABC123DEF", CacheKeyUtils.sanitizeETag("\"ABC123DEF\""))
        assertEquals("abc-1", CacheKeyUtils.sanitizeETag("W/\"abc-1\""))
        assertEquals("", CacheKeyUtils.sanitizeETag("   "))
        assertEquals("", CacheKeyUtils.sanitizeETag(null))

        val keyWithTag = CacheKeyUtils.coilCacheKey("thumb", "my-bucket", "DCIM/a.jpg", "\"ETAG1\"")
        val keyWithNewTag = CacheKeyUtils.coilCacheKey("thumb", "my-bucket", "DCIM/a.jpg", "\"ETAG2\"")
        val keyWithoutTag = CacheKeyUtils.coilCacheKey("thumb", "my-bucket", "DCIM/a.jpg", "")

        assertEquals("thumb_my-bucket_DCIM/a.jpg_ETAG1", keyWithTag)
        assertNotEquals(keyWithTag, keyWithNewTag)
        assertEquals("thumb_my-bucket_DCIM/a.jpg", keyWithoutTag)
    }

    @Test
    fun videoCacheKeyIsStableAcrossPresignedUrlRotations() {
        val k1 = CacheKeyUtils.videoCacheKey("album", "DCIM/VID_01.mp4", "\"9F8E7D\"")
        val k2 = CacheKeyUtils.videoCacheKey("album", "DCIM/VID_01.mp4", "9F8E7D")
        val kNoTag = CacheKeyUtils.videoCacheKey("album", "DCIM/VID_01.mp4", "")

        assertEquals("vid_album_DCIM/VID_01.mp4_9F8E7D", k1)
        assertEquals(k1, k2)
        assertEquals("vid_album_DCIM/VID_01.mp4", kNoTag)
    }

    @Test
    fun ossProcessParametersUseWebpAndSafeFallbacks() {
        val underLimit = 8L * 1024L * 1024L
        val overLimit = 20L * 1024L * 1024L

        assertEquals(
            "image/resize,m_lfit,w_320,q_75/auto-orient,1/format,webp",
            OssDirectClient.resolveThumbnailProcess("DCIM/photo.jpg", isVideo = false, sizeBytes = underLimit),
        )
        assertEquals(
            "video/snapshot,t_1000,f_jpg,w_320,m_fast",
            OssDirectClient.resolveThumbnailProcess("DCIM/clip.mp4", isVideo = true, sizeBytes = overLimit),
        )
        assertEquals(
            "image/resize,m_lfit,l_2048,q_85/auto-orient,1/format,webp",
            OssDirectClient.resolvePreviewProcess("DCIM/photo.heic", isVideo = false, sizeBytes = underLimit),
        )

        // Safe fallbacks (>=19MB, gif, dng, video preview)
        assertNull(OssDirectClient.resolveThumbnailProcess("DCIM/huge.jpg", isVideo = false, sizeBytes = overLimit))
        assertNull(OssDirectClient.resolvePreviewProcess("DCIM/huge.jpg", isVideo = false, sizeBytes = overLimit))
        assertNull(OssDirectClient.resolveThumbnailProcess("DCIM/anim.gif", isVideo = false, sizeBytes = underLimit))
        assertNull(OssDirectClient.resolvePreviewProcess("DCIM/anim.gif", isVideo = false, sizeBytes = underLimit))
        assertNull(OssDirectClient.resolveThumbnailProcess("DCIM/raw.dng", isVideo = false, sizeBytes = underLimit))
        assertNull(OssDirectClient.resolvePreviewProcess("DCIM/raw.dng", isVideo = false, sizeBytes = underLimit))
        assertNull(OssDirectClient.resolvePreviewProcess("DCIM/clip.mp4", isVideo = true, sizeBytes = underLimit))
    }

    @Test
    fun localMediaReuseMatchesSizeAndFallsBackWhenInvalidated() {
        val index = mapOf(
            "DCIM/Camera/IMG_1.jpg" to LocalMediaRef(
                uriString = "content://media/external/images/media/101",
                sizeBytes = 4_200_000L,
                isVideo = false,
            ),
            "DCIM/Camera/VID_1.mp4" to LocalMediaRef(
                uriString = "content://media/external/video/media/202",
                sizeBytes = 15_000_000L,
                isVideo = true,
            ),
        )

        // Exact match -> reuse local URI
        assertEquals(
            "content://media/external/images/media/101",
            LocalMediaReuseIndex.resolveLocalUriIfMatched(
                objectKey = "DCIM/Camera/IMG_1.jpg",
                expectedSizeBytes = 4_200_000L,
                localIndex = index,
                invalidatedKeys = emptySet(),
            ),
        )

        // Size mismatch -> fallback to cloud (null)
        assertNull(
            LocalMediaReuseIndex.resolveLocalUriIfMatched(
                objectKey = "DCIM/Camera/IMG_1.jpg",
                expectedSizeBytes = 9_999_999L,
                localIndex = index,
                invalidatedKeys = emptySet(),
            ),
        )

        // Invalidated (deleted/unreadable on phone) -> fallback to cloud (null)
        assertNull(
            LocalMediaReuseIndex.resolveLocalUriIfMatched(
                objectKey = "DCIM/Camera/IMG_1.jpg",
                expectedSizeBytes = 4_200_000L,
                localIndex = index,
                invalidatedKeys = setOf("DCIM/Camera/IMG_1.jpg"),
            ),
        )

        // Unknown objectKey -> fallback to cloud (null)
        assertNull(
            LocalMediaReuseIndex.resolveLocalUriIfMatched(
                objectKey = "DCIM/Camera/NOT_LOCAL.jpg",
                expectedSizeBytes = 12345L,
                localIndex = index,
                invalidatedKeys = emptySet(),
            ),
        )
    }

    @Test
    fun evictDirectoryLruRemovesOldestFilesWhenOverCap() {
        val dir = tempFolder.newFolder("cloud_originals")
        val f1 = File(dir, "old.jpg").apply {
            writeBytes(ByteArray(400))
            setLastModified(1_000L)
        }
        val f2 = File(dir, "mid.jpg").apply {
            writeBytes(ByteArray(400))
            setLastModified(2_000L)
        }
        val f3 = File(dir, "new.jpg").apply {
            writeBytes(ByteArray(400))
            setLastModified(3_000L)
        }

        val freed = OssDirectClient.evictDirectoryLru(dir, maxBytes = 900L)
        assertTrue(freed >= 400L)
        assertTrue(!f1.exists())
        assertTrue(f3.exists())
        val remainingBytes = dir.listFiles()?.sumOf { it.length() } ?: 0L
        assertTrue(remainingBytes <= 900L)
        assertTrue(f2.exists() || remainingBytes <= 400L)
    }

    @Test
    fun parseOssImageInfoJsonExtractsCameraExifAndGps() {
        val json = """
            {
              "ImageWidth": {"value": "4096"},
              "ImageHeight": {"value": "3072"},
              "Make": {"value": "vivo"},
              "Model": {"value": "X200s"},
              "FocalLengthIn35mmFilm": {"value": "23"},
              "FNumber": {"value": "157/100"},
              "ExposureTime": {"value": "1/125"},
              "ISOSpeedRatings": {"value": "64"},
              "DateTimeOriginal": {"value": "2026:12:18 11:38:14"},
              "GPSLatitude": {"value": "30deg 15' 0\""},
              "GPSLatitudeRef": {"value": "North"},
              "GPSLongitude": {"value": "120deg 30' 0\""},
              "GPSLongitudeRef": {"value": "East"}
            }
        """.trimIndent()

        val info = MediaInspector.parseOssImageInfoJson(
            jsonText = json,
            fileName = "IMG_001.HEIC",
            companionVideoName = null,
            bucketName = "album",
            objectKey = "DCIM/IMG_001.HEIC",
            typeLabel = "照片 (HEIC)",
            primarySizeBytes = 4_500_000L,
            companionSizeBytes = 0L,
            defaultDate = "2026-12-18 00:00:00",
        )
        assertNotNull(info)
        assertEquals("vivo X200s", info!!.deviceModel)
        assertEquals("23mm", info.focalLengthText)
        assertEquals("f/1.57", info.apertureText)
        assertEquals("1/125s", info.shutterSpeedText)
        assertEquals("ISO 64", info.isoText)
        assertEquals("2026-12-18 11:38:14", info.dateTimeText)
        assertTrue(info.dimensionsText?.startsWith("4096 × 3072") == true)
        assertTrue(info.hasGps)
        assertEquals(30.25, info.latitude!!, 1e-4)
        assertEquals(120.5, info.longitude!!, 1e-4)
    }
}
