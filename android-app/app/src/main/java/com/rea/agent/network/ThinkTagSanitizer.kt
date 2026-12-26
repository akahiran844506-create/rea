package com.rea.agent.network

data class SanitizedDelta(
    val visibleText: String,
    val sawThinkingActivity: Boolean,
)

class ThinkTagSanitizer {
    private val pending = StringBuilder()
    private var insideThinkBlock = false

    fun append(chunk: String): SanitizedDelta {
        if (chunk.isEmpty()) return SanitizedDelta("", false)
        pending.append(chunk)
        val output = StringBuilder()
        var sawThinking = false

        while (pending.isNotEmpty()) {
            val current = pending.toString()
            if (insideThinkBlock) {
                sawThinking = true
                val closeIndex = current.indexOf(CLOSE_TAG, ignoreCase = true)
                if (closeIndex >= 0) {
                    pending.delete(0, closeIndex + CLOSE_TAG.length)
                    insideThinkBlock = false
                } else {
                    val keepTail = longestSuffixMatchingPrefix(current, CLOSE_TAG)
                    pending.clear()
                    if (keepTail > 0) {
                        pending.append(current.substring(current.length - keepTail))
                    }
                    break
                }
            } else {
                val openIndex = current.indexOf(OPEN_TAG, ignoreCase = true)
                if (openIndex >= 0) {
                    if (openIndex > 0) {
                        output.append(current, 0, openIndex)
                    }
                    pending.delete(0, openIndex + OPEN_TAG.length)
                    insideThinkBlock = true
                    sawThinking = true
                } else {
                    val keepTail = longestSuffixMatchingPrefix(current, OPEN_TAG)
                    val safeEnd = current.length - keepTail
                    if (safeEnd > 0) {
                        output.append(current, 0, safeEnd)
                        pending.delete(0, safeEnd)
                    }
                    break
                }
            }
        }

        return SanitizedDelta(
            visibleText = output.toString(),
            sawThinkingActivity = sawThinking,
        )
    }

    fun flushRemaining(): SanitizedDelta {
        val text = if (insideThinkBlock) "" else pending.toString()
        val sawThinking = insideThinkBlock
        pending.clear()
        insideThinkBlock = false
        return SanitizedDelta(visibleText = text, sawThinkingActivity = sawThinking)
    }

    private fun longestSuffixMatchingPrefix(text: String, tag: String): Int {
        val maxCandidate = minOf(text.length, tag.length - 1)
        for (len in maxCandidate downTo 1) {
            if (text.regionMatches(text.length - len, tag, 0, len, ignoreCase = true)) {
                return len
            }
        }
        return 0
    }

    companion object {
        private const val OPEN_TAG = "<think>"
        private const val CLOSE_TAG = "</think>"

        fun stripPrivateBlocks(rawText: String): String {
            val sanitizer = ThinkTagSanitizer()
            val first = sanitizer.append(rawText).visibleText
            val tail = sanitizer.flushRemaining().visibleText
            return first + tail
        }
    }
}
