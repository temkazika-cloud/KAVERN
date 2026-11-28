package com.pocketbrain.ai

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class BrainDatabase(context: Context) : SQLiteOpenHelper(context, "pocketbrain.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE knowledge (id INTEGER PRIMARY KEY AUTOINCREMENT, topic TEXT NOT NULL, question TEXT NOT NULL, answer TEXT NOT NULL, source TEXT NOT NULL DEFAULT 'built-in', created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE conversations (id INTEGER PRIMARY KEY AUTOINCREMENT, question TEXT NOT NULL, answer TEXT NOT NULL, created_at INTEGER NOT NULL)")
        seedKnowledge(db)
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { }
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
    fun findMemory(query: String): String? {
        val cursor = readableDatabase.rawQuery("SELECT answer FROM conversations WHERE question = ? ORDER BY id DESC LIMIT 1", arrayOf(query))
        return cursor.use { if (it.moveToFirst()) it.getString(0) else null }
    }
    fun saveConversation(question: String, answer: String) {
        val values = ContentValues().apply {
            put("question", question); put("answer", answer); put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("conversations", null, values)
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
