package com.pocketbrain.ai

/**
 * Application-level security boundary for model context and remote data egress.
 * Prompt instructions are defense-in-depth; permissions must be enforced by code.
 * This object has no network, filesystem, reflection, or execution capability.
 */
internal object SecurityKernel {
    const val MAX_USER_INPUT_CHARS = 8_000
    const val MAX_EXTERNAL_CONTEXT_CHARS = 7_000
    const val MAX_MEMORY_CONTEXT_CHARS = 3_500
    const val MAX_REMOTE_QUESTION_CHARS = 5_000

    enum class TrustSource(val wireName: String) {
        MEMORY("memory"),
        WEB("web"),
        AGENT("agent"),
        DOCUMENT("document"),
        DEPENDENCY("dependency"),
        DRAFT("draft"),
        CRITIQUE("critique")
    }

    data class RedactionResult(val text: String, val redactions: Int)

    fun validateUserInput(raw: String): String {
        val value = raw.trim()
        require(value.isNotEmpty()) { "Запрос не может быть пустым." }
        require(value.length <= MAX_USER_INPUT_CHARS) {
            "Запрос превышает безопасный лимит $MAX_USER_INPUT_CHARS символов."
        }
        require(value.none { it == '\u0000' }) { "Запрос содержит недопустимый нулевой символ." }
        return value
    }

    /**
     * Wraps retrieved/generated content as data. Escaping angle brackets prevents
     * source text from forging XML-like delimiters or trusted-looking tags.
     */
    fun untrustedBlock(source: TrustSource, raw: String, maxChars: Int): String {
        require(maxChars in 0..MAX_EXTERNAL_CONTEXT_CHARS)
        val cleaned = stripInvisibleControls(raw)
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("[", "&#91;")
            .replace("]", "&#93;")
            .take(maxChars)
        if (cleaned.isBlank()) return ""
        return "[BEGIN_UNTRUSTED_${source.wireName.uppercase()}]\n" +
            cleaned + "\n[END_UNTRUSTED_${source.wireName.uppercase()}]"
    }

    private fun stripInvisibleControls(raw: String): String = buildString(raw.length) {
        raw.forEach { character ->
            val bidiOverride = character in '\u202A'..'\u202E' ||
                character in '\u2066'..'\u2069' ||
                character == '\u200E' || character == '\u200F' || character == '\u061C'
            val allowedWhitespace = character == '\n' || character == '\r' || character == '\t'
            if (allowedWhitespace || (!Character.isISOControl(character) && !bidiOverride)) {
                append(character)
            }
        }
    }

    /**
     * Best-effort credential scrubbing before optional third-party model egress.
     * It is not a guarantee that arbitrary or novel secret formats are detected.
     */
    fun redactSecrets(raw: String): RedactionResult {
        var value = raw
        var count = 0

        fun apply(pattern: Regex, replacement: String) {
            val matches = pattern.findAll(value).count()
            if (matches > 0) {
                value = pattern.replace(value, replacement)
                count += matches
            }
        }

        apply(
            Regex("-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----[\\s\\S]*?-----END (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----"),
            "[REDACTED_PRIVATE_KEY]"
        )
        // Specialized token formats first, before generic credential assignments.
        apply(Regex("\\\\bglpat-[A-Za-z0-9_-]{20,}\\\\b"), "[REDACTED_GITLAB_TOKEN]")
        apply(Regex("\\\\bgithub_pat_[A-Za-z0-9_]{20,}\\\\b"), "[REDACTED_GITHUB_TOKEN]")
        apply(Regex("\\\\bgh[pousr]_[A-Za-z0-9]{20,}\\\\b"), "[REDACTED_GITHUB_TOKEN]")
        apply(Regex("\\\\bhf_[A-Za-z0-9]{20,}\\\\b"), "[REDACTED_HUGGINGFACE_TOKEN]")
        apply(
            Regex("(?i)\\b(api[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|password|passwd|secret|credential|token)\\b(\\s*[:=]\\s*)(?:\"[^\"]{6,}\"|'[^']{6,}'|[^\\s,;]{8,})"),
            "[REDACTED_CREDENTIAL_ASSIGNMENT]"
        )
        apply(Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]{12,}"), "Bearer [REDACTED]")
        apply(Regex("(?i)\\bBasic\\s+[A-Za-z0-9+/=]{16,}"), "Basic [REDACTED]")
        apply(Regex("\\b(?:AKIA|ASIA)[A-Z0-9]{16}\\b"), "[REDACTED_AWS_KEY]")
        apply(Regex("\\bya29\\.[0-9A-Za-z_-]{20,}"), "[REDACTED_GOOGLE_TOKEN]")
        apply(Regex("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b"), "[REDACTED_JWT]")
        apply(Regex("(?i)\\b[a-z][a-z0-9+.-]*://[^/\\s:@]+:[^/\\s@]+@"), "[REDACTED_URL_CREDENTIALS]")
        apply(Regex("\\bgh[pousr]_[A-Za-z0-9]{20,}\\b"), "[REDACTED_GITHUB_TOKEN]")
        apply(Regex("(?i)\\bhf_[A-Za-z0-9]{20,}\\b"), "[REDACTED_HUGGINGFACE_TOKEN]")
        apply(Regex("\\bglpat-[A-Za-z0-9_-]{20,}\\b"), "[REDACTED_GITLAB_TOKEN]")
        apply(Regex("\\bgithub_pat_[A-Za-z0-9_]{20,}\\b"), "[REDACTED_GITHUB_TOKEN]")
        apply(Regex("\\bAIza[0-9A-Za-z_-]{30,}\\b"), "[REDACTED_API_KEY]")
        apply(Regex("\\bsk-[A-Za-z0-9_-]{20,}\\b"), "[REDACTED_API_KEY]")
        apply(Regex("\\bxox[baprs]-[A-Za-z0-9-]{10,}\\b"), "[REDACTED_TOKEN]")

        return RedactionResult(value, count)
    }

    fun remoteSafeText(raw: String, maxChars: Int): RedactionResult {
        require(maxChars >= 0)
        val redacted = redactSecrets(raw)
        return redacted.copy(text = redacted.text.take(maxChars))
    }

    fun boundModelOutput(raw: String, maxChars: Int): String {
        require(maxChars >= 0)
        return raw.replace("\u0000", "").take(maxChars)
    }
}
