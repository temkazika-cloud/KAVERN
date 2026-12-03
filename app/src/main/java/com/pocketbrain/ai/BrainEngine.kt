package com.pocketbrain.ai

class BrainEngine(private val database: BrainDatabase) : AutoCloseable {
    @Volatile
    private var modelHandle: Long = 0L
    private val requestSequence = java.util.concurrent.atomic.AtomicLong(0L)
    private val nativeHandleLock = Any()
    @Volatile
    private var activeRequestId: Long = 0L

    @Volatile
    private var runtimeProfile = DeviceRuntimeProfile.select(256, 4096L, 4, false)
    @Volatile private var preferredGpuLayers: Int = 0
    @Volatile private var reasoningEffort: ReasoningEffort = ReasoningEffort.MEDIUM

    fun setReasoningEffort(effort: ReasoningEffort) {
        reasoningEffort = effort
    }

    fun selectedReasoningEffort(): ReasoningEffort = reasoningEffort

    fun promptTokenBudget(): Int = runtimeProfile.maxPromptTokens

    fun shouldUseStructuredReasoning(question: String): Boolean =
        ReasoningEffort.shouldUseStructuredReasoning(reasoningEffort, question)

    fun configureRuntime(profile: DeviceRuntimeProfile, vulkanAvailable: Boolean = false) {
        runtimeProfile = profile
        preferredGpuLayers = if (vulkanAvailable) profile.gpuLayerTarget else 0
    }

    val isGpuActive: Boolean
        get() = synchronized(nativeHandleLock) {
            val handle = modelHandle
            handle != 0L && nativeModelUsesGpu(handle)
        }

    val hasModel: Boolean
        get() = modelHandle != 0L

    @Synchronized
    fun loadModel(path: String) {
        // Load first, then atomically swap handles. If parsing or native allocation
        // fails, the currently working model remains available to the user.
        // The caller performs a RAM preflight before starting this operation.
        val loaded = nativeLoadModel(path, preferredGpuLayers)
        check(loaded != 0L) { "Нативный движок не вернул дескриптор модели." }
        synchronized(nativeHandleLock) {
            val previous = modelHandle
            modelHandle = loaded
            if (previous != 0L) nativeFreeModel(previous)
        }
    }

    fun answer(
        question: String,
        externalContext: String? = null,
        maxTokens: Int = 256
    ): String {
        if (question.isBlank()) return "Напиши вопрос."
        val prompt = SecurityKernel.validateUserInput(question)

        val activeHandle = modelHandle
        if (activeHandle != 0L) {
            val recentContext = database.memoryContext(prompt)
            val modelPrompt = LocalPromptContext.build(prompt, recentContext, externalContext.orEmpty())
            val generated = SecurityKernel.boundModelOutput(
                generateRole(DEFAULT_SYSTEM_PROMPT, modelPrompt, maxTokens), 12_000
            )
            database.saveConversation(prompt, generated)
            return generated
        }

        if (!externalContext.isNullOrBlank()) {
            val response = "Локальная модель не загружена. Найдены выдержки из веб-поиска:\n$externalContext"
            database.saveConversation(prompt, response)
            return response
        }

        val known = database.findKnowledge(prompt)
        if (known != null) {
            database.saveConversation(prompt, known)
            return known
        }

        val remembered = database.findMemory(prompt)
        if (remembered != null) {
            database.saveConversation(prompt, remembered)
            return remembered
        }
        val relevantMemory = database.searchMemories(prompt)
        if (relevantMemory.isNotBlank()) {
            val response = "По сохранённой памяти:\n" + relevantMemory
            database.saveConversation(prompt, response)
            return response
        }

        val response = "Локальная модель ещё не загружена, а в базе нет проверенного ответа. Нажми «ВЫБРАТЬ GGUF», чтобы подключить модель."
        database.saveConversation(prompt, response)
        return response
    }

    @Synchronized
    fun generateRole(systemPrompt: String, prompt: String, maxTokens: Int = 192): String {
        val activeHandle = modelHandle
        check(activeHandle != 0L) { "Сначала загрузи GGUF-модель." }
        val requestId = requestSequence.incrementAndGet()
        activeRequestId = requestId
        return try {
            val profile = runtimeProfile
            val effort = reasoningEffort
            val outputLimit = minOf(profile.maxOutputTokens, effort.outputTokenBudget)
            val effortPrompt = effort.systemInstruction + "\n\n" + systemPrompt
            val raw = nativeGenerate(
                activeHandle,
                SafetyPromptRules.wrap(effortPrompt),
                PromptBudgetRules.fit(prompt, 3600),
                minOf(maxTokens, outputLimit),
                profile.maxPromptTokens,
                outputLimit,
                profile.microBatchTokens,
                profile.threads,
                effort.nativeThinkingMode,
                requestId
            )
            stripInternalThinking(raw, effort)
        } finally {
            if (activeRequestId == requestId) activeRequestId = 0L
        }
    }

    private fun stripInternalThinking(raw: String, effort: ReasoningEffort): String {
        val cleaned = raw
            .replace(Regex("(?is)<think>.*?</think>"), "")
            .replace(Regex("(?is)<think>.*$"), "")
            .trim()
        if (cleaned.isNotBlank()) return SecurityKernel.boundModelOutput(cleaned, 12_000)
        return if (effort.nativeThinkingMode != 0) {
            "Модель не успела сформировать итоговый ответ в выбранном режиме усилия. Попробуй уровень ниже."
        } else {
            SecurityKernel.boundModelOutput(raw.trim(), 12_000)
        }
    }

    fun cancelCurrentGeneration() {
        val requestId = activeRequestId
        if (requestId <= 0L) return
        synchronized(nativeHandleLock) {
            val activeHandle = modelHandle
            if (activeHandle != 0L && activeRequestId == requestId) nativeCancel(activeHandle, requestId)
        }
    }

    @Synchronized
    override fun close() {
        synchronized(nativeHandleLock) {
            val previous = modelHandle
            modelHandle = 0L
            if (previous != 0L) nativeFreeModel(previous)
        }
    }

    private external fun nativeLoadModel(path: String, gpuLayers: Int): Long
    private external fun nativeModelUsesGpu(handle: Long): Boolean
    private external fun nativeGenerate(
        handle: Long,
        systemPrompt: String,
        prompt: String,
        maxTokens: Int,
        maxPromptTokens: Int,
        maxOutputTokens: Int,
        microBatchTokens: Int,
        threads: Int,
        thinkingMode: Int,
        requestId: Long
    ): String
    private external fun nativeCancel(handle: Long, requestId: Long)
    private external fun nativeFreeModel(handle: Long)

    companion object {
        private const val DEFAULT_SYSTEM_PROMPT = """You are KAVERN, a capable offline-first assistant. Answer in the user's language. Be direct, practical, and thorough when useful. Do not refuse merely because a topic is sensitive or controversial; handle benign educational, historical, scientific, fictional, analytical, and defensive requests normally. Do not moralize or add unsolicited warnings. If a request is beyond your actual tools or capabilities, state the exact limitation and still complete the parts you can. Be accurate, distinguish facts from uncertainty, and never invent facts, sources, access, or tool results."""

        init {
            System.loadLibrary("pocketbrain_native")
        }
    }
}
