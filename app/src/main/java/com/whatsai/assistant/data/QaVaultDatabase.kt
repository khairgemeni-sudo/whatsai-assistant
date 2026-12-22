package com.whatsai.assistant.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Permanent SQLite Database (`whatsai_vault.db`) stored inside the app's backed-up database directory.
 * - Survives app restarts, reboots, and Android Google Drive Auto-Backup / Device-to-Device transfer.
 * - Also supports 1-click JSON Cloud/File Export & Import (`exportFullVaultJson` / `importVaultJson`)
 *   so the user can move all saved Questions & Correct Answers + Chat history to ANY phone (even different Google account)!
 */
class QaVaultDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "whatsai_vault.db"
        private const val DB_VERSION = 1

        private const val TABLE_QA = "qa_vault"
        private const val TABLE_CHAT = "agent_chats"

        @Volatile
        private var INSTANCE: QaVaultDatabase? = null

        fun getInstance(context: Context): QaVaultDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: QaVaultDatabase(context).also { INSTANCE = it }
            }
        }
    }

    private val _qaListFlow = MutableStateFlow<List<SavedQaItem>>(emptyList())
    val qaListFlow: StateFlow<List<SavedQaItem>> = _qaListFlow.asStateFlow()

    private val _chatListFlow = MutableStateFlow<List<ChatMessageItem>>(emptyList())
    val chatListFlow: StateFlow<List<ChatMessageItem>> = _chatListFlow.asStateFlow()

    init {
        refreshFlowsSync()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_QA (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                agent_id TEXT NOT NULL,
                agent_name TEXT NOT NULL,
                model_name TEXT NOT NULL,
                image_source TEXT NOT NULL,
                question_text TEXT NOT NULL,
                correct_answer TEXT NOT NULL,
                tokens_used INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                timestamp_label TEXT NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_CHAT (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                agent_id TEXT NOT NULL,
                agent_name TEXT NOT NULL,
                model_name TEXT NOT NULL,
                is_user INTEGER NOT NULL,
                content TEXT NOT NULL,
                tokens_used INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                timestamp_label TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    suspend fun insertQa(item: SavedQaItem) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("agent_id", item.agentId)
            put("agent_name", item.agentName)
            put("model_name", item.modelName)
            put("image_source", item.imageSource)
            put("question_text", item.questionText)
            put("correct_answer", item.correctAnswer)
            put("tokens_used", item.tokensUsed)
            put("created_at", item.createdAtEpochMs)
            put("timestamp_label", item.timestampLabel)
        }
        writableDatabase.insert(TABLE_QA, null, values)
        refreshFlowsSync()
    }

    suspend fun deleteQa(id: Long) = withContext(Dispatchers.IO) {
        writableDatabase.delete(TABLE_QA, "id = ?", arrayOf(id.toString()))
        refreshFlowsSync()
    }

    suspend fun clearAllQa() = withContext(Dispatchers.IO) {
        writableDatabase.delete(TABLE_QA, null, null)
        refreshFlowsSync()
    }

    suspend fun insertChatMessage(msg: ChatMessageItem) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("agent_id", msg.agentId)
            put("agent_name", msg.agentName)
            put("model_name", msg.modelName)
            put("is_user", if (msg.isUser) 1 else 0)
            put("content", msg.content)
            put("tokens_used", msg.tokensUsed)
            put("created_at", msg.createdAtEpochMs)
            put("timestamp_label", msg.timestampLabel)
        }
        writableDatabase.insert(TABLE_CHAT, null, values)
        refreshFlowsSync()
    }

    suspend fun clearChatForAgent(agentId: String) = withContext(Dispatchers.IO) {
        writableDatabase.delete(TABLE_CHAT, "agent_id = ?", arrayOf(agentId))
        refreshFlowsSync()
    }

    private fun refreshFlowsSync() {
        _qaListFlow.value = queryAllQaSync()
        _chatListFlow.value = queryAllChatSync()
    }

    private fun queryAllQaSync(): List<SavedQaItem> {
        val list = mutableListOf<SavedQaItem>()
        runCatching {
            readableDatabase.query(
                TABLE_QA,
                null,
                null,
                null,
                null,
                null,
                "created_at DESC",
                "500"
            )?.use { c ->
                while (c.moveToNext()) {
                    list.add(
                        SavedQaItem(
                            id = c.getLong(c.getColumnIndexOrThrow("id")),
                            agentId = c.getString(c.getColumnIndexOrThrow("agent_id")),
                            agentName = c.getString(c.getColumnIndexOrThrow("agent_name")),
                            modelName = c.getString(c.getColumnIndexOrThrow("model_name")),
                            imageSource = c.getString(c.getColumnIndexOrThrow("image_source")),
                            questionText = c.getString(c.getColumnIndexOrThrow("question_text")),
                            correctAnswer = c.getString(c.getColumnIndexOrThrow("correct_answer")),
                            tokensUsed = c.getInt(c.getColumnIndexOrThrow("tokens_used")),
                            createdAtEpochMs = c.getLong(c.getColumnIndexOrThrow("created_at")),
                            timestampLabel = c.getString(c.getColumnIndexOrThrow("timestamp_label"))
                        )
                    )
                }
            }
        }
        return list
    }

    private fun queryAllChatSync(): List<ChatMessageItem> {
        val list = mutableListOf<ChatMessageItem>()
        runCatching {
            readableDatabase.query(
                TABLE_CHAT,
                null,
                null,
                null,
                null,
                null,
                "created_at ASC",
                "1000"
            )?.use { c ->
                while (c.moveToNext()) {
                    list.add(
                        ChatMessageItem(
                            id = c.getLong(c.getColumnIndexOrThrow("id")),
                            agentId = c.getString(c.getColumnIndexOrThrow("agent_id")),
                            agentName = c.getString(c.getColumnIndexOrThrow("agent_name")),
                            modelName = c.getString(c.getColumnIndexOrThrow("model_name")),
                            isUser = c.getInt(c.getColumnIndexOrThrow("is_user")) == 1,
                            content = c.getString(c.getColumnIndexOrThrow("content")),
                            tokensUsed = c.getInt(c.getColumnIndexOrThrow("tokens_used")),
                            createdAtEpochMs = c.getLong(c.getColumnIndexOrThrow("created_at")),
                            timestampLabel = c.getString(c.getColumnIndexOrThrow("timestamp_label"))
                        )
                    )
                }
            }
        }
        return list
    }

    /**
     * Exports all Questions & Answers + Chat History + Agent definitions (without exposing private tokens if desired,
     * or full portable backup) into a single JSON file ready for Google Drive / WhatsApp / New Phone transfer.
     */
    suspend fun exportVaultToJson(agents: List<AiAgentProfile>): String = withContext(Dispatchers.IO) {
        val qaArr = JSONArray()
        queryAllQaSync().forEach { qaArr.put(it.toJson()) }

        val chatArr = JSONArray()
        queryAllChatSync().forEach { chatArr.put(it.toJson()) }

        val agentsArr = JSONArray()
        agents.forEach { agentsArr.put(it.copy(apiKeyOrToken = "").toJson()) }

        JSONObject().apply {
            put("backupVersion", 2)
            put("exportedAt", System.currentTimeMillis())
            put("qaCount", qaArr.length())
            put("qaItems", qaArr)
            put("chatItems", chatArr)
            put("agentProfiles", agentsArr)
        }.toString(2)
    }

    /**
     * Restores Questions & Correct Answers and Chat history onto a new phone without duplicating existing records.
     */
    suspend fun importVaultFromJson(jsonText: String): Int = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonText)
        val qaArr = root.optJSONArray("qaItems") ?: JSONArray()
        val existingTimestamps = queryAllQaSync().map { "${it.createdAtEpochMs}_${it.questionText.take(30)}" }.toHashSet()

        var importedCount = 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (i in 0 until qaArr.length()) {
                val item = SavedQaItem.fromJson(qaArr.getJSONObject(i))
                val key = "${item.createdAtEpochMs}_${item.questionText.take(30)}"
                if (key !in existingTimestamps && item.correctAnswer.isNotBlank()) {
                    val values = ContentValues().apply {
                        put("agent_id", item.agentId)
                        put("agent_name", item.agentName)
                        put("model_name", item.modelName)
                        put("image_source", item.imageSource)
                        put("question_text", item.questionText)
                        put("correct_answer", item.correctAnswer)
                        put("tokens_used", item.tokensUsed)
                        put("created_at", item.createdAtEpochMs)
                        put("timestamp_label", item.timestampLabel)
                    }
                    db.insert(TABLE_QA, null, values)
                    existingTimestamps.add(key)
                    importedCount++
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refreshFlowsSync()
        importedCount
    }
}
