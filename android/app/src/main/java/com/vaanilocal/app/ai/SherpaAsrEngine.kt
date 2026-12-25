package com.vaanilocal.app.ai

import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.vaanilocal.app.models_mgr.ModelManifest
import java.io.File

/**
 * Wraps sherpa-onnx Silero VAD + streaming Zipformer Transducer ASR.
 * For Hindi, manifest.asr.joinerPath MUST point to joiner-hi.int8.onnx.
 */
class SherpaAsrEngine {

    private var vad: Vad? = null
    private var recognizer: OnlineRecognizer? = null
    private var stream: OnlineStream? = null

    fun init(modelDir: File, manifest: ModelManifest, numThreads: Int = 2) {
        release()

        val vadConfig = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = File(modelDir, manifest.vad.modelPath).absolutePath,
                threshold = 0.5f,
                minSilenceDuration = 0.25f,
                minSpeechDuration = 0.25f,
                windowSize = 512
            ),
            sampleRate = 16000,
            numThreads = 1,
            provider = "cpu"
        )
        vad = Vad(assetManager = null, config = vadConfig)

        val transducerConfig = OnlineTransducerModelConfig(
            encoder = File(modelDir, manifest.asr.encoderPath).absolutePath,
            decoder = File(modelDir, manifest.asr.decoderPath).absolutePath,
            joiner = File(modelDir, manifest.asr.joinerPath).absolutePath
        )
        val recognizerConfig = OnlineRecognizerConfig(
            modelConfig = OnlineModelConfig(
                transducer = transducerConfig,
                tokens = File(modelDir, manifest.asr.tokensPath).absolutePath,
                numThreads = numThreads,
                provider = "cpu"
            ),
            enableEndpoint = true
        )
        recognizer = OnlineRecognizer(assetManager = null, config = recognizerConfig)
        stream = recognizer?.createStream()
    }

    /**
     * Feeds 512 float samples (32 ms at 16 kHz) through Silero VAD and streaming Zipformer.
     * Returns current partial transcript and whether Silero VAD detects speech.
     */
    fun processChunk(samples: FloatArray, vadThreshold: Float): Pair<String, Boolean> {
        val v = vad ?: return "" to false
        val rec = recognizer ?: return "" to false
        val st = stream ?: return "" to false

        v.acceptWaveform(samples)
        val isSpeech = v.isSpeechDetected()

        st.acceptWaveform(samples, 16000)
        while (rec.isReady(st)) {
            rec.decode(st)
        }
        val text = rec.getResult(st).text.trim()
        return text to isSpeech
    }

    fun resetUtterance() {
        val rec = recognizer ?: return
        val st = stream ?: return
        rec.reset(st)
    }

    fun release() {
        stream?.release()
        stream = null
        recognizer?.release()
        recognizer = null
        vad?.release()
        vad = null
    }
}
