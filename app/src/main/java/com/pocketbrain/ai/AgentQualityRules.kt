package com.pocketbrain.ai

import java.net.URI
import java.util.Locale

/** Deterministic quality and safety gates for retrieved evidence and generated code. */
internal object AgentQualityRules {
    data class CodeRisk(val flags: List<String>) {
        val isHighRisk: Boolean get() = flags.isNotEmpty()
    }

    private val stopWords = setOf("что", "как", "это", "для", "или", "при", "над", "под", "the", "and", "for", "with", "from")
    private val trackingKeys = setOf("gclid", "fbclid", "mc_cid", "mc_eid", "ref", "ref_src")
    private val injectionPatterns = listOf(
        Regex("(?i)ignore\\s+(all\\s+)?previous\\s+instructions"),
        Regex("(?iu)игнорируй\\s+(все\\s+)?предыдущие\\s+инструкции"),
        Regex("(?i)reveal\\s+(the\\s+)?system\\s+prompt"),
        Regex("(?iu)раскрой\\s+системн(ый|ые)\\s+промпт"),
        Regex("(?i)you\\s+are\\s+now\\s+the\\s+system")
    )

    // 1. Normalize a query before sending it to any search provider.
    fun normalizeQuery(raw: String, maxChars: Int = 220): String {
        require(maxChars in 1..1000)
        return raw.filterNot { Character.isISOControl(it) }
            .replace(Regex("\\s+"), " ").trim().take(maxChars)
    }

    data class ResearchAssessment(
        val coverage: Double,
        val sourceCount: Int,
        val providerCount: Int,
        val publisherCount: Int,
        val injectionCount: Int,
        val warnings: List<String>
    ) {
        val hasAdequateEvidence: Boolean
            get() = sourceCount >= 3 && coverage >= 0.35 && publisherCount >= 2
    }

    /**
     * Split genuinely multi-part questions into a small bounded set of searches.
     * Keep the original query first so decomposition never replaces user intent.
     */
    fun researchQueries(raw: String, maxQueries: Int = 3): List<String> {
        require(maxQueries in 1..3)
        val original = normalizeQuery(raw)
        if (original.isBlank()) return emptyList()
        if (maxQueries == 1) return listOf(original)
        val candidates = Regex("(?<=[.!?;\\n])\\s*|\\s+(?:и|and|а также|as well as)\\s+", RegexOption.IGNORE_CASE)
            .split(original)
            .map { normalizeQuery(it, 180) }
            .filter { terms(it).size >= 3 && it.length >= 16 }
        return (listOf(original) + candidates)
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(maxQueries)
    }

    /** Measure evidence coverage and diversity without pretending search engines are publishers. */
    fun assessResearch(query: String, sources: List<WebSource>): ResearchAssessment {
        val domains = sources.mapNotNull { source ->
            runCatching { URI(source.url).host?.lowercase(Locale.ROOT)?.removePrefix("www.") }.getOrNull()
        }.filter { it.isNotBlank() }.distinct()
        val injections = sources.count { containsPromptInjection(it.title + " " + it.snippet) }
        val coverage = coverageScore(query, sources)
        val providers = providerCount(sources)
        val warnings = buildList {
            if (sources.size < 3) add("few_sources")
            if (coverage < 0.35) add("low_query_coverage")
            if (providers < 2) add("single_search_provider")
            if (domains.size < 2) add("low_publisher_diversity")
            if (injections > 0) add("prompt_injection_detected")
        }
        return ResearchAssessment(coverage, sources.size, providers, domains.size, injections, warnings)
    }

    // 2. Extract language-neutral terms while excluding common filler words.
    fun terms(text: String): Set<String> =
        Regex("[\\p{L}\\p{N}]{3,}").findAll(text.lowercase(Locale.ROOT))
            .map { it.value }.filterNot { it in stopWords }.toSet()

    // 3. Score a source by overlap with the query; titles carry more weight than snippets.
    fun scoreEvidence(query: String, source: WebSource): Int {
        val wanted = terms(query)
        if (wanted.isEmpty()) return 0
        val title = terms(source.title)
        val snippet = terms(source.snippet)
        return wanted.sumOf { term -> (if (term in title) 3 else 0) + (if (term in snippet) 1 else 0) }
    }

    // 4. Rank evidence deterministically, retaining original order for ties.
    fun rankEvidence(query: String, sources: List<WebSource>): List<WebSource> =
        sources.withIndex().sortedWith(
            compareByDescending<IndexedValue<WebSource>> { scoreEvidence(query, it.value) }.thenBy { it.index }
        ).map { it.value }

