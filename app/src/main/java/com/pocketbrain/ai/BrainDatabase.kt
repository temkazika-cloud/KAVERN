package com.pocketbrain.ai

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class MemoryRecord(
    val id: Long,
    val question: String,
    val answer: String,
    val source: String,
    val createdAt: Long
)

data class ChatSession(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val messageCount: Int
)

data class ChatTurn(
    val question: String,
    val answer: String,
    val createdAt: Long
)

class BrainDatabase(context: Context) : SQLiteOpenHelper(context, "pocketbrain.db", null, 5) {
    private companion object {
        const val MAX_CONVERSATIONS = 500
        const val MAX_MEMORIES = 1000
        const val MAX_PIPELINE_RUNS = 100
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE knowledge (id INTEGER PRIMARY KEY AUTOINCREMENT, topic TEXT NOT NULL, question TEXT NOT NULL, answer TEXT NOT NULL, source TEXT NOT NULL DEFAULT 'built-in', created_at INTEGER NOT NULL)")
        createChatSessionTable(db)
        db.execSQL("CREATE TABLE conversations (id INTEGER PRIMARY KEY AUTOINCREMENT, chat_id TEXT NOT NULL, question TEXT NOT NULL, answer TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_conversations_chat ON conversations(chat_id, id)")
        createPipelineTables(db)
        createMemoryTables(db)
        seedKnowledge(db)
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPipelineTables(db)
        if (oldVersion < 3) createMemoryTables(db)
        if (oldVersion < 4) createMemoryIndexes(db)
        if (oldVersion < 5) migrateChatSessions(db)
    }

    private fun createChatSessionTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS chat_sessions (id TEXT PRIMARY KEY, title TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_sessions_updated ON chat_sessions(updated_at DESC)")
    }

    private fun migrateChatSessions(db: SQLiteDatabase) {
        createChatSessionTable(db)
        db.execSQL("ALTER TABLE conversations ADD COLUMN chat_id TEXT NOT NULL DEFAULT 'legacy'")
        val now = System.currentTimeMillis()
        val legacy = ContentValues().apply {
            put("id", "legacy")
            put("title", "История до обновления")
            put("created_at", now)
            put("updated_at", now)
        }
        db.insertWithOnConflict("chat_sessions", null, legacy, SQLiteDatabase.CONFLICT_IGNORE)
        db.execSQL(
            "UPDATE chat_sessions SET updated_at = COALESCE(" +
                "(SELECT MAX(created_at) FROM conversations WHERE chat_id = 'legacy'), created_at) " +
                "WHERE id = 'legacy'"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_conversations_chat ON conversations(chat_id, id)")
    }

    private fun createPipelineTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS pipeline_runs (id INTEGER PRIMARY KEY AUTOINCREMENT, question TEXT NOT NULL, status TEXT NOT NULL, final_answer TEXT, critic_verdict TEXT, error TEXT, created_at INTEGER NOT NULL, finished_at INTEGER)")
        db.execSQL("CREATE TABLE IF NOT EXISTS pipeline_steps (id INTEGER PRIMARY KEY AUTOINCREMENT, run_id INTEGER NOT NULL, step_key TEXT NOT NULL, agent_type TEXT NOT NULL, output TEXT NOT NULL, created_at INTEGER NOT NULL, FOREIGN KEY(run_id) REFERENCES pipeline_runs(id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_pipeline_steps_run ON pipeline_steps(run_id, id)")
    }

