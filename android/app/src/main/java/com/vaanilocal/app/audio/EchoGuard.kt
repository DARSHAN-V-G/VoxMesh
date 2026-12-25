package com.vaanilocal.app.audio

/**
 * Speakerphone echo suppression guard:
 * - On headset/earpiece: full-duplex always ON (base threshold 0.50f).
 * - On speakerphone during TTS playback: raises VAD threshold to 0.80f unless
 *   human barge-in exceeds the TTS output envelope.
 */
class EchoGuard(
    private val baseThreshold: Float = 0.50f,
    private val speakerTtsThreshold: Float = 0.80f,
    private val bargeInMargin: Float = 1.6f
) {
    @Volatile var isSpeakerphone: Boolean = false
    @Volatile private var ttsPlaying: Boolean = false
    @Volatile var activeTtsRms: Float = 0.0f

    fun setTtsPlaying(playing: Boolean, ttsRms: Float = 0.05f) {
        ttsPlaying = playing
        activeTtsRms = if (playing) ttsRms else 0.0f
    }

    fun effectiveVadThreshold(micRms: Float): Float {
        if (!isSpeakerphone || !ttsPlaying) return baseThreshold
        // Allow loud human barge-in to break through
        if (micRms > activeTtsRms * bargeInMargin && micRms > 0.08f) {
            return baseThreshold
        }
        return speakerTtsThreshold
    }
}
