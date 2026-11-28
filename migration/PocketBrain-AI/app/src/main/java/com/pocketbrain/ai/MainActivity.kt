package com.pocketbrain.ai

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var database: BrainDatabase
    private lateinit var engine: BrainEngine
    private lateinit var transcript: TextView
    private lateinit var input: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        database = BrainDatabase(this)
        engine = BrainEngine(database)
        buildInterface()
        appendMessage("PocketBrain", "Локальное ядро запущено. В базе ${database.knowledgeCount()} начальных записей. Генеративная модель пока не подключена.")
    }
    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 12)
            setBackgroundColor(0xFF101318.toInt())
        }
        val title = TextView(this).apply {
            text = "PocketBrain AI"; textSize = 25f; setTextColor(0xFFF2F4F8.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        root.addView(title, LinearLayout.LayoutParams(-1, 54))
        val status = TextView(this).apply {
            text = "OFFLINE • LOCAL DATABASE"; textSize = 11f; setTextColor(0xFF8FA3B8.toInt())
        }
        root.addView(status, LinearLayout.LayoutParams(-1, 28))
        val scroll = ScrollView(this)
        transcript = TextView(this).apply {
            textSize = 16f; setTextColor(0xFFE3E8EF.toInt()); setPadding(4, 12, 4, 12)
        }
        scroll.addView(transcript)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        input = EditText(this).apply {
            hint = "Спроси PocketBrain..."; textSize = 16f
            setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0xFF8B96A5.toInt())
            maxLines = 4; setPadding(12, 8, 12, 8)
        }
        root.addView(input, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        val send = Button(this).apply { text = "ОТПРАВИТЬ"; setOnClickListener { sendMessage() } }
        root.addView(send, LinearLayout.LayoutParams(-1, 52))
        setContentView(root)
    }
    private fun sendMessage() {
        val question = input.text.toString().trim()
        if (question.isEmpty()) return
        appendMessage("Ты", question); input.setText("")
        appendMessage("PocketBrain", engine.answer(question))
    }
    private fun appendMessage(author: String, message: String) { transcript.append("$author:\n$message\n\n") }
    override fun onDestroy() { database.close(); super.onDestroy() }
}