    private fun createMemoryTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS memories (id INTEGER PRIMARY KEY AUTOINCREMENT, question TEXT NOT NULL, answer TEXT NOT NULL DEFAULT '', source TEXT NOT NULL DEFAULT 'conversation', created_at INTEGER NOT NULL)")
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS memory_search USING fts4(question, answer, tokenize=unicode61)")
        createMemoryIndexes(db)
        db.execSQL("INSERT INTO memories(question, answer, source, created_at) SELECT c.question, c.answer, 'conversation', c.created_at FROM conversations c WHERE NOT EXISTS (SELECT 1 FROM memories m WHERE m.question = c.question AND m.created_at = c.created_at)")
        db.execSQL("INSERT INTO memory_search(docid, question, answer) SELECT m.id, m.question, m.answer FROM memories m WHERE NOT EXISTS (SELECT 1 FROM memory_search f WHERE f.docid = m.id)")
    }

    private fun createMemoryIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_memories_created ON memories(created_at DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_memories_source_question ON memories(source, question COLLATE NOCASE)")
    }

    fun createChat(title: String = "Новый чат"): ChatSession {
        val id = java.util.UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val safeTitle = title.trim().take(60).ifBlank { "Новый чат" }
        val values = ContentValues().apply {
            put("id", id)
            put("title", safeTitle)
            put("created_at", now)
            put("updated_at", now)
        }
        writableDatabase.insertOrThrow("chat_sessions", null, values)
        return ChatSession(id, safeTitle, now, 0)
    }

    fun hasChatSession(id: String): Boolean =
        readableDatabase.rawQuery(
            "SELECT 1 FROM chat_sessions WHERE id = ? LIMIT 1",
            arrayOf(id)
        ).use { it.moveToFirst() }

    fun recentChats(limit: Int = 30): List<ChatSession> {
        val safeLimit = limit.coerceIn(1, 100)
        return readableDatabase.rawQuery(
            "SELECT s.id, s.title, s.updated_at, COUNT(c.id) " +
                "FROM chat_sessions s LEFT JOIN conversations c ON c.chat_id = s.id " +
                "GROUP BY s.id ORDER BY s.updated_at DESC LIMIT ?",
            arrayOf(safeLimit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    ChatSession(c.getString(0), c.getString(1), c.getLong(2), c.getInt(3))
                )
            }
        }
    }

    fun chatMessages(chatId: String, limit: Int = 100): List<ChatTurn> {
        val safeLimit = limit.coerceIn(1, 500)
        return readableDatabase.rawQuery(
            "SELECT question, answer, created_at FROM conversations " +
                "WHERE chat_id = ? ORDER BY id DESC LIMIT ?",
            arrayOf(chatId, safeLimit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(ChatTurn(c.getString(0), c.getString(1), c.getLong(2)))
            }.asReversed()
        }
    }

    fun createPipelineRun(question: String): Long {
        val values = ContentValues().apply {
            put("question", question)
            put("status", "running")
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insertOrThrow("pipeline_runs", null, values)
    }

    fun savePipelineStep(runId: Long, key: String, agentType: String, output: String) {
        val values = ContentValues().apply {
            put("run_id", runId)
            put("step_key", key)
            put("agent_type", agentType)
            put("output", output)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertOrThrow("pipeline_steps", null, values)
    }

    fun finishPipelineRun(runId: Long, answer: String, verdict: String) {
        val values = ContentValues().apply {
            put("status", "completed")
            put("final_answer", answer)
            put("critic_verdict", verdict)
            put("finished_at", System.currentTimeMillis())
        }
        val db = writableDatabase
        db.update("pipeline_runs", values, "id = ?", arrayOf(runId.toString()))
        prunePipelineHistory(db)
    }

    fun cancelPipelineRun(runId: Long) {
        val values = ContentValues().apply {
            put("status", "cancelled")
            put("finished_at", System.currentTimeMillis())
        }
        val db = writableDatabase
        db.update("pipeline_runs", values, "id = ?", arrayOf(runId.toString()))
        prunePipelineHistory(db)
    }

    fun failPipelineRun(runId: Long, reason: String) {
        val values = ContentValues().apply {
            put("status", "failed")
            put("error", reason.take(1000))
            put("finished_at", System.currentTimeMillis())
        }
        val db = writableDatabase
        db.update("pipeline_runs", values, "id = ?", arrayOf(runId.toString()))
        prunePipelineHistory(db)
    }

    private fun prunePipelineHistory(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM pipeline_steps WHERE run_id NOT IN " +
                "(SELECT id FROM pipeline_runs ORDER BY created_at DESC, id DESC LIMIT $MAX_PIPELINE_RUNS)"
        )
        db.execSQL(
            "DELETE FROM pipeline_runs WHERE id NOT IN " +
                "(SELECT id FROM pipeline_runs ORDER BY created_at DESC, id DESC LIMIT $MAX_PIPELINE_RUNS)"
        )
    }

    private fun seedKnowledge(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        val entries = listOf(
            Triple("physics", "Что такое сила?", "Сила — физическая величина, описывающая взаимодействие тел; она может изменить скорость или форму тела."),
            Triple("physics", "Что такое скорость?", "Средняя скорость равна пройденному пути, делённому на время: v = s / t."),
            Triple("physics", "Что такое ускорение?", "Ускорение — изменение скорости за единицу времени; единица СИ — м/с²."),
            Triple("physics", "Что такое плотность?", "Плотность — масса вещества, делённая на объём: ρ = m / V."),
            Triple("physics", "Что такое энергия?", "Энергия характеризует способность системы совершать работу или вызывать изменения."),
            Triple("math", "Сколько будет 2 плюс 2?", "2 + 2 = 4."),
            Triple("math", "Что такое простое число?", "Простое число — натуральное число больше 1, имеющее ровно два положительных делителя."),
            Triple("math", "Что такое процент?", "Один процент — одна сотая часть целого. Например, 25% = 0,25."),
            Triple("biology", "Что такое клетка?", "Клетка — базовая структурная и функциональная единица живых организмов."),
            Triple("biology", "Для чего нужны лёгкие?", "Лёгкие обеспечивают газообмен: кислород поступает в кровь, а углекислый газ удаляется."),
            Triple("biology", "Что такое ДНК?", "ДНК — молекула, в которой хранится наследственная информация большинства живых организмов."),
            Triple("chemistry", "Что такое атом?", "Атом состоит из ядра с протонами и нейтронами и электронов вокруг ядра."),
            Triple("chemistry", "Что такое молекула?", "Молекула — электрически нейтральная группа из двух или более атомов, связанных химическими связями."),
            Triple("computing", "Что такое алгоритм?", "Алгоритм — конечная последовательность понятных шагов для решения задачи."),
            Triple("computing", "Что такое переменная?", "Переменная — именованное место хранения значения, которое программа может читать и изменять."),
            Triple("computing", "Что такое цикл?", "Цикл — конструкция, которая повторяет блок команд, пока выполняется условие или не исчерпан набор элементов."),
            Triple("computing", "Что такое функция?", "Функция — именованный блок кода, который можно вызвать; она может принимать параметры и возвращать результат."),
            Triple("computing", "Что такое база данных?", "База данных — организованная коллекция данных, которую можно хранить, искать и изменять."),
            Triple("astronomy", "Что такое Солнце?", "Солнце — звезда в центре Солнечной системы; его гравитация удерживает планеты на орбитах."),
            Triple("astronomy", "Почему происходит смена дня и ночи?", "День и ночь сменяются из-за вращения Земли вокруг своей оси."),
            Triple("geography", "Что такое экватор?", "Экватор — воображаемая линия, делящая Землю на Северное и Южное полушария."),
            Triple("geography", "Какова площадь Земли?", "Площадь поверхности Земли составляет примерно 510 миллионов квадратных километров."),
            Triple("history", "Когда началась Вторая мировая война?", "Вторая мировая война началась 1 сентября 1939 года с нападения Германии на Польшу."),
            Triple("language", "Что такое существительное?", "Существительное — часть речи, обозначающая предмет, лицо, явление или понятие."),
            Triple("language", "Что такое глагол?", "Глагол — часть речи, обозначающая действие или состояние."),
            Triple("safety", "Что делать при пожаре?", "Покинь опасную зону, предупреди окружающих и вызови местную экстренную службу. Не возвращайся в горящее помещение."),
            Triple("science", "Что такое научный метод?", "Научный метод включает наблюдение, вопрос, гипотезу, проверку, анализ результатов и воспроизводимость."),
            Triple("electronics", "Что такое напряжение?", "Электрическое напряжение — разность электрических потенциалов; единица измерения — вольт."),
            Triple("electronics", "Что такое ток?", "Электрический ток — упорядоченное движение электрических зарядов; сила тока измеряется в амперах."),
            Triple("electronics", "Что такое сопротивление?", "Сопротивление характеризует противодействие проводника току и измеряется в омах.")
        )
        entries.forEach { (topic, question, answer) ->
            val values = ContentValues().apply {
                put("topic", topic); put("question", question); put("answer", answer)
                put("source", "built-in"); put("created_at", now)
            }
            db.insert("knowledge", null, values)
        }
    }
    fun findKnowledge(query: String): String? {
        val cursor = readableDatabase.rawQuery(
            "SELECT answer FROM knowledge WHERE question LIKE ? OR answer LIKE ? ORDER BY id LIMIT 1",
            arrayOf("%$query%", "%$query%")
        )
        return cursor.use { if (it.moveToFirst()) it.getString(0) else null }
    }
    fun findMemory(query: String, chatId: String? = null): String? {
        val sql = if (chatId == null) {
            "SELECT answer FROM conversations WHERE question = ? ORDER BY id DESC LIMIT 1"
        } else {
            "SELECT answer FROM conversations WHERE question = ? AND chat_id = ? ORDER BY id DESC LIMIT 1"
        }
        val args = if (chatId == null) arrayOf(query) else arrayOf(query, chatId)
        return readableDatabase.rawQuery(sql, args).use { if (it.moveToFirst()) it.getString(0) else null }
    }
    fun recentConversationContext(limit: Int = 4, chatId: String? = null): String {
        val safeLimit = limit.coerceIn(1, 8)
        val sql = if (chatId == null) {
            "SELECT question, answer FROM conversations ORDER BY id DESC LIMIT ?"
        } else {
            "SELECT question, answer FROM conversations WHERE chat_id = ? ORDER BY id DESC LIMIT ?"
        }
        val args = if (chatId == null) arrayOf(safeLimit.toString()) else arrayOf(chatId, safeLimit.toString())
        val cursor = readableDatabase.rawQuery(sql, args)
        val entries = mutableListOf<Pair<String, String>>()
        cursor.use {
            while (it.moveToNext()) {
                entries.add(it.getString(0) to it.getString(1))
            }
        }
        return entries.asReversed()
            .joinToString("\n") { (question, answer) ->
                "User: $question\nAssistant: $answer"
            }
            .takeLast(1200)
    }

    fun relevantConversationContext(query: String, chatId: String? = null): String {
        val candidateLimit = 100
        val sql = if (chatId == null) {
            "SELECT id, question, answer, created_at FROM conversations ORDER BY id DESC LIMIT ?"
        } else {
            "SELECT id, question, answer, created_at FROM conversations WHERE chat_id = ? ORDER BY id DESC LIMIT ?"
        }
        val args = if (chatId == null) arrayOf(candidateLimit.toString())
        else arrayOf(chatId, candidateLimit.toString())
        val entries = readableDatabase.rawQuery(sql, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ChatContextRules.Entry(
                            id = cursor.getLong(0),
                            question = cursor.getString(1),
                            answer = cursor.getString(2),
                            createdAt = cursor.getLong(3)
                        )
                    )
                }
            }.asReversed()
        }
        return ChatContextRules.format(ChatContextRules.select(query, entries))
    }

    fun recentConversations(limit: Int = 20): List<Pair<String, String>> {
        val safeLimit = limit.coerceIn(1, 50)
        val cursor = readableDatabase.rawQuery(
            "SELECT question, answer FROM conversations ORDER BY id DESC LIMIT ?",
            arrayOf(safeLimit.toString())
        )
        val entries = mutableListOf<Pair<String, String>>()
        cursor.use {
            while (it.moveToNext()) entries.add(it.getString(0) to it.getString(1))
        }
        return entries.asReversed()
    }

    fun saveConversation(question: String, answer: String, chatId: String = "legacy") {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val safeChatId = chatId.take(80).ifBlank { "legacy" }
        db.beginTransaction()
        try {
            val session = ContentValues().apply {
                put("id", safeChatId)
                put("title", "Новый чат")
                put("created_at", now)
                put("updated_at", now)
            }
            db.insertWithOnConflict("chat_sessions", null, session, SQLiteDatabase.CONFLICT_IGNORE)
            val title = ChatSessionRules.titleFrom(question)
            db.execSQL(
                "UPDATE chat_sessions SET title = CASE WHEN title = 'Новый чат' THEN ? ELSE title END, updated_at = ? WHERE id = ?",
                arrayOf(title, now, safeChatId)
            )
            val values = ContentValues().apply {
                put("chat_id", safeChatId)
                put("question", question); put("answer", answer); put("created_at", now)
            }
            db.insertOrThrow("conversations", null, values)
            insertMemory(db, question, answer, "conversation", now)
            pruneConversationHistory(db)
            pruneMemoryHistory(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveMemory(question: String, answer: String = "", source: String = "explicit", createdAt: Long = System.currentTimeMillis()) {
        val safeQuestion = question.trim().take(4000)
        if (safeQuestion.isBlank()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            insertMemory(db, safeQuestion, answer, source, createdAt)
            pruneMemoryHistory(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun insertMemory(
        db: SQLiteDatabase,
        question: String,
        answer: String,
        source: String,
        createdAt: Long
    ) {
        val safeQuestion = question.trim().take(4000)
        if (safeQuestion.isBlank()) return
        val safeAnswer = answer.trim().take(8000)
        val values = ContentValues().apply {
            put("question", safeQuestion); put("answer", safeAnswer)
            put("source", source.take(40)); put("created_at", createdAt)
        }
        val existingId = db.rawQuery(
            "SELECT id FROM memories WHERE question = ? COLLATE NOCASE AND source = ? ORDER BY id DESC LIMIT 1",
            arrayOf(safeQuestion, source.take(40))
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
        val id = existingId ?: db.insertOrThrow("memories", null, values)
        if (existingId != null) {
            val update = ContentValues().apply {
                put("question", safeQuestion)
                if (safeAnswer.isNotBlank()) put("answer", safeAnswer)
                put("created_at", createdAt)
            }
            db.update("memories", update, "id = ?", arrayOf(id.toString()))
            db.delete("memory_search", "docid = ?", arrayOf(id.toString()))
        }
        val indexed = ContentValues().apply {
            put("docid", id); put("question", safeQuestion)
            put("answer", if (existingId != null && safeAnswer.isBlank()) {
                db.rawQuery("SELECT answer FROM memories WHERE id = ?", arrayOf(id.toString())).use {
                    if (it.moveToFirst()) it.getString(0) else ""
                }
            } else safeAnswer)
        }
        db.insertOrThrow("memory_search", null, indexed)
    }

    fun searchMemories(query: String, limit: Int = 6): String {
        val terms = MemoryQueryRules.tokens(query)
        if (terms.isEmpty()) return ""
        val safeLimit = limit.coerceIn(1, 10)
        val match = MemoryQueryRules.ftsExpression(terms)
        val candidates = try {
            readableDatabase.rawQuery(
                "SELECT m.question, m.answer, m.source, m.created_at FROM memories m " +
                    "JOIN memory_search ON memory_search.docid = m.id " +
                    "WHERE memory_search MATCH ? ORDER BY m.created_at DESC LIMIT 100",
                arrayOf(match)
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(
                        MemoryQueryRules.Entry(c.getString(0), c.getString(1), c.getString(2), c.getLong(3))
                    )
                }
            }
        } catch (_: Exception) {
            val clauses = terms.joinToString(" OR ") { "question LIKE ? OR answer LIKE ?" }
            val args = terms.flatMap { listOf("%$it%", "%$it%") }.toTypedArray()
            readableDatabase.rawQuery(
                "SELECT question, answer, source, created_at FROM memories WHERE $clauses " +
                    "ORDER BY created_at DESC LIMIT 100", args
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(
                        MemoryQueryRules.Entry(c.getString(0), c.getString(1), c.getString(2), c.getLong(3))
                    )
                }
            }
        }
        val ranked = MemoryQueryRules.rank(query, candidates, safeLimit)
        return buildString {
            ranked.forEach { entry ->
                val block = buildString {
                    append("[").append(entry.source).append("] ").append(entry.question)
                    if (entry.answer.isNotBlank()) append("\n").append(entry.answer)
                }
                if (length + block.length + 1 > 5000) return@forEach
                append(block).append("\n")
            }
        }
    }

    /** Removes matching personal memories and their FTS index rows in one transaction. */
    fun forgetMemories(phrase: String): Int {
        val safePhrase = phrase.trim().take(300)
        if (safePhrase.length < 3) return 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            val ids = db.rawQuery(
                "SELECT id FROM memories WHERE instr(lower(question), lower(?)) > 0 OR instr(lower(answer), lower(?)) > 0",
                arrayOf(safePhrase, safePhrase)
            ).use { c ->
                buildList { while (c.moveToNext()) add(c.getLong(0)) }
            }
            ids.forEach { id -> db.delete("memory_search", "docid = ?", arrayOf(id.toString())) }
            ids.forEach { id -> db.delete("memories", "id = ?", arrayOf(id.toString())) }
            db.setTransactionSuccessful()
            return ids.size
        } finally {
            db.endTransaction()
        }
    }

    fun memoryContext(query: String, limit: Int = 6, chatId: String? = null): String {
        val conversation = relevantConversationContext(query, chatId)
        val relevant = searchMemories(query, limit)
        return buildString {
            if (relevant.isNotBlank()) append("Relevant long-term memory:\n").append(relevant).append("\n")
            if (conversation.isNotBlank()) append("Relevant and recent conversation turns:\n").append(conversation)
        }.take(6000)
    }

    fun memoryCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM memories", null).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    fun recentMemories(limit: Int = 50): List<MemoryRecord> {
        val safeLimit = limit.coerceIn(1, 100)
        return readableDatabase.rawQuery(
            "SELECT id, question, answer, source, created_at FROM memories ORDER BY created_at DESC, id DESC LIMIT ?",
            arrayOf(safeLimit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    MemoryRecord(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4))
                )
            }
        }
    }

    /** Updates the database row and its FTS entry atomically. */
    fun updateMemory(id: Long, question: String, answer: String): Boolean {
        val safeQuestion = question.trim().take(4000)
        val safeAnswer = answer.trim().take(8000)
        if (safeQuestion.isBlank()) return false
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("question", safeQuestion)
                put("answer", safeAnswer)
            }
            val changed = db.update("memories", values, "id = ?", arrayOf(id.toString()))
            if (changed == 0) return false
            db.delete("memory_search", "docid = ?", arrayOf(id.toString()))
            val indexed = ContentValues().apply {
                put("docid", id)
                put("question", safeQuestion)
                put("answer", safeAnswer)
            }
            db.insertOrThrow("memory_search", null, indexed)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    /** Deletes one memory and its corresponding FTS entry atomically. */
    fun deleteMemory(id: Long): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("memory_search", "docid = ?", arrayOf(id.toString()))
            val deleted = db.delete("memories", "id = ?", arrayOf(id.toString())) > 0
            db.setTransactionSuccessful()
            return deleted
        } finally {
            db.endTransaction()
        }
    }

    fun recentMemoryContext(limit: Int = 10): String {
        val safeLimit = limit.coerceIn(1, 20)
        return readableDatabase.rawQuery(
            "SELECT question, answer, source FROM memories ORDER BY created_at DESC LIMIT ?",
            arrayOf(safeLimit.toString())
        ).use { c ->
            buildString {
                while (c.moveToNext()) {
                    append("[").append(c.getString(2)).append("] ").append(c.getString(0))
                    if (c.getString(1).isNotBlank()) append("\n").append(c.getString(1))
                    append("\n\n")
                }
            }.take(5000)
        }
    }
    private fun pruneConversationHistory(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM conversations WHERE id NOT IN " +
                "(SELECT id FROM conversations ORDER BY created_at DESC, id DESC LIMIT $MAX_CONVERSATIONS)"
        )
    }

    private fun pruneMemoryHistory(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM memory_search WHERE docid NOT IN " +
                "(SELECT id FROM memories ORDER BY created_at DESC, id DESC LIMIT $MAX_MEMORIES)"
        )
        db.execSQL(
            "DELETE FROM memories WHERE id NOT IN " +
                "(SELECT id FROM memories ORDER BY created_at DESC, id DESC LIMIT $MAX_MEMORIES)"
        )
    }

    /** Deletes user conversations, long-term memory and agent traces; built-in knowledge remains. */
    fun clearAllPersonalData() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("pipeline_steps", null, null)
            db.delete("pipeline_runs", null, null)
            db.delete("conversations", null, null)
            db.delete("chat_sessions", null, null)
            db.delete("memory_search", null, null)
            db.delete("memories", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun addKnowledge(topic: String, question: String, answer: String, source: String) {
        val values = ContentValues().apply {
            put("topic", topic); put("question", question); put("answer", answer)
            put("source", source); put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("knowledge", null, values)
    }
    fun knowledgeCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM knowledge", null).use { return if (it.moveToFirst()) it.getInt(0) else 0 }
    }
}
