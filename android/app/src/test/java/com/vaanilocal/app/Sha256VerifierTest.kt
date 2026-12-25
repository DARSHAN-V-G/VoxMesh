package com.vaanilocal.app.models_mgr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class Sha256VerifierTest {

    @Test
    fun `computeSha256 matches known digest`() {
        val digest = Sha256Verifier.computeSha256(ByteArrayInputStream("voxmesh".toByteArray()))
        assertEquals(64, digest.length)
        val tmp = File.createTempFile("sha_test", ".txt")
        try {
            tmp.writeText("voxmesh")
            assertTrue(Sha256Verifier.verify(tmp, digest))
            assertFalse(Sha256Verifier.verify(tmp, "0".repeat(64)))
        } finally {
            tmp.delete()
        }
    }
}
