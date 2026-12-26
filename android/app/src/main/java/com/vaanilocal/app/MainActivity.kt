package com.vaanilocal.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.vaanilocal.app.ai.PipelineOrchestrator
import com.vaanilocal.app.audio.CallAudioEngine
import com.vaanilocal.app.bench.BenchmarkLogger
import com.vaanilocal.app.bench.ThermalMonitor
import com.vaanilocal.app.model.CallState
import com.vaanilocal.app.model.Role
import com.vaanilocal.app.model.WireMsg
import com.vaanilocal.app.models_mgr.ModelPackManager
import com.vaanilocal.app.service.TranslationCallService
import com.vaanilocal.app.storage.AppSettings
import com.vaanilocal.app.storage.SettingsStore
import com.vaanilocal.app.ui.CallLobbyScreen
import com.vaanilocal.app.ui.CaptionItem
import com.vaanilocal.app.ui.LiveCallScreen
import com.vaanilocal.app.ui.RoleSetupScreen
import com.vaanilocal.app.ui.SettingsScreen
import com.vaanilocal.app.webrtc.IceConfigProvider
import com.vaanilocal.app.webrtc.SignalingClient
import com.vaanilocal.app.webrtc.WebRtcCallClient
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private enum class Screen { ROLE, LOBBY, CALL, SETTINGS }

    private lateinit var settingsStore: SettingsStore
    private lateinit var modelPackManager: ModelPackManager
    private lateinit var thermalMonitor: ThermalMonitor
    private lateinit var benchmarkLogger: BenchmarkLogger

    private var currentScreen by mutableStateOf(Screen.ROLE)
    private var modelStatus by mutableStateOf("No model pack imported")
    private var isModelReady by mutableStateOf(false)
    private var activeRoomId by mutableStateOf("")
    private var callState by mutableStateOf(CallState.IDLE)
    private var isMuted by mutableStateOf(false)
    private var isSpeakerphone by mutableStateOf(false)
    private var isPushToTalk by mutableStateOf(false)
    private var isPttPressed by mutableStateOf(false)
    private val captions = mutableStateListOf<CaptionItem>()

    private var webRtcClient: WebRtcCallClient? = null
    private var audioEngine: CallAudioEngine? = null
    private var orchestrator: PipelineOrchestrator? = null
    private var isRawAudioTestMode = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* handled gracefully when starting call */ }

    private val zipPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val role = currentRole
            modelStatus = "Importing ${role.code} pack..."
            val result = modelPackManager.importLocalPack(uri, role)
            result.onSuccess { manifest ->
                modelStatus = "Ready: ${manifest.modelId} (${manifest.version})"
                isModelReady = true
            }.onFailure { err ->
                modelStatus = "Import failed: ${err.message}"
                isModelReady = false
            }
        }
    }

    private var currentRole: Role = Role.EN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        settingsStore = SettingsStore(this)
        modelPackManager = ModelPackManager(this)
        thermalMonitor = ThermalMonitor(this)
        benchmarkLogger = BenchmarkLogger(this, thermalMonitor)

        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS
            )
        )

        setContent {
            MaterialTheme {
                val settings by settingsStore.settingsFlow.collectAsState(initial = AppSettings())
                currentRole = settings.role
                benchmarkLogger.enabled = settings.benchmarkMode

                refreshModelStatus(settings.role)

                when (currentScreen) {
                    Screen.ROLE -> RoleSetupScreen(
                        username = settings.username,
                        selectedRole = settings.role,
                        modelStatus = modelStatus,
                        isModelReady = isModelReady,
                        onUsernameChange = { name ->
                            lifecycleScope.launch { settingsStore.setUsername(name) }
                        },
                        onSelectRole = { role ->
                            lifecycleScope.launch { settingsStore.setRole(role) }
                        },
                        onImportZip = { zipPickerLauncher.launch(arrayOf("application/zip", "*/*")) },
                        onContinue = { currentScreen = Screen.LOBBY }
                    )

                    Screen.LOBBY -> CallLobbyScreen(
                        role = settings.role,
                        onCreateCall = { startCall(roomId = null, settings = settings) },
                        onJoinCall = { code -> startCall(roomId = code, settings = settings) },
                        onOpenSettings = { currentScreen = Screen.SETTINGS },
                        onBackToRole = { currentScreen = Screen.ROLE }
                    )

                    Screen.CALL -> LiveCallScreen(
                        roomId = activeRoomId,
                        callState = callState,
                        isRawAudioTestMode = isRawAudioTestMode,
                        captions = captions,
                        isMuted = isMuted,
                        isSpeakerphone = isSpeakerphone,
                        isPushToTalk = isPushToTalk,
                        onToggleMute = {
                            isMuted = !isMuted
                            audioEngine?.isMuted = isMuted
                            updateRawAudioMicState()
                        },
                        onToggleSpeaker = {
                            isSpeakerphone = !isSpeakerphone
                            audioEngine?.setSpeakerphone(isSpeakerphone)
                            orchestrator?.echoGuard?.isSpeakerphone = isSpeakerphone
                            if (isRawAudioTestMode) {
                                setSpeakerphoneCompat(isSpeakerphone)
                            }
                        },
                        onTogglePushToTalk = {
                            isPushToTalk = !isPushToTalk
                            audioEngine?.isPushToTalkMode = isPushToTalk
                            updateRawAudioMicState()
                        },
                        onPttPressChanged = { pressed ->
                            isPttPressed = pressed
                            audioEngine?.isPttPressed = pressed
                            updateRawAudioMicState()
                        },
                        onSendTestPing = {
                            webRtcClient?.sendWireMessage(
                                WireMsg.Final(
                                    seq = 0,
                                    uttId = "test-utt",
                                    srcLang = settings.role.srcLang,
                                    tgtLang = settings.role.tgtLang,
                                    srcText = "Test message from ${settings.role.code}",
                                    tgtText = "Test translation",
                                    speechEndTsMs = System.currentTimeMillis(),
                                    asrDoneMs = System.currentTimeMillis(),
                                    nmtDoneMs = System.currentTimeMillis()
                                )
                            )
                        },
                        onEndCall = { endCall() }
                    )

                    Screen.SETTINGS -> SettingsScreen(
                        endpointSilenceMs = settings.endpointSilenceMs,
                        benchmarkMode = settings.benchmarkMode,
                        onEndpointChange = { ms ->
                            lifecycleScope.launch { settingsStore.setEndpointSilenceMs(ms) }
                        },
                        onBenchmarkModeChange = { enabled ->
                            lifecycleScope.launch { settingsStore.setBenchmarkMode(enabled) }
                        },
                        onImportZip = { zipPickerLauncher.launch(arrayOf("application/zip", "*/*")) },
                        onBack = { currentScreen = Screen.LOBBY }
                    )
                }
            }
        }
    }

    private fun refreshModelStatus(role: Role) {
        val dir = modelPackManager.getActiveModelDir(role)
        val manifest = dir?.let { modelPackManager.loadManifest(it) }
        if (manifest != null) {
            modelStatus = "Ready: ${manifest.modelId} (${manifest.version})"
            isModelReady = true
        } else {
            modelStatus = "No ${role.code} pack imported yet"
            isModelReady = false
        }
    }

    private fun startCall(roomId: String?, settings: AppSettings) {
        val baseUrl = BuildConfig.SIGNALING_BASE_URL
        val iceProvider = IceConfigProvider(baseUrl)

        lifecycleScope.launch {
            runCatching {
                val (resolvedRoom, token) = if (roomId == null) {
                    val created = iceProvider.createRoom()
                    created.roomId to created.token
                } else {
                    roomId to null
                }
                val iceServers = iceProvider.fetchIceServers(token)
                activeRoomId = resolvedRoom
                captions.clear()
                currentScreen = Screen.CALL

                startForegroundService(Intent(this@MainActivity, TranslationCallService::class.java))

                val signaling = SignalingClient(baseUrl)
                val rtc = WebRtcCallClient(this@MainActivity, signaling, object : WebRtcCallClient.Listener {
                    override fun onCallStateChanged(state: CallState) {
                        runOnUiThread {
                            callState = state
                            if (state == CallState.CONNECTED) {
                                webRtcClient?.sendWireMessage(
                                    WireMsg.Hello(
                                        role = settings.role.code,
                                        senderName = settings.username
                                    )
                                )
                            }
                        }
                    }

                    override fun onWireMessage(msg: WireMsg) {
                        runOnUiThread {
                            if (msg is WireMsg.Final) {
                                val peerLabel = msg.senderName.ifBlank { "Peer" }
                                captions.add(CaptionItem(peerLabel, msg.tgtText, msg.srcText, isFinal = true))
                            }
                        }
                        orchestrator?.onIncomingWireMessage(msg)
                    }

                    override fun onError(message: String) {
                        runOnUiThread {
                            Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                })
                webRtcClient = rtc

                val activeDir = modelPackManager.getActiveModelDir(settings.role)
                val manifest = activeDir?.let { modelPackManager.loadManifest(it) }
                isRawAudioTestMode = (activeDir == null || manifest == null)

                if (!isRawAudioTestMode && activeDir != null && manifest != null) {
                    val callSessionId = "call_${resolvedRoom}_${System.currentTimeMillis()}"
                    val orch = PipelineOrchestrator(
                        role = settings.role,
                        username = settings.username,
                        roomId = resolvedRoom,
                        callSessionId = callSessionId,
                        modelVersion = manifest.version,
                        thermalMonitor = thermalMonitor,
                        benchmarkLogger = benchmarkLogger,
                        onSendWireMsg = { msg -> rtc.sendWireMessage(msg) },
                        onLocalCaption = { src, isFinal ->
                            runOnUiThread {
                                if (isFinal) captions.add(CaptionItem("You", src, isFinal = true))
                            }
                        },
                        onRemoteCaption = { _, _, _ -> },
                        onPlayTtsPcm = { pcm, sr -> audioEngine?.playPcm(pcm, sr) }
                    ).apply {
                        clauseChunker.silenceCommitMs = settings.endpointSilenceMs
                        loadModels(activeDir, manifest)
                    }
                    orchestrator = orch

                    audioEngine = CallAudioEngine(this@MainActivity) { samples, rms, nowMs ->
                        orch.onMicChunk(samples, rms, nowMs)
                    }.apply { start() }
                } else {
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    setSpeakerphoneCompat(isSpeakerphone)
                    captions.add(
                        CaptionItem(
                            speaker = "System",
                            primaryText = "WebRTC Voice Test Mode active (raw P2P audio)",
                            isFinal = true
                        )
                    )
                }

                rtc.start(resolvedRoom, token, iceServers, enableRawAudio = isRawAudioTestMode)
                updateRawAudioMicState()
            }.onFailure { err ->
                Toast.makeText(this@MainActivity, "Call start failed: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun setSpeakerphoneCompat(enabled: Boolean) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val targetType = if (enabled) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            } else {
                AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            }
            val device = am.availableCommunicationDevices.firstOrNull { it.type == targetType }
            if (device != null) {
                am.setCommunicationDevice(device)
                return
            }
        }
        am.isSpeakerphoneOn = enabled
    }

    private fun updateRawAudioMicState() {
        if (!isRawAudioTestMode) return
        val allowMic = !isMuted && (!isPushToTalk || isPttPressed)
        webRtcClient?.setRawAudioEnabled(allowMic)
    }

    private fun endCall() {
        audioEngine?.stop()
        audioEngine = null
        orchestrator?.release()
        orchestrator = null
        webRtcClient?.close()
        webRtcClient = null
        if (isRawAudioTestMode) {
            (getSystemService(Context.AUDIO_SERVICE) as AudioManager).mode = AudioManager.MODE_NORMAL
            isRawAudioTestMode = false
        }
        stopService(Intent(this, TranslationCallService::class.java))
        callState = CallState.ENDED
        currentScreen = Screen.LOBBY
    }

    override fun onDestroy() {
        endCall()
        super.onDestroy()
    }
}
