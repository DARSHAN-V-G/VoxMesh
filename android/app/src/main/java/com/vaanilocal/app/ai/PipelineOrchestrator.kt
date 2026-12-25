package com.vaanilocal.app.ai

import com.vaanilocal.app.audio.ClauseChunker
import com.vaanilocal.app.audio.EchoGuard
import com.vaanilocal.app.bench.BenchmarkLogger
import com.vaanilocal.app.bench.ThermalMonitor
import com.vaanilocal.app.model.Role
import com.vaanilocal.app.model.WireMsg
import com.vaanilocal.app.models_mgr.ModelManifest
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates dedicated sequential AI executors:
 * - vadAsrExecutor (2 threads inside sherpa-onnx)
 * - nmtExecutor (2 threads inside CTranslate2; drops partials when thermal >= MODERATE)
 * - ttsExecutor (2 threads inside sherpa-onnx)
 */
class PipelineOrchestrator(
    private val role: Role,
    private val thermalMonitor: ThermalMonitor,
    private val benchmarkLogger: BenchmarkLogger,
    private val onSendWireMsg: (WireMsg) -> Unit,
    private val onLocalCaption: (src: String, isFinal: Boolean) -> Unit,
    private val onRemoteCaption: (src: String, tgt: String, isFinal: Boolean) -> Unit,
    private val onPlayTtsPcm: (FloatArray, Int) -> Unit
) {
    private val vadAsrExecutor = Executors.newSingleThreadExecutor()
    private val nmtExecutor = Executors.newSingleThreadExecutor()
    private val ttsExecutor = Executors.newSingleThreadExecutor()

    private val asrEngine = SherpaAsrEngine()
    private val nmtEngine = CTranslateNmtEngine()
    private val ttsEngine = PiperTtsEngine()

    val echoGuard = EchoGuard()
    val clauseChunker = ClauseChunker()

    private val seqCounter = AtomicInteger(0)
    private var lastPartialNmtMs = 0L
    @Volatile private var isReady = false

    fun loadModels(modelDir: File, manifest: ModelManifest) {
        vadAsrExecutor.execute {
            asrEngine.init(modelDir, manifest, numThreads = 2)
        }
        nmtExecutor.execute {
            nmtEngine.init(File(modelDir, manifest.nmt.modelDir), intraThreads = 2)
        }
        ttsExecutor.execute {
            ttsEngine.init(modelDir, manifest, numThreads = 2)
            isReady = true
        }
    }

    fun onMicChunk(samples: FloatArray, micRms: Float, nowMs: Long) {
        if (!isReady) return
        vadAsrExecutor.execute {
            val threshold = echoGuard.effectiveVadThreshold(micRms)
            val (transcript, isSpeech) = asrEngine.processChunk(samples, threshold)
            val decision = clauseChunker.onFrame(
                transcript = transcript,
                isSpeech = isSpeech,
                nowMs = nowMs
            )

            if (decision.emitPartial && transcript.isNotBlank()) {
                onLocalCaption(transcript, false)
                maybeTranslatePartial(decision.uttId, transcript, nowMs)
            }

            if (decision.emitFinal && decision.finalText.isNotBlank()) {
                val asrDoneMs = System.currentTimeMillis()
                onLocalCaption(decision.finalText, true)
                asrEngine.resetUtterance()
                translateAndSendFinal(
                    uttId = decision.uttId,
                    srcText = decision.finalText,
                    speechStartMs = decision.speechStartMs,
                    speechEndMs = decision.speechEndMs,
                    asrDoneMs = asrDoneMs
                )
            }
        }
    }

    private fun maybeTranslatePartial(uttId: String, srcText: String, nowMs: Long) {
        if (thermalMonitor.isThrottled()) return
        if (nowMs - lastPartialNmtMs < 250L) return
        lastPartialNmtMs = nowMs

        nmtExecutor.execute {
            val tgtText = nmtEngine.translate(srcText, beamSize = 1)
            if (tgtText.isNotBlank()) {
                onSendWireMsg(
                    WireMsg.Partial(
                        seq = seqCounter.incrementAndGet(),
                        uttId = uttId,
                        srcText = srcText,
                        tgtText = tgtText
                    )
                )
            }
        }
    }

    private fun translateAndSendFinal(
        uttId: String,
        srcText: String,
        speechStartMs: Long,
        speechEndMs: Long,
        asrDoneMs: Long
    ) {
        nmtExecutor.execute {
            val tgtText = nmtEngine.translate(srcText, beamSize = 1)
            val nmtDoneMs = System.currentTimeMillis()
            val msg = WireMsg.Final(
                seq = seqCounter.incrementAndGet(),
                uttId = uttId,
                srcLang = role.srcLang,
                tgtLang = role.tgtLang,
                srcText = srcText,
                tgtText = tgtText,
                speechEndTsMs = speechEndMs,
                asrDoneMs = asrDoneMs,
                nmtDoneMs = nmtDoneMs
            )
            onSendWireMsg(msg)
            benchmarkLogger.logOutbound(
                uttId = uttId,
                role = role.code,
                speechStartMs = speechStartMs,
                speechEndMs = speechEndMs,
                asrFinalMs = asrDoneMs,
                nmtDoneMs = nmtDoneMs,
                srcLenChars = srcText.length,
                tgtLenChars = tgtText.length
            )
        }
    }

    fun onIncomingWireMessage(msg: WireMsg) {
        when (msg) {
            is WireMsg.Partial -> onRemoteCaption(msg.srcText, msg.tgtText, false)
            is WireMsg.Final -> {
                val recvTs = System.currentTimeMillis()
                onRemoteCaption(msg.srcText, msg.tgtText, true)
                ttsExecutor.execute {
                    val ttsStart = System.currentTimeMillis()
                    echoGuard.setTtsPlaying(true)
                    val pcm = ttsEngine.synthesize(msg.tgtText)
                    onPlayTtsPcm(pcm, ttsEngine.sampleRate)
                    echoGuard.setTtsPlaying(false)
                    val ttsDone = System.currentTimeMillis()

                    onSendWireMsg(
                        WireMsg.Ack(
                            ackMsgId = msg.msgId,
                            recvTsMs = recvTs,
                            ttsStartTsMs = ttsStart
                        )
                    )
                    benchmarkLogger.logInbound(
                        uttId = msg.uttId,
                        role = role.code,
                        speechEndMs = msg.speechEndTsMs,
                        peerRecvMs = recvTs,
                        ttsStartMs = ttsStart,
                        ttsDoneMs = ttsDone
                    )
                }
            }
            else -> Unit
        }
    }

    fun release() {
        isReady = false
        vadAsrExecutor.execute { asrEngine.release() }
        nmtExecutor.execute { nmtEngine.release() }
        ttsExecutor.execute { ttsEngine.release() }
        vadAsrExecutor.shutdown()
        nmtExecutor.shutdown()
        ttsExecutor.shutdown()
    }
}
