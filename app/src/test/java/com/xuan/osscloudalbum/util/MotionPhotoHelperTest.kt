package com.xuan.osscloudalbum.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

class MotionPhotoHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun probeHeaderBytesDetectsMicroVideoOffset() {
        val xmp = """
            <x:xmpmeta><rdf:RDF><rdf:Description GCamera:MicroVideo="1" GCamera:MicroVideoOffset="123456" /></rdf:RDF></x:xmpmeta>
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)

        val res = MotionPhotoHelper.probeHeaderBytes(xmp)
        assertTrue(res.isMotionPhoto)
        assertEquals(123456L, res.tailVideoLength)
    }

    @Test
    fun probeHeaderBytesDetectsMotionPhotoItemLengthBothAttributeOrders() {
        val forward = """
            <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="654321" />
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)
        val resForward = MotionPhotoHelper.probeHeaderBytes(forward)
        assertTrue(resForward.isMotionPhoto)
        assertEquals(654321L, resForward.tailVideoLength)

        val reversed = """
            <Container:Item Item:Length="777888" Item:Mime="video/mp4" Item:Semantic="MotionPhoto" />
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)
        val resReversed = MotionPhotoHelper.probeHeaderBytes(reversed)
        assertTrue(resReversed.isMotionPhoto)
        assertEquals(777888L, resReversed.tailVideoLength)
    }

    @Test
    fun probeHeaderBytesDetectsMarkerWithoutExplicitOffset() {
        val markerOnly = """
            <x:xmpmeta><rdf:RDF><rdf:Description GCamera:MotionPhoto="1" /></rdf:RDF></x:xmpmeta>
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)

        val res = MotionPhotoHelper.probeHeaderBytes(markerOnly)
        assertTrue(res.isMotionPhoto)
        assertNull(res.tailVideoLength)
    }

    @Test
    fun probeHeaderBytesReturnsFalseForRegularJpegHeader() {
        val regular = "JFIF\u0000\u0001\u0001Exif\u0000\u0000normal photo bytes".toByteArray(StandardCharsets.ISO_8859_1)
        val res = MotionPhotoHelper.probeHeaderBytes(regular)
        assertFalse(res.isMotionPhoto)
        assertNull(res.tailVideoLength)
    }

    @Test
    fun calculateTailByteRangeValidatesBounds() {
        val range = MotionPhotoHelper.calculateTailByteRange(
            totalSizeBytes = 5_000_000L,
            tailVideoLength = 1_200_000L,
        )
        assertEquals(3_800_000L..4_999_999L, range)

        // Too small total file
        assertNull(MotionPhotoHelper.calculateTailByteRange(32_000L, 10_000L))
        // Tail length >= total size
        assertNull(MotionPhotoHelper.calculateTailByteRange(500_000L, 500_000L))
        // Tail length too tiny
        assertNull(MotionPhotoHelper.calculateTailByteRange(500_000L, 1024L))
    }

    @Test
    fun hasMp4FtypPrefixValidatesIsoBmffHeader() {
        val validFtyp = byteArrayOf(
            0x00, 0x00, 0x00, 0x18, // box size = 24
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte(),
        )
        assertTrue(MotionPhotoHelper.hasMp4FtypPrefix(validFtyp))

        val invalidMagic = "not_an_mp4_header".toByteArray(StandardCharsets.US_ASCII)
        assertFalse(MotionPhotoHelper.hasMp4FtypPrefix(invalidMagic))

        val badBoxSize = byteArrayOf(
            0x00, 0x00, 0x00, 0x04, // box size = 4 (too small)
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
        )
        assertFalse(MotionPhotoHelper.hasMp4FtypPrefix(badBoxSize))
    }

    @Test
    fun findEmbeddedMp4StartOffsetLocatesTailViaXmp() {
        val syntheticFile: File = tempFolder.newFile("motion_test.jpg")
        val mp4TailLen = 8192
        val xmpPrefix = """<x:xmpmeta GCamera:MicroVideo="1" MicroVideoOffset="$mp4TailLen"/>"""
            .toByteArray(StandardCharsets.ISO_8859_1)
        val jpegPadding = ByteArray(70_000) { 0x41 }
        val mp4Tail = ByteArray(mp4TailLen) { 0x00 }
        // Write valid `ftypmp42` box at start of tail
        mp4Tail[3] = 0x18
        mp4Tail[4] = 'f'.code.toByte()
        mp4Tail[5] = 't'.code.toByte()
        mp4Tail[6] = 'y'.code.toByte()
        mp4Tail[7] = 'p'.code.toByte()
        mp4Tail[8] = 'm'.code.toByte()
        mp4Tail[9] = 'p'.code.toByte()
        mp4Tail[10] = '4'.code.toByte()
        mp4Tail[11] = '2'.code.toByte()

        FileOutputStream(syntheticFile).use { fos ->
            fos.write(xmpPrefix)
            fos.write(jpegPadding)
            fos.write(mp4Tail)
        }

        val expectedStart = (xmpPrefix.size + jpegPadding.size).toLong()
        val foundStart = MotionPhotoHelper.findEmbeddedMp4StartOffset(syntheticFile)
        assertNotNull(foundStart)
        assertEquals(expectedStart, foundStart)
    }

    @Test
    fun isCandidateFileNameFiltersSupportedExtensions() {
        assertTrue(MotionPhotoHelper.isCandidateFileName("IMG_001.JPG"))
        assertTrue(MotionPhotoHelper.isCandidateFileName("IMG_001.jpeg"))
        assertTrue(MotionPhotoHelper.isCandidateFileName("IMG_001.heic"))
        assertTrue(MotionPhotoHelper.isCandidateFileName("IMG_001.HEIF"))
        assertFalse(MotionPhotoHelper.isCandidateFileName("VID_001.mp4"))
        assertFalse(MotionPhotoHelper.isCandidateFileName("RAW_001.dng"))
        assertFalse(MotionPhotoHelper.isCandidateFileName("ANIM_001.gif"))
    }
}
