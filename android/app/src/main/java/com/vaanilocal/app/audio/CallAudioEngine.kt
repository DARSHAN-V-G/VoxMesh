package com.vaanilocal.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import kotlin.math.sqrt

/**
 * Full-duplex 16 kHz mic capture (VOICE_COMMUNICATION) + AudioTrack TTS playback
 * routed into Android's hardware AEC reference loop.
 */
class CallAudioEngine(
    context: Context,
    private val onChunk: (samples: FloatArray, rms: Float, nowMs: Long) -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val ringBuffer = PcmRingBuffer(16000 * 4)

    @Volatile private var running = false
    @Volatile var isMuted = false
    @Volatile var isPushToTalkMode = false
    @Volatile var isPttPressed = false

    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var audioTrack: AudioTrack? = null
    private var captureThread: Thread? = null
    private var drainThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        val minBuf = AudioRecord.getMinBufferSize(
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1024 * 4)

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        ).also { rec ->
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
            }
            rec.startRecording()
        }

        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val shortBuf = ShortArray(512)
            val floatBuf = FloatArray(512)
            while (running) {
                val read = audioRecord?.read(shortBuf, 0, 512) ?: break
                if (read > 0) {
                    val allowMic = !isMuted && (!isPushToTalkMode || isPttPressed)
                    for (i in 0 until read) {
                        floatBuf[i] = if (allowMic) shortBuf[i] / 32768f else 0f
                    }
                    ringBuffer.write(floatBuf, read)
                }
            }
        }, "audioCaptureThread").apply { start() }

        drainThread = Thread({
            val chunk = FloatArray(512)
            while (running) {
                if (ringBuffer.available() >= 512) {
                    ringBuffer.read(chunk, 512)
                    var sumSq = 0f
                    for (s in chunk) sumSq += s * s
                    val rms = sqrt(sumSq / chunk.size)
                    onChunk(chunk.copyOf(), rms, System.currentTimeMillis())
                } else {
                    Thread.sleep(10)
                }
            }
        }, "audioDrainThread").apply { start() }
    }

    fun setSpeakerphone(enabled: Boolean) {
        audioManager.isSpeakerphoneOn = enabled
    }

    fun playPcm(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty()) return
        val track = ensureAudioTrack(sampleRate)
        val pcm16 = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        track.write(pcm16, 0, pcm16.size)
    }

    private fun ensureAudioTrack(sampleRate: Int): AudioTrack {
        audioTrack?.let { if (it.sampleRate == sampleRate) return it else it.release() }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 5 * 2)

        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also {
                it.play()
                audioTrack = it
            }
    }

    fun stop() {
        running = false
        captureThread?.join(500)
        drainThread?.join(500)
        aec?.release(); aec = null
        ns?.release(); ns = null
        audioRecord?.stop()
        audioRecord?.release(); audioRecord = null
        audioTrack?.stop()
        audioTrack?.release(); audioTrack = null
        audioManager.mode = AudioManager.MODE_NORMAL
    }
}
