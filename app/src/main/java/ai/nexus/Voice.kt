package ai.nexus

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.speech.tts.*
import com.k2fsa.sherpa.onnx.*
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import kotlin.math.*

class Vad {
    private var voiced = 0
    private var quiet = 0
    val detected get() = voiced >= 5
    fun accept(level: Double): Boolean {
        if (level > .012) {
            voiced++
            quiet = 0
        } else quiet++
        return detected && quiet > 34
    }
}
@SuppressLint("MissingPermission")
suspend fun listen(app: Context, end: () -> Boolean, active: (Boolean) -> Unit) = withContext(Dispatchers.IO) {
    check(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
        "Нет доступа к микрофону"
    }
    val mono = AudioFormat.CHANNEL_IN_MONO
    val encoding = AudioFormat.ENCODING_PCM_16BIT
    val min = AudioRecord.getMinBufferSize(16000, mono, encoding)
    check(min > 0)
    val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, mono, encoding, max(min, 6400))
    var echo: AcousticEchoCanceler? = null
    var noise: NoiseSuppressor? = null
    try {
        if (AcousticEchoCanceler.isAvailable()) echo = runCatching { AcousticEchoCanceler.create(mic.audioSessionId)?.apply { enabled = true } }.getOrNull()
        if (NoiseSuppressor.isAvailable()) noise = runCatching { NoiseSuppressor.create(mic.audioSessionId)?.apply { enabled = true } }.getOrNull()
        val vad = Vad()
        val buf = ShortArray(320)
        val pcm = FloatArray(16000 * 25)
        var pos = 0
        mic.startRecording()
        check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        active(true)
        while (pos + buf.size <= pcm.size && !end()) {
            ensureActive()
            val n = mic.read(buf, 0, buf.size)
            check(n > 0)
            var energy = 0.0
            for (i in 0 until n) {
                val v = buf[i] / 32768f
                pcm[pos++] = v
                energy += v * v
            }
            if (vad.accept(sqrt(energy / n))) break
        }
        require(vad.detected) { "Речь не обнаружена" }
        pcm.copyOf(pos)
    } finally {
        runCatching { mic.stop() }
        mic.release()
        echo?.release()
        noise?.release()
        active(false)
    }
}

class Piper(dir: File, private val speed: Float, private val volume: Float) : SpeechSynthesizer, AutoCloseable {
    private val tts = OfflineTts(null, OfflineTtsConfig().apply {
        model.numThreads = 2
        model.vits.model = File(dir, "model.onnx").path
        model.vits.tokens = File(dir, "tokens.txt").path
        model.vits.dataDir = File(dir, "espeak-ng-data").path
    })
    override suspend fun say(text: String, started: () -> Unit) = withContext(Dispatchers.IO) {
        val audio = tts.generate(text, 0, speed)
        require(audio.samples.isNotEmpty())
        ensureActive()
        val track = AudioTrack.Builder().setAudioFormat(AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(audio.sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(max(16384, AudioTrack.getMinBufferSize(audio.sampleRate,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT))).build()
        try {
            track.setVolume(volume)
            track.play()
            var offset = 0
            while (offset < audio.samples.size) {
                ensureActive()
                val wrote = track.write(audio.samples, offset, min(2048, audio.samples.size - offset), AudioTrack.WRITE_BLOCKING)
                check(wrote > 0)
                if (offset == 0) started()
                offset += wrote
            }
            withTimeout(60000) { while (track.playbackHeadPosition < offset) delay(20) }
        } finally { track.release() }
    }
    override fun close() = tts.release()
}

class LocalSpeech(app: Context, private val language: String, private val rate: Float, private val volume: Float) :
    SpeechSynthesizer, AutoCloseable {
    private val ready = CompletableDeferred<Int>()
    private val tts = TextToSpeech(app) { ready.complete(it) }
    override suspend fun say(text: String, started: () -> Unit) {
        check(withTimeout(8000) { ready.await() } == TextToSpeech.SUCCESS)
        val voice = tts.voices?.firstOrNull {
            it.locale.language == Locale.forLanguageTag(language).language && !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        } ?: error("Нет установленного офлайн-голоса $language")
        check(tts.setVoice(voice) == TextToSpeech.SUCCESS && tts.voice?.name == voice.name)
        tts.setSpeechRate(rate)
        val done = CompletableDeferred<Boolean>()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = started()
            override fun onDone(id: String?) { done.complete(true) }
            @Deprecated("Android callback")
            override fun onError(id: String?) { done.complete(false) }
        })
        val args = android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        check(tts.speak(text, TextToSpeech.QUEUE_FLUSH, args, "nexus") == TextToSpeech.SUCCESS)
        check(withTimeout(90000) { done.await() })
    }
    override fun close() { tts.stop(); tts.shutdown() }
}
