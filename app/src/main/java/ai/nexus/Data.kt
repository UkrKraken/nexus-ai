package ai.nexus

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.*

val Context.preferences by preferencesDataStore("settings")

class Nexus : Application() {
    private val unicodeSearch = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // The generated Room delegate recreates external-content sync triggers after migration.
            assets.open("migration_1_2.sql").bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() }.forEach { db.execSQL(it) }
            }
        }
    }
    val db by lazy {
        Room.databaseBuilder(this, LocalDb::class.java, "nexus.db").addMigrations(unicodeSearch).build()
    }
}

@Entity(tableName = "conversations")
data class Chat(val title: String, @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Entity(tableName = "messages", indices = [Index("chat")], foreignKeys = [
    ForeignKey(entity = Chat::class, parentColumns = ["id"], childColumns = ["chat"], onDelete = ForeignKey.CASCADE)
])
data class Message(val chat: Long, val role: String, val body: String, @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Entity(tableName = "memories")
data class Memo(val kind: String, val body: String, @PrimaryKey(autoGenerate = true) val id: Int = 0)

@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, contentEntity = Memo::class)
@Entity(tableName = "memo_index")
data class MemoIndex(val body: String)

@Entity(tableName = "documents")
data class Doc(val name: String, val subject: String, @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Entity(tableName = "chunks", indices = [Index("doc")], foreignKeys = [
    ForeignKey(entity = Doc::class, parentColumns = ["id"], childColumns = ["doc"], onDelete = ForeignKey.CASCADE)
])
data class Chunk(val doc: Long, val page: Int, val body: String, @PrimaryKey(autoGenerate = true) val id: Int = 0)

@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, contentEntity = Chunk::class)
@Entity(tableName = "chunk_index")
data class ChunkIndex(val body: String)

data class Hit(val name: String, val page: Int, val body: String) {
    fun source() = name + if (page > 0) " · $page" else ""
}

@Entity(tableName = "reminders")
data class Reminder(val body: String, val due: Long, val daily: Boolean, @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Entity(tableName = "model_registry")
data class Pack(@PrimaryKey val key: String, val kind: String, val size: Long, val sha: String)

@Entity(tableName = "diagnostics")
data class Check(@PrimaryKey val module: String, val status: String, val ms: Long = 0,
                 val note: String = "", val manual: String = "", val disabled: Boolean = false)

@Entity(tableName = "preferences")
data class Favorite(@PrimaryKey val label: String, val lat: Double, val lon: Double)

@Dao
interface Records {
    @Query("SELECT * FROM conversations ORDER BY id DESC") fun chats(): Flow<List<Chat>>
    @Query("SELECT * FROM messages WHERE chat=:id ORDER BY id") fun messages(id: Long): Flow<List<Message>>
    @Query("SELECT * FROM memories ORDER BY id DESC") fun memories(): Flow<List<Memo>>
    @Query("SELECT * FROM documents ORDER BY id DESC") fun docs(): Flow<List<Doc>>
    @Query("SELECT * FROM reminders ORDER BY due") fun reminders(): Flow<List<Reminder>>
    @Query("SELECT * FROM reminders WHERE id=:id") suspend fun reminder(id: Long): Reminder?
    @Query("SELECT * FROM model_registry") fun packs(): Flow<List<Pack>>
    @Query("SELECT * FROM diagnostics") fun checks(): Flow<List<Check>>
    @Query("SELECT * FROM diagnostics") suspend fun checksOnce(): List<Check>
    @Query("UPDATE reminders SET due=:due WHERE id=:id") suspend fun move(due: Long, id: Long): Int
    @Query("SELECT * FROM preferences") fun favorites(): Flow<List<Favorite>>
    @Query("SELECT memories.* FROM memories JOIN memo_index ON memories.id=memo_index.rowid WHERE memo_index MATCH :query ORDER BY memories.id DESC LIMIT 4")
    suspend fun memory(query: String): List<Memo>
    @Query("SELECT name,page,body FROM (SELECT documents.name, chunks.page, chunks.body FROM chunks JOIN chunk_index ON chunks.id=chunk_index.rowid JOIN documents ON documents.id=chunks.doc WHERE chunk_index MATCH :query AND (:subject='' OR documents.subject=:subject) LIMIT 64)")
    suspend fun hits(query: String, subject: String): List<Hit>
    @Query("SELECT * FROM chunks WHERE doc=:id ORDER BY id") suspend fun chunks(id: Long): List<Chunk>
    @Query("DELETE FROM chunks WHERE doc=:id") suspend fun clearChunks(id: Long)
    @Insert suspend fun add(chat: Chat): Long
    @Update suspend fun rename(chat: Chat)
    @Delete suspend fun drop(chat: Chat)
    @Insert suspend fun add(message: Message)
    @Delete suspend fun drop(message: Message)
    @Upsert suspend fun save(memo: Memo)
    @Delete suspend fun drop(memo: Memo)
    @Insert suspend fun add(doc: Doc): Long
    @Insert suspend fun insert(parts: List<Chunk>)
    @Delete suspend fun drop(doc: Doc)
    @Insert suspend fun add(reminder: Reminder): Long
    @Delete suspend fun drop(reminder: Reminder)
    @Upsert suspend fun save(pack: Pack)
    @Delete suspend fun drop(pack: Pack)
    @Upsert suspend fun save(check: Check)
    @Upsert suspend fun save(place: Favorite)
    @Delete suspend fun drop(place: Favorite)
}

@Database(entities = [Chat::class, Message::class, Memo::class, MemoIndex::class, Doc::class, Chunk::class,
    ChunkIndex::class, Reminder::class, Pack::class, Check::class, Favorite::class], version = 2)
abstract class LocalDb : RoomDatabase() {
    abstract fun records(): Records
}
