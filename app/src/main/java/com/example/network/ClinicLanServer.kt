package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.ClinicSettings
import com.example.data.model.DeskRoom
import com.example.data.model.TokenItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class LanServerStatus(
    val isRunning: Boolean = false,
    val url: String? = null,
    val port: Int = 8765,
    val connectedClients: Int = 0
)

/**
 * Lightweight embedded HTTP + SSE (Server-Sent Events) server for real-time Phone <-> Smart TV sync
 * over clinic Wi-Fi with zero external backend required.
 * Serves live TV Display HTML, SSE JSON state, and synthesized phone TTS WAV audio (/api/audio/<id>.wav)
 * so connected Smart TVs and paired Android TVs speak the exact same voice as the phone.
 */
class ClinicLanServer(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val sseClients = CopyOnWriteArrayList<OutputStream>()
    private val audioCache = ConcurrentHashMap<Long, ByteArray>()
    private val audioOrder = CopyOnWriteArrayList<Long>()

    private val _status = MutableStateFlow(LanServerStatus())
    val status: StateFlow<LanServerStatus> = _status.asStateFlow()

    @Volatile
    private var latestPayloadJson: String = "{}"

    fun start(port: Int = 8765) {
        if (_status.value.isRunning) return
        acceptJob = scope.launch {
            try {
                val socket = ServerSocket(port)
                serverSocket = socket
                val ip = getLocalIpv4Address()
                _status.value = LanServerStatus(
                    isRunning = true,
                    url = ip?.let { "http://$it:$port" },
                    port = port,
                    connectedClients = 0
                )

                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch { handleClient(client) }
                }
            } catch (_: Exception) {
                _status.value = LanServerStatus(isRunning = false, port = port)
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        sseClients.forEach { runCatching { it.close() } }
        sseClients.clear()
        audioCache.clear()
        audioOrder.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        _status.value = LanServerStatus(isRunning = false)
    }

    fun refreshIpAddress() {
        val current = _status.value
        if (current.isRunning) {
            val ip = getLocalIpv4Address()
            _status.value = current.copy(url = ip?.let { "http://$it:${current.port}" })
        }
    }

    fun putAnnouncementAudio(eventId: Long, wavBytes: ByteArray) {
        audioCache[eventId] = wavBytes
        audioOrder.add(eventId)
        while (audioOrder.size > 6) {
            val oldest = audioOrder.removeAt(0)
            audioCache.remove(oldest)
        }
    }

    fun hasAnnouncementAudio(eventId: Long): Boolean = audioCache.containsKey(eventId)

    fun broadcastState(
        settings: ClinicSettings,
        activeDesk: DeskRoom,
        currentServing: TokenItem?,
        lastCalled: List<TokenItem>,
        waitingCount: Int,
        announcementEvent: CallAnnouncementEvent? = null
    ) {
        val hasAudio = announcementEvent?.let { hasAnnouncementAudio(it.eventId) } == true
        val json = buildStateJson(
            settings = settings,
            activeDesk = activeDesk,
            currentServing = currentServing,
            lastCalled = lastCalled,
            waitingCount = waitingCount,
            announcementEvent = announcementEvent,
            hasAudio = hasAudio
        )
        latestPayloadJson = json
        val sseFrame = "event: state\ndata: $json\n\n".toByteArray(Charsets.UTF_8)

        val dead = mutableListOf<OutputStream>()
        for (out in sseClients) {
            try {
                synchronized(out) {
                    out.write(sseFrame)
                    out.flush()
                }
            } catch (_: Exception) {
                dead.add(out)
            }
        }
        if (dead.isNotEmpty()) {
            sseClients.removeAll(dead.toSet())
            dead.forEach { runCatching { it.close() } }
            _status.value = _status.value.copy(connectedClients = sseClients.size)
        }
    }

    private fun handleClient(client: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine() ?: run {
                client.close()
                return
            }
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }

            val path = requestLine.split(" ").getOrNull(1)?.substringBefore("?") ?: "/"
            val out = client.getOutputStream()

            when {
                path == "/api/state" -> {
                    val body = latestPayloadJson.toByteArray(Charsets.UTF_8)
                    val headers = buildHttpHeaders("application/json; charset=utf-8", body.size)
                    out.write(headers)
                    out.write(body)
                    out.flush()
                    client.close()
                }

                path.startsWith("/api/audio/") -> {
                    val idStr = path.removePrefix("/api/audio/").removeSuffix(".wav")
                    val eventId = idStr.toLongOrNull()
                    val wav = eventId?.let { audioCache[it] }
                    if (wav != null) {
                        val headers = buildHttpHeaders("audio/wav", wav.size)
                        out.write(headers)
                        out.write(wav)
                        out.flush()
                    } else {
                        val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.UTF_8)
                        out.write(notFound)
                        out.flush()
                    }
                    client.close()
                }

                path == "/events" -> {
                    val sseHeaders = (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: text/event-stream; charset=utf-8\r\n" +
                            "Cache-Control: no-cache\r\n" +
                            "Connection: keep-alive\r\n" +
                            "Access-Control-Allow-Origin: *\r\n\r\n"
                        ).toByteArray(Charsets.UTF_8)
                    out.write(sseHeaders)
                    out.write("event: state\ndata: $latestPayloadJson\n\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                    sseClients.add(out)
                    _status.value = _status.value.copy(connectedClients = sseClients.size)
                }

                else -> {
                    val body = TV_WEB_HTML.toByteArray(Charsets.UTF_8)
                    val headers = buildHttpHeaders("text/html; charset=utf-8", body.size)
                    out.write(headers)
                    out.write(body)
                    out.flush()
                    client.close()
                }
            }
        } catch (_: Exception) {
            runCatching { client.close() }
        }
    }

    private fun buildHttpHeaders(contentType: String, contentLength: Int): ByteArray {
        return (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: $contentLength\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
    }

    private fun getLocalIpv4Address(): String? {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val activeNetwork = cm?.activeNetwork
            val linkProps: LinkProperties? = cm?.getLinkProperties(activeNetwork)
            linkProps?.linkAddresses?.forEach { linkAddr ->
                val addr = linkAddr.address
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    return addr.hostAddress
                }
            }
        } catch (_: Exception) {
        }

        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { addr ->
                    addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress
                }?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        fun buildStateJson(
            settings: ClinicSettings,
            activeDesk: DeskRoom,
            currentServing: TokenItem?,
            lastCalled: List<TokenItem>,
            waitingCount: Int,
            announcementEvent: CallAnnouncementEvent?,
            hasAudio: Boolean = false
        ): String {
            val root = JSONObject()
            root.put("clinicName", settings.clinicName)
            root.put("waitingCount", waitingCount)
            root.put("voiceLanguage", settings.voiceLanguage.name)
            root.put("voiceSpeed", settings.voiceSpeed.toDouble())
            root.put("chimeEnabled", settings.chimeEnabled)

            val servingObj = JSONObject()
            if (currentServing != null) {
                servingObj.put("tokenNumber", currentServing.tokenNumber)
                servingObj.put("roomName", currentServing.deskName)
                servingObj.put(
                    "urduRoomName",
                    currentServing.urduDeskName.ifBlank { currentServing.deskName }
                )
                servingObj.put("category", currentServing.category.displayName)
                servingObj.put("calledAtMillis", currentServing.calledAtMillis ?: currentServing.issuedAtMillis)
            } else {
                servingObj.put("tokenNumber", JSONObject.NULL)
                servingObj.put("roomName", activeDesk.name)
                servingObj.put("urduRoomName", activeDesk.urduName.ifBlank { activeDesk.name })
                servingObj.put("category", activeDesk.category.displayName)
            }
            root.put("currentServing", servingObj)

            val lastArr = JSONArray()
            lastCalled.take(5).forEach { item ->
                lastArr.put(
                    JSONObject().apply {
                        put("tokenNumber", item.tokenNumber)
                        put("roomName", item.deskName)
                        put("category", item.category.displayName)
                    }
                )
            }
            root.put("lastCalled", lastArr)

            if (announcementEvent != null) {
                root.put(
                    "announcement",
                    JSONObject().apply {
                        put("eventId", announcementEvent.eventId)
                        put("tokenNumber", announcementEvent.tokenNumber)
                        put("roomName", announcementEvent.roomName)
                        put(
                            "urduRoomName",
                            announcementEvent.urduRoomName.ifBlank { announcementEvent.roomName }
                        )
                        put("voiceLanguage", announcementEvent.voiceLanguage.name)
                        put("voiceSpeed", announcementEvent.voiceSpeed.toDouble())
                        put("chimeEnabled", announcementEvent.chimeEnabled)
                        if (hasAudio) {
                            put("audioUrl", "/api/audio/${announcementEvent.eventId}.wav")
                        } else {
                            put("audioUrl", JSONObject.NULL)
                        }
                    }
                )
            } else {
                root.put("announcement", JSONObject.NULL)
            }
            return root.toString()
        }

        private val TV_WEB_HTML = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>Clinic Waiting Area TV Display</title>
              <style>
                * { box-sizing: border-box; margin: 0; padding: 0; }
                body {
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                  background: linear-gradient(180deg, #0A132C 0%, #11224E 100%);
                  color: #FFFFFF;
                  height: 100vh;
                  display: flex;
                  flex-direction: column;
                  padding: 24px 32px;
                  overflow: hidden;
                }
                header {
                  display: flex;
                  justify-content: space-between;
                  align-items: center;
                  padding-bottom: 16px;
                  border-bottom: 1px solid rgba(255,255,255,0.12);
                  margin-bottom: 20px;
                }
                .clinic-title { font-size: 30px; font-weight: 800; letter-spacing: -0.5px; }
                .clock-wrap { text-align: right; }
                .clock { font-size: 32px; font-weight: 800; font-variant-numeric: tabular-nums; }
                .date { font-size: 14px; color: #CBD5E1; }
                main {
                  flex: 1;
                  display: grid;
                  grid-template-columns: 55% 45%;
                  gap: 24px;
                  min-height: 0;
                }
                .panel {
                  background: rgba(22, 43, 94, 0.72);
                  border: 2px solid #243F7E;
                  border-radius: 24px;
                  padding: 24px 28px;
                  display: flex;
                  flex-direction: column;
                  justify-content: space-between;
                  transition: border-color 0.3s ease, box-shadow 0.3s ease;
                }
                .panel.flash {
                  border-color: #F5B041;
                  box-shadow: 0 0 42px rgba(245, 176, 65, 0.38);
                }
                .panel-header {
                  display: flex;
                  justify-content: space-between;
                  align-items: center;
                }
                .header-en { color: #F5B041; font-size: 22px; font-weight: 800; letter-spacing: 1.5px; }
                .header-ur { color: #FDE68A; font-size: 26px; font-weight: 700; }
                .hero-center {
                  display: flex;
                  flex-direction: column;
                  align-items: center;
                  justify-content: center;
                  text-align: center;
                  gap: 18px;
                  flex: 1;
                }
                .token-number {
                  font-size: clamp(96px, 14vw, 170px);
                  font-weight: 900;
                  line-height: 1;
                  font-variant-numeric: tabular-nums;
                }
                .room-pill {
                  display: inline-flex;
                  align-items: center;
                  gap: 12px;
                  background: rgba(10, 19, 44, 0.75);
                  border: 1px solid #2B4B96;
                  padding: 12px 24px;
                  border-radius: 999px;
                  font-size: 28px;
                  font-weight: 700;
                }
                .arrow-badge {
                  width: 34px;
                  height: 34px;
                  border-radius: 50%;
                  background: #F5B041;
                  color: #0A132C;
                  display: inline-flex;
                  align-items: center;
                  justify-content: center;
                  font-weight: 900;
                }
                .cat-badge {
                  background: rgba(59, 130, 246, 0.25);
                  color: #93C5FD;
                  border: 1px solid rgba(147, 197, 253, 0.35);
                  padding: 6px 18px;
                  border-radius: 999px;
                  font-size: 16px;
                  font-weight: 700;
                }
                .last-list {
                  display: flex;
                  flex-direction: column;
                  gap: 12px;
                  margin-top: 18px;
                  flex: 1;
                }
                .last-row {
                  display: flex;
                  align-items: center;
                  gap: 14px;
                  background: rgba(10, 19, 44, 0.58);
                  border: 1px solid rgba(36, 63, 126, 0.8);
                  border-left: 6px solid #3B82F6;
                  border-radius: 14px;
                  padding: 14px 18px;
                  font-size: 22px;
                  font-weight: 700;
                }
                .last-num { font-size: 26px; min-width: 44px; font-variant-numeric: tabular-nums; }
                .last-arrow { color: #38BDF8; }
                .last-room { color: #CBD5E1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
                .footer-row { display: flex; justify-content: flex-end; align-items: center; gap: 12px; }
                .waiting-pill {
                  display: inline-flex;
                  align-items: center;
                  gap: 8px;
                  background: rgba(10, 19, 44, 0.8);
                  border: 1px solid #243F7E;
                  padding: 8px 16px;
                  border-radius: 999px;
                  font-weight: 700;
                }
                .dot { width: 10px; height: 10px; border-radius: 50%; background: #FACC15; }
                #audioBtn {
                  background: #F5B041; color: #0A132C; border: none; padding: 9px 18px;
                  border-radius: 999px; font-weight: 800; cursor: pointer; font-size: 14px;
                }
              </style>
            </head>
            <body>
              <header>
                <div class="clinic-title" id="clinicName">My Clinic</div>
                <div style="display:flex;align-items:center;gap:18px;">
                  <button id="audioBtn" onclick="enableAudio()">Tap to Enable TV Sound</button>
                  <div class="clock-wrap">
                    <div class="clock" id="clock">00:00</div>
                    <div class="date" id="dateText">---</div>
                  </div>
                </div>
              </header>
              <main>
                <section class="panel" id="nowPanel">
                  <div class="panel-header">
                    <span class="header-en">NOW SERVING</span>
                    <span class="header-ur">اب باری</span>
                  </div>
                  <div class="hero-center">
                    <div class="token-number" id="tokenNum">--</div>
                    <div class="room-pill">
                      <span class="arrow-badge">➜</span>
                      <span id="roomName">Doctor Room 1</span>
                    </div>
                    <div class="cat-badge" id="catName">Doctor</div>
                  </div>
                </section>
                <section class="panel">
                  <div>
                    <div class="panel-header">
                      <span class="header-en">LAST CALLED</span>
                      <span class="header-ur">پچھلے نمبر</span>
                    </div>
                    <div class="last-list" id="lastList"></div>
                  </div>
                  <div class="footer-row">
                    <div class="waiting-pill"><span class="dot"></span><span id="waitingCount">0 waiting</span></div>
                  </div>
                </section>
              </main>
              <script>
                let audioUnlocked = false;
                let lastEventId = null;
                let audioCtx = null;
                let activePlayer = null;
                let pendingAnnouncement = null;
                let cachedVoices = [];

                function loadVoices() {
                  if ('speechSynthesis' in window) {
                    cachedVoices = window.speechSynthesis.getVoices() || [];
                  }
                }
                if ('speechSynthesis' in window) {
                  loadVoices();
                  window.speechSynthesis.onvoiceschanged = loadVoices;
                }

                function enableAudio() {
                  audioUnlocked = true;
                  if (!audioCtx) {
                    const Ctx = window.AudioContext || window.webkitAudioContext;
                    if (Ctx) audioCtx = new Ctx();
                  }
                  if (audioCtx && audioCtx.state === 'suspended') audioCtx.resume();
                  document.getElementById('audioBtn').style.display = 'none';
                  if (pendingAnnouncement) {
                    const ann = pendingAnnouncement;
                    pendingAnnouncement = null;
                    playAnnouncement(ann);
                  } else {
                    playChime();
                  }
                }

                // Unlock automatically on any remote OK / touch / click anywhere on TV
                document.addEventListener('click', () => {
                  if (!audioUnlocked) enableAudio();
                }, { once: false });

                function playChime() {
                  if (!audioCtx) return;
                  if (audioCtx.state === 'suspended') audioCtx.resume();
                  const now = audioCtx.currentTime;
                  [783.99, 987.77].forEach((freq, idx) => {
                    const osc = audioCtx.createOscillator();
                    const gain = audioCtx.createGain();
                    osc.type = 'sine';
                    osc.frequency.setValueAtTime(freq, now + idx * 0.22);
                    gain.gain.setValueAtTime(0.001, now + idx * 0.22);
                    gain.gain.exponentialRampToValueAtTime(0.28, now + idx * 0.22 + 0.02);
                    gain.gain.exponentialRampToValueAtTime(0.001, now + idx * 0.22 + 0.55);
                    osc.connect(gain);
                    gain.connect(audioCtx.destination);
                    osc.start(now + idx * 0.22);
                    osc.stop(now + idx * 0.22 + 0.6);
                  });
                }

                function speakFallback(ann) {
                  if (!ann) return;
                  if (ann.chimeEnabled) playChime();
                  if (!('speechSynthesis' in window)) return;
                  window.speechSynthesis.cancel();
                  const urduRoom = ann.urduRoomName || ann.roomName;
                  const urduText = 'ٹوکن نمبر ' + ann.tokenNumber + '، ' + urduRoom + ' پر تشریف لائیں';
                  const engText = 'Token number ' + ann.tokenNumber + ', please proceed to ' + ann.roomName + '.';
                  const lang = ann.voiceLanguage || 'URDU';
                  const rate = ann.voiceSpeed || 0.95;

                  const urduVoice = cachedVoices.find(v => (v.lang || '').toLowerCase().startsWith('ur'));
                  const engVoice = cachedVoices.find(v => (v.lang || '').toLowerCase().startsWith('en'));

                  const speak = (text, langCode, voiceObj) => {
                    const u = new SpeechSynthesisUtterance(text);
                    u.lang = langCode;
                    if (voiceObj) u.voice = voiceObj;
                    u.rate = rate;
                    window.speechSynthesis.speak(u);
                  };

                  setTimeout(() => {
                    if (lang === 'ENGLISH') {
                      speak(engText, 'en-US', engVoice);
                    } else if (lang === 'BILINGUAL') {
                      if (urduVoice) speak(urduText, 'ur-PK', urduVoice);
                      speak(engText, 'en-US', engVoice);
                    } else {
                      if (urduVoice) {
                        speak(urduText, 'ur-PK', urduVoice);
                      } else {
                        speak(engText, 'en-US', engVoice);
                      }
                    }
                  }, ann.chimeEnabled ? 550 : 60);
                }

                function playAnnouncement(ann) {
                  if (!ann) return;
                  if (activePlayer) {
                    try { activePlayer.pause(); } catch (_) {}
                    activePlayer = null;
                  }

                  // Prefer exact phone-synthesized WAV audio so TV sounds 100% identical to phone
                  if (ann.audioUrl) {
                    const player = new Audio(ann.audioUrl + '?t=' + Date.now());
                    activePlayer = player;
                    player.play().then(() => {
                      audioUnlocked = true;
                      document.getElementById('audioBtn').style.display = 'none';
                    }).catch(() => {
                      if (!audioUnlocked) {
                        pendingAnnouncement = ann;
                        document.getElementById('audioBtn').style.display = 'inline-block';
                      } else {
                        speakFallback(ann);
                      }
                    });
                    player.onerror = () => {
                      if (audioUnlocked) speakFallback(ann);
                    };
                  } else {
                    if (audioUnlocked) {
                      speakFallback(ann);
                    } else {
                      pendingAnnouncement = ann;
                      speakFallback(ann);
                    }
                  }
                }

                function updateClock() {
                  const d = new Date();
                  document.getElementById('clock').textContent = d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', hour12: false });
                  document.getElementById('dateText').textContent = d.toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short' });
                }
                setInterval(updateClock, 1000);
                updateClock();

                function renderState(data) {
                  if (!data || !data.clinicName) return;
                  document.getElementById('clinicName').textContent = data.clinicName;
                  const cs = data.currentServing || {};
                  document.getElementById('tokenNum').textContent = cs.tokenNumber != null ? cs.tokenNumber : '--';
                  document.getElementById('roomName').textContent = cs.roomName || '';
                  document.getElementById('catName').textContent = cs.category || 'Doctor';
                  document.getElementById('waitingCount').textContent = (data.waitingCount || 0) + ' waiting';

                  const list = document.getElementById('lastList');
                  list.innerHTML = '';
                  (data.lastCalled || []).forEach(item => {
                    const row = document.createElement('div');
                    row.className = 'last-row';
                    row.innerHTML = '<span class="last-num">' + item.tokenNumber + '</span><span class="last-arrow">→</span><span class="last-room">' + item.roomName + '</span>';
                    list.appendChild(row);
                  });

                  if (data.announcement && data.announcement.eventId !== lastEventId) {
                    lastEventId = data.announcement.eventId;
                    const panel = document.getElementById('nowPanel');
                    panel.classList.add('flash');
                    setTimeout(() => panel.classList.remove('flash'), 1400);
                    playAnnouncement(data.announcement);
                  }
                }

                function connectSse() {
                  const es = new EventSource('/events');
                  es.addEventListener('state', (e) => {
                    try { renderState(JSON.parse(e.data)); } catch (_) {}
                  });
                  es.onerror = () => {
                    es.close();
                    setTimeout(connectSse, 2500);
                  };
                }
                fetch('/api/state').then(r => r.json()).then(renderState).catch(() => {});
                connectSse();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
