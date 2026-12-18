package com.example.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.data.model.CallAnnouncementEvent
import com.example.data.model.VoiceLanguage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class AnnouncementEngine(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var playTts: TextToSpeech? = null
    private var isPlayTtsReady = false

    private var synthTts: TextToSpeech? = null
    private var isSynthTtsReady = false

    private var urduLocale: Locale? = null
    private var lastAppliedLocale: Locale? = null
    private var activeAnnouncementJob: Job? = null
    private var activeMediaPlayer: MediaPlayer? = null

    private val synthMutex = Mutex()
    private val playUtteranceWaiters = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val synthUtteranceWaiters = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    private val _lastAnnouncementCaption = MutableStateFlow<String?>(null)
    val lastAnnouncementCaption: StateFlow<String?> = _lastAnnouncementCaption.asStateFlow()

    private val _isUrduVoiceAvailable = MutableStateFlow(false)
    val isUrduVoiceAvailable: StateFlow<Boolean> = _isUrduVoiceAvailable.asStateFlow()

    init {
        try {
            playTts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    isPlayTtsReady = true
                    refreshVoiceAvailability()
                    playTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            utteranceId?.let { playUtteranceWaiters.remove(it)?.complete(Unit) }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            utteranceId?.let { playUtteranceWaiters.remove(it)?.complete(Unit) }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            utteranceId?.let { playUtteranceWaiters.remove(it)?.complete(Unit) }
                        }
                    })
                } else {
                    isPlayTtsReady = false
                    _isUrduVoiceAvailable.value = false
                }
            }

            synthTts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    isSynthTtsReady = true
                    synthTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            utteranceId?.let { synthUtteranceWaiters.remove(it)?.complete(true) }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            utteranceId?.let { synthUtteranceWaiters.remove(it)?.complete(false) }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            utteranceId?.let { synthUtteranceWaiters.remove(it)?.complete(false) }
                        }
                    })
                } else {
                    isSynthTtsReady = false
                }
            }
        } catch (_: Exception) {
            isPlayTtsReady = false
            isSynthTtsReady = false
        }
    }

    fun refreshVoiceAvailability() {
        val engine = playTts ?: return
        val pkLocale = Locale.forLanguageTag("ur-PK")
        val urLocale = Locale.forLanguageTag("ur")
        val detected = when {
            engine.isLanguageAvailable(pkLocale) >= TextToSpeech.LANG_AVAILABLE -> pkLocale
            engine.isLanguageAvailable(urLocale) >= TextToSpeech.LANG_AVAILABLE -> urLocale
            else -> null
        }
        urduLocale = detected
        _isUrduVoiceAvailable.value = detected != null
        if (detected != null && lastAppliedLocale == null) {
            runCatching {
                engine.language = detected
                lastAppliedLocale = detected
            }
        }
    }

    fun openInstallTtsData(context: Context) {
        try {
            val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    fun playChimeOnly() {
        scope.launch {
            playSynthesizedChime()
        }
    }

    /**
     * Synthesizes the exact phone TTS announcement (plus chime if enabled) into a single WAV byte array
     * so connected Smart TVs and paired Android TVs play the 100% identical voice as the phone.
     */
    suspend fun synthesizeAnnouncementWav(event: CallAnnouncementEvent): ByteArray? =
        synthMutex.withLock {
            if (!isSynthTtsReady) return@withLock null
            val engine = synthTts ?: return@withLock null

            val spokenUrduRoom = event.urduRoomName.ifBlank { event.roomName }
            val urduScript = "ٹوکن نمبر ${event.tokenNumber}، $spokenUrduRoom پر تشریف لائیں"
            val englishScript = "Token number ${event.tokenNumber}, please proceed to ${event.roomName}."

            return@withLock withContext(Dispatchers.IO) {
                try {
                    engine.setSpeechRate(event.voiceSpeed.coerceIn(0.6f, 1.4f))
                    val segments = mutableListOf<WavData>()
                    val localeUrdu = urduLocale

                    when (event.voiceLanguage) {
                        VoiceLanguage.URDU -> {
                            val wav = if (localeUrdu != null) {
                                synthSegment(engine, urduScript, localeUrdu)
                            } else {
                                synthSegment(engine, englishScript, Locale.US)
                            }
                            if (wav != null) segments.add(wav)
                        }

                        VoiceLanguage.ENGLISH -> {
                            val wav = synthSegment(engine, englishScript, Locale.US)
                            if (wav != null) segments.add(wav)
                        }

                        VoiceLanguage.BILINGUAL -> {
                            if (localeUrdu != null) {
                                synthSegment(engine, urduScript, localeUrdu)?.let { segments.add(it) }
                            }
                            synthSegment(engine, englishScript, Locale.US)?.let { segments.add(it) }
                        }
                    }

                    if (segments.isEmpty()) return@withContext null

                    val targetSampleRate = segments.first().sampleRate
                    val targetChannels = segments.first().channels
                    val outPcm = ByteArrayOutputStream()

                    if (event.chimeEnabled) {
                        outPcm.write(generateChimePcm(targetSampleRate, targetChannels))
                        val gapSamples = (targetSampleRate * 0.12).toInt() * targetChannels * 2
                        outPcm.write(ByteArray(gapSamples))
                    }

                    segments.forEachIndexed { index, seg ->
                        if (index > 0) {
                            val pauseBytes = (targetSampleRate * 0.18).toInt() * targetChannels * 2
                            outPcm.write(ByteArray(pauseBytes))
                        }
                        if (seg.sampleRate == targetSampleRate && seg.channels == targetChannels) {
                            outPcm.write(seg.pcmBytes)
                        } else {
                            outPcm.write(
                                resampleMonoOrStereoPcm(
                                    seg.pcmBytes,
                                    seg.sampleRate,
                                    seg.channels,
                                    targetSampleRate,
                                    targetChannels
                                )
                            )
                        }
                    }

                    wrapWavHeader(outPcm.toByteArray(), targetSampleRate, targetChannels)
                } catch (_: Exception) {
                    null
                }
            }
        }

    private suspend fun synthSegment(
        engine: TextToSpeech,
        text: String,
        locale: Locale
    ): WavData? {
        val tempFile = File.createTempFile("clinic_tts_", ".wav", appContext.cacheDir)
        val utteranceId = "synth_${System.nanoTime()}"
        val deferred = CompletableDeferred<Boolean>()
        synthUtteranceWaiters[utteranceId] = deferred

        return try {
            engine.language = locale
            val params = Bundle()
            val status = engine.synthesizeToFile(text, params, tempFile, utteranceId)
            if (status != TextToSpeech.SUCCESS) {
                synthUtteranceWaiters.remove(utteranceId)
                return null
            }
            val ok = withTimeoutOrNull(3500L) { deferred.await() } ?: false
            if (!ok || !tempFile.exists() || tempFile.length() < 44L) {
                null
            } else {
                parseWav(tempFile.readBytes())
            }
        } catch (_: Exception) {
            synthUtteranceWaiters.remove(utteranceId)
            null
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    fun announce(event: CallAnnouncementEvent, playAudio: Boolean) {
        val spokenUrduRoom = event.urduRoomName.ifBlank { event.roomName }
        val urduScript = "ٹوکن نمبر ${event.tokenNumber}، $spokenUrduRoom پر تشریف لائیں"
        val englishScript = "Token number ${event.tokenNumber}, please proceed to ${event.roomName}."

        _lastAnnouncementCaption.value = when (event.voiceLanguage) {
            VoiceLanguage.URDU -> urduScript
            VoiceLanguage.ENGLISH -> englishScript
            VoiceLanguage.BILINGUAL -> "$urduScript  •  $englishScript"
        }

        if (!playAudio) return

        activeAnnouncementJob?.cancel()
        stopActiveMediaPlayer()

        activeAnnouncementJob = scope.launch {
            // If this is a paired Android TV receiving an announcement from a remote phone,
            // play the exact phone-synthesized WAV first!
            if (!event.remoteAudioUrl.isNullOrBlank()) {
                val playedRemote = playRemoteWav(event.remoteAudioUrl)
                if (playedRemote) return@launch
            }

            if (event.chimeEnabled) {
                playSynthesizedChime()
                delay(120)
            }

            if (!isPlayTtsReady) return@launch
            refreshVoiceAvailability()
            val engine = playTts ?: return@launch
            engine.setSpeechRate(event.voiceSpeed.coerceIn(0.6f, 1.4f))

            when (event.voiceLanguage) {
                VoiceLanguage.URDU -> {
                    val locale = urduLocale
                    if (locale != null) {
                        speakAndWait(engine, urduScript, locale, queueFlush = true)
                    } else {
                        speakAndWait(engine, englishScript, Locale.US, queueFlush = true)
                    }
                }

                VoiceLanguage.ENGLISH -> {
                    speakAndWait(engine, englishScript, Locale.US, queueFlush = true)
                }

                VoiceLanguage.BILINGUAL -> {
                    val locale = urduLocale
                    if (locale != null) {
                        speakAndWait(engine, urduScript, locale, queueFlush = true)
                        delay(150)
                    }
                    speakAndWait(engine, englishScript, Locale.US, queueFlush = (locale == null))
                }
            }
        }
    }

    private suspend fun playRemoteWav(url: String): Boolean = withContext(Dispatchers.IO) {
        val completion = CompletableDeferred<Boolean>()
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener { it.start() }
                setOnCompletionListener {
                    it.release()
                    completion.complete(true)
                }
                setOnErrorListener { player, _, _ ->
                    runCatching { player.release() }
                    completion.complete(false)
                    true
                }
            }
            activeMediaPlayer = mp
            mp.prepareAsync()
            withTimeoutOrNull(10_000L) { completion.await() } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun stopActiveMediaPlayer() {
        runCatching {
            activeMediaPlayer?.stop()
            activeMediaPlayer?.release()
        }
        activeMediaPlayer = null
    }

    private suspend fun speakAndWait(
        engine: TextToSpeech,
        text: String,
        locale: Locale,
        queueFlush: Boolean
    ) {
        val utteranceId = "clinic_utt_${System.nanoTime()}"
        val deferred = CompletableDeferred<Unit>()
        playUtteranceWaiters[utteranceId] = deferred

        try {
            if (lastAppliedLocale != locale) {
                engine.language = locale
                lastAppliedLocale = locale
                delay(60L)
            }
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val mode = if (queueFlush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = engine.speak(text, mode, params, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                playUtteranceWaiters.remove(utteranceId)
                return
            }
            withTimeoutOrNull(7000L) {
                deferred.await()
            }
        } catch (_: Exception) {
            playUtteranceWaiters.remove(utteranceId)
        }
    }

    private suspend fun playSynthesizedChime() = withContext(Dispatchers.Default) {
        var track: AudioTrack? = null
        try {
            val sampleRate = 22050
            val pcmBytes = generateChimePcm(sampleRate, channels = 1)
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcmBytes.size)
                .build()

            track.write(pcmBytes, 0, pcmBytes.size)
            track.play()
            delay(650L)
        } catch (_: Exception) {
        } finally {
            try {
                track?.stop()
                track?.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun generateChimePcm(sampleRate: Int, channels: Int): ByteArray {
        val durationSeconds = 0.65
        val totalFrames = (sampleRate * durationSeconds).toInt()
        val splitFrame = (sampleRate * 0.22).toInt()
        val buf = ByteBuffer.allocate(totalFrames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until totalFrames) {
            val sampleVal = if (i < splitFrame) {
                val t = i.toDouble() / sampleRate
                val attack = (i.toDouble() / (sampleRate * 0.015)).coerceAtMost(1.0)
                val decay = exp(-t * 6.5)
                val fundamental = sin(2.0 * PI * 783.99 * t)
                val harmonic = 0.35 * sin(2.0 * PI * 1567.98 * t)
                (fundamental + harmonic) * attack * decay
            } else {
                val t = (i - splitFrame).toDouble() / sampleRate
                val attack = ((i - splitFrame).toDouble() / (sampleRate * 0.015)).coerceAtMost(1.0)
                val decay = exp(-t * 5.0)
                val fundamental = sin(2.0 * PI * 987.77 * t)
                val harmonic = 0.30 * sin(2.0 * PI * 1975.53 * t)
                (fundamental + harmonic) * attack * decay
            }
            val pcmShort = (sampleVal * 0.42 * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            repeat(channels) {
                buf.putShort(pcmShort)
            }
        }
        return buf.array()
    }

    private data class WavData(
        val sampleRate: Int,
        val channels: Int,
        val pcmBytes: ByteArray
    )

    private fun parseWav(bytes: ByteArray): WavData? {
        if (bytes.size < 44) return null
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null

        var pos = 12
        var sampleRate = 22050
        var channels = 1
        var pcm: ByteArray? = null

        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(pos + 4)
            val dataStart = pos + 8
            if (chunkSize < 0 || dataStart + chunkSize > bytes.size) break

            when (chunkId) {
                "fmt " -> {
                    if (chunkSize >= 16) {
                        channels = bb.getShort(dataStart + 2).toInt().coerceAtLeast(1)
                        sampleRate = bb.getInt(dataStart + 4).coerceAtLeast(8000)
                    }
                }
                "data" -> {
                    pcm = bytes.copyOfRange(dataStart, dataStart + chunkSize)
                }
            }
            pos = dataStart + chunkSize + (chunkSize and 1)
        }

        return pcm?.let { WavData(sampleRate, channels, it) }
    }

    private fun resampleMonoOrStereoPcm(
        src: ByteArray,
        srcRate: Int,
        srcChannels: Int,
        dstRate: Int,
        dstChannels: Int
    ): ByteArray {
        val srcFrames = src.size / (srcChannels * 2)
        if (srcFrames <= 0) return ByteArray(0)
        val dstFrames = ((srcFrames.toLong() * dstRate) / srcRate).toInt().coerceAtLeast(1)
        val inBuf = ByteBuffer.wrap(src).order(ByteOrder.LITTLE_ENDIAN)
        val outBuf = ByteBuffer.allocate(dstFrames * dstChannels * 2).order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until dstFrames) {
            val srcIdx = ((i.toLong() * srcFrames) / dstFrames).toInt().coerceIn(0, srcFrames - 1)
            val sample = inBuf.getShort(srcIdx * srcChannels * 2)
            repeat(dstChannels) {
                outBuf.putShort(sample)
            }
        }
        return outBuf.array()
    }

    private fun wrapWavHeader(pcmBytes: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        val byteRate = sampleRate * channels * 2
        val blockAlign = channels * 2
        val totalDataLen = pcmBytes.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1.toShort())
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(16.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmBytes.size)

        val combined = ByteArray(44 + pcmBytes.size)
        System.arraycopy(header.array(), 0, combined, 0, 44)
        System.arraycopy(pcmBytes, 0, combined, 44, pcmBytes.size)
        return combined
    }

    fun release() {
        activeAnnouncementJob?.cancel()
        stopActiveMediaPlayer()
        playUtteranceWaiters.clear()
        synthUtteranceWaiters.clear()
        runCatching {
            playTts?.stop()
            playTts?.shutdown()
            synthTts?.stop()
            synthTts?.shutdown()
        }
        playTts = null
        synthTts = null
    }
}
