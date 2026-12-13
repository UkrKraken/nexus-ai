package ai.nexus

import android.app.ActivityManager
import android.content.Context
import android.os.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Phase { IDLE, LISTENING, TRANSCRIBING, THINKING, SPEAKING, INTERRUPTED, ERROR }

data class Params(val context: Int = 2048, val limit: Int = 256, val threads: Int = 3,
                  val temperature: Float = .65f, val topP: Float = .9f)
fun interface Sink { fun piece(data: ByteArray) }
object Native {
    init { System.loadLibrary("nexus") }
    external fun abort(value: Boolean)
    external fun inspect(path: ByteArray)
    external fun generate(path: ByteArray, system: ByteArray, input: ByteArray, context: Int,
                          limit: Int, threads: Int, temperature: Float, top: Float, sink: Sink)
    external fun transcribe(path: ByteArray, samples: FloatArray, language: ByteArray, threads: Int): ByteArray
}

interface LlmEngine {
    suspend fun generate(file: File, system: String, user: String, params: Params, sink: Sink)
}
interface SpeechRecognizer {
    suspend fun recognize(file: File, pcm: FloatArray, lang: String): String
}
interface SpeechSynthesizer {
    suspend fun say(text: String, started: () -> Unit)
}
interface ResourceManager {
    suspend fun <T> exclusive(action: suspend () -> T): T
    fun available(): Long
}
fun contextSize(request: Int, availableMb: Long) =
    if (availableMb < 1800) minOf(request, 1024) else request.coerceIn(1024, 4096)

class Cpu(private val app: Context) : LlmEngine, SpeechRecognizer, ResourceManager {
    companion object { private val lock = Mutex() }
    fun memory() = ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    override fun available() = memory().availMem shr 20
    fun thermal() = if (Build.VERSION.SDK_INT >= 29) app.getSystemService(PowerManager::class.java).currentThermalStatus else -1
    override suspend fun <T> exclusive(action: suspend () -> T): T = withContext(Dispatchers.Default) {
        lock.withLock {
            check(thermal() < 4 && !memory().lowMemory) { "Система ограничивает ресурсы" }
            Native.abort(false)
            // Cancellation must be visible even while the calling thread is inside JNI.
            coroutineScope {
                val watcher = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { Native.abort(true) }
                }
                try { action() } finally { watcher.cancel() }
            }
        }
    }
    override suspend fun generate(file: File, system: String, user: String, params: Params, sink: Sink) = exclusive {
        require(available() > (file.length() shr 20) + 384) { "Недостаточно доступной RAM" }
        Native.generate(file.path.toByteArray(), system.toByteArray(), user.toByteArray(),
            params.context, params.limit, params.threads, params.temperature, params.topP, sink)
    }
    override suspend fun recognize(file: File, pcm: FloatArray, lang: String) = exclusive {
        Native.transcribe(file.path.toByteArray(), pcm, lang.toByteArray(), 3).decodeToString().trim()
    }
}

fun plain(text: String) = text.replace(Regex("(?s)\u0060\u0060\u0060.*?\u0060\u0060\u0060|<[^>]*>|[*_#\u0060|~]"), "").trim()
fun visible(text: String): String = text.replace(Regex("(?s)<think>.*?(</think>|$)"), "")
    .replace(Regex("<[^>]*$"), "").trimStart()
fun escaped(text: String) = text.replace("<|", "‹|").replace('\u0000', ' ')
