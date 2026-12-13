package ai.nexus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.Html
import android.util.Xml
import androidx.room.withTransaction
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.*
import java.util.zip.ZipInputStream
import kotlinx.coroutines.*
import org.xmlpull.v1.XmlPullParser

interface MemoryStore { suspend fun recall(text: String): List<Memo> }
interface KnowledgeStore { suspend fun search(text: String, subject: String = ""): List<Hit> }
fun terms(text: String) = Regex("[\\p{L}\\p{N}]{2,40}").findAll(text.lowercase())
    .map { it.value }.filterNot { it in setOf("что","как","это","такое","the","what","is","про","для","или") }
    .distinct().take(12).toList()
fun rank(hits: List<Hit>, terms: List<String>) = hits.sortedByDescending { hit ->
    val words = hit.body.lowercase()
    terms.count { words.contains(it) }
}.take(3)

class Library(private val app: Nexus) : KnowledgeStore, MemoryStore {
    private val dao = app.db.records()
    private fun query(keys: List<String>) = keys.joinToString(" OR ") { "$it*" }
    override suspend fun recall(text: String): List<Memo> {
        val keys = terms(text)
        return if (keys.isEmpty()) emptyList() else dao.memory(query(keys))
    }
    override suspend fun search(text: String, subject: String): List<Hit> {
        val keys = terms(text)
        if (keys.isEmpty()) return emptyList()
        return rank(dao.hits(query(keys), subject), keys)
    }
    suspend fun index(doc: Doc, pages: List<Pair<Int,String>>) {
        require(pages.sumOf { it.second.length } <= 1_500_000)
        app.db.withTransaction {
            val id = if (doc.id == 0L) dao.add(doc) else doc.id.also { dao.clearChunks(it) }
            val parts = pages.flatMap { (page, body) ->
                body.chunked(600).filter(String::isNotBlank).map { Chunk(id, page, it) }
            }
            require(parts.isNotEmpty()) { "Нет текста. Для скана нужен OCR" }
            parts.chunked(64).forEach { currentCoroutineContext().ensureActive(); dao.insert(it) }
        }
    }
    suspend fun read(uri: Uri): List<Pair<Int, String>> {
        val ext = app.label(uri).substringAfterLast('.').lowercase()
        val bytes = ByteArrayOutputStream()
        requireNotNull(app.contentResolver.openInputStream(uri)).use { it.copyBounded(bytes, 8 * MB) }
        val data = bytes.toByteArray()
        if (ext == "pdf") {
            PDFBoxResourceLoader.init(app)
            return PDDocument.load(data).use { doc ->
                require(!doc.isEncrypted && doc.numberOfPages <= 120)
                val stripper = PDFTextStripper()
                var size = 0
                (1..doc.numberOfPages).map { p ->
                    currentCoroutineContext().ensureActive()
                    stripper.startPage = p
                    stripper.endPage = p
                    val body = stripper.getText(doc)
                    size += body.length
                    require(size <= 1_500_000)
                    p to body
                }
            }
        }
        val body = when (ext) {
            "docx" -> docx(data)
            "html","htm" -> Html.fromHtml(data.decodeToString(), Html.FROM_HTML_MODE_COMPACT).toString()
            "txt","md","csv" -> data.decodeToString(throwOnInvalidSequence = true)
            else -> error("TXT, MD, CSV, HTML, DOCX, PDF")
        }
        require(body.length <= 1_500_000)
        return listOf(0 to body)
    }
}

suspend fun docx(data: ByteArray): String {
    ZipInputStream(data.inputStream()).use { zip ->
        var budget = 12 * MB
        repeat(512) {
            val entry = zip.nextEntry ?: error("DOCX: нет document.xml")
            val xml = ByteArrayOutputStream()
            budget -= zip.copyBounded(xml, budget)
            if (entry.name == "word/document.xml") {
                val source = xml.toString("UTF-8")
                require("<!DOCTYPE" !in source && "<!ENTITY" !in source)
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
                parser.setInput(source.reader())
                return buildString {
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        require(parser.depth < 100 && length < 1_500_000)
                        if (parser.eventType == XmlPullParser.TEXT) append(parser.text)
                        if (parser.eventType == XmlPullParser.END_TAG && parser.name == "p") appendLine()
                    }
                }
            }
        }
    }
    error("DOCX: слишком много элементов")
}

fun loadImage(context: Context, uri: Uri): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth in 1..20000 && options.outHeight in 1..20000)
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2
    options.inJustDecodeBounds = false
    return requireNotNull(context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) })
}
fun ocr(bitmap: Bitmap, dir: File, language: String): String {
    val api = TessBaseAPI()
    try {
        check(api.init(dir.path + "/", language)) { "Tesseract: $language" }
        api.setImage(bitmap.copy(Bitmap.Config.ARGB_8888, false))
        return api.utF8Text.orEmpty().trim().also { require(it.isNotEmpty()) { "Нет текста" } }
    } finally { api.end() }
}
