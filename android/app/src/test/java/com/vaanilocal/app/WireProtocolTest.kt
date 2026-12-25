package com.vaanilocal.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WireProtocolTest {

    @Test
    fun `encode and decode Final preserves all fields`() {
        val msg = WireMsg.Final(
            msgId = "u-123",
            tsMs = 1000L,
            seq = 1,
            uttId = "utt-1",
            srcLang = "en",
            tgtLang = "hi",
            srcText = "Hello there",
            tgtText = "नमस्ते",
            speechEndTsMs = 900L,
            asrDoneMs = 950L,
            nmtDoneMs = 990L
        )
        val encoded = WireCodec.encode(msg)
        val decoded = WireCodec.decode(encoded) as WireMsg.Final
        assertEquals("u-123", decoded.msgId)
        assertEquals("नमस्ते", decoded.tgtText)
        assertEquals(990L, decoded.nmtDoneMs)
    }

    @Test
    fun `deduplicator rejects duplicate msgId and evicts oldest beyond capacity`() {
        val dedupe = MsgDeduplicator(capacity = 3)
        assertTrue(dedupe.markIfNew("id-1"))
        assertFalse(dedupe.markIfNew("id-1"))
        assertTrue(dedupe.markIfNew("id-2"))
        assertTrue(dedupe.markIfNew("id-3"))
        assertTrue(dedupe.markIfNew("id-4")) // evicts id-1
        assertTrue(dedupe.markIfNew("id-1")) // evicted, so treated as new again
    }
}
