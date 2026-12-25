package com.vaanilocal.app.webrtc

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

@Serializable
data class SignalingMessage(
    val type: String,
    val sdp: String? = null,
    val candidate: String? = null,
    val sdpMid: String? = null,
    val sdpMLineIndex: Int? = null
)

class SignalingClient(
    private val baseUrl: String,
    private val httpClient: OkHttpClient = OkHttpClient()
) {
    interface Listener {
        fun onExistingPeer()
        fun onPeerJoined()
        fun onPeerLeft()
        fun onOffer(sdp: String)
        fun onAnswer(sdp: String)
        fun onIceCandidate(candidate: String, sdpMid: String, sdpMLineIndex: Int)
        fun onDisconnected(reason: String)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private var webSocket: WebSocket? = null

    fun connect(roomId: String, token: String?, listener: Listener) {
        val wsBase = baseUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val url = if (!token.isNullOrBlank()) {
            "$wsBase/ws/$roomId?token=$token"
        } else {
            "$wsBase/ws/$roomId"
        }

        val request = Request.Builder().url(url).build()
        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = runCatching { json.decodeFromString<SignalingMessage>(text) }.getOrNull()
                    ?: return
                when (msg.type) {
                    "existing-peer" -> listener.onExistingPeer()
                    "peer-joined" -> listener.onPeerJoined()
                    "peer-left" -> listener.onPeerLeft()
                    "offer" -> msg.sdp?.let { listener.onOffer(it) }
                    "answer" -> msg.sdp?.let { listener.onAnswer(it) }
                    "ice-candidate" -> {
                        val c = msg.candidate ?: return
                        val mid = msg.sdpMid ?: return
                        val idx = msg.sdpMLineIndex ?: return
                        listener.onIceCandidate(c, mid, idx)
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                listener.onDisconnected(reason.ifBlank { "Closed ($code)" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                listener.onDisconnected(t.message ?: "WebSocket failure")
            }
        })
    }

    fun sendOffer(sdp: String) = send(SignalingMessage(type = "offer", sdp = sdp))

    fun sendAnswer(sdp: String) = send(SignalingMessage(type = "answer", sdp = sdp))

    fun sendIceCandidate(candidate: String, sdpMid: String, sdpMLineIndex: Int) =
        send(
            SignalingMessage(
                type = "ice-candidate",
                candidate = candidate,
                sdpMid = sdpMid,
                sdpMLineIndex = sdpMLineIndex
            )
        )

    private fun send(msg: SignalingMessage) {
        webSocket?.send(json.encodeToString(msg))
    }

    fun close() {
        webSocket?.close(1000, "Call ended")
        webSocket = null
    }
}
