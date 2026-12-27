package com.rea.agent.attachments

import com.rea.agent.model.AttachmentKind
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.LowRamPreference
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentProcessorTest {

    @Test
    fun fourGbBudgetEnforcesTighterAttachmentLimitsThanStandard() {
        val budget4Gb = DeviceMemoryProfileResolver.resolve(4_000_000_000L, false, LowRamPreference.AUTO)
        val budget8Gb = DeviceMemoryProfileResolver.resolve(8_000_000_000L, false, LowRamPreference.AUTO)

        val att4Gb = AttachmentBudget.fromMemoryBudget(budget4Gb)
        val att8Gb = AttachmentBudget.fromMemoryBudget(budget8Gb)

        assertEquals(2, att4Gb.maxAttachmentsPerMessage)
        assertEquals(896, att4Gb.maxImageEdgePx)
        assertEquals(3, att8Gb.maxAttachmentsPerMessage)
        assertEquals(1280, att8Gb.maxImageEdgePx)
        assertTrue(att4Gb.maxTextChars < att8Gb.maxTextChars)
        assertTrue(att4Gb.maxPdfBytes < att8Gb.maxPdfBytes)
    }

    @Test
    fun imageSampleCalculatorDownsamplesLargeCameraImagesSafely() {
        val sample = ImageSampleCalculator.calculateInSampleSize(
            srcWidth = 4032,
            srcHeight = 3024,
            targetMaxEdge = 896,
        )
        assertEquals(4, sample)

        val (scaledW, scaledH) = ImageSampleCalculator.calculateScaledDimensions(
            srcWidth = 2016,
            srcHeight = 1512,
            maxEdge = 896,
        )
        assertEquals(896, scaledW)
        assertEquals(672, scaledH)
    }

    @Test
    fun classifierDetectsImagesPdfsCodeDocumentsAndRejectsBinaries() {
        assertEquals(AttachmentKind.IMAGE, AttachmentClassifier.classify("image/png", "shot.png"))
        assertEquals(AttachmentKind.IMAGE, AttachmentClassifier.classify(null, "photo.WEBP"))
        assertEquals(AttachmentKind.PDF, AttachmentClassifier.classify("application/pdf", "paper.pdf"))
        assertEquals(AttachmentKind.TEXT_DOCUMENT, AttachmentClassifier.classify("application/json", "config.json"))
        assertEquals(AttachmentKind.TEXT_DOCUMENT, AttachmentClassifier.classify(null, "MainActivity.kt"))
        assertNull(AttachmentClassifier.classify("application/octet-stream", "archive.zip"))
    }

    @Test
    fun textExtractorBoundsUtf8LengthAndRejectsBinaryPayloads() {
        val bigText = "line-of-code-content ".repeat(40)
        val stream = ByteArrayInputStream(bigText.toByteArray(StandardCharsets.UTF_8))
        val result = AttachmentTextExtractor.extractBoundedUtf8(stream, maxBytes = 400, maxChars = 150)
            as TextExtractionOutcome.Success

        assertTrue(result.wasTruncated)
        assertTrue(result.text.contains("[Truncated for mobile memory limit]"))
        assertTrue(result.text.length <= 210)

        val binaryStream = ByteArrayInputStream(byteArrayOf(0x45, 0x4C, 0x46, 0x00, 0x02))
        val binaryResult = AttachmentTextExtractor.extractBoundedUtf8(binaryStream, maxBytes = 500, maxChars = 200)
        assertTrue(binaryResult is TextExtractionOutcome.Failure)

        val emptyResult = AttachmentTextExtractor.extractBoundedUtf8(ByteArrayInputStream(ByteArray(0)), 500, 200)
        assertTrue(emptyResult is TextExtractionOutcome.Failure)

        val smallBytes = ByteArray(100) { 0x25 }
        val smallRead = AttachmentBytesReader.readBounded(ByteArrayInputStream(smallBytes), maxBytes = 100)
        assertTrue(smallRead is BoundedReadResult.Bytes && smallRead.data.size == 100)

        val overBytes = ByteArray(101) { 0x25 }
        val overRead = AttachmentBytesReader.readBounded(ByteArrayInputStream(overBytes), maxBytes = 100)
        assertTrue(overRead is BoundedReadResult.TooLarge)
    }
}