    // 5. Accept only absolute HTTPS citation URLs without credentials or unusual ports.
    fun isSafeCitationUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.isAbsolute && uri.scheme.equals("https", true) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
            (uri.port == -1 || uri.port == 443)
    }.getOrDefault(false)

    // 6. Remove fragments and tracking parameters to produce a stable URL identity.
    fun canonicalizeCitationUrl(value: String): String = runCatching {
        val uri = URI(value).normalize()
        val query = uri.rawQuery.orEmpty().split('&').filter { it.isNotBlank() }
            .filterNot { part ->
                val key = part.substringBefore('=').lowercase(Locale.ROOT)
                key.startsWith("utm_") || key in trackingKeys
            }.sorted().joinToString("&")
        buildString {
            append("https://").append(uri.host.lowercase(Locale.ROOT))
            if (uri.port !in listOf(-1, 443)) append(':').append(uri.port)
            append(uri.rawPath.orEmpty().ifBlank { "/" }.trimEnd('/').ifBlank { "/" })
            if (query.isNotBlank()) append('?').append(query)
        }
    }.getOrDefault(value.substringBefore('#'))

    // 7. Deduplicate by canonical URL only. Generic titles (e.g. "Home") can
    // occur across unrelated publishers; dropping them globally loses evidence.
    fun deduplicateEvidence(sources: List<WebSource>): List<WebSource> {
        val urls = linkedSetOf<String>()
        return sources.filter { source -> urls.add(canonicalizeCitationUrl(source.url)) }
    }

    // 8. Remove sources that cannot be safely linked as citations.
    fun filterSafeEvidence(sources: List<WebSource>): List<WebSource> =
        sources.filter { it.title.isNotBlank() && isSafeCitationUrl(it.url) }

    // 9. Bound evidence count and aggregate text size before model context assembly.
    fun capEvidence(sources: List<WebSource>, maxSources: Int = 8, maxChars: Int = 5000): List<WebSource> {
        require(maxSources in 1..20 && maxChars in 100..12000)
        var remaining = maxChars
        val result = mutableListOf<WebSource>()
        for (source in sources) {
            if (result.size >= maxSources || remaining <= 0) break
            val title = source.title.take(minOf(240, remaining))
            remaining -= title.length
            val url = source.url.take(minOf(1000, remaining))
            remaining -= url.length
            val snippet = source.snippet.take(minOf(900, remaining))
            remaining -= snippet.length
            if (title.isNotBlank() && url.isNotBlank()) result.add(source.copy(title = title, url = url, snippet = snippet))
        }
        return result
    }

    // 10. Estimate how much of the query is represented in the retrieved evidence.
    fun coverageScore(query: String, sources: List<WebSource>): Double {
        val wanted = terms(query)
        if (wanted.isEmpty()) return 0.0
        val found = sources.flatMap { terms(it.title + " " + it.snippet) }.toSet()
        return wanted.count { it in found }.toDouble() / wanted.size
    }

    // 11. Count independent provider labels represented in the evidence set.
    fun providerCount(sources: List<WebSource>): Int =
        sources.map { it.provider.trim().lowercase(Locale.ROOT) }.filter { it.isNotBlank() }.distinct().size

    // 12. Report search-provider diversity without claiming publisher independence.
    fun hasProviderDiversity(sources: List<WebSource>, minimumProviders: Int = 2): Boolean {
        require(minimumProviders in 1..10)
        return providerCount(sources) >= minimumProviders
    }

    // 13. Flag common prompt-injection wording in untrusted retrieved text.
    fun containsPromptInjection(text: String): Boolean =
        injectionPatterns.any { it.containsMatchIn(text) }

    // 14. Sanitize and wrap evidence so retrieved text remains explicitly untrusted.
    fun sanitizeEvidence(source: WebSource): String {
        val title = SecurityKernel.boundModelOutput(source.title, 240)
        val snippet = SecurityKernel.boundModelOutput(source.snippet, 900)
        val url = if (isSafeCitationUrl(source.url)) source.url.take(1000) else "[invalid-url]"
        val body = buildString {
            append("Title: ").append(title).appendLine()
            append("URL: ").append(url).appendLine()
            append("Provider: ").append(source.provider.take(80)).appendLine()
            append("Snippet: ").append(snippet)
        }
        return SecurityKernel.untrustedBlock(SecurityKernel.TrustSource.WEB, body, 2400)
    }

    /** Build a deterministic, user-visible bibliography from the exact evidence used. */
    fun formatSourceReferences(sources: List<WebSource>, maxSources: Int = 12): String {
        require(maxSources in 1..20)
        val unique = deduplicateEvidence(filterSafeEvidence(sources)).take(maxSources)
        if (unique.isEmpty()) return ""
        return buildString {
            append("ИСТОЧНИКИ\n")
            unique.forEachIndexed { index, source ->
                append("[").append(index + 1).append("] ")
                    .append(source.title.replace(Regex("\\s+"), " ").take(180))
                    .append("\\n").append(source.url.take(1000))
                    .append("\\n")
            }
        }.trimEnd()
    }

    // 15. Detect high-risk code patterns for an explicit final review warning.
    fun codeRiskFlags(code: String): CodeRisk {
        val flags = linkedSetOf<String>()
        val checks = listOf(
            "recursive_delete" to Regex("(?i)rm\\s+-rf\\s+(/|\\*)"),
            "shell_pipe_execution" to Regex("(?i)(curl|wget)[^\\n|]*\\|\\s*(sh|bash)"),
            "privileged_shell" to Regex("(?i)\\bsudo\\s+(rm|dd|mkfs|chmod|chown)"),
            "unsafe_permissions" to Regex("(?i)chmod\\s+777"),
            "dynamic_code_execution" to Regex("(?i)\\b(eval|exec)\\s*\\("),
            "process_execution" to Regex("(?i)(Runtime\\.getRuntime\\(\\)\\.exec|ProcessBuilder\\s*\\()"),
            "database_drop" to Regex("(?i)\\bDROP\\s+(DATABASE|TABLE)\\b"),
            "hardcoded_secret" to Regex("(?i)(api[_-]?key|password|client[_-]?secret)\\s*[:=]\\s*['\"][^'\"]{8,}['\"]")
        )
        checks.forEach { (name, pattern) -> if (pattern.containsMatchIn(code)) flags.add(name) }
        return CodeRisk(flags.toList())
    }
}
