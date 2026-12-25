package com.vaanilocal.app.webrtc

import android.content.Context
import com.vaanilocal.app.model.CallState
import com.vaanilocal.app.model.MsgDeduplicator
import com.vaanilocal.app.model.WireCodec
import com.vaanilocal.app.model.WireMsg
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * Dual-DataChannel P2P WebRTC client:
 * - "tx-final": ordered, reliable SCTP for Final/Hello/Ack/CallEnd
 * - "tx-partial": unordered, maxRetransmits=0 for live Partial captions
 */
class WebRtcCallClient(
    context: Context,
    private val signalingClient: SignalingClient,
    private val listener: Listener
) : SignalingClient.Listener {

    interface Listener {
        fun onCallStateChanged(state: CallState)
        fun onWireMessage(msg: WireMsg)
        fun onError(message: String)
    }

    private val appContext = context.applicationContext
    private val deduplicator = MsgDeduplicator(512)
    private val pendingIceCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionSet = false

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var txFinalChannel: DataChannel? = null
    private var txPartialChannel: DataChannel? = null

    fun start(
        roomId: String,
        token: String?,
        iceServers: List<PeerConnection.IceServer>,
        enableRawAudio: Boolean = false
    ) {
        listener.onCallStateChanged(CallState.CONNECTING_SIG)
        initPeerConnection(iceServers, enableRawAudio)
        signalingClient.connect(roomId, token, this)
        listener.onCallStateChanged(CallState.WAITING_PEER)
    }

    private fun initPeerConnection(iceServers: List<PeerConnection.IceServer>, enableRawAudio: Boolean) {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .createInitializationOptions()
        )
        val adm = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .createPeerConnectionFactory()
        adm.release()

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        peerConnection = factory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                signalingClient.sendIceCandidate(
                    candidate.sdp,
                    candidate.sdpMid,
                    candidate.sdpMLineIndex
                )
            }

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                when (newState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED ->
                        listener.onCallStateChanged(CallState.CONNECTED)
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        listener.onCallStateChanged(CallState.RECONNECTING)
                        peerConnection?.restartIce()
                    }
                    PeerConnection.IceConnectionState.FAILED,
                    PeerConnection.IceConnectionState.CLOSED ->
                        listener.onCallStateChanged(CallState.ENDED)
                    else -> Unit
                }
            }

            override fun onDataChannel(dc: DataChannel) {
                attachDataChannel(dc)
            }

            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is AudioTrack) {
                    track.setEnabled(true)
                }
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is AudioTrack) {
                    track.setEnabled(true)
                }
            }
        })

        if (enableRawAudio) {
            val src = factory?.createAudioSource(MediaConstraints())
            audioSource = src
            if (src != null) {
                val track = factory?.createAudioTrack("raw-audio-track", src)
                track?.setEnabled(true)
                localAudioTrack = track
                if (track != null) {
                    peerConnection?.addTrack(track, listOf("raw-audio-stream"))
                }
            }
        }
    }

    fun setRawAudioEnabled(enabled: Boolean) {
        localAudioTrack?.setEnabled(enabled)
    }

    private fun createOfferChannels() {
        val pc = peerConnection ?: return
        val finalInit = DataChannel.Init().apply {
            ordered = true
        }
        val partialInit = DataChannel.Init().apply {
            ordered = false
            maxRetransmits = 0
        }
        txFinalChannel = pc.createDataChannel("tx-final", finalInit)?.also { attachDataChannel(it) }
        txPartialChannel = pc.createDataChannel("tx-partial", partialInit)?.also { attachDataChannel(it) }
    }

    private fun attachDataChannel(dc: DataChannel) {
        when (dc.label()) {
            "tx-final" -> txFinalChannel = dc
            "tx-partial" -> txPartialChannel = dc
        }
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {}
            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                val raw = String(bytes, StandardCharsets.UTF_8)
                val msg = runCatching { WireCodec.decode(raw) }.getOrNull() ?: return
                if (deduplicator.markIfNew(msg.msgId)) {
                    listener.onWireMessage(msg)
                }
            }
        })
    }

    fun sendWireMessage(msg: WireMsg): Boolean {
        val channel = when (msg) {
            is WireMsg.Partial -> txPartialChannel
            is WireMsg.Final,
            is WireMsg.Hello,
            is WireMsg.Ack,
            is WireMsg.CallEnd -> txFinalChannel
        } ?: return false

        if (channel.state() != DataChannel.State.OPEN) return false
        val payload = WireCodec.encode(msg).toByteArray(StandardCharsets.UTF_8)
        return channel.send(DataChannel.Buffer(ByteBuffer.wrap(payload), false))
    }

    // --- SignalingClient.Listener ---

    private fun audioMediaConstraints(): MediaConstraints = MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
    }

    override fun onExistingPeer() {
        listener.onCallStateChanged(CallState.ICE_NEGOTIATING)
        createOfferChannels()
        val pc = peerConnection ?: return
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(SimpleSdpObserver(), desc)
                signalingClient.sendOffer(desc.description)
            }
        }, audioMediaConstraints())
    }

    override fun onPeerJoined() {
        listener.onCallStateChanged(CallState.ICE_NEGOTIATING)
    }

    override fun onPeerLeft() {
        listener.onCallStateChanged(CallState.ENDED)
    }

    override fun onOffer(sdp: String) {
        val pc = peerConnection ?: return
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingIce()
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(desc: SessionDescription) {
                        pc.setLocalDescription(SimpleSdpObserver(), desc)
                        signalingClient.sendAnswer(desc.description)
                    }
                }, audioMediaConstraints())
            }
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    override fun onAnswer(sdp: String) {
        val pc = peerConnection ?: return
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingIce()
            }
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    override fun onIceCandidate(candidate: String, sdpMid: String, sdpMLineIndex: Int) {
        val ice = IceCandidate(sdpMid, sdpMLineIndex, candidate)
        if (remoteDescriptionSet) {
            peerConnection?.addIceCandidate(ice)
        } else {
            pendingIceCandidates.add(ice)
        }
    }

    override fun onDisconnected(reason: String) {
        listener.onError(reason)
    }

    private fun flushPendingIce() {
        val pc = peerConnection ?: return
        pendingIceCandidates.forEach { pc.addIceCandidate(it) }
        pendingIceCandidates.clear()
    }

    fun close() {
        sendWireMessage(WireMsg.CallEnd())
        localAudioTrack?.setEnabled(false)
        localAudioTrack?.dispose()
        localAudioTrack = null
        audioSource?.dispose()
        audioSource = null
        txFinalChannel?.close()
        txPartialChannel?.close()
        peerConnection?.close()
        peerConnection?.dispose()
        factory?.dispose()
        signalingClient.close()
        deduplicator.clear()
        listener.onCallStateChanged(CallState.ENDED)
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }
}
