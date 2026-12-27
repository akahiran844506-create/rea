package com.rea.agent.voice

import java.util.Locale

object SpeechTextSanitizer {
    private val FENCED_CODE_REGEX = Regex("```[\\s\\S]*?```")
    private val UNCLOSED_CODE_REGEX = Regex("```[\\s\\S]*$")
    private val MARKDOWN_LINK_REGEX = Regex("\\[([^\\]]+)]\\((https?://[^)]+)\\)")
    private val URL_REGEX = Regex("https?://\\S+")
    private val HEADING_PREFIX_REGEX = Regex("(?m)^#{1,6}\\s+")
    private val BULLET_PREFIX_REGEX = Regex("(?m)^\\s*[-*]\\s+")
    private val CITATION_TAG_REGEX = Regex("\\[S\\d+]")
    private val MULTISPACE_REGEX = Regex("[ \\t]+")
    private val MULTINEWLINE_REGEX = Regex("\\n{2,}")

    fun sanitizeForSpeech(markdown: String): String {
        if (markdown.isBlank()) return ""
        var text = markdown
        text = FENCED_CODE_REGEX.replace(text, " Code example omitted. ")
        text = UNCLOSED_CODE_REGEX.replace(text, " Code example omitted. ")
        text = MARKDOWN_LINK_REGEX.replace(text) { it.groupValues[1] }
        text = URL_REGEX.replace(text, "")
        text = CITATION_TAG_REGEX.replace(text, "")
        text = HEADING_PREFIX_REGEX.replace(text, "")
        text = BULLET_PREFIX_REGEX.replace(text, "")
        text = text.replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .replace("*", "")
        text = MULTISPACE_REGEX.replace(text, " ")
        text = MULTINEWLINE_REGEX.replace(text, ". ")
        return text.trim()
    }

    fun chunkForTts(cleanText: String, maxChunkChars: Int = 3_500): List<String> {
        val trimmed = cleanText.trim()
        if (trimmed.isEmpty()) return emptyList()
        val limit = maxChunkChars.coerceAtLeast(120)
        if (trimmed.length <= limit) return listOf(trimmed)

        val chunks = mutableListOf<String>()
        var cursor = 0
        while (cursor < trimmed.length) {
            val remaining = trimmed.length - cursor
            if (remaining <= limit) {
                chunks.add(trimmed.substring(cursor).trim())
                break
            }
            val windowEnd = cursor + limit
            val splitIndex = findBestBreakIndex(trimmed, cursor, windowEnd)
            val piece = trimmed.substring(cursor, splitIndex).trim()
            if (piece.isNotEmpty()) {
                chunks.add(piece)
            }
            cursor = splitIndex
            while (cursor < trimmed.length && trimmed[cursor].isWhitespace()) {
                cursor += 1
            }
        }
        return chunks
    }

    private fun findBestBreakIndex(text: String, start: Int, end: Int): Int {
        val minPreferred = start + ((end - start) / 2)
        for (i in end downTo minPreferred) {
            val ch = text[i - 1]
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                return i
            }
        }
        for (i in end downTo minPreferred) {
            if (text[i - 1].isWhitespace()) {
                return i
            }
        }
        return end
    }
}

object SpeechTranscriptMerger {
    fun mergeTranscript(existingDraft: String, transcript: String): String {
        val spoken = transcript.trim()
        if (spoken.isEmpty()) return existingDraft
        val current = existingDraft.trimEnd()
        if (current.isEmpty()) return spoken
        return "$current $spoken"
    }

    fun friendlyErrorMessage(errorCode: Int): String =
        when (errorCode) {
            1, 2 -> "Speech service network error. Check connectivity or system voice pack."
            3 -> "Microphone audio error. Close other recording apps and retry."
            4 -> "Speech service unavailable right now."
            5 -> "Voice input cancelled."
            6 -> "No speech heard. Tap the mic and speak clearly."
            7 -> "Could not recognize speech. Please try again."
            8 -> "Speech recognizer is busy. Wait a moment and retry."
            9 -> "Microphone permission is required for voice input."
            12, 13 -> "Speech language model unavailable (${Locale.getDefault().displayLanguage})."
            else -> "Voice recognition failed (code $errorCode)."
        }
}
