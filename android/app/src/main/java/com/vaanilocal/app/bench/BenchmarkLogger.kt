package com.vaanilocal.app.bench

import android.content.Context
import android.os.Build
import android.os.Debug
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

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

/**
 * Writes per-utterance JSONL metrics to filesDir/benchmarks/ for Member 5's analyze_android_logs.py.
 */
class BenchmarkLogger(
    private val context: Context,
    private val thermalMonitor: ThermalMonitor
) {
    @Volatile var enabled: Boolean = false
    private val json = Json { encodeDefaults = true }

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
