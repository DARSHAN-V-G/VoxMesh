package com.vaanilocal.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClauseChunkerTest {

    @Test
    fun `commits final after silence threshold`() {
        val chunker = ClauseChunker(silenceCommitMs = 500L)
        val d1 = chunker.onFrame("hello world", isSpeech = true, nowMs = 1000L)
        assertFalse(d1.emitFinal)

        val d2 = chunker.onFrame("hello world", isSpeech = true, nowMs = 1400L)
        assertFalse(d2.emitFinal)

        // 500ms silence after 1400 -> 1900
        val d3 = chunker.onFrame("hello world", isSpeech = false, nowMs = 1900L)
        assertTrue(d3.emitFinal)
        assertEquals("hello world", d3.finalText)
    }

    @Test
    fun `commits early on clause boundary with 5+ words`() {
        val chunker = ClauseChunker(silenceCommitMs = 800L)
        chunker.onFrame("I went to the market,", isSpeech = true, nowMs = 1000L)
        chunker.onFrame("I went to the market,", isSpeech = true, nowMs = 1400L)

        // 250ms pause + punctuation + 5 words
        val d = chunker.onFrame("I went to the market,", isSpeech = false, nowMs = 1650L)
        assertTrue(d.emitFinal)
    }
}
