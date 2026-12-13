package ai.nexus

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.*
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.*

const val MB = 1048576L
val ocrHashes = mapOf(
    "rus" to "681be2c2bead1bc7bd235df88c44e8e60ae73ae866840c0ad4e3b4c247bd37c2",
    "ukr" to "640c9fbda1ac45d1c88741ef01c688c337559c37f563c36e62e7e5f990a60893",
    "eng" to "daa0c97d651c19fba3b25e81317cd697e9908c8208090c94c3905381c23fc047")
val whisperHashes = setOf("bd577a113a864445d4c299885e0cb97d4ba92b5f", "465707469ff3a37a2b9b8d8f89f2f99de7299dac")
fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }
fun Context.label(uri: Uri): String = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
    null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }?.take(120) ?: "file"

fun checkSpace(size: Long, max: Long, available: Long) {
    require(size <= max && available > 64 * MB) { "Недостаточно места или превышен лимит" }
}
suspend fun InputStream.copyBounded(out: OutputStream, max: Long, tick: (Long) -> Unit = {}): Long {
    val buffer = ByteArray(65536)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val n = read(buffer)
        if (n < 0) return total
        total += n
        require(total <= max) { "Слишком большой файл" }
        out.write(buffer, 0, n)
        tick(total)
    }
}

class Packages(val app: Context, val cpu: Cpu) {
    private val root = File(app.filesDir, "packages").apply { mkdirs() }
    fun directory(p: Pack) = File(root, p.sha)
    fun data(p: Pack) = File(directory(p), "data")

    suspend fun install(kind: String, uri: Uri, expected: String, progress: (Long) -> Unit): Pack {
        val tmp = java.nio.file.Files.createTempDirectory(root.toPath(), "stage").toFile()
        try {
            val name = app.label(uri).replace(Regex("[^\\p{L}\\d._ -]"), "_")
            val max = when (kind) {
                "llm" -> 3000 * MB
                "asr" -> 160 * MB
                "map" -> 32 * MB
                "voice" -> 180 * MB
                else -> 32 * MB
            }
            val sha = MessageDigest.getInstance("SHA-256")
            val legacy = MessageDigest.getInstance("SHA-1")
            val file = File(tmp, "data")
            val count = requireNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                file.outputStream().use { out ->
                    val digest = java.security.DigestOutputStream(java.security.DigestOutputStream(out, sha), legacy)
                    input.copyBounded(digest, max) { checkSpace(it, max, root.usableSpace); progress(it) }
                }
            }
            val hash = sha.hex()
            require(expected.isBlank() || hash.equals(expected.trim(), true)) { "SHA-256" }
            when (kind) {
                "llm" -> {
                    require(count > 100 * MB) { "GGUF: меньше 100 MiB" }
                    require(file.inputStream().use { DataInputStream(it).readInt() } == 0x47475546) { "GGUF" }
                    cpu.exclusive { Native.inspect(file.path.toByteArray()) }
                }
                "asr" -> require(legacy.hex() in whisperHashes) { "Нужен оригинальный ggml-tiny.bin или ggml-base.bin" }
                "voice" -> unpackVoice(file, tmp)
                "map" -> Region.load(file)
                else -> {
                    require(ocrHashes[kind] == hash) { "Нужен $kind.traineddata из tessdata 4.1.0" }
                    File(tmp, "tessdata").mkdir()
                    check(file.renameTo(File(tmp, "tessdata/$kind.traineddata")))
                }
            }
            currentCoroutineContext().ensureActive()
            val target = File(root, hash)
            if (!target.exists()) check(tmp.renameTo(target))
            return Pack("$kind · $name · " + hash.take(10), kind, count, hash)
        } finally { tmp.deleteRecursively() }
    }
    private suspend fun unpackVoice(file: File, tmp: File) {
        var left = 280 * MB
        var entries = 0
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                require(++entries <= 2048 && e.name.length <= 240)
                if (e.isDirectory) continue
                val path = e.name
                require(path == "model.onnx" || path == "tokens.txt" || path.startsWith("espeak-ng-data/"))
                require(path.split('/').none { it == ".." || it == "." || it.isBlank() })
                val dest = File(tmp, path)
                require(!dest.exists() && dest.canonicalPath.startsWith(tmp.canonicalPath + "/"))
                dest.parentFile!!.mkdirs()
                left -= dest.outputStream().use { zip.copyBounded(it, left) }
            }
        }
        require(File(tmp, "model.onnx").length() > MB && File(tmp, "tokens.txt").length() > 0 &&
            File(tmp, "espeak-ng-data/phondata").isFile) { "Некорректный пакет Piper" }
        file.delete()
    }
}
