package com.rea.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceHelpersTest {

    @Test
    fun sanitizerRemovesCodeBlocksUrlsAndMarkdownSyntax() {
        val raw = """
            # StreamTube Guide
            - **Adaptive HLS** adapts bitrate automatically [S1].
            - Read [Android Docs](https://developer.android.com/media) or https://example.com/extra.

            ```kotlin
            println("skip code")
            ```
            Use `Media3` cleanly.
        """.trimIndent()

        val cleaned = SpeechTextSanitizer.sanitizeForSpeech(raw)
        assertFalse(cleaned.contains("#"))
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("`"))
        assertFalse(cleaned.contains("https://"))
        assertFalse(cleaned.contains("[S1]"))
        assertFalse(cleaned.contains("println"))
        assertTrue(cleaned.contains("Adaptive HLS adapts bitrate automatically"))
        assertTrue(cleaned.contains("Read Android Docs"))
        assertTrue(cleaned.contains("Code example omitted."))
        assertTrue(cleaned.contains("Use Media3 cleanly."))
    }

    @Test
    fun chunkForTtsSplitsLongProseWithinBounds() {
        val sentence = "Kotlin coroutines cancel cooperatively across network boundaries. "
        val longText = sentence.repeat(12)
        val chunks = SpeechTextSanitizer.chunkForTts(longText, maxChunkChars = 220)

        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 220 })
        val rejoined = chunks.joinToString(" ")
        assertEquals(longText.trim(), rejoined)
    }

    @Test
    fun transcriptMergerAndErrorMapperFormatProperly() {
        assertEquals("Hello world", SpeechTranscriptMerger.mergeTranscript("", "  Hello world  "))
        assertEquals("Summarize this video", SpeechTranscriptMerger.mergeTranscript("Summarize", "this video"))
        assertEquals("Keep draft", SpeechTranscriptMerger.mergeTranscript("Keep draft", "   "))

        assertTrue(SpeechTranscriptMerger.friendlyErrorMessage(9).contains("permission"))
        assertTrue(SpeechTranscriptMerger.friendlyErrorMessage(6).contains("No speech"))
        assertTrue(SpeechTranscriptMerger.friendlyErrorMessage(2).contains("network"))
    }
}
