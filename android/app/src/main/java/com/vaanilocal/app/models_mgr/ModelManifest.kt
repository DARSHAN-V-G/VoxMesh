package com.vaanilocal.app.models_mgr

import kotlinx.serialization.Serializable

/**
 * Handoff contract for voxmesh-<EN|HI>-<version>.zip packs from Members 2-5.
 */
@Serializable
data class ModelManifest(
    val modelId: String,
    val role: String,       // "EN" or "HI"
    val version: String,
    val license: String = "Apache-2.0 / CC-BY-4.0",
    val vad: VadSpec,
    val asr: AsrSpec,
    val nmt: NmtSpec,
    val tts: TtsSpec
)

@Serializable
data class VadSpec(
    val modelPath: String = "vad/silero_vad.onnx",
    val sha256: String? = null
)

@Serializable
data class AsrSpec(
    val encoderPath: String,
    val decoderPath: String,
    val joinerPath: String, // MUST be joiner-hi.int8.onnx for HI
    val tokensPath: String,
    val chunkMs: Int = 320,
    val sha256: String? = null
)

@Serializable
data class NmtSpec(
    val modelDir: String = "nmt",
    val srcLang: String,
    val tgtLang: String,
    val sha256: String? = null
)

@Serializable
data class TtsSpec(
    val modelPath: String,
    val tokensPath: String,
    val dataDir: String = "tts/espeak-ng-data",
    val sha256: String? = null
)
