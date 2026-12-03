package com.pocketbrain.ai

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.text.method.LinkMovementMethod
import android.text.InputType
import android.text.util.Linkify
import android.os.Bundle
import android.os.StatFs
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

class MainActivity : Activity() {
    private lateinit var database: BrainDatabase
    private lateinit var engine: BrainEngine
    private lateinit var pipeline: AgentPipeline
    private lateinit var chatContent: LinearLayout
    private var transcriptChars = 0
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var sendButton: Button
    private lateinit var cancelButton: Button
    private lateinit var modelButton: Button
    private lateinit var downloadButton: Button
    private lateinit var switchModelButton: Button
    private lateinit var onlineButton: Button
    private lateinit var effortButton: Button
    private lateinit var onlineAgentsButton: Button
    private lateinit var memoryButton: Button
    private lateinit var documentButton: Button
    private lateinit var regenerateButton: Button
    private lateinit var historyButton: Button
    private lateinit var copyButton: Button
    private lateinit var speechButton: Button
    private lateinit var micButton: Button
    private lateinit var autoSpeechButton: Button
    private lateinit var onlineAgents: OnlineAgentSwarm
    private lateinit var githubClient: GitHubRepositoryClient
    private lateinit var creativeMedia: CreativeMediaClient
    private lateinit var scrollView: ScrollView
    private lateinit var deviceCapabilities: DeviceCapabilities
    private lateinit var recommendedModel: LocalModelOption
    private var textToSpeech: TextToSpeech? = null
    private var speechReady = false
    private var autoSpeechEnabled = false
    @Volatile private var activeDocumentName: String? = null
    @Volatile private var activeDocumentText: String? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var activeChatJob: Job? = null
    @Volatile private var activeMediaJob: Job? = null
    @Volatile private var destroyed = false
    @Volatile private var operationCancelled = false
    @Volatile private var activeNetworkConnection: HttpURLConnection? = null
    private var busy = false
    private var onlineSearchEnabled = false
    private var reasoningEffort = ReasoningEffort.MEDIUM
    private var codingTimeBudgetMillis = CodingTimeBudget.DEFAULT_MILLIS
    private var lastSuccessfulQuestion: String? = null
    private var lastSuccessfulAnswer: String? = null
    private var lastSuccessfulSearchEnabled = false
    private var pendingImageLabel: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        database = BrainDatabase(this)
        engine = BrainEngine(database)
        onlineAgents = OnlineAgentSwarm(this)
        githubClient = GitHubRepositoryClient(this)
        creativeMedia = CreativeMediaClient(this)
        reasoningEffort = ReasoningEffort.fromStorage(
            getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(KEY_REASONING_EFFORT, null)
        )
        engine.setReasoningEffort(reasoningEffort)
        codingTimeBudgetMillis = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getLong(KEY_CODING_TIME_BUDGET, CodingTimeBudget.DEFAULT_MILLIS)
            .coerceIn(60_000L, CodingTimeBudget.MAX_MILLIS)
        autoSpeechEnabled = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getBoolean(KEY_AUTO_SPEECH, false)
        val runtimeProfile = configureRuntimeProfile()
        pipeline = AgentPipeline(engine, database)
        buildInterface()
        initializeSpeech()
        status.text = "ГОТОВ • ${runtimeProfile.name} • ${recommendedModel.displayName}"
        appendMessage("KAVERN", "Готов к работе. Напиши, что нужно сделать.")
        restoreSelectedModel()
    }

    private fun configureRuntimeProfile(
        modelFileName: String? = null,
        modelSizeMbOverride: Long? = null
    ): DeviceRuntimeProfile {
        deviceCapabilities = DeviceDetector.detect(this)
        recommendedModel = ModelCatalog.recommend(deviceCapabilities)
        val profile = DeviceRuntimeProfile.select(
            memoryClassMb = deviceCapabilities.memoryClassMb,
            totalMemoryMb = deviceCapabilities.totalRamMb,
            availableProcessors = deviceCapabilities.cpuCores,
            isLowRamDevice = deviceCapabilities.lowRamDevice,
            availableMemoryMb = deviceCapabilities.availableRamMb,
            isMemoryLow = deviceCapabilities.lowMemory,
            is64Bit = deviceCapabilities.is64Bit,
            modelSizeMb = modelSizeMbOverride ?: getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .getString(KEY_MODEL_PATH, null)?.let { File(it).takeIf(File::exists)?.length()?.div(BYTES_PER_MB) } ?: 0L,
            thermalStatus = deviceCapabilities.thermalStatus,
            modelFileName = modelFileName ?: getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .getString(KEY_MODEL_PATH, null)?.let { File(it).name }.orEmpty()
        )
        engine.configureRuntime(profile, deviceCapabilities.vulkanAvailable && deviceCapabilities.is64Bit)
        return profile
    }

    private fun restoreRuntimeProfileAfterFailedModelSwitch() {
        // configureRuntimeProfile() is applied before native loading to select GPU
        // layers. If loading fails, restore the profile belonging to the still-active
        // model (the persisted path is updated only after a successful swap).
        if (!destroyed) runCatching { configureRuntimeProfile() }
    }

    private fun buildInterface() {
        window.statusBarColor = 0xFF090A10.toInt()
        window.navigationBarColor = 0xFF090A10.toInt()
        window.decorView.systemUiVisibility = 0

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(0xFF090A10.toInt())
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val menuButton = Button(this).apply {
            text = "☰"
            textSize = 23f
            setTextColor(0xFFE9E5FF.toInt())
            background = roundedBackground(0xFF171522.toInt(), 0xFF34304B.toInt(), 18)
            setOnClickListener { showLeftDrawer() }
        }
        header.addView(menuButton, LinearLayout.LayoutParams(dp(48), dp(48)))

        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        brand.addView(TextView(this).apply {
            text = "KAVERN"
            textSize = 19f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFF5F2FF.toInt())
        })
        brand.addView(TextView(this).apply {
            text = "Локальный ИИ-ассистент"
            textSize = 11f
            setTextColor(0xFF9A96B5.toInt())
        })
        header.addView(brand, LinearLayout.LayoutParams(0, dp(48), 1f))

        val settingsButton = Button(this).apply {
            text = "⚙"
            textSize = 22f
            setTextColor(0xFFD8D1FF.toInt())
            background = roundedBackground(0xFF171522.toInt(), 0xFF34304B.toInt(), 18)
            setOnClickListener { showSettingsMenu() }
        }
        header.addView(settingsButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        val moreButton = Button(this).apply {
            text = "⋮"
            textSize = 24f
            setTextColor(0xFFD8D1FF.toInt())
            background = roundedBackground(0x00000000, 0x00000000, 18)
            setOnClickListener { showRightQuickPanel() }
        }
        header.addView(moreButton, LinearLayout.LayoutParams(dp(42), dp(48)))
        root.addView(header, LinearLayout.LayoutParams(-1, dp(54)))

        status = TextView(this).apply {
            text = "ПОДКЛЮЧЕНИЕ К ЛОКАЛЬНОМУ ЯДРУ…"
            textSize = 10f
            setTextColor(0xFF918DAA.toInt())
            setPadding(dp(5), dp(3), dp(5), dp(7))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, dp(24)))

        scrollView = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
        }
        chatContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(14), dp(4), dp(16))
        }
        scrollView.addView(chatContent)
        var swipeStartX = 0f
        var swipeStartY = 0f
        scrollView.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    swipeStartX = event.x
                    swipeStartY = event.y
                    false
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = event.x - swipeStartX
                    val dy = event.y - swipeStartY
                    if (dx > dp(90) && kotlin.math.abs(dy) < dp(100)) {
                        showRightQuickPanel()
                        true
                    } else false
                }
                else -> false
            }
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = roundedBackground(0xFF15141F.toInt(), 0xFF39344F.toInt(), 26)
        }
        val plusButton = Button(this).apply {
            text = "+"
            textSize = 29f
            setTextColor(0xFFFFFFFF.toInt())
            background = roundedBackground(0xFF6D35F5.toInt(), 0xFF8A5CFF.toInt(), 24)
            setOnClickListener { showAttachmentMenu() }
        }
        composer.addView(plusButton, LinearLayout.LayoutParams(dp(44), dp(44)))

        input = EditText(this).apply {
            hint = "Написать сообщение…"
            textSize = 15f
            setTextColor(0xFFF5F2FF.toInt())
            setHintTextColor(0xFF85809D.toInt())
            maxLines = 4
            minHeight = dp(44)
            setPadding(dp(12), dp(8), dp(8), dp(8))
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        composer.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        micButton = Button(this).apply {
            text = "🎙"
            textSize = 19f
            setTextColor(0xFFD8C9FF.toInt())
            background = null
            setOnClickListener { startVoiceInput() }
        }
        composer.addView(micButton, LinearLayout.LayoutParams(dp(42), dp(44)))

        sendButton = Button(this).apply {
            text = "➤"
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            background = roundedBackground(0xFF713BFF.toInt(), 0xFF946BFF.toInt(), 22)
            setOnClickListener { sendMessage() }
        }
        composer.addView(sendButton, LinearLayout.LayoutParams(dp(46), dp(44)))
        root.addView(composer, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        cancelButton = Button(this).apply {
            text = "Остановить генерацию"
            isEnabled = false
            visibility = android.view.View.GONE
            setOnClickListener { cancelActiveOperation() }
        }
        root.addView(cancelButton, LinearLayout.LayoutParams(-1, dp(42)))

        // Advanced controls stay available from Settings instead of crowding the chat.
        modelButton = hiddenAction("Выбрать GGUF-модель") { openModelPicker() }
        switchModelButton = hiddenAction("Сменить установленную модель") { showInstalledModels() }
        downloadButton = hiddenAction("Скачать модель") { downloadRecommendedModel() }
        onlineButton = hiddenAction("Веб-поиск") {
            onlineSearchEnabled = !onlineSearchEnabled
            appendMessage("KAVERN", if (onlineSearchEnabled) "Веб-поиск включён." else "Веб-поиск выключен.")
        }
        effortButton = hiddenAction("Усилие рассуждения") { showReasoningEffortPicker() }
        onlineAgentsButton = hiddenAction("Плагины и онлайн-провайдеры") { showOnlineAgentSettings() }
        memoryButton = hiddenAction("Память") { showMemory() }
        documentButton = hiddenAction("Документы") { openTextDocumentPicker() }
        regenerateButton = hiddenAction("Повторить ответ") { regenerateLastAnswer() }
        historyButton = hiddenAction("История") { showConversationHistory() }
        copyButton = hiddenAction("Копировать") { copyLastAnswer() }
        speechButton = hiddenAction("Озвучить ответ") { speakLastAnswer() }
        autoSpeechButton = hiddenAction("Автоголос") { toggleAutoSpeech() }

        var downX = 0f
        var downY = 0f
        root.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    false
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (kotlin.math.abs(dx) > dp(90) && kotlin.math.abs(dy) < dp(100)) {
                        if (dx > 0) showRightQuickPanel()
                        true
                    } else false
                }
                else -> false
            }
        }
        setContentView(root)
    }

    private fun hiddenAction(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            visibility = android.view.View.GONE
            setOnClickListener { action() }
        }

    private fun roundedBackground(color: Int, stroke: Int, radiusDp: Int): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (stroke != 0) setStroke(dp(1), stroke)
        }

    private fun showLeftDrawer() = showDrawerPanel(right = false)

    private fun showRightQuickPanel() = showDrawerPanel(right = true)

    private fun showDrawerPanel(right: Boolean) {
        val dialog = android.app.Dialog(this)
        val frame = android.widget.FrameLayout(this)
        frame.setBackgroundColor(0x99000000.toInt())
        val outside = android.view.View(this).apply {
            setOnClickListener { dialog.dismiss() }
        }
        frame.addView(outside, android.widget.FrameLayout.LayoutParams(-1, -1))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(18))
            background = roundedBackground(0xFF141320.toInt(), 0xFF393052.toInt(), 24)
        }
        val width = minOf(dp(330), (resources.displayMetrics.widthPixels * 0.86f).toInt())
        val panelParams = android.widget.FrameLayout.LayoutParams(
            width, -1, if (right) Gravity.END else Gravity.START
        ).apply {
            val margin = dp(8)
            setMargins(margin, margin, margin, margin)
        }
        frame.addView(panel, panelParams)

        panel.addView(TextView(this).apply {
            text = if (right) "Быстрое меню" else "KAVERN"
            textSize = 21f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFF3EEFF.toInt())
            setPadding(dp(4), dp(4), dp(4), dp(18))
        })
        if (!right) {
            panel.addView(TextView(this).apply {
                text = "Локальный ИИ-ассистент"
                textSize = 12f
                setTextColor(0xFF9992B4.toInt())
                setPadding(dp(4), 0, 0, dp(18))
            })
        }
        val actions = if (right) listOf(
            "＋  Новый чат" to { startNewChat() },
            "◷  История чатов" to { showConversationHistory() },
            "⚙  Настройки" to { showSettingsMenu() },
            "◈  Память" to { showMemory() },
            "↪  Выход" to { finish() }
        ) else listOf(
            "＋  Новый чат" to { startNewChat() },
            "⌘  KAVERN Code" to { showCodeWorkspace() },
            "▧  KAVERN Photo" to { showPhotoGenerator() },
            "◇  KAVERN 3D" to { show3DGenerator() },
            "◉  Чаты и история" to { showConversationHistory() },
            "⚙  Настройки" to { showSettingsMenu() },
            "◈  Память" to { showMemory() },
            "?  Помощь" to {
                AlertDialog.Builder(this).setTitle("Помощь")
                    .setMessage("Пиши запрос обычным текстом. KAVERN сам выбирает доступные инструменты. Через + можно открыть камеру, фото, файлы или плагины.")
                    .setPositiveButton("Понятно", null).show()
            },
            "ⓘ  О приложении" to {
                AlertDialog.Builder(this).setTitle("KAVERN")
                    .setMessage("Локальный ИИ-ассистент. Модель и история хранятся на устройстве.")
                    .setPositiveButton("Закрыть", null).show()
            }
        )
        actions.forEach { (label, action) ->
            val button = Button(this).apply {
                text = label
                textSize = 15f
                isAllCaps = false
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setTextColor(0xFFEAE5FA.toInt())
                setPadding(dp(14), 0, dp(10), 0)
                background = roundedBackground(0xFF201D2D.toInt(), 0xFF353047.toInt(), 16)
                setOnClickListener {
                    dialog.dismiss()
                    action()
                }
            }
            val params = LinearLayout.LayoutParams(-1, dp(54))
            params.bottomMargin = dp(8)
            panel.addView(button, params)
        }

        dialog.setContentView(frame)
        dialog.setCancelable(true)
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
        dialog.window?.setLayout(-1, -1)
        panel.startAnimation(android.view.animation.TranslateAnimation(
            if (right) dp(340).toFloat() else -dp(340).toFloat(), 0f, 0f, 0f
        ).apply { duration = 220; fillAfter = true })
    }

    private fun showCodeWorkspace() {
        val prefs = getSharedPreferences("kavern_code_workspace", MODE_PRIVATE)
        val dialog = android.app.Dialog(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(14)); setBackgroundColor(0xFF0D0D16.toInt()) }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply { text = "KAVERN CODE"; textSize = 20f; setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(0xFFF4F0FF.toInt()) }, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(Button(this).apply { text = "✕"; setOnClickListener { dialog.dismiss() } }, LinearLayout.LayoutParams(dp(48), dp(44)))
        root.addView(header)
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(18)) }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        fun field(hintText: String, value: String = ""): EditText = EditText(this).apply { hint = hintText; setText(value); setTextColor(0xFFF0ECFA.toInt()); setHintTextColor(0xFF8E89A6.toInt()); textSize = 14f; maxLines = 2; setPadding(dp(12), dp(8), dp(12), dp(8)); background = roundedBackground(0xFF191824.toInt(), 0xFF39334F.toInt(), 12) }
        fun label(value: String) { content.addView(TextView(this).apply { text = value; textSize = 12f; setTextColor(0xFFAAA3C2.toInt()); setPadding(dp(2), dp(9), dp(2), dp(4)) }) }
        fun addField(title: String, view: EditText) { label(title); content.addView(view, LinearLayout.LayoutParams(-1, dp(48))) }
        fun actionButton(title: String, action: () -> Unit): Button = Button(this).apply { text = title; isAllCaps = false; textSize = 13f; setTextColor(0xFFF2EEFF.toInt()); background = roundedBackground(0xFF29213D.toInt(), 0xFF5B438F.toInt(), 14); setOnClickListener { action() } }
        val taskInput = field("Опиши, какой код нужно создать или исправить").apply { minLines = 2; maxLines = 4 }
        addField("ЗАДАЧА ДЛЯ АГЕНТА", taskInput)
        val repoInput = field("owner/repository", prefs.getString("repo", "").orEmpty())
        val branchInput = field("Ветка", prefs.getString("branch", "main").orEmpty())
        val directoryInput = field("Папка репозитория", prefs.getString("directory", "").orEmpty())
        val pathInput = field("Путь к файлу, например app/src/main.kt", prefs.getString("path", "").orEmpty())
        addField("GITHUB REPOSITORY", repoInput)
        addField("ВЕТКА", branchInput)
        addField("ПАПКА ДЛЯ ПРОСМОТРА", directoryInput)
        addField("ФАЙЛ", pathInput)
        val editor = EditText(this).apply { hint = "Код появится здесь. Можно редактировать вручную."; setText(prefs.getString("draft", "").orEmpty()); setTextColor(0xFFE9E7F1.toInt()); setHintTextColor(0xFF827D99.toInt()); textSize = 13f; typeface = android.graphics.Typeface.MONOSPACE; gravity = Gravity.TOP or Gravity.START; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; minLines = 14; maxLines = 80; setHorizontallyScrolling(true); setPadding(dp(12), dp(12), dp(12), dp(12)); background = roundedBackground(0xFF11121B.toInt(), 0xFF39334F.toInt(), 12) }
        label("РЕДАКТОР КОДА")
        content.addView(editor, LinearLayout.LayoutParams(-1, dp(320)))
        val statusLabel = TextView(this).apply { text = if (engine.hasModel) "Локальная модель готова. Интернет-инструменты подключаются только при наличии сети." else "Сначала загрузи GGUF-модель для генерации кода."; textSize = 12f; setTextColor(0xFFB5AEC9.toInt()); setPadding(dp(3), dp(8), dp(3), dp(8)) }
        content.addView(statusLabel)
        var loadedSha: String? = null
        var loadedPath: String? = null
        var actionRunning = false
        fun saveDraft() { prefs.edit().putString("repo", repoInput.text.toString()).putString("branch", branchInput.text.toString()).putString("directory", directoryInput.text.toString()).putString("path", pathInput.text.toString()).putString("draft", editor.text.toString().take(900_000)).apply() }
        fun runAction(labelText: String, block: suspend () -> Unit) {
            if (actionRunning) return
            actionRunning = true
            statusLabel.text = labelText
            activityScope.launch {
                try { block() } catch (error: Exception) { statusLabel.text = error.message ?: "Операция не выполнена." } finally { actionRunning = false }
            }
        }
        fun showTokenDialog() {
            val tokenInput = EditText(this).apply { hint = "github_pat_…"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; maxLines = 1 }
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)); addView(TextView(this@MainActivity).apply { text = "Создай Fine-grained personal access token на GitHub и дай доступ только к нужному репозиторию: Contents → Read and write. Токен хранится зашифрованным через Android Keystore и отправляется только на api.github.com. Не вставляй токен в чат."; textSize = 13f; setTextColor(0xFFE0DCEC.toInt()) }); addView(tokenInput, LinearLayout.LayoutParams(-1, dp(54))) }
            AlertDialog.Builder(this).setTitle("Подключить GitHub").setView(panel)
                .setPositiveButton("СОХРАНИТЬ") { _, _ -> try { githubClient.saveToken(tokenInput.text.toString()); tokenInput.setText(""); statusLabel.text = "GitHub подключён." } catch (error: Exception) { statusLabel.text = error.message ?: "Не удалось сохранить GitHub token." } }
                .setNeutralButton("ОТКЛЮЧИТЬ") { _, _ -> githubClient.clearToken(); statusLabel.text = "GitHub отключён." }
                .setNegativeButton("ОТМЕНА", null).show()
        }
        fun loadGitHubFile() {
            val repo = repoInput.text.toString().trim(); val branch = branchInput.text.toString().trim().ifBlank { "main" }; val path = pathInput.text.toString().trim()
            if (path.isBlank()) { statusLabel.text = "Укажи путь к файлу."; return }
            runAction("ЗАГРУЗКА ФАЙЛА ИЗ GITHUB…") { val file = withContext(Dispatchers.IO) { githubClient.readFile(repo, branch, path) }; editor.setText(file.text); loadedSha = file.sha; loadedPath = file.path; statusLabel.text = "Открыт ${file.path}. Изменения ещё не отправлены в GitHub." }
        }
        fun browseGitHubDirectory() {
            val repo = repoInput.text.toString().trim(); val branch = branchInput.text.toString().trim().ifBlank { "main" }; val directory = directoryInput.text.toString().trim()
            runAction("ПОЛУЧЕНИЕ СПИСКА ФАЙЛОВ…") {
                val entries = withContext(Dispatchers.IO) { githubClient.listFiles(repo, branch, directory) }
                if (entries.isEmpty()) { statusLabel.text = "В этой папке нет доступных файлов."; return@runAction }
                val labels = entries.map { (if (it.type == "dir") "ПАПКА  " else "ФАЙЛ  ") + it.name }.toTypedArray()
                AlertDialog.Builder(this@MainActivity).setTitle(if (directory.isBlank()) repo else directory).setItems(labels) { _, index ->
                    val entry = entries[index]
                    if (entry.type == "dir") { directoryInput.setText(entry.path); browseGitHubDirectory() }
                    else { pathInput.setText(entry.path); loadGitHubFile() }
                }.setNegativeButton("ЗАКРЫТЬ", null).show()
                statusLabel.text = "Найдено элементов: ${entries.size}. Выбери файл или папку."
            }
        }
        val topActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        topActions.addView(actionButton("СГЕНЕРИРОВАТЬ КОД") {
            val prompt = taskInput.text.toString().trim()
            if (prompt.isBlank()) { statusLabel.text = "Сначала опиши задачу."; return@actionButton }
            if (!engine.hasModel) { statusLabel.text = "Загрузи локальную GGUF-модель в основном чате."; return@actionButton }
            runAction("ПЛАНИРОВАНИЕ И ГЕНЕРАЦИЯ КОДА…") {
                val canSearch = NetworkState.hasValidatedInternet(this@MainActivity) && (onlineSearchEnabled || WebSearch.shouldSearch(prompt))
                val sources = if (canSearch) WebSearch.search(prompt, 10) else emptyList()
                val expanded = if (sources.isNotEmpty() && NetworkState.hasValidatedInternet(this@MainActivity)) withContext(Dispatchers.IO) { WebPageReader.expand(sources, 4) } else emptyList()
                val context = (expanded.ifEmpty { sources }).joinToString("\\n\\n") { "Источник: ${it.title} (${it.provider})\\nURL: ${it.url}\\n${it.snippet}" }.take(8000)
                val result = pipeline.run(question = prompt, onlineSearch = sources.isNotEmpty(), externalContext = context, codingTimeBudgetMillis = codingTimeBudgetMillis) { stage -> runOnUiThread { statusLabel.text = stage } }
                editor.setText(result.answer)
                saveDraft()
                statusLabel.text = "Готово. Просмотри код, затем сохрани его локально или отправь в GitHub."
            }
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
        topActions.addView(actionButton("GITHUB TOKEN") { showTokenDialog() }, LinearLayout.LayoutParams(dp(128), dp(52)))
        content.addView(topActions)
        val githubActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        githubActions.addView(actionButton("ФАЙЛЫ") { browseGitHubDirectory() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        githubActions.addView(actionButton("ОТКРЫТЬ") { loadGitHubFile() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        githubActions.addView(actionButton("СОХРАНИТЬ") {
            val repo = repoInput.text.toString().trim(); val branch = branchInput.text.toString().trim().ifBlank { "main" }; val path = pathInput.text.toString().trim(); val source = editor.text.toString()
            if (path.isBlank()) { statusLabel.text = "Укажи путь файла для сохранения."; return@actionButton }
            if (source.isBlank()) { statusLabel.text = "Редактор пуст."; return@actionButton }
            runAction("ОТПРАВКА ИЗМЕНЕНИЙ В GITHUB…") {
                val sha = if (loadedPath == path) loadedSha else null
                val saved = withContext(Dispatchers.IO) { githubClient.saveFile(repo, branch, path, source, sha, "Update $path from KAVERN Code") }
                loadedSha = saved.sha; loadedPath = path; saveDraft()
                statusLabel.text = if (saved.commitUrl.isNotBlank()) "Коммит создан: ${saved.commitUrl}" else "Файл сохранён в GitHub."
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        content.addView(githubActions)
        content.addView(actionButton("СОХРАНИТЬ ЧЕРНОВИК НА УСТРОЙСТВЕ") { saveDraft(); statusLabel.text = "Черновик сохранён локально." }, LinearLayout.LayoutParams(-1, dp(46)))
        dialog.setContentView(root)
        dialog.setOnDismissListener { saveDraft() }
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF0D0D16.toInt()))
        dialog.window?.setLayout(-1, -1)
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    private fun showPhotoGenerator() {
        val prompt = EditText(this).apply {
            hint = "Опиши изображение: стиль, объект, окружение, свет…"
            setTextColor(0xFFF0ECFA.toInt())
            setHintTextColor(0xFF8E89A6.toInt())
            minLines = 3
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        AlertDialog.Builder(this)
            .setTitle("KAVERN PHOTO")
            .setMessage("Генерация через FAL FLUX расходует кредиты. Созданные файлы закрыты ACL для твоего аккаунта и удаляются с CDN через 7 дней; локальная копия остаётся в KAVERN. FAL по умолчанию может хранить запросы и результаты до 90 дней — не отправляй секретные данные.")
            .setView(prompt)
            .setPositiveButton("СОЗДАТЬ") { _, _ -> startImageGeneration(prompt.text.toString()) }
            .setNeutralButton("API KEY") { _, _ -> showCreativeKeyDialog(imageProvider = true) }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun show3DGenerator() {
        val prompt = EditText(this).apply {
            hint = "Опиши 3D-объект: форма, материалы, детали, назначение…"
            setTextColor(0xFFF0ECFA.toInt())
            setHintTextColor(0xFF8E89A6.toInt())
            minLines = 3
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        AlertDialog.Builder(this)
            .setTitle("KAVERN 3D")
            .setMessage("Создание GLB-модели через Meshy. Генерация расходует кредиты Meshy.")
            .setView(prompt)
            .setPositiveButton("СОЗДАТЬ") { _, _ -> startModelGeneration(prompt.text.toString()) }
            .setNeutralButton("API KEY") { _, _ -> showCreativeKeyDialog(imageProvider = false) }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun showCreativeKeyDialog(imageProvider: Boolean) {
        val prompt = EditText(this).apply {
            hint = if (imageProvider) "FAL API key" else "Meshy API key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            maxLines = 1
        }
        val provider = if (imageProvider) "FAL" else "Meshy"
        val message = if (imageProvider) {
            "Создай ключ в аккаунте FAL. KAVERN хранит его зашифрованным через Android Keystore. Запросы отправляются только на queue.fal.run. На рутованном устройстве локальный ключ всё равно можно извлечь; для максимальной защиты нужен собственный серверный прокси."
        } else {
            "Создай API key в Meshy Developer Platform. KAVERN хранит его зашифрованным через Android Keystore. Запросы отправляются только на api.meshy.ai. На рутованном устройстве локальный ключ всё равно можно извлечь; для максимальной защиты нужен собственный серверный прокси."
        }
        AlertDialog.Builder(this)
            .setTitle("Подключить " + provider)
            .setMessage(message)
            .setView(prompt)
            .setPositiveButton("СОХРАНИТЬ") { _, _ ->
                try {
                    if (imageProvider) creativeMedia.saveFalKey(prompt.text.toString()) else creativeMedia.saveMeshyKey(prompt.text.toString())
                    prompt.setText("")
                    appendMessage("KAVERN", provider + " подключён. Ключ зашифрован на устройстве.")
                } catch (error: Exception) {
                    appendMessage("Ошибка", error.message ?: "Не удалось сохранить API key.")
                }
            }
            .setNeutralButton("УДАЛИТЬ КЛЮЧ") { _, _ ->
                if (imageProvider) creativeMedia.clearFalKey() else creativeMedia.clearMeshyKey()
                appendMessage("KAVERN", provider + " отключён.")
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun startImageGeneration(prompt: String) {
        if (prompt.isBlank()) { appendMessage("KAVERN", "Сначала опиши изображение."); return }
        if (!creativeMedia.hasFalKey()) { showCreativeKeyDialog(imageProvider = true); return }
        setBusy(true, "KAVERN PHOTO • ГЕНЕРАЦИЯ…")
        activeMediaJob = activityScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { creativeMedia.generateImage(prompt) }
                if (!destroyed) {
                    appendMessage("KAVERN PHOTO", "Изображение создано. Файл сохранён внутри KAVERN.")
                    appendGeneratedImage(result.file)
                    status.text = "KAVERN PHOTO • ГОТОВО"
                }
            } catch (error: Exception) {
                if (!destroyed) {
                    appendMessage("KAVERN PHOTO", if (error is kotlinx.coroutines.CancellationException) "Генерация остановлена." else error.message ?: "Не удалось создать изображение.")
                    status.text = "KAVERN PHOTO • ОСТАНОВЛЕНО"
                }
            } finally { if (!destroyed) setBusy(false) }
        }.also { job -> job.invokeOnCompletion { if (activeMediaJob === job) activeMediaJob = null } }
    }

    private fun startModelGeneration(prompt: String) {
        if (prompt.isBlank()) { appendMessage("KAVERN", "Сначала опиши 3D-модель."); return }
        if (!creativeMedia.hasMeshyKey()) { showCreativeKeyDialog(imageProvider = false); return }
        setBusy(true, "KAVERN 3D • СОЗДАНИЕ МОДЕЛИ…")
        activeMediaJob = activityScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { creativeMedia.generateModel(prompt) }
                if (!destroyed) {
                    appendMessage("KAVERN 3D", "Модель GLB создана и сохранена локально. Её можно вращать прямо в чате.")
                    appendGeneratedModel(result)
                    status.text = "KAVERN 3D • ГОТОВО"
                }
            } catch (error: Exception) {
                if (!destroyed) {
                    appendMessage("KAVERN 3D", if (error is kotlinx.coroutines.CancellationException) "Создание модели остановлено." else error.message ?: "Не удалось создать 3D-модель.")
                    status.text = "KAVERN 3D • ОСТАНОВЛЕНО"
                }
            } finally { if (!destroyed) setBusy(false) }
        }.also { job -> job.invokeOnCompletion { if (activeMediaJob === job) activeMediaJob = null } }
    }

    private fun appendGeneratedImage(file: File) {
        if (!file.exists() || file.length() <= 0L) return
        val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath) ?: return
        val image = android.widget.ImageView(this).apply {
            setImageBitmap(bitmap)
            adjustViewBounds = true
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(0xFF15141F.toInt())
            contentDescription = "Сгенерированное изображение KAVERN"
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            setPadding(dp(2), dp(4), dp(2), dp(8))
            addView(image, LinearLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.82f).toInt(), dp(300)))
        }
        chatContent.addView(row)
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun appendGeneratedModel(model: GeneratedModel) {
        model.thumbnail?.let { appendGeneratedImage(it) }
        val viewerDir = File(filesDir, "kavern_viewer")
        val viewerLibrary = File(viewerDir, "model-viewer-4.4.0.min.js")
        if (!viewerLibrary.exists() || !model.file.exists()) {
            appendMessage("KAVERN 3D", "GLB сохранён: ${model.file.name}. Библиотека интерактивного просмотра пока недоступна.")
            return
        }
        val assetLoader = androidx.webkit.WebViewAssetLoader.Builder()
            .addPathHandler(
                "/viewer/",
                androidx.webkit.WebViewAssetLoader.InternalStoragePathHandler(this, viewerDir)
            )
            .build()
        val webView = android.webkit.WebView(this).apply {
            setBackgroundColor(0xFF11121B.toInt())
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            webViewClient = object : androidx.webkit.WebViewClientCompat() {
                override fun shouldOverrideUrlLoading(
                    view: android.webkit.WebView,
                    request: android.webkit.WebResourceRequest
                ): Boolean = !request.url.host.equals("appassets.androidplatform.net", true)
                override fun shouldInterceptRequest(
                    view: android.webkit.WebView,
                    request: android.webkit.WebResourceRequest
                ): android.webkit.WebResourceResponse? {
                    return if (request.url.host.equals("appassets.androidplatform.net", true)) {
                        assetLoader.shouldInterceptRequest(request.url)
                    } else {
                        android.webkit.WebResourceResponse(
                            "text/plain", "UTF-8", java.io.ByteArrayInputStream(ByteArray(0))
                        )
                    }
                }

                override fun shouldInterceptRequest(
                    view: android.webkit.WebView,
                    url: String
                ): android.webkit.WebResourceResponse? {
                    val uri = android.net.Uri.parse(url)
                    return if (uri.host.equals("appassets.androidplatform.net", true)) {
                        assetLoader.shouldInterceptRequest(uri)
                    } else {
                        android.webkit.WebResourceResponse(
                            "text/plain", "UTF-8", java.io.ByteArrayInputStream(ByteArray(0))
                        )
                    }
                }
            }
        }
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <script type="module" src="/viewer/model-viewer-4.4.0.min.js"></script>
            <style>html,body{margin:0;width:100%;height:100%;background:#11121b}model-viewer{width:100%;height:100%;background:#11121b;--poster-color:#11121b}</style>
            </head><body><model-viewer src="/viewer/${model.file.name}" camera-controls auto-rotate shadow-intensity="1" exposure="1" interaction-prompt="auto"></model-viewer></body></html>
        """.trimIndent()
        webView.loadDataWithBaseURL(
            "https://appassets.androidplatform.net/",
            html,
            "text/html",
            "UTF-8",
            null
        )
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(4), dp(2), dp(8))
            addView(webView, LinearLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.9f).toInt(), dp(300)))
        }
        chatContent.addView(row)
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun showSettingsMenu() {
        val items = arrayOf(
            "Модель: выбрать GGUF",
            "Сменить установленную модель",
            "Скачать модель",
            "Веб-поиск: " + if (onlineSearchEnabled) "включён" else "выключен",
            "Усилие рассуждения",
            "Время на разработку кода: " + CodingTimeBudget.fromMillis(codingTimeBudgetMillis).display(),
            "Плагины и онлайн-провайдеры",
            "Долговременная память",
            "Озвучивание ответов: " + if (autoSpeechEnabled) "включено" else "выключено"
        )
        AlertDialog.Builder(this)
            .setTitle("Настройки KAVERN")
            .setItems(items) { _, index ->
                when (index) {
                    0 -> openModelPicker()
                    1 -> showInstalledModels()
                    2 -> downloadRecommendedModel()
                    3 -> {
                        onlineSearchEnabled = !onlineSearchEnabled
                        appendMessage("KAVERN", "Веб-поиск " + if (onlineSearchEnabled) "включён." else "выключен.")
                    }
                    4 -> showReasoningEffortPicker()
                    5 -> showCodingTimeBudgetPicker()
                    6 -> showOnlineAgentSettings()
                    7 -> showMemory()
                    8 -> toggleAutoSpeech()
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun showAttachmentMenu() {
        val dialog = android.app.Dialog(this)
        val frame = android.widget.FrameLayout(this)
        frame.setBackgroundColor(0x66000000)
        frame.addView(android.view.View(this).apply { setOnClickListener { dialog.dismiss() } },
            android.widget.FrameLayout.LayoutParams(-1, -1))
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = roundedBackground(0xFF171522.toInt(), 0xFF4A3B70.toInt(), 24)
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val choices = listOf(
            "📷\nКамера" to { launchCamera() },
            "▧\nФото" to { launchPhotoPicker() },
            "▰\nФайлы" to { launchGeneralFilePicker() },
            "✣\nПлагины" to { showOnlineAgentSettings() }
        )
        choices.forEach { (label, action) ->
            val button = Button(this).apply {
                text = label
                textSize = 13f
                isAllCaps = false
                setTextColor(0xFFECE6FF.toInt())
                background = roundedBackground(0xFF252137.toInt(), 0xFF40365F.toInt(), 18)
                setOnClickListener {
                    dialog.dismiss()
                    action()
                }
            }
            val params = LinearLayout.LayoutParams(0, dp(78), 1f)
            params.setMargins(dp(3), 0, dp(3), 0)
            row.addView(button, params)
        }
        panel.addView(row)
        val cancel = Button(this).apply {
            text = "Отмена"
            isAllCaps = false
            setTextColor(0xFFA995E8.toInt())
            background = null
            setOnClickListener { dialog.dismiss() }
        }
        panel.addView(cancel, LinearLayout.LayoutParams(-1, dp(42)))
        val panelParams = android.widget.FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(28))
        }
        frame.addView(panel, panelParams)
        dialog.setContentView(frame)
        dialog.setCancelable(true)
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
        dialog.window?.setLayout(-1, -1)
        panel.startAnimation(android.view.animation.TranslateAnimation(0f, 0f, dp(220).toFloat(), 0f).apply {
            duration = 200
            fillAfter = true
        })
    }

    private fun launchCamera() {
        val intent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
        try {
            startActivityForResult(intent, CAMERA_REQUEST)
        } catch (_: android.content.ActivityNotFoundException) {
            appendMessage("KAVERN", "На устройстве не найдено приложение камеры.")
        }
    }

    private fun launchPhotoPicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(Intent.createChooser(intent, "Выбрать изображение"), PHOTO_REQUEST)
        } catch (error: Exception) {
            appendMessage("Ошибка", error.message ?: "Не удалось открыть галерею.")
        }
    }

    private fun launchGeneralFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, FILE_ATTACHMENT_REQUEST)
        } catch (error: Exception) {
            appendMessage("Ошибка", error.message ?: "Не удалось открыть файлы.")
        }
    }

    private fun startNewChat() {
        if (busy) {
            appendMessage("KAVERN", "Сначала дождись завершения или останови текущий запрос.")
            return
        }
        chatContent.removeAllViews()
        transcriptChars = 0
        pendingImageLabel = null
        lastSuccessfulQuestion = null
        lastSuccessfulAnswer = null
        lastSuccessfulSearchEnabled = false
        regenerateButton.isEnabled = false
        copyButton.isEnabled = false
        speechButton.isEnabled = false
        appendMessage("KAVERN", "Новый чат. Чем могу помочь?")
    }

    private fun startVoiceInput() {
        val languages = listOf(
            "Русский" to "ru-RU",
            "Українська" to "uk-UA",
            "Язык устройства" to Locale.getDefault().toLanguageTag()
        )
        AlertDialog.Builder(this)
            .setTitle("Язык распознавания")
            .setItems(languages.map { it.first }.toTypedArray()) { _, index ->
                launchVoiceRecognizer(languages[index].second)
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }

    private fun launchVoiceRecognizer(languageTag: String) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Скажи запрос для KAVERN")
        }
        try {
            startActivityForResult(intent, SPEECH_REQUEST)
        } catch (_: android.content.ActivityNotFoundException) {
            appendMessage("KAVERN", "На устройстве нет приложения для распознавания речи. Установи или включи системный сервис распознавания речи.")
        } catch (error: Exception) {
            appendMessage("Ошибка", error.message ?: "Не удалось открыть распознавание речи.")
        }
    }

    private fun regenerateLastAnswer() {
        if (busy) return
        val question = lastSuccessfulQuestion ?: return
        input.setText(question)
        input.setSelection(input.text.length)
        sendMessage(lastSuccessfulSearchEnabled)
    }

    private fun copyLastAnswer() {
        val answer = lastSuccessfulAnswer ?: return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("KAVERN", answer))
        status.text = "ОТВЕТ СКОПИРОВАН"
    }

    private fun initializeSpeech() {
        textToSpeech = TextToSpeech(this) { result ->
            if (!destroyed) {
                speechReady = result == TextToSpeech.SUCCESS && configureSpeechLanguage()
                runOnUiThread {
                    if (!destroyed) {
                        speechButton.isEnabled = !busy && speechReady && lastSuccessfulAnswer != null
                        if (speechReady && autoSpeechEnabled) speakLastAnswer()
                        if (!speechReady) {
                            status.text = "ГОЛОС НЕДОСТУПЕН • ПРОВЕРЬТЕ TTS В НАСТРОЙКАХ ANDROID"
                        }
                    }
                }
            }
        }
    }

    private fun configureSpeechLanguage(): Boolean {
        val locales = listOf(Locale("ru", "RU"), Locale("uk", "UA"), Locale.getDefault()).distinct()
        return locales.any { locale ->
            val result = textToSpeech?.setLanguage(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
            result >= TextToSpeech.LANG_AVAILABLE
        }
    }

    private fun speakLastAnswer() {
        lastSuccessfulAnswer?.let { speakText(it) }
    }

    private fun speakText(text: String) {
        val speaker = textToSpeech
        if (!speechReady || speaker == null) {
            status.text = "ГОЛОС ЕЩЁ НЕ ГОТОВ"
            return
        }
        val speech = SpeechTextRules.prepare(text)
        if (speech.isBlank()) return
        speaker.speak(speech, TextToSpeech.QUEUE_FLUSH, null, "kavern-answer")
    }

    private fun toggleAutoSpeech() {
        autoSpeechEnabled = !autoSpeechEnabled
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO_SPEECH, autoSpeechEnabled)
            .apply()
        autoSpeechButton.text = if (autoSpeechEnabled) "АВТОГОЛОС: ВКЛ" else "АВТОГОЛОС: ВЫКЛ"
        if (autoSpeechEnabled) speakLastAnswer() else textToSpeech?.stop()
    }

    private fun showConversationHistory() {
        activityScope.launch {
            val entries = withContext(Dispatchers.IO) { database.recentConversations(20) }
            if (destroyed) return@launch
            if (entries.isEmpty()) {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("История диалогов")
                    .setMessage("Сохранённых диалогов пока нет.")
                    .setPositiveButton("ЗАКРЫТЬ", null)
                    .show()
                return@launch
            }
            val labels = entries.mapIndexed { index, entry ->
                (index + 1).toString() + ". " + entry.first.replace("\n", " ").take(72)
            }
            AlertDialog.Builder(this@MainActivity)
                .setTitle("История диалогов • " + entries.size)
                .setItems(labels.toTypedArray()) { _, index ->
                    val (question, answer) = entries[index]
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Диалог")
                        .setMessage("Ты:\n$question\n\nKAVERN:\n$answer")
                        .setPositiveButton("КОПИРОВАТЬ ОТВЕТ") { _, _ ->
                            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("KAVERN", answer))
                        }
                        .setNegativeButton("ЗАКРЫТЬ", null)
                        .show()
                }
                .setNegativeButton("ЗАКРЫТЬ", null)
                .show()
        }
    }

    private fun showMemory() {
        activityScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                database.recentMemoryContext(12) to database.memoryCount()
            }
            if (destroyed) return@launch
            val content = snapshot.first.ifBlank { "Память пока пуста." }
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Долговременная память • " + snapshot.second + " записей")
                .setMessage(
                    content + "\n\nДанные хранятся в закрытой базе приложения. База не зашифрована отдельно, но Android backup отключён."
                )
                .setPositiveButton("ЗАКРЫТЬ", null)
                .setNeutralButton("УДАЛИТЬ ВСЁ") { _, _ ->
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Удалить личные данные?")
                        .setMessage("Будут удалены история диалогов, долговременная память и журналы агентов. Встроенные знания, API-ключи и файлы моделей останутся.")
                        .setPositiveButton("УДАЛИТЬ") { _, _ ->
                            activityScope.launch {
                                try {
                                    withContext(Dispatchers.IO) { database.clearAllPersonalData() }
                                    if (!destroyed) {
                                        chatContent.removeAllViews()
                                        transcriptChars = 0
                                        lastSuccessfulQuestion = null
                                        lastSuccessfulAnswer = null
                                        lastSuccessfulSearchEnabled = false
                                        regenerateButton.isEnabled = false
                                        copyButton.isEnabled = false
                                        speechButton.isEnabled = false
                                        appendMessage("KAVERN", "История, память и журналы агентов удалены.")
                                    }
                                } catch (error: Exception) {
                                    if (!destroyed) appendMessage("Ошибка", error.message ?: "Не удалось удалить личные данные.")
                                }
                            }
                        }
                        .setNegativeButton("ОТМЕНА", null)
                        .show()
                }
                .show()
        }
    }

    private fun showReasoningEffortPicker() {
        val levels = ReasoningEffort.values()
        val labels = levels.map { it.label + " — " + it.description }
        AlertDialog.Builder(this)
            .setTitle("Усилие рассуждения")
            .setSingleChoiceItems(labels.toTypedArray(), levels.indexOf(reasoningEffort)) { dialog, index ->
                reasoningEffort = levels[index]
                engine.setReasoningEffort(reasoningEffort)
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putString(KEY_REASONING_EFFORT, reasoningEffort.storageValue)
                    .apply()
                effortButton.text = "УСИЛИЕ: ${reasoningEffort.label.uppercase(Locale.ROOT)}"
                dialog.dismiss()
            }
            .setNegativeButton("ЗАКРЫТЬ", null)
            .show()
    }

    private fun showCodingTimeBudgetPicker() {
        val current = CodingTimeBudget.fromMillis(codingTimeBudgetMillis)
        val units = CodingTimeBudget.Unit.values()
        val amountInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(current.amount.toString())
            hint = "Например, 30"
            selectAll()
        }
        val unitSpinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item, units.map { it.label }
            )
            setSelection(units.indexOf(current.unit))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
            addView(TextView(this@MainActivity).apply {
                text = "Сколько времени выделить на написание, улучшение и повторную проверку кода?"
                textSize = 14f
                setTextColor(0xFFE8E5F2.toInt())
            })
            addView(amountInput, LinearLayout.LayoutParams(-1, dp(54)))
            addView(unitSpinner, LinearLayout.LayoutParams(-1, dp(52)))
            addView(TextView(this@MainActivity).apply {
                text = "Это максимальный бюджет, а не обязательное ожидание. Агент завершит работу раньше, если проверки примут результат; максимум 24 цикла доработки. Если Android выгрузит KAVERN, текущая сессия остановится. Допустимо от 1 минуты до 7 дней."
                textSize = 12f
                setTextColor(0xFFAAA4BE.toInt())
            })
        }
        AlertDialog.Builder(this)
            .setTitle("Время на разработку")
            .setView(content)
            .setPositiveButton("СОХРАНИТЬ") { _, _ ->
                val selection = CodingTimeBudget.parse(
                    amountInput.text.toString(), units[unitSpinner.selectedItemPosition.coerceIn(units.indices)]
                )
                if (selection == null) {
                    android.widget.Toast.makeText(this, "Укажи время от 1 минуты до 7 дней.", android.widget.Toast.LENGTH_LONG).show()
                } else {
                    codingTimeBudgetMillis = selection.durationMillis
                    getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                        .putLong(KEY_CODING_TIME_BUDGET, codingTimeBudgetMillis).apply()
                    appendMessage("KAVERN", "Бюджет времени на разработку установлен: " + selection.display() + ".")
                }
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }
    private fun showOnlineAgentSettings() {
        val configured = onlineAgents.configuredProviderIds()
        val options = OnlineAgentSwarm.providers.map { provider ->
            provider.name + if (provider.id in configured) " • КЛЮЧ СОХРАНЁН" else " • НЕ НАСТРОЕН"
        } + listOf(
            "Отправка вопросов онлайн-агентам: " + if (onlineAgents.isRemoteAgentsEnabled()) "ВКЛ" else "ВЫКЛ",
            "Передача памяти онлайн-агентам: " + if (onlineAgents.isMemorySharingEnabled()) "ВКЛ" else "ВЫКЛ"
        )
        AlertDialog.Builder(this)
            .setTitle("Бесплатные онлайн-провайдеры")
            .setItems(options.toTypedArray()) { _, index ->
                if (index < OnlineAgentSwarm.providers.size) {
                    editOnlineProvider(OnlineAgentSwarm.providers[index])
                } else if (index == OnlineAgentSwarm.providers.size) {
                    val enabled = onlineAgents.isRemoteAgentsEnabled()
                    AlertDialog.Builder(this)
                        .setTitle("Отправка запросов онлайн-агентам")
                        .setMessage(
                            if (enabled) {
                                "Отключить отправку вопросов и включённых веб-выдержек сторонним AI-провайдерам?"
                            } else {
                                "Разрешить отправлять вопросы и включённые веб-выдержки настроенным сторонним AI-провайдерам? Их правила хранения и обработки данных определяются самими провайдерами. Память не отправляется без отдельного разрешения."
                            }
                        )
                        .setPositiveButton(if (enabled) "ОТКЛЮЧИТЬ" else "РАЗРЕШИТЬ") { _, _ ->
                            onlineAgents.setRemoteAgentsEnabled(!enabled)
                            showOnlineAgentSettings()
                        }
                        .setNegativeButton("ОТМЕНА", null)
                        .show()
                } else {
                    val enabled = onlineAgents.isMemorySharingEnabled()
                    AlertDialog.Builder(this)
                        .setTitle("Передача памяти")
                        .setMessage(
                            if (enabled) {
                                "Отключить передачу релевантной памяти и последних диалогов?"
                            } else {
                                "Разрешить отправлять сторонним AI-провайдерам релевантную память и последние диалоги? Вопросы должны быть отдельно разрешены в настройках онлайн-агентов."
                            }
                        )
                        .setPositiveButton(if (enabled) "ОТКЛЮЧИТЬ" else "РАЗРЕШИТЬ") { _, _ ->
                            onlineAgents.setMemorySharingEnabled(!enabled)
                            showOnlineAgentSettings()
                        }
                        .setNegativeButton("ОТМЕНА", null)
                        .show()
                }
            }
            .setNegativeButton("ЗАКРЫТЬ", null)
            .show()
    }

    private fun editOnlineProvider(provider: OnlineProvider) {
        val configured = provider.id in onlineAgents.configuredProviderIds()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val keyInput = EditText(this).apply {
            hint = if (configured) "Ключ уже сохранён — пусто оставит прежний" else "Вставь API-ключ"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            maxLines = 1
        }
        val modelInput = EditText(this).apply {
            hint = "ID модели"
            setText(onlineAgents.modelFor(provider.id))
            maxLines = 1
        }
        form.addView(TextView(this).apply {
            text = provider.name + " • API-ключ хранится зашифрованно в Android Keystore. Вопросы и включённые веб-выдержки отправляются только после отдельного разрешения в настройках онлайн-агентов; память требует ещё одного отдельного разрешения."
        })
        form.addView(keyInput)
        form.addView(modelInput)
        AlertDialog.Builder(this)
            .setTitle("Настройка " + provider.name)
            .setView(form)
            .setPositiveButton("СОХРАНИТЬ") { _, _ ->
                try {
                    if (keyInput.text.isNullOrBlank() && !configured) throw IllegalArgumentException("Нужен API-ключ.")
                    onlineAgents.saveProvider(provider.id, keyInput.text.toString(), modelInput.text.toString())
                    onlineAgentsButton.text = "ОНЛАЙН-АГЕНТЫ: " + onlineAgents.configuredCount()
                    appendMessage("KAVERN", provider.name + " настроен. Бесплатный тариф зависит от ограничений провайдера.")
                } catch (error: Exception) {
                    appendMessage("Ошибка", error.message ?: "Не удалось сохранить настройки.")
                }
            }
            .setNeutralButton(if (configured) "УДАЛИТЬ КЛЮЧ" else "ОТМЕНА") { _, _ ->
                if (configured) {
                    onlineAgents.removeProvider(provider.id)
                    onlineAgentsButton.text = "ОНЛАЙН-АГЕНТЫ: " + onlineAgents.configuredCount()
                }
            }
            .setNegativeButton("НАЗАД", null)
            .show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun showInstalledModels() {
        if (busy) return
        val files = ModelCatalog.installedModelFiles(File(filesDir, "models"))
        if (files.isEmpty()) {
            appendMessage("KAVERN", "Внутренний каталог пуст. Сначала импортируй GGUF-файл.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Выбери установленную модель")
            .setItems(files.map { it.name + " • " + (it.length() / (1024L * 1024L)) + " МБ" }.toTypedArray()) { _, index ->
                loadInstalledModel(files[index])
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun validateModelSize(sizeBytes: Long): String? {
        val currentDevice = DeviceDetector.detect(this)
        return ModelCompatibilityRules.validateSize(
            sizeBytes,
            currentDevice.is64Bit,
            currentDevice.availableRamMb
        )
    }

    private fun validateModelFile(file: File): String? {
        ModelFileRules.validate(file)?.let { return it }
        return validateModelSize(file.length())
    }

    private fun loadInstalledModel(file: File) {
        val error = validateModelFile(file)
        if (error != null) {
            appendMessage("Ошибка", error)
            return
        }
        setBusy(true, "ПЕРЕКЛЮЧЕНИЕ МОДЕЛИ…")
        cancelButton.isEnabled = false // llama.cpp model loading is synchronous and cannot be interrupted safely.
        executor.execute {
            try {
                configureRuntimeProfile(file.name, file.length() / BYTES_PER_MB)
                engine.loadModel(file.absolutePath)
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putString(KEY_MODEL_PATH, file.absolutePath)
                    .apply()
                runOnUiThread {
                    if (!destroyed) {
                        status.text = if (engine.isGpuActive) "LOCAL AI • GPU OFFLOAD" else "LOCAL AI • CPU"
                        appendMessage("KAVERN", "Активная модель переключена: " + file.name + ". Вычисления: " + if (engine.isGpuActive) "GPU Vulkan." else "CPU.")
                        setBusy(false)
                    }
                }
            } catch (error: Exception) {
                restoreRuntimeProfileAfterFailedModelSwitch()
                runOnUiThread {
                    if (!destroyed) {
                        status.text = if (engine.hasModel) "LOCAL AI • МОДЕЛЬ АКТИВНА" else "OFFLINE • МОДЕЛЬ НЕ ЗАГРУЖЕНА"
                        appendMessage("Ошибка", error.message ?: "Не удалось переключить модель.")
                        setBusy(false)
                    }
                }
            }
        }
    }
    private fun openTextDocumentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/json", "application/xml", "application/javascript"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, DOCUMENT_PICKER_REQUEST)
    }

    private fun importTextDocument(uri: Uri) {
        if (busy) return
        setBusy(true, "ЧТЕНИЕ ДОКУМЕНТА…")
        executor.execute {
            try {
                val mime = contentResolver.getType(uri).orEmpty().lowercase()
                val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    .orEmpty()
                val extension = name.substringAfterLast('.', "").lowercase()
                val supported = mime.startsWith("text/") ||
                    mime in setOf("application/json", "application/xml", "application/javascript") ||
                    extension in setOf("txt", "md", "markdown", "json", "xml", "csv", "log", "kt", "java", "py", "js", "html", "css", "yaml", "yml")
                if (!supported) throw IllegalArgumentException("Поддерживаются текстовые файлы, JSON, XML, Markdown и исходный код.")
                val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                    val output = StringBuilder()
                    val buffer = CharArray(4096)
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        output.append(buffer, 0, count)
                        if (output.length > 200_000) {
                            throw IllegalArgumentException("Документ больше лимита 200000 символов.")
                        }
                    }
                    output.toString().removePrefix("\uFEFF")
                } ?: throw IllegalStateException("Не удалось открыть выбранный файл.")
                if (text.isBlank()) throw IllegalArgumentException("Документ пуст.")
                activeDocumentName = name.ifBlank { "Выбранный документ" }.take(180)
                activeDocumentText = text
                runOnUiThread {
                    if (!destroyed) {
                        documentButton.text = "ДОКУМЕНТ: " + activeDocumentName
                        appendMessage("KAVERN", "Документ загружен в память приложения. Символов: " + text.length + ". Доступны поиск, извлечение строк, заголовки, статистика и форматирование JSON. Файл не изменяется и не отправляется в сеть.")
                        setBusy(false)
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (!destroyed) {
                        appendMessage("Ошибка документа", error.message ?: "Не удалось прочитать файл.")
                        setBusy(false)
                    }
                }
            }
        }
    }

    private fun openModelPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/x-gguf"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, MODEL_PICKER_REQUEST)
    }

    @Deprecated("Uses the Storage Access Framework for compatibility with the current minimum SDK.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == SPEECH_REQUEST) {
            if (resultCode == RESULT_OK) {
                val recognized = data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    ?.trim()
                if (!recognized.isNullOrBlank()) {
                    input.setText(recognized)
                    input.setSelection(input.text.length)
                } else {
                    appendMessage("KAVERN", "Речь не распознана. Попробуй ещё раз.")
                }
            }
            return
        }
        if (requestCode == DOCUMENT_PICKER_REQUEST || requestCode == FILE_ATTACHMENT_REQUEST) {
            if (resultCode == RESULT_OK) data?.data?.let { importTextDocument(it) }
            return
        }
        if (requestCode == PHOTO_REQUEST) {
            if (resultCode == RESULT_OK) {
                pendingImageLabel = data?.data?.lastPathSegment ?: "Выбранное фото"
                appendMessage("KAVERN", "Фото выбрано. Сейчас локальная текстовая модель не умеет анализировать содержимое изображений; вложение сохранено как отметка в текущем запросе.")
            }
            return
        }
        if (requestCode == CAMERA_REQUEST) {
            if (resultCode == RESULT_OK) {
                val bitmap = data?.extras?.get("data") as? android.graphics.Bitmap
                if (bitmap != null) {
                    val photo = File(cacheDir, "kavern-camera-${System.currentTimeMillis()}.jpg")
                    runCatching {
                        FileOutputStream(photo).use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
                        pendingImageLabel = photo.name
                        appendMessage("KAVERN", "Снимок сделан. Анализ изображений пока не поддерживается локальной текстовой моделью.")
                    }.onFailure { appendMessage("Ошибка", it.message ?: "Не удалось сохранить снимок.") }
                }
            }
            return
        }
        if (requestCode != MODEL_PICKER_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // The model is copied into app-private storage, so a persisted URI is optional.
        }
        importAndLoadModel(uri)
    }

    private fun isAllowedModelHost(host: String): Boolean {
        val normalized = host.lowercase()
        return normalized == "huggingface.co" ||
            normalized.endsWith(".huggingface.co") ||
            normalized.endsWith(".xethub.hf.co")
    }

    private fun safeModelCopyLimit(expectedMaximumBytes: Long? = null): Long {
        val device = DeviceDetector.detect(this)
        val ramLimit = ModelCompatibilityRules.maxSafeModelBytes(device.availableRamMb, device.is64Bit)
        val diskLimit = (StatFs(filesDir.absolutePath).availableBytes - 128L * BYTES_PER_MB).coerceAtLeast(0L)
        val limit = minOf(ramLimit, diskLimit)
        return if (expectedMaximumBytes != null) minOf(limit, expectedMaximumBytes) else limit
    }

    private fun copyModelStream(input: java.io.InputStream, output: java.io.OutputStream, maxBytes: Long): Long =
        ModelFileCopyRules.copy(input, output, maxBytes) { operationCancelled || destroyed }

    private fun importedModelDisplayName(uri: Uri): String {
        val sourceName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull().orEmpty()
        val safeName = sourceName
            .substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .take(80)
        return safeName.takeIf { it.isNotBlank() } ?: "imported-model.gguf"
    }

    private fun importAndLoadModel(uri: Uri) {
        operationCancelled = false
        setBusy(true, "ИМПОРТ МОДЕЛИ…")
        executor.execute {
            var staged: File? = null
            var installed: File? = null
            var installedModelLoaded = false
            try {
                val descriptorLength = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                val maxCopyBytes = safeModelCopyLimit()
                if (maxCopyBytes < 24L) {
                    throw IllegalStateException("Недостаточно свободной RAM или места для безопасного импорта модели.")
                }
                if (descriptorLength > 0L && descriptorLength > maxCopyBytes) {
                    validateModelSize(descriptorLength)?.let { throw IllegalStateException(it) }
                    throw IllegalStateException("Файл превышает безопасный лимит импорта (" + (maxCopyBytes / BYTES_PER_MB) + " МБ).")
                }

                val modelsDirectory = File(filesDir, "models")
                if (!modelsDirectory.exists() && !modelsDirectory.mkdirs()) {
                    throw IllegalStateException("Не удалось создать папку моделей.")
                }
                val stamp = System.currentTimeMillis()
                staged = File(modelsDirectory, "incoming-$stamp.gguf")
                // Preserve the source GGUF name so the runtime can distinguish
                // compact 8B Q2/Q3 files from similarly sized 4B models.
                val sourceName = importedModelDisplayName(uri)
                val modelStem = sourceName.removeSuffix(".gguf").take(72)
                installed = File(modelsDirectory, "$modelStem-$stamp.gguf")

                val source = contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Не удалось открыть выбранный файл.")
                source.use { inputStream ->
                    FileOutputStream(staged).use { outputStream ->
                        copyModelStream(inputStream, outputStream, maxCopyBytes)
                        outputStream.fd.sync()
                    }
                }

                val validationError = validateModelFile(staged)
                if (validationError != null) throw IllegalStateException(validationError)
                if (!staged.renameTo(installed)) {
                    throw IllegalStateException("Не удалось сохранить модель во внутреннюю память.")
                }

                configureRuntimeProfile(installed.name, installed.length() / BYTES_PER_MB)
                engine.loadModel(installed.absolutePath)
                installedModelLoaded = true
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putString(KEY_MODEL_PATH, installed.absolutePath)
                    .apply()

                runOnUiThread {
                    if (!destroyed) {
                        status.text = if (engine.isGpuActive) "LOCAL AI • GPU OFFLOAD" else "LOCAL AI • CPU"
                        appendMessage("KAVERN", "Модель загружена: ${installed.name}. Вычисления: ${if (engine.isGpuActive) "GPU Vulkan" else "CPU"}.")
                        setBusy(false)
                    }
                }
            } catch (error: Exception) {
                staged?.delete()
                if (!installedModelLoaded) installed?.delete()
                restoreRuntimeProfileAfterFailedModelSwitch()
                runOnUiThread {
                    if (!destroyed) {
                        val cancelled = error is java.util.concurrent.CancellationException || operationCancelled
                        status.text = if (cancelled) "ИМПОРТ ОТМЕНЁН" else "OFFLINE • ОШИБКА ЗАГРУЗКИ"
                        appendMessage(if (cancelled) "KAVERN" else "Ошибка",
                            if (cancelled) "Импорт модели отменён." else error.message ?: "Не удалось импортировать модель.")
                        setBusy(false)
                    }
                }
            }
        }
    }

    private fun downloadRecommendedModel() {
        val recommended = ModelCatalog.recommendedDownload(deviceCapabilities)
        val options = ModelCatalog.availableDownloads(deviceCapabilities)
        if (options.isEmpty()) {
            appendMessage("KAVERN", "Сейчас свободной RAM недостаточно даже для самой маленькой модели. Закрой тяжёлые приложения и повтори проверку.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Выбери GGUF-модель")
            .setItems(options.map {
                it.displayName + " • около " + it.estimatedSizeMb + " МБ" +
                    if (it.id == recommended.id) " • РЕКОМЕНДОВАНА" else ""
            }.toTypedArray()) { _, index ->
                downloadModel(options[index])
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun downloadModel(model: DownloadableModel) {
        operationCancelled = false
        setBusy(true, "ПОДГОТОВКА ЗАГРУЗКИ " + model.displayName)
        executor.execute {
            var staged: File? = null
            var installed: File? = null
            var installedModelLoaded = false
            var connection: HttpURLConnection? = null
            try {
                val directory = File(filesDir, "models")
                if (!directory.exists() && !directory.mkdirs()) {
                    throw IllegalStateException("Не удалось создать папку моделей.")
                }
                val stamp = System.currentTimeMillis()
                val stagedFile = File(directory, "incoming-$stamp.gguf")
                val installedFile = File(directory, model.id + "-" + stamp + ".gguf")
                staged = stagedFile
                installed = installedFile

                val estimatedBytes = model.estimatedSizeMb * BYTES_PER_MB
                val estimatedLimit = estimatedBytes + maxOf(estimatedBytes / 10L, 32L * BYTES_PER_MB)
                val maxCopyBytes = safeModelCopyLimit(estimatedLimit)
                if (maxCopyBytes < estimatedBytes) {
                    validateModelSize(estimatedBytes)?.let { throw IllegalStateException(it) }
                    throw IllegalStateException("Недостаточно свободного места или RAM для выбранной модели.")
                }
                validateModelSize(estimatedBytes)?.let { throw IllegalStateException(it) }

                val initialUrl = URL(model.url)
                if (initialUrl.protocol != "https" || !isAllowedModelHost(initialUrl.host)) {
                    throw IllegalStateException("Недоверенный адрес модели.")
                }
                connection = (initialUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "KAVERNAI/0.4.1")
                    setRequestProperty("Accept-Encoding", "identity")
                }
                activeNetworkConnection = connection
                val response = connection.responseCode
                val finalUrl = connection.url
                if (finalUrl.protocol != "https" || !isAllowedModelHost(finalUrl.host)) {
                    throw IllegalStateException("Загрузка перенаправлена на недоверенный адрес.")
                }
                if (response !in 200..299) {
                    throw IllegalStateException("Hugging Face вернул HTTP $response.")
                }
                val totalBytes = connection.contentLengthLong
                if (totalBytes > 0L && totalBytes > maxCopyBytes) {
                    throw IllegalStateException("Сервер сообщил размер файла выше безопасного лимита.")
                }
                if (totalBytes > 0L) {
                    validateModelSize(totalBytes)?.let { throw IllegalStateException(it) }
                }

                connection.inputStream.use { inputStream ->
                    FileOutputStream(stagedFile).use { outputStream ->
                        val buffer = ByteArray(256 * 1024)
                        var downloaded = 0L
                        var lastReported = 0L
                        while (true) {
                            if (operationCancelled || destroyed) throw java.util.concurrent.CancellationException("Загрузка отменена.")
                            val remaining = maxCopyBytes - downloaded
                            val count = inputStream.read(buffer, 0, minOf(buffer.size.toLong(), remaining + 1L).toInt())
                            if (count < 0) break
                            if (count.toLong() > remaining) {
                                throw IllegalStateException("Сервер передал файл больше безопасного лимита загрузки.")
                            }
                            outputStream.write(buffer, 0, count)
                            downloaded += count
                            if (downloaded - lastReported >= 4L * 1024L * 1024L) {
                                lastReported = downloaded
                                val progress = if (totalBytes > 0L) {
                                    "ЗАГРУЗКА " + model.displayName + ": " + (downloaded * 100L / totalBytes) + "%"
                                } else {
                                    "ЗАГРУЖЕНО: " + downloaded / (1024L * 1024L) + " МБ"
                                }
                                runOnUiThread { if (!destroyed) status.text = progress }
                            }
                        }
                        outputStream.fd.sync()
                        if (totalBytes > 0L && downloaded != totalBytes) {
                            throw IllegalStateException("Загрузка прервалась: размер файла не совпадает.")
                        }
                    }
                }

                val validationError = validateModelFile(stagedFile)
                if (validationError != null) throw IllegalStateException(validationError)
                if (installedFile.exists() && !installedFile.delete()) {
                    throw IllegalStateException("Не удалось заменить старый файл модели.")
                }
                if (!stagedFile.renameTo(installedFile)) {
                    throw IllegalStateException("Не удалось сохранить скачанную модель.")
                }

                configureRuntimeProfile(installedFile.name, installedFile.length() / BYTES_PER_MB)
                engine.loadModel(installedFile.absolutePath)
                installedModelLoaded = true
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putString(KEY_MODEL_PATH, installedFile.absolutePath)
                    .apply()

                runOnUiThread {
                    if (!destroyed) {
                        status.text = if (engine.isGpuActive) "LOCAL AI • GPU OFFLOAD" else "LOCAL AI • CPU"
                        appendMessage("KAVERN", model.displayName + " загружена. Вычисления: " +
                            if (engine.isGpuActive) "GPU Vulkan." else "CPU.")
                        setBusy(false)
                    }
                }
            } catch (error: Exception) {
                staged?.delete()
                if (!installedModelLoaded && installed?.exists() == true) installed.delete()
                restoreRuntimeProfileAfterFailedModelSwitch()
                runOnUiThread {
                    if (!destroyed) {
                        val cancelled = error is java.util.concurrent.CancellationException || operationCancelled
                        status.text = if (cancelled) "ЗАГРУЗКА ОТМЕНЕНА" else "ОШИБКА ЗАГРУЗКИ МОДЕЛИ"
                        appendMessage(if (cancelled) "KAVERN" else "Ошибка",
                            if (cancelled) "Загрузка отменена." else error.message ?: "Не удалось скачать модель.")
                        setBusy(false)
                    }
                }
            } finally {
                connection?.disconnect()
                if (activeNetworkConnection === connection) activeNetworkConnection = null
            }
        }
    }

    private fun restoreSelectedModel() {
        val savedPath = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getString(KEY_MODEL_PATH, null) ?: return
        val modelFile = File(savedPath)
        val validationError = validateModelFile(modelFile)
        if (validationError != null) {
            status.text = "OFFLINE • МОДЕЛЬ НЕ ПОДХОДИТ УСТРОЙСТВУ"
            appendMessage("KAVERN", validationError)
            return
        }

        setBusy(true, "ЗАГРУЗКА СОХРАНЁННОЙ МОДЕЛИ…")
        cancelButton.isEnabled = false // llama.cpp model loading is synchronous and cannot be interrupted safely.
        executor.execute {
            try {
                configureRuntimeProfile(modelFile.name, modelFile.length() / BYTES_PER_MB)
                engine.loadModel(modelFile.absolutePath)
                runOnUiThread {
                    if (!destroyed) {
                        status.text = if (engine.isGpuActive) "LOCAL AI • GPU OFFLOAD" else "LOCAL AI • CPU"
                        appendMessage("KAVERN", "Сохранённая модель загружена. Вычисления: ${if (engine.isGpuActive) "GPU Vulkan" else "CPU"}.")
                        setBusy(false)
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (!destroyed) {
                        status.text = "OFFLINE • МОДЕЛЬ НЕ ЗАГРУЖЕНА"
                        appendMessage("Ошибка", error.message ?: "Не удалось загрузить модель.")
                        setBusy(false)
                    }
                }
            }
        }
    }

    private fun sendMessage(searchOverride: Boolean? = null) {
        val question = input.text.toString().trim()
        if (question.isEmpty() || busy) return
        val displayQuestion = question + if (pendingImageLabel != null) "\n\n[Изображение: $pendingImageLabel — локальная текстовая модель пока не умеет анализировать изображения]" else ""
        pendingImageLabel = null

        val memoryPrefixes = listOf("запомни", "запиши в память", "remember:")
        val memoryPrefix = memoryPrefixes.firstOrNull { question.lowercase().startsWith(it) }
        if (memoryPrefix != null) {
            val fact = question.substring(memoryPrefix.length).trim().removePrefix(":").trim()
            if (fact.isNotBlank()) {
                appendMessage("Ты", displayQuestion)
                input.setText("")
                setBusy(true, "СОХРАНЕНИЕ В ПАМЯТЬ…")
                activeChatJob = activityScope.launch {
                    try {
                        val count = withContext(Dispatchers.IO) {
                            database.saveMemory(fact, "", "explicit")
                            database.memoryCount()
                        }
                        if (!destroyed) appendMessage("KAVERN", "Сохранено в долговременную память. Записей: " + count)
                    } catch (error: Exception) {
                        if (!destroyed && error !is java.util.concurrent.CancellationException) {
                            appendMessage("Ошибка", error.message ?: "Не удалось сохранить память.")
                        }
                    } finally {
                        if (!destroyed) setBusy(false)
                    }
                }.also { job -> job.invokeOnCompletion { if (activeChatJob === job) activeChatJob = null } }
                return
            }
        }

        val intakePrompt = ProjectIntakeRules.questionnaire(question)
        if (intakePrompt != null) {
            appendMessage("Ты", displayQuestion)
            appendMessage("KAVERN • ИНТЕРВЬЮ", intakePrompt)
            input.setText("")
            lastSuccessfulQuestion = question
            lastSuccessfulAnswer = intakePrompt
            lastSuccessfulSearchEnabled = false
            regenerateButton.isEnabled = true
            copyButton.isEnabled = true
            status.text = "ЛОКАЛЬНАЯ АНКЕТА • ОЖИДАЮ ОТВЕТЫ"
            activityScope.launch(Dispatchers.IO) {
                runCatching { database.saveConversation(question, intakePrompt) }
            }
            appendProjectInterview()
            return
        }

        val searchRequested = searchOverride ?: (onlineSearchEnabled || WebSearch.shouldSearch(question))
        val useOnlineSearch = searchRequested
        appendMessage("Ты", displayQuestion)
        input.setText("")
        setBusy(true, when {
            useOnlineSearch && NetworkState.hasValidatedInternet(this) -> "ПОИСК ПО НЕСКОЛЬКИМ САЙТАМ…"
            useOnlineSearch -> "ОЖИДАНИЕ ДОСТУПА К СЕТИ…"
            else -> "ЗАПУСК ЛОКАЛЬНЫХ АГЕНТОВ…"
        })

        val selectedDocumentName = activeDocumentName
        val selectedDocumentText = activeDocumentText
        activeChatJob = activityScope.launch {
            try {
                val localResult = withContext(Dispatchers.Default) {
                    ToolRouter.execute(question, documentName = selectedDocumentName, documentText = selectedDocumentText)
                }
                if (localResult != null) {
                    val toolContext = "TOOL RESULT FROM " + ToolRouter.toolName(localResult.tool) +
                        " (use this returned result; don't silently alter it):\\nInput: " +
                        question + "\\nOutput: " + localResult.output
                    val finalLocalAnswer = if (localResult.tool == ToolRouter.Tool.TEXT_UTILS || localResult.tool == ToolRouter.Tool.FILE_DOCUMENT || !engine.hasModel) {
                        localResult.output
                    } else {
                        withContext(Dispatchers.Default) { engine.answer(question, toolContext, 160) }
                    }
                    withContext(Dispatchers.IO) { database.saveConversation(question, finalLocalAnswer) }
                    if (!destroyed) {
                        lastSuccessfulQuestion = question
                        lastSuccessfulAnswer = finalLocalAnswer
                        lastSuccessfulSearchEnabled = useOnlineSearch
                        regenerateButton.isEnabled = true
                        copyButton.isEnabled = true
                        appendMessage("KAVERN • " + if (engine.hasModel) "Tool Router • " + ToolRouter.toolName(localResult.tool) else ToolRouter.toolName(localResult.tool), finalLocalAnswer)
                        speechButton.isEnabled = speechReady
                        if (autoSpeechEnabled) speakText(finalLocalAnswer)
                        status.text = if (engine.hasModel) "LOCAL AI • TOOL ROUTER" else "BRAINCORE • TOOL"
                        setBusy(false)
                    }
                    return@launch
                }
                val sources = if (useOnlineSearch && NetworkState.hasValidatedInternet(this@MainActivity)) {
                    WebSearch.search(question, 12)
                } else emptyList()
                val expandedSources = if (sources.isNotEmpty() && NetworkState.hasValidatedInternet(this@MainActivity)) {
                    withContext(Dispatchers.IO) { WebPageReader.expand(sources, 5) }
                } else emptyList()
                val evidenceSources = expandedSources.ifEmpty { sources }
                val webContext = evidenceSources.joinToString("\n\n") {
                    "Источник: " + it.title + " (" + it.provider + ")\nURL: " + it.url + "\nФрагмент: " + it.snippet
                }.take(9000)
                val memoryContext = withContext(Dispatchers.IO) { database.memoryContext(question, 6) }
                val remoteResults = if (NetworkState.hasValidatedInternet(this@MainActivity)) {
                    withContext(Dispatchers.IO) {
                        onlineAgents.run(question, if (onlineAgents.isMemorySharingEnabled()) memoryContext else "", webContext)
                    }
                } else emptyList()
                val successfulAgents = remoteResults.filter { !it.answer.isNullOrBlank() }
                val remoteContext = successfulAgents.joinToString("\n\n") {
                    "Онлайн-агент: " + it.provider + " / " + it.model + "\n" + it.answer
                }.take(7000)
                val externalContext = listOf(webContext, remoteContext)
                    .filter { it.isNotBlank() }.joinToString("\n\n").take(9000)

                val answer = if (engine.hasModel) {
                    configureRuntimeProfile()
                    if (engine.shouldUseStructuredReasoning(question) || CodingTimeBudget.isCodeTask(question)) {
                        pipeline.run(
                            question = question,
                            onlineSearch = useOnlineSearch,
                            externalContext = externalContext,
                            documentName = selectedDocumentName,
                            documentText = selectedDocumentText,
                            codingTimeBudgetMillis = codingTimeBudgetMillis
                        ) { stage ->
                            if (!destroyed) status.text = stage
                        }.answer
                    } else {
                        if (!destroyed) status.text = "LOCAL AI • БЫСТРЫЙ ПРОХОД"
                        withContext(Dispatchers.Default) {
                            val localContext = if (!selectedDocumentText.isNullOrBlank()) {
                                val excerpt = "Selected document: ${selectedDocumentName.orEmpty()}\n" + selectedDocumentText.take(6_000)
                                listOf(
                                    externalContext.take(1_500),
                                    SecurityKernel.untrustedBlock(SecurityKernel.TrustSource.DOCUMENT, excerpt, 6_500)
                                ).filter { it.isNotBlank() }.joinToString("\n\n").take(8_200)
                            } else externalContext
                            engine.answer(question, localContext)
                        }
                    }
                } else if (successfulAgents.isNotEmpty()) {
                    val remoteAnswer = successfulAgents.joinToString("\n\n") {
                        "АГЕНТ " + it.provider + " (" + it.model + "):\n" + it.answer
                    }
                    withContext(Dispatchers.IO) { database.saveConversation(question, remoteAnswer) }
                    remoteAnswer
                } else {
                    withContext(Dispatchers.IO) {
                        engine.answer(question, externalContext.ifBlank { null })
                    }
                }

                val displayAnswer = buildString {
                    append(answer)
                    if (sources.isNotEmpty()) {
                        append("\n\nИСТОЧНИКИ ИЗ ВЕБ-ПОИСКА:\n")
                        append(sources.joinToString("\n") { it.title + " [" + it.provider + "] — " + it.url })
                    }
                    val failures = remoteResults.filter { it.error != null }
                    if (failures.isNotEmpty()) {
                        append("\n\nОНЛАЙН-АГЕНТЫ С ОШИБКОЙ:\n")
                        append(failures.joinToString("\n") { it.provider + ": " + it.error })
                    }
                    if (useOnlineSearch && sources.isEmpty()) {
                        append("\n\nПоисковые сайты не вернули результатов. Проверь подключение или повтори запрос.")
                    }
                }
                if (!destroyed) {
                    lastSuccessfulQuestion = question
                    lastSuccessfulAnswer = displayAnswer
                    lastSuccessfulSearchEnabled = useOnlineSearch
                    regenerateButton.isEnabled = true
                    copyButton.isEnabled = true
                    appendMessage("KAVERN", displayAnswer)
                    speechButton.isEnabled = speechReady
                    if (autoSpeechEnabled) speakText(displayAnswer)
                    status.text = when {
                        engine.hasModel -> "LOCAL AI • MEMORY / WEB / AGENTS"
                        successfulAgents.isNotEmpty() -> "ONLINE AI • " + successfulAgents.size + " AGENTS"
                        sources.isNotEmpty() -> "WEB SOURCES • NO AI KEY"
                        else -> "OFFLINE • LOCAL MEMORY"
                    }
                    setBusy(false)
                }
            } catch (error: Exception) {
                if (!destroyed) {
                    if (error is java.util.concurrent.CancellationException) {
                        appendMessage("KAVERN", "Запрос отменён.")
                        status.text = "ЗАПРОС ОТМЕНЁН"
                    } else {
                        appendMessage("Ошибка", error.message ?: "Ошибка генерации.")
                        status.text = "ОШИБКА ЗАПРОСА"
                    }
                    setBusy(false)
                }
            }
        }.also { job -> job.invokeOnCompletion { if (activeChatJob === job) activeChatJob = null } }
    }

    private fun cancelActiveOperation() {
        operationCancelled = true
        engine.cancelCurrentGeneration()
        activeChatJob?.cancel()
        activeMediaJob?.cancel()
        activeMediaJob = null
        onlineAgents.cancelRequests()
        WebSearch.cancelActiveRequests()
        activeNetworkConnection?.disconnect()
    }

    private fun setBusy(value: Boolean, message: String? = null) {
        busy = value
        sendButton.isEnabled = !value
        micButton.isEnabled = !value
        cancelButton.isEnabled = value
        cancelButton.visibility = if (value) android.view.View.VISIBLE else android.view.View.GONE
        modelButton.isEnabled = !value
        downloadButton.isEnabled = !value
        switchModelButton.isEnabled = !value
        onlineButton.isEnabled = !value
        effortButton.isEnabled = !value
        onlineAgentsButton.isEnabled = !value
        memoryButton.isEnabled = !value
        documentButton.isEnabled = !value
        historyButton.isEnabled = !value
        regenerateButton.isEnabled = !value && lastSuccessfulQuestion != null
        copyButton.isEnabled = !value && lastSuccessfulAnswer != null
        speechButton.isEnabled = !value && speechReady && lastSuccessfulAnswer != null
        if (message != null) status.text = message
    }

    private fun appendMessage(author: String, message: String) {
        val isUser = author.equals("Ты", ignoreCase = true) || author.equals("Вы", ignoreCase = true)
        val messageText = android.text.SpannableString(message)
        Linkify.addLinks(messageText, Linkify.WEB_URLS)
        val bubble = TextView(this).apply {
            textSize = 15.5f
            setTextColor(if (isUser) 0xFFF8F5FF.toInt() else 0xFFE8E5F2.toInt())
            movementMethod = LinkMovementMethod.getInstance()
            setText(messageText)
            setPadding(dp(15), dp(12), dp(15), dp(12))
            background = if (isUser) {
                roundedBackground(0xFF34205F.toInt(), 0xFF6540A9.toInt(), 22)
            } else {
                roundedBackground(0xFF1B1B26.toInt(), 0xFF302D40.toInt(), 22)
            }
            tag = messageText.length
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(dp(2), dp(5), dp(2), dp(5))
        }
        val params = LinearLayout.LayoutParams(
            if (isUser) (resources.displayMetrics.widthPixels * 0.78f).toInt() else (resources.displayMetrics.widthPixels * 0.84f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        row.addView(bubble, params)
        row.tag = messageText.length
        chatContent.addView(row)
        transcriptChars += messageText.length
        while (transcriptChars > MAX_TRANSCRIPT_CHARS && chatContent.childCount > 1) {
            val oldest = chatContent.getChildAt(0)
            transcriptChars -= (oldest.tag as? Int) ?: 0
            chatContent.removeViewAt(0)
        }
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun appendProjectInterview() {
        val selections = mutableMapOf<String, String>()
        val multiSelections = mutableMapOf<String, MutableSet<String>>()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF202833.toInt())
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), 0xFF52677F.toInt())
            }
        }
        val heading = TextView(this).apply {
            text = "НАСТРОЙКА ИГРОВОГО ПРОЕКТА"
            textSize = 17f
            setTextColor(0xFFFFFFFF.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        card.addView(heading)
        val hintLabel = TextView(this).apply {
            text = "Выбери вариант в каждой строке. В механиках можно отметить несколько пунктов."
            textSize = 13f
            setTextColor(0xFFB9C6D5.toInt())
            setPadding(0, dp(6), 0, dp(12))
        }
        card.addView(hintLabel)

        ProjectIntakeRules.interviewFields.forEach { field ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val label = TextView(this).apply {
                text = field.label
                textSize = 13f
                setTextColor(0xFFEAF0F7.toInt())
            }
            row.addView(label, LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT))
            val choice = Button(this)
            choice.apply {
                text = if (field.multiple) "Выбрать несколько" else "Выбрать вариант"
                textSize = 11f
                setOnClickListener {
                    if (field.multiple) {
                        val checked = BooleanArray(field.options.size) { index ->
                            multiSelections[field.key]?.contains(field.options[index]) == true
                        }
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(field.label)
                            .setMultiChoiceItems(field.options.toTypedArray(), checked) { _, which, isChecked ->
                                val selected = multiSelections.getOrPut(field.key) { linkedSetOf() }
                                if (isChecked) selected.add(field.options[which]) else selected.remove(field.options[which])
                                choice.text = selected.joinToString()
                                    .ifBlank { "Выбрать несколько" }
                            }
                            .setPositiveButton("ГОТОВО", null)
                            .show()
                    } else {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(field.label)
                            .setItems(field.options.toTypedArray()) { _, which ->
                                selections[field.key] = field.options[which]
                                choice.text = field.options[which]
                            }
                            .setNegativeButton("ОТМЕНА", null)
                            .show()
                    }
                }
            }
            row.addView(choice, LinearLayout.LayoutParams(0, dp(46), 1f))
            card.addView(row)
            val divider = android.view.View(this).apply { setBackgroundColor(0xFF3A4654.toInt()) }
            card.addView(divider, LinearLayout.LayoutParams(-1, dp(1)))
        }

        val extraLabel = TextView(this).apply {
            text = "Дополнительные пожелания (необязательно)"
            textSize = 13f
            setTextColor(0xFFEAF0F7.toInt())
            setPadding(0, dp(12), 0, dp(4))
        }
        card.addView(extraLabel)
        val extra = EditText(this).apply {
            hint = "Например: большая карта, машины, реалистичная физика..."
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9BA9B8.toInt())
            minLines = 2
            maxLines = 4
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(0xFF151B23.toInt())
        }
        card.addView(extra, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        val submit = Button(this).apply {
            text = "ПОДТВЕРДИТЬ ТРЕБОВАНИЯ"
            setOnClickListener {
                val missing = ProjectIntakeRules.interviewFields
                    .filter { !it.multiple && selections[it.key].isNullOrBlank() }
                    .map { it.label }
                val mechanics = multiSelections["systems"].orEmpty()
                if (missing.isNotEmpty() || mechanics.isEmpty()) {
                    val message = buildString {
                        if (missing.isNotEmpty()) append("Выбери: ").append(missing.joinToString(", "))
                        if (mechanics.isEmpty()) {
                            if (isNotEmpty()) append("\n")
                            append("Отметь хотя бы одну механику или «Выбери сам».")
                        }
                    }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Анкета не завершена")
                        .setMessage(message)
                        .setPositiveButton("ПОНЯТНО", null)
                        .show()
                    return@setOnClickListener
                }
                val specification = buildString {
                    append("Для игры: ")
                    ProjectIntakeRules.interviewFields.forEach { field ->
                        append(field.label).append(": ")
                        if (field.multiple) append(mechanics.joinToString(", "))
                        else append(selections[field.key].orEmpty())
                        append("; ")
                    }
                    if (extra.text.isNotBlank()) append("Дополнительные пожелания: ").append(extra.text.toString().trim())
                }
                isEnabled = false
                input.setText(specification)
                input.setSelection(input.text.length)
                sendMessage()
            }
        }
        card.addView(submit, LinearLayout.LayoutParams(-1, dp(52)))
        val params = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(16)
        chatContent.addView(card, params)
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onDestroy() {
        destroyed = true
        operationCancelled = true
        activeDocumentText = null
        activeDocumentName = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        activeNetworkConnection?.disconnect()
        onlineAgents.cancelRequests()
        WebSearch.cancelActiveRequests()
        val scopeJob = activityScope.coroutineContext[Job]
        engine.cancelCurrentGeneration()
        activityScope.cancel()
        val cleanup = {
            executor.execute {
                engine.close()
                database.close()
            }
            executor.shutdown()
        }
        // Wait for every coroutine child before closing SQLite; cancellation alone does not await blocking IO.
        if (scopeJob != null) {
            scopeJob.invokeOnCompletion { cleanup() }
        } else {
            cleanup()
        }
        super.onDestroy()
    }

    companion object {
        private const val MODEL_PICKER_REQUEST = 401
        private const val DOCUMENT_PICKER_REQUEST = 403
        private const val SPEECH_REQUEST = 402
        private const val CAMERA_REQUEST = 405
        private const val PHOTO_REQUEST = 406
        private const val FILE_ATTACHMENT_REQUEST = 404
        private const val PREFERENCES = "pocketbrain_settings"
        private const val KEY_MODEL_PATH = "selected_model_path"
        private const val KEY_AUTO_SPEECH = "auto_speech_enabled"
        private const val KEY_REASONING_EFFORT = "reasoning_effort"
        private const val KEY_CODING_TIME_BUDGET = "coding_time_budget_ms"
        private const val MAX_TRANSCRIPT_CHARS = 40 * 1024
        private const val BYTES_PER_MB = ModelCompatibilityRules.BYTES_PER_MB
    }
}
