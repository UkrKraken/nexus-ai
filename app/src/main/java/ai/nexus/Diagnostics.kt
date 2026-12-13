package ai.nexus

import android.Manifest
import android.graphics.*
import android.os.*
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.*

val modules = listOf("llm","chat","asr","tts","hands","memory","rag","ocr","calculator","gps","map","address","route","reminder","files","privacy","resources")

fun Assistant.device(): String {
    val mem = cpu.memory()
    val rss = File("/proc/self/status").useLines { lines -> lines.firstOrNull { it.startsWith("VmRSS:") } }
    return "NEXUS " + BuildConfig.VERSION_NAME + " · Android " + Build.VERSION.RELEASE + " · " +
        Build.SUPPORTED_ABIS.first() + "\nRAM " + (mem.availMem shr 20) + "/" + (mem.totalMem shr 20) +
        " MiB · PSS " + Debug.getPss()/1024 + " MiB\n" + rss + " · thermal " + cpu.thermal() + " · CPU °C —"
}
fun Assistant.report(): String {
    val list = JSONArray()
    modules.forEach { module ->
        val c = result(module)
        list.put(JSONObject().put("module",module).put("automatic",c.status).put("ms",c.ms)
            .put("manual",c.manual).put("log",c.note).put("disabled",c.disabled))
    }
    return JSONObject().put("device",device()).put("model_sha256",pack("llm")?.sha ?: "-")
        .put("generation",metrics).put("voice",speechMetrics).put("tests",list).toString(2)
}
fun Assistant.missing(module: String): String? = when (module) {
    "llm","asr" -> if (pack(module)==null) module else null
    "ocr" -> if (pack(get("ocrLang","rus"))==null) "traineddata" else null
    "address","map","route" -> if (pack("map")==null) "NEXUS1" else null
    else -> null
}
fun Assistant.result(module: String) = checks.find { it.module == module } ?: Check(module,
    if (missing(module) != null) "NOT_CONFIGURED" else "NOT_TESTED")

fun Assistant.diagnose(module: String) = launchTask {
    val before = result(module)
    val start = SystemClock.elapsedRealtime()
    val running = before.copy(status = "RUNNING",note = "",ms = 0)
    dao.save(running)
    var final = running.copy(status = "SKIPPED")
    try {
        val reason = missing(module)
        final = when {
            reason != null -> final.copy(status = "NOT_CONFIGURED",note = reason)
            module == "hands" -> final.copy(note = "Manual · 2 turns")
            else -> {
                val log = probe(module)
                final.copy(status = "PASS",note = log)
            }
        }
    } catch (e: CancellationException) { throw e }
    catch (e: Throwable) {
        final = final.copy(status = "FAIL", note = e.javaClass.simpleName)
        status = e.message.orEmpty().take(150)
    } finally { withContext(NonCancellable) { dao.save(final.copy(ms = SystemClock.elapsedRealtime()-start)) } }
}
private suspend fun Assistant.probe(module: String): String {
    need(module)
    when (module) {
        "llm" -> {
            var size = 0
            cpu.generate(files.data(required("llm")), "Answer briefly.", "2 + 2?", Params(limit = 24)) { size += it.size }
            check(size > 0)
            return "Nonempty token stream"
        }
        "chat","memory","rag","reminder" -> {
            val db = Room.inMemoryDatabaseBuilder(app,LocalDb::class.java).build()
            try {
                val temp = db.records()
                when (module) {
                    "chat" -> {
                        val id = temp.add(Chat("test"))
                        temp.add(Message(id,"user","Nexus"))
                        check(temp.messages(id).first().single().body == "Nexus")
                    }
                    "memory" -> {
                        temp.save(Memo("fact","Янтарь"))
                        temp.drop(temp.memory("Янтарь").single())
                        check(temp.memory("Янтарь").isEmpty())
                    }
                    "rag" -> {
                        val id = temp.add(Doc("test","school"))
                        temp.insert(listOf(Chunk(id,3,"Аврора")))
                        check(temp.hits("Аврора","school").single().page == 3)
                    }
                    else -> {
                        check(app.notificationsAllowed())
                        val id = temp.add(Reminder("test",1,false))
                        check(temp.reminder(id)?.body == "test")
                        return "DB + permission only"
                    }
                }
            } finally { db.close() }
            return "Room"
        }
        "asr" -> { check(recognize().isNotBlank()); return "Nonempty ASR" }
        "tts" -> { testSpeech(); return "Synthesis completed" }
        "ocr" -> {
            val lang = get("ocrLang","rus")
            val bmp = Bitmap.createBitmap(600,200,Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply { drawColor(Color.WHITE); drawText("12345",60f,140f,Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 110f }) }
            check("12345" in ocr(bmp,files.directory(required(lang)),lang))
        }
        "calculator" -> check(Calculator("2*(3+4)^2").value()==98.0)
        "gps" -> check(fix(app).hasAccuracy())
        "map" -> { check(map().ways.isNotEmpty()); return "Graph loaded" }
        "address" -> { val key = map().places.first().label; check(map().search(key).isNotEmpty()) }
        "route" -> {
            val m = map()
            val w = m.ways.first { it[0] != it[1] }
            check(m.route(m.nodes[w[0]],m.nodes[w[1]]).meters > 0)
        }
        "files" -> {
            val f = File.createTempFile("probe",".txt",app.cacheDir)
            try { f.writeText("NEXUS"); check(f.readText()=="NEXUS") } finally { f.delete() }
            return "Private file round-trip"
        }
        "privacy" -> { check(!app.granted(Manifest.permission.INTERNET)); return "No INTERNET" }
        "resources" -> cpu.exclusive { check(cpu.available() > 0) }
        else -> error(module)
    }
    return "OK"
}
