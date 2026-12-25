package com.vaanilocal.app.ai

import java.io.File

/**
 * JNI wrapper for CTranslate2 INT8 + SentencePiece OPUS-MT translation.
 * Runs on dedicated nmtExecutor (intraThreads = 2, beam = 1).
 */
class CTranslateNmtEngine {

    companion object {
        init {
            System.loadLibrary("vaani_nmt")
        }
    }

    private var nativeHandle: Long = 0L

    fun init(modelDir: File, intraThreads: Int = 2): Boolean {
        release()
        nativeHandle = nativeInit(modelDir.absolutePath, intraThreads)
        return nativeHandle != 0L
    }

    fun translate(text: String, beamSize: Int = 1): String {
        if (nativeHandle == 0L || text.isBlank()) return ""
        return nativeTranslate(nativeHandle, text, beamSize).trim()
    }

    fun release() {
        if (nativeHandle != 0L) {
            nativeRelease(nativeHandle)
            nativeHandle = 0L
        }
    }

    private external fun nativeInit(modelDir: String, intraThreads: Int): Long
    private external fun nativeTranslate(handle: Long, text: String, beamSize: Int): String
    private external fun nativeRelease(handle: Long)
}
