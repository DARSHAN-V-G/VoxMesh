package com.vaanilocal.app.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class EchoGuardTest {

    @Test
    fun `raises threshold on speakerphone during TTS unless human barges in`() {
        val guard = EchoGuard(baseThreshold = 0.50f, speakerTtsThreshold = 0.80f, bargeInMargin = 1.6f)
        guard.isSpeakerphone = true
        guard.setTtsPlaying(true, ttsRms = 0.10f)

        // Normal echo level -> suppressed (0.80f)
        assertEquals(0.80f, guard.effectiveVadThreshold(micRms = 0.09f), 0.001f)

        // Loud human barge-in (> 0.16f) -> drops back to 0.50f
        assertEquals(0.50f, guard.effectiveVadThreshold(micRms = 0.25f), 0.001f)
    }
}
