package com.example.network

import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.ServiceCategory
import com.example.data.model.TokenItem
import com.example.data.model.TokenStatus
import com.example.data.model.VoiceLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class RemoteTvSnapshot(
    val isConnected: Boolean = false,
    val hostAddress: String = "",
    val clinicName: String = "My Clinic",
    val currentServing: TokenItem? = null,
    val lastCalled: List<TokenItem> = emptyList(),
    val waitingCount: Int = 0,
    val errorMessage: String? = null
)

/**
 * Connects a secondary Android device / Android TV in TV Display mode
 * to the Doctor/Staff Mobile Controller over local clinic Wi-Fi via SSE.
 */
class LanSyncClient {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectionJob: Job? = null
    private var lastEventId: Long = 0L

    private val _snapshot = MutableStateFlow<RemoteTvSnapshot?>(null)
    val snapshot: StateFlow<RemoteTvSnapshot?> = _snapshot.asStateFlow()

    private val _remoteAnnouncements = MutableSharedFlow<CallAnnouncementEvent>(extraBufferCapacity = 16)
    val remoteAnnouncements: SharedFlow<CallAnnouncementEvent> = _remoteAnnouncements.asSharedFlow()

    fun connect(rawAddress: String) {
        disconnect()
        val normalized = normalizeBaseUrl(rawAddress) ?: return
        _snapshot.value = RemoteTvSnapshot(isConnected = false, hostAddress = normalized)

        connectionJob = scope.launch {
            while (isActive) {
                try {
                    val url = URL("$normalized/events")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 30000
                        setRequestProperty("Accept", "text/event-stream")
                    }
                    conn.connect()
                    BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            if (line.startsWith("data:")) {
                                val jsonStr = line.removePrefix("data:").trim()
                                parseAndEmit(normalized, jsonStr)
                            }
                        }
                    }
                } catch (e: Exception) {
                    _snapshot.value = _snapshot.value?.copy(
                        isConnected = false,
                        errorMessage = "Reconnecting to $normalized..."
                    ) ?: RemoteTvSnapshot(
                        isConnected = false,
                        hostAddress = normalized,
                        errorMessage = "Could not reach $normalized"
                    )
                }
                delay(2000L)
            }
        }
    }

    fun disconnect() {
        connectionJob?.cancel()
        connectionJob = null
        lastEventId = 0L
        _snapshot.value = null
    }

    private fun parseAndEmit(host: String, jsonStr: String) {
        val root = JSONObject(jsonStr)
        val clinicName = root.optString("clinicName", "My Clinic")
        val waitingCount = root.optInt("waitingCount", 0)

        val csObj = root.optJSONObject("currentServing")
        val servingToken = if (csObj != null && !csObj.isNull("tokenNumber")) {
            TokenItem(
                id = 1L,
                tokenNumber = csObj.optInt("tokenNumber"),
                category = ServiceCategory.fromString(csObj.optString("category", "Doctor")),
                deskId = 1L,
                deskName = csObj.optString("roomName", "Doctor Room 1"),
                status = TokenStatus.SERVING,
                issuedAtMillis = csObj.optLong("calledAtMillis", System.currentTimeMillis()),
                calledAtMillis = csObj.optLong("calledAtMillis", System.currentTimeMillis())
            )
        } else {
            null
        }

        val lastList = mutableListOf<TokenItem>()
        val lastArr = root.optJSONArray("lastCalled")
        if (lastArr != null) {
            for (i in 0 until lastArr.length()) {
                val obj = lastArr.getJSONObject(i)
                lastList.add(
                    TokenItem(
                        id = (i + 10).toLong(),
                        tokenNumber = obj.optInt("tokenNumber"),
                        category = ServiceCategory.fromString(obj.optString("category", "Doctor")),
                        deskId = 1L,
                        deskName = obj.optString("roomName", "Doctor Room 1"),
                        status = TokenStatus.DONE,
                        issuedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }

        _snapshot.value = RemoteTvSnapshot(
            isConnected = true,
            hostAddress = host,
            clinicName = clinicName,
            currentServing = servingToken,
            lastCalled = lastList,
            waitingCount = waitingCount,
            errorMessage = null
        )

        val annObj = root.optJSONObject("announcement")
        if (annObj != null) {
            val eventId = annObj.optLong("eventId", 0L)
            if (eventId != 0L && eventId != lastEventId) {
                lastEventId = eventId
                val roomName = annObj.optString("roomName")
                val urduRoomName = annObj.optString("urduRoomName", roomName).ifBlank { roomName }
                val audioPath = if (annObj.isNull("audioUrl")) null else annObj.optString("audioUrl", "")
                val fullAudioUrl = audioPath?.takeIf { it.isNotBlank() }?.let { path ->
                    if (path.startsWith("http")) path else "$host$path"
                }
                _remoteAnnouncements.tryEmit(
                    CallAnnouncementEvent(
                        eventId = eventId,
                        tokenNumber = annObj.optInt("tokenNumber"),
                        roomName = roomName,
                        urduRoomName = urduRoomName,
                        category = ServiceCategory.DOCTOR,
                        voiceLanguage = VoiceLanguage.entries.firstOrNull {
                            it.name == annObj.optString("voiceLanguage")
                        } ?: VoiceLanguage.URDU,
                        voiceSpeed = annObj.optDouble("voiceSpeed", 0.95).toFloat(),
                        chimeEnabled = annObj.optBoolean("chimeEnabled", true),
                        remoteAudioUrl = fullAudioUrl
                    )
                )
            }
        }
    }

    private fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
        return if (withScheme.substringAfter("://").contains(":")) {
            withScheme
        } else {
            "$withScheme:8765"
        }
    }
}
