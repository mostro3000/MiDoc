package ar.com.mt0.midoc

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray

/**
 * Historial en files/../databases/chats.db (SQLite del sistema: ../IA usaba el bundled por FTS5, que acá no hace
 * falta). Cada mensaje guarda su razonamiento aparte y los nombres de sus imágenes (en files/imagenes/).
 * Todo el acceso va fuera del hilo de UI (lo garantiza el ViewModel). Versión 2: la columna `fallida`.
 */
class ChatHistoryStore(context: Context) : SQLiteOpenHelper(context, "chats.db", null, 2) {

    data class ChatRow(val id: Long, val title: String, val updated: Long)

    data class MessageRow(
        val id: Long,
        val fromUser: Boolean,
        val text: String,
        val thought: String,
        val images: List<String>,
        val ts: Long,
        /** La respuesta terminó mal (ver ChatViewModel.fallida). Columna desde la versión 2. */
        val fallida: Boolean = false,
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE chats(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, " +
                "created INTEGER NOT NULL, updated INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, chat_id INTEGER NOT NULL, " +
                "from_user INTEGER NOT NULL, text TEXT NOT NULL, thought TEXT NOT NULL DEFAULT '', " +
                "images TEXT NOT NULL DEFAULT '', ts INTEGER NOT NULL, fallida INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX idx_messages_chat ON messages(chat_id)")
    }

    /**
     * v2 (2026-12-05, con los idiomas): la columna `fallida`, que antes se deducía de la nota en castellano. Las filas
     * viejas quedan en 0 y el ViewModel las sigue reconociendo por esa nota.
     */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE messages ADD COLUMN fallida INTEGER NOT NULL DEFAULT 0")
    }

    @Synchronized
    fun listChats(): List<ChatRow> {
        val out = ArrayList<ChatRow>()
        readableDatabase.rawQuery("SELECT id, title, updated FROM chats ORDER BY updated DESC", null).use { c ->
            while (c.moveToNext()) out.add(ChatRow(c.getLong(0), c.getString(1), c.getLong(2)))
        }
        return out
    }

    @Synchronized
    fun createChat(title: String): Long {
        val now = System.currentTimeMillis()
        return writableDatabase.insertOrThrow("chats", null, ContentValues().apply {
            put("title", title.ifBlank { "Consulta" })
            put("created", now)
            put("updated", now)
        })
    }

    /** Borra el chat y devuelve los nombres de sus imágenes (los archivos los borra quien llama). */
    @Synchronized
    fun deleteChat(id: Long): List<String> {
        val imgs = loadMessages(id).flatMap { it.images }
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("messages", "chat_id = ?", arrayOf(id.toString()))
            db.delete("chats", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return imgs
    }

    @Synchronized
    fun addMessage(
        chatId: Long, fromUser: Boolean, text: String, thought: String = "", images: List<String> = emptyList(),
        fallida: Boolean = false,
    ): Long =
        writableDatabase.insertOrThrow("messages", null, ContentValues().apply {
            put("chat_id", chatId)
            put("from_user", if (fromUser) 1 else 0)
            put("text", text)
            put("thought", thought)
            put("images", if (images.isEmpty()) "" else JSONArray(images).toString())
            put("ts", System.currentTimeMillis())
            put("fallida", if (fallida) 1 else 0)
        })

    @Synchronized
    fun touchChat(chatId: Long) {
        writableDatabase.update("chats", ContentValues().apply { put("updated", System.currentTimeMillis()) },
            "id = ?", arrayOf(chatId.toString()))
    }

    @Synchronized
    fun loadMessages(chatId: Long): List<MessageRow> {
        val out = ArrayList<MessageRow>()
        readableDatabase.rawQuery(
            "SELECT id, from_user, text, thought, images, ts, fallida FROM messages WHERE chat_id = ? ORDER BY id",
            arrayOf(chatId.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(MessageRow(c.getLong(0), c.getInt(1) == 1, c.getString(2), c.getString(3),
                    imagesOf(c.getString(4)), c.getLong(5), c.getInt(6) == 1))
            }
        }
        return out
    }

    /** Todas las imágenes referenciadas (para limpiar las que quedaron huérfanas). */
    @Synchronized
    fun allImages(): Set<String> {
        val out = HashSet<String>()
        readableDatabase.rawQuery("SELECT images FROM messages WHERE images <> ''", null).use { c ->
            while (c.moveToNext()) out.addAll(imagesOf(c.getString(0)))
        }
        return out
    }

    private fun imagesOf(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(json)
            (0 until a.length()).map { a.getString(it) }
        }.getOrDefault(emptyList())
    }
}
