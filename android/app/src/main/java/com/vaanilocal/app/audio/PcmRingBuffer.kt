package com.vaanilocal.app.audio

/**
 * Single-producer / single-consumer lock-free ring buffer for 16 kHz float PCM samples.
 */
class PcmRingBuffer(capacitySamples: Int = 16000 * 4) {
    private val buffer = FloatArray(capacitySamples)
    private val capacity = capacitySamples
    @Volatile private var writeIdx = 0
    @Volatile private var readIdx = 0

    fun write(src: FloatArray, count: Int = src.size): Int {
        var written = 0
        var w = writeIdx
        val r = readIdx
        while (written < count) {
            val nextW = (w + 1) % capacity
            if (nextW == r) break // buffer full
            buffer[w] = src[written]
            w = nextW
            written++
        }
        writeIdx = w
        return written
    }

    fun read(dst: FloatArray, count: Int = dst.size): Int {
        var read = 0
        var r = readIdx
        val w = writeIdx
        while (read < count && r != w) {
            dst[read] = buffer[r]
            r = (r + 1) % capacity
            read++
        }
        readIdx = r
        return read
    }

    fun available(): Int {
        val w = writeIdx
        val r = readIdx
        return if (w >= r) w - r else capacity - r + w
    }
}
