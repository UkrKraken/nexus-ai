package ai.nexus

import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

// Portable backup. The derived AES key and passphrase are never written to the app's storage.
object Archive {
    private const val prefix = "NEXUS-GCM-1:"
    private fun cipher(pass: String, salt: ByteArray, iv: ByteArray, mode: Int): Cipher {
        require(pass.length in 10..256)
        val spec = PBEKeySpec(pass.toCharArray(),salt,310000,256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key,"AES"), GCMParameterSpec(128,iv))
            key.fill(0)
            updateAAD(prefix.toByteArray())
        }
    }
    fun seal(json: String, pass: String): String {
        if (pass.isEmpty()) return json
        val rng = SecureRandom()
        val salt = ByteArray(16).also(rng::nextBytes)
        val iv = ByteArray(12).also(rng::nextBytes)
        val data = cipher(pass,salt,iv,Cipher.ENCRYPT_MODE).doFinal(json.toByteArray())
        return prefix + Base64.encodeToString(salt + iv + data,Base64.NO_WRAP)
    }
    fun open(text: String, pass: String): String {
        if (!text.startsWith(prefix)) {
            require(pass.isEmpty())
            return text
        }
        val bytes = Base64.decode(text.drop(prefix.length),Base64.NO_WRAP)
        require(bytes.size > 44)
        return cipher(pass,bytes.copyOfRange(0,16),bytes.copyOfRange(16,28),Cipher.DECRYPT_MODE)
            .doFinal(bytes,28,bytes.size-28).decodeToString()
    }
}
suspend fun Assistant.backup(pass: String) {
    need("files")
    val memories = JSONArray()
    val chats = JSONArray()
    var total = 0
    dao.memories().first().forEach {
        total += it.body.length
        require(total < 1_500_000)
        memories.put(JSONArray().put(it.kind).put(it.body))
    }
    dao.chats().first().forEach { c ->
        val messages = JSONArray()
        dao.messages(c.id).first().forEach {
            total += it.body.length
            require(total < 1_500_000)
            messages.put(JSONArray().put(it.role).put(it.body))
        }
        chats.put(JSONArray().put(c.title).put(messages))
    }
    val json = JSONObject().put("schema",1).put("memories",memories).put("chats",chats).toString()
    require(json.toByteArray().size < 6*MB)
    export = "nexus.backup" to Archive.seal(json,pass)
}
suspend fun Assistant.restore(uri: Uri, pass: String) {
    need("files")
    val raw = ByteArrayOutputStream()
    requireNotNull(app.contentResolver.openInputStream(uri)).use { it.copyBounded(raw,9 * MB) }
    val obj = JSONObject(Archive.open(raw.toString("UTF-8"),pass))
    require(obj.getInt("schema")==1)
    val mem = obj.getJSONArray("memories")
    val chats = obj.getJSONArray("chats")
    require(mem.length() <= 10000 && chats.length() <= 10000)
    var budget = 50000
    app.db.withTransaction {
        repeat(mem.length()) { i ->
            val row = mem.getJSONArray(i)
            val kind = row.getString(0)
            val body = row.getString(1)
            require(kind.length <= 32 && body.length in 1..500)
            dao.save(Memo(kind,body))
        }
        repeat(chats.length()) { i ->
            val row = chats.getJSONArray(i)
            val name = row.getString(0)
            require(name.length <= 64)
            val id = dao.add(Chat(name))
            val list = row.getJSONArray(1)
            budget -= list.length()
            require(budget >= 0)
            repeat(list.length()) { j ->
                val msg = list.getJSONArray(j)
                val role = msg.getString(0)
                val body = msg.getString(1)
                require(role in setOf("user","assistant") && body.length <= 100000)
                dao.add(Message(id,role,body))
            }
        }
    }
    status = "✓"
}
