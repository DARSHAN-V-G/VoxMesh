package com.vaanilocal.app.audio

import java.util.UUID

/**
 * Adaptive clause chunker for SVO (EN) <-> SOV (HI) translation:
 * - Ignores bursts < 300 ms
 * - Commits final clause on:
 *   1. Silence >= silenceCommitMs (default 500 ms)
 *   2. Clause pause >= 250 ms AND boundary punctuation/conjunction AND >= 5 words
 *   3. Hard cap >= 8000 ms or >= 20 words
 */
class ClauseChunker(
    var silenceCommitMs: Long = 500L,
    private val minSpeechMs: Long = 300L,
    private val clausePauseMs: Long = 250L,
    private val hardMaxMs: Long = 8000L,
    private val hardMaxWords: Int = 20
) {
    data class Decision(
        val uttId: String,
        val emitPartial: Boolean,
        val emitFinal: Boolean,
        val finalText: String,
        val speechStartMs: Long,
        val speechEndMs: Long
    )

    private var uttId: String = UUID.randomUUID().toString()
    private var speechStartMs: Long = 0L
    private var lastSpeechMs: Long = 0L
    private var lastPartialEmitMs: Long = 0L
    private var inSpeech: Boolean = false

    private val clauseMarkers = setOf(
        "and", "but", "because", "so", "if",
        "तो", "और", "लेकिन", "क्योंकि"
    )

    fun onFrame(transcript: String, isSpeech: Boolean, nowMs: Long): Decision {
        if (isSpeech) {
            if (!inSpeech) {
                inSpeech = true
                speechStartMs = nowMs
                uttId = UUID.randomUUID().toString()
            }
            lastSpeechMs = nowMs
        }

        if (!inSpeech) {
            return Decision(uttId, emitPartial = false, emitFinal = false, "", 0L, 0L)
        }

        val speechDuration = (lastSpeechMs - speechStartMs).coerceAtLeast(0L)
        val silenceDuration = (nowMs - lastSpeechMs).coerceAtLeast(0L)
        val words = transcript.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

        val hitSilenceCommit = silenceDuration >= silenceCommitMs && speechDuration >= minSpeechMs
        val hitClauseBoundary = silenceDuration >= clausePauseMs &&
            words.size >= 5 &&
            hasClauseBoundary(transcript, words)
        val hitHardCap = (nowMs - speechStartMs) >= hardMaxMs || words.size >= hardMaxWords

        if ((hitSilenceCommit || hitClauseBoundary || hitHardCap) && transcript.isNotBlank()) {
            val committedUttId = uttId
            val start = speechStartMs
            val end = lastSpeechMs
            reset()
            return Decision(
                uttId = committedUttId,
                emitPartial = false,
                emitFinal = true,
                finalText = transcript.trim(),
                speechStartMs = start,
                speechEndMs = end
            )
        }

        val shouldEmitPartial = (nowMs - lastPartialEmitMs) >= 250L && transcript.isNotBlank()
        if (shouldEmitPartial) {
            lastPartialEmitMs = nowMs
        }
        return Decision(uttId, emitPartial = shouldEmitPartial, emitFinal = false, "", speechStartMs, lastSpeechMs)
    }

    private fun hasClauseBoundary(text: String, words: List<String>): Boolean {
        val trimmed = text.trim()
        if (trimmed.endsWith(".") || trimmed.endsWith(",") || trimmed.endsWith("?") || trimmed.endsWith("।")) {
            return true
        }
        val lastWord = words.lastOrNull()?.lowercase()?.trimEnd(',', '.', '?', '।') ?: return false
        return lastWord in clauseMarkers
    }

    fun reset() {
        inSpeech = false
        speechStartMs = 0L
        lastSpeechMs = 0L
        uttId = UUID.randomUUID().toString()
    }
}
