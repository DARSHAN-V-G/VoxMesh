package com.vaanilocal.app.bench

import android.content.Context
import android.os.Build
import android.os.Debug
import com.vaanilocal.app.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.Executors

@Serializable
data class OutboundMetricEvent(
    val direction: String = "outbound",
    val uttId: String,
    val role: String,
    val device: String = Build.MODEL,
    val speechStartMs: Long,
    val speechEndMs: Long,
    val asrFinalMs: Long,
    val nmtDoneMs: Long,
    val rssMb: Long,
    val thermalStatus: Int,
    val srcLenChars: Int,
    val tgtLenChars: Int
)

@Serializable
data class InboundMetricEvent(
    val direction: String = "inbound",
    val uttId: String,
    val role: String,
    val device: String = Build.MODEL,
    val speechEndMs: Long,
    val peerRecvMs: Long,
    val ttsStartMs: Long,
    val ttsDoneMs: Long,
    val rssMb: Long,
    val thermalStatus: Int
)

@Serializable
data class BackendTransmissionMetric(
    val utt_id: String,
    val call_session_id: String,
    val room_id: String,
    val model_version: String,
    val sender_user: String,
    val receiver_user: String,
    val direction: String,
    val src_text: String,
    val tgt_text: String,
    val asr_ms: Long,
    val nmt_ms: Long,
    val net_ms: Long,
    val tts_prep_ms: Long,
    val tts_ms: Long,
    val compute_ms: Long,
    val ttfa_ms: Long,
    val rss_mb: Long,
    val thermal_status: Int,
    val device_model: String = Build.MODEL
)

/**
 * Writes per-utterance JSONL metrics locally AND (when Benchmark Mode is ON)
 * uploads clock-skew-free transmission metrics to FastAPI/MongoDB.
 */
class BenchmarkLogger(
    private val context: Context,
    private val thermalMonitor: ThermalMonitor
) {
    @Volatile var enabled: Boolean = false
    private val json = Json { encodeDefaults = true }
    private val httpClient = OkHttpClient()
    private val uploadExecutor = Executors.newSingleThreadExecutor()

    private val logFile: File by lazy {
        val dir = File(context.filesDir, "benchmarks").apply { mkdirs() }
        File(dir, "call_${System.currentTimeMillis()}.jsonl")
    }

    fun logOutbound(
        uttId: String,
        role: String,
        speechStartMs: Long,
        speechEndMs: Long,
        asrFinalMs: Long,
        nmtDoneMs: Long,
        srcLenChars: Int,
        tgtLenChars: Int
    ) {
        if (!enabled) return
        val event = OutboundMetricEvent(
            uttId = uttId,
            role = role,
            speechStartMs = speechStartMs,
            speechEndMs = speechEndMs,
            asrFinalMs = asrFinalMs,
            nmtDoneMs = nmtDoneMs,
            rssMb = currentRssMb(),
            thermalStatus = thermalMonitor.currentStatus(),
            srcLenChars = srcLenChars,
            tgtLenChars = tgtLenChars
        )
        appendLine(json.encodeToString(event))
    }

    fun logInbound(
        uttId: String,
        role: String,
        speechEndMs: Long,
        peerRecvMs: Long,
        ttsStartMs: Long,
        ttsDoneMs: Long
    ) {
        if (!enabled) return
        val event = InboundMetricEvent(
            uttId = uttId,
            role = role,
            speechEndMs = speechEndMs,
            peerRecvMs = peerRecvMs,
            ttsStartMs = ttsStartMs,
            ttsDoneMs = ttsDoneMs,
            rssMb = currentRssMb(),
            thermalStatus = thermalMonitor.currentStatus()
        )
        appendLine(json.encodeToString(event))
    }

    fun uploadTransmissionMetric(metric: BackendTransmissionMetric) {
        if (!enabled) return
        val enriched = metric.copy(
            rss_mb = currentRssMb(),
            thermal_status = thermalMonitor.currentStatus()
        )
        val bodyStr = json.encodeToString(enriched)
        uploadExecutor.execute {
            runCatching {
                val url = "${BuildConfig.SIGNALING_BASE_URL.trimEnd('/')}/api/metrics"
                val req = Request.Builder()
                    .url(url)
                    .post(bodyStr.toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
    }

    @Synchronized
    private fun appendLine(line: String) {
        runCatching { logFile.appendText("$line\n") }
    }

    private fun currentRssMb(): Long {
        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        return memInfo.totalPss / 1024L
    }
}
