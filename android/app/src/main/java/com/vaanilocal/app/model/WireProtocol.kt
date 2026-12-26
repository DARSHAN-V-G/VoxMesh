package com.vaanilocal.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * DTLS-encrypted WebRTC DataChannel wire protocol (UTF-8 JSON).
 * Never sent over the signaling server.
 */
@Serializable
sealed interface WireMsg {
    val v: Int
    val msgId: String
    val tsMs: Long

    @Serializable
    @SerialName("hello")
    data class Hello(
        override val v: Int = 1,
        override val msgId: String = UUID.randomUUID().toString(),
        override val tsMs: Long = System.currentTimeMillis(),
        val role: String,
        val senderName: String = "",
        val appVersion: String = "0.1.0",
        val protocolVersion: Int = 1
    ) : WireMsg

    @Serializable
    @SerialName("partial")
    data class Partial(
        override val v: Int = 1,
        override val msgId: String = UUID.randomUUID().toString(),
        override val tsMs: Long = System.currentTimeMillis(),
        val seq: Int,
        val uttId: String,
        val srcText: String,
        val tgtText: String
    ) : WireMsg

    @Serializable
    @SerialName("final")
    data class Final(
        override val v: Int = 1,
        override val msgId: String = UUID.randomUUID().toString(),
        override val tsMs: Long = System.currentTimeMillis(),
        val seq: Int,
        val uttId: String,
        val srcLang: String,
        val tgtLang: String,
        val srcText: String,
        val tgtText: String,
        val senderName: String = "",
        val speechEndTsMs: Long,
        val asrDoneMs: Long,
        val nmtDoneMs: Long
    ) : WireMsg

    @Serializable
    @SerialName("ack")
    data class Ack(
        override val v: Int = 1,
        override val msgId: String = UUID.randomUUID().toString(),
        override val tsMs: Long = System.currentTimeMillis(),
        val ackMsgId: String,
        val recvTsMs: Long,
        val ttsStartTsMs: Long? = null,
        val receiverName: String = "",
        val ttsPrepMs: Long = 0L,
        val ttsDurationMs: Long = 0L
    ) : WireMsg

    @Serializable
    @SerialName("call_end")
    data class CallEnd(
        override val v: Int = 1,
        override val msgId: String = UUID.randomUUID().toString(),
        override val tsMs: Long = System.currentTimeMillis(),
        val reason: String = "user_hangup"
    ) : WireMsg
}

object WireCodec {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    fun encode(msg: WireMsg): String = json.encodeToString(msg)

    fun decode(raw: String): WireMsg = json.decodeFromString(raw)
}

/**
 * Bounded 512-entry LRU deduplicator keyed by [WireMsg.msgId] (thread-safe).
 */
class MsgDeduplicator(private val capacity: Int = 512) {
    private val seen = object : LinkedHashMap<String, Boolean>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
            return size > capacity
        }
    }

    /** Returns true if [msgId] has NOT been seen before (i.e., process this message). */
    @Synchronized
    fun markIfNew(msgId: String): Boolean {
        if (seen.containsKey(msgId)) return false
        seen[msgId] = true
        return true
    }

    @Synchronized
    fun clear() {
        seen.clear()
    }
}
