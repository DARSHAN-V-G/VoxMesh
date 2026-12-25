package com.vaanilocal.app.webrtc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.webrtc.PeerConnection

@Serializable
data class RoomResponse(
    val roomId: String,
    val token: String
)

@Serializable
data class IceServerDto(
    val urls: String,
    val username: String? = null,
    val credential: String? = null
)

@Serializable
data class IceConfigResponse(
    val iceServers: List<IceServerDto>
)

class IceConfigProvider(
    private val baseUrl: String,
    private val httpClient: OkHttpClient = OkHttpClient()
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun createRoom(): RoomResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/room")
            .post("".toRequestBody())
            .build()
        httpClient.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "createRoom failed: HTTP ${resp.code}" }
            val body = resp.body?.string() ?: error("Empty createRoom body")
            json.decodeFromString<RoomResponse>(body)
        }
    }

    suspend fun fetchIceServers(token: String? = null): List<PeerConnection.IceServer> =
        withContext(Dispatchers.IO) {
            val reqBuilder = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/ice")
                .get()
            if (!token.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $token")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext defaultStunServers()
                }
                val body = resp.body?.string() ?: return@withContext defaultStunServers()
                val dto = json.decodeFromString<IceConfigResponse>(body)
                dto.iceServers.map { s ->
                    val builder = PeerConnection.IceServer.builder(s.urls)
                    if (!s.username.isNullOrBlank()) builder.setUsername(s.username)
                    if (!s.credential.isNullOrBlank()) builder.setPassword(s.credential)
                    builder.createIceServer()
                }
            }
        }

    private fun defaultStunServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
    )
}
