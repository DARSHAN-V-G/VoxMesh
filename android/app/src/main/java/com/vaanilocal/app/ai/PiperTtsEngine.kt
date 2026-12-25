package com.vaanilocal.app.ai

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.vaanilocal.app.models_mgr.ModelManifest
import java.io.File

/**
 * Wraps sherpa-onnx Piper VITS offline TTS (with espeak-ng-data/).
 */
class PiperTtsEngine {

    private var tts: OfflineTts? = null
    var sampleRate: Int = 22050
        private set

    fun init(modelDir: File, manifest: ModelManifest, numThreads: Int = 2) {
        release()
        val vitsConfig = OfflineTtsVitsModelConfig(
            model = File(modelDir, manifest.tts.modelPath).absolutePath,
            tokens = File(modelDir, manifest.tts.tokensPath).absolutePath,
            dataDir = File(modelDir, manifest.tts.dataDir).absolutePath
        )
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = vitsConfig,
                numThreads = numThreads,
                provider = "cpu"
            )
        )
        tts = OfflineTts(assetManager = null, config = config)
        sampleRate = tts?.sampleRate() ?: 22050
    }

    fun synthesize(text: String, speed: Float = 1.0f): FloatArray {
        val engine = tts ?: return FloatArray(0)
        if (text.isBlank()) return FloatArray(0)
        val audio = engine.generate(text = text, sid = 0, speed = speed)
        return audio.samples
    }

    fun release() {
        tts?.release()
        tts = null
    }
}
