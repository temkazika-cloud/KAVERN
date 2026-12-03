package com.pocketbrain.ai

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedReader
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

internal object WebSearchRules {
    private val anchorRegex = Regex("(?is)<a\\b([^>]*)>(.*?)</a>")
    private val attributeRegex = Regex("(?is)([a-z_:][-a-z0-9_:]*)\\s*=\\s*(['\\\"])(.*?)\\2")
    private val snippetRegex = Regex("(?is)<(?:div|p|td)[^>]*class=['\\\"][^'\\\"]*(?:result-snippet|snippet|description|s)[^'\\\"]*['\\\"][^>]*>(.*?)</(?:div|p|td)>")

    fun interleave(batches: List<List<WebSource>>): List<WebSource> = buildList {
        val maxResults = batches.maxOfOrNull { it.size } ?: 0
        for (index in 0 until maxResults) {
            batches.forEach { batch -> batch.getOrNull(index)?.let(::add) }
        }
    }

    fun parseHtmlResults(html: String, provider: String, limit: Int): List<WebSource> {
        if (limit <= 0 || html.isBlank()) return emptyList()
        val snippets = snippetRegex.findAll(html).map { cleanHtml(it.groupValues[1]) }.toList()
        var resultIndex = 0
        return anchorRegex.findAll(html).mapNotNull { match ->
            val attributes = attributeRegex.findAll(match.groupValues[1]).associate {
                it.groupValues[1].lowercase() to it.groupValues[3]
            }
            val classes = attributes["class"].orEmpty().lowercase()
            val isResult = listOf(
                "result-link", "result-title", "web-result", "ob",
                "w-gl__result-title", "result__a", "result-title-a"
            ).any { it in classes.split(Regex("\\s+")) }
            if (!isResult) return@mapNotNull null
            val rawUrl = decodeEntities(attributes["href"].orEmpty()).trim()
            val safeUrl = when {
                rawUrl.startsWith("https://", true) -> rawUrl
                rawUrl.startsWith("//") -> "https:$rawUrl"
                else -> return@mapNotNull null
            }
            val title = cleanHtml(match.groupValues[2])
            if (title.isBlank()) null else {
                val snippet = snippets.getOrNull(resultIndex).orEmpty().take(900)
                resultIndex += 1
                WebSource(title.take(240), safeUrl, snippet, provider)
            }
        }.take(limit).toList()
    }

    private fun cleanHtml(value: String): String =
        decodeEntities(value.replace(Regex("(?is)<[^>]+>"), " "))
            .replace(Regex("\\s+"), " ").trim()

    private fun decodeEntities(value: String): String {
        var result = value
        val named = mapOf("&amp;" to "&", "&quot;" to "\\\"", "&#39;" to "'", "&apos;" to "'", "&lt;" to "<", "&gt;" to ">", "&nbsp;" to " ")
        named.forEach { (key, replacement) -> result = result.replace(key, replacement, ignoreCase = true) }
        result = Regex("&#(x[0-9a-fA-F]+|[0-9]+);").replace(result) { match ->
            runCatching {
                val code = match.groupValues[1].let {
                    if (it.startsWith("x", true)) it.substring(1).toInt(16) else it.toInt()
                }
                String(Character.toChars(code))
            }.getOrDefault("")
        }
        return result
    }
}

data class WebSource(
    val title: String,
    val url: String,
    val snippet: String,
    val provider: String
)

object WebSearch {
    private val activeConnections = ConcurrentHashMap.newKeySet<HttpURLConnection>()
    private val searchGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    fun cancelActiveRequests() {
        searchGeneration.incrementAndGet()
        activeConnections.forEach { runCatching { it.disconnect() } }
        activeConnections.clear()
        WikipediaSearch.cancelActiveRequests()
    }

    fun shouldSearch(query: String): Boolean =
        Regex("""(?iu)(найди|найти|поищи|поиск|в интернете|на сайте|открой сайт|проверь сайт|последние новости|сегодня|сейчас|актуальн|источник|ссылк|тик ток|тикток|tiktok|github|гитхаб|reddit|реддит|youtube|ютуб|stack ?overflow|веб|https?://|www\\.)""")
            .containsMatchIn(query) ||
            Regex("""(?i)\\b[a-z0-9-]+\\.(com|org|net|io|dev|ai|gov|edu|uk|ua|de|fr|jp|ru|co)\\b""")
                .containsMatchIn(query)

    private fun targetQuery(query: String): String {
        if (Regex("""(?i)site:[a-z0-9.-]+""").containsMatchIn(query)) return query
        val explicitDomain = Regex("""(?i)(?:https?://|www\\.)([a-z0-9.-]+\\.[a-z]{2,})""")
            .find(query)?.groupValues?.get(1)
            ?: Regex("""(?i)\\b([a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|org|net|io|dev|ai|gov|edu|uk|ua|de|fr|jp|ru|co))\\b""")
                .find(query)?.groupValues?.get(1)
        val target = when {
            Regex("""(?iu)(тик ?ток|tiktok)""").containsMatchIn(query) -> "tiktok.com"
            Regex("""(?iu)(github|гитхаб)""").containsMatchIn(query) -> "github.com"
            Regex("""(?iu)(reddit|реддит)""").containsMatchIn(query) -> "reddit.com"
            Regex("""(?iu)(youtube|ютуб)""").containsMatchIn(query) -> "youtube.com"
            Regex("""(?iu)(stackoverflow|stack ?overflow)""").containsMatchIn(query) -> "stackoverflow.com"
            Regex("""(?iu)(mdn|mozilla developer)""").containsMatchIn(query) -> "developer.mozilla.org"
            Regex("""(?iu)(hugging ?face)""").containsMatchIn(query) -> "huggingface.co"
            Regex("""(?iu)(gitlab)""").containsMatchIn(query) -> "gitlab.com"
            Regex("""(?iu)(openai|open ai)""").containsMatchIn(query) -> "openai.com"
            Regex("""(?iu)(microsoft learn)""").containsMatchIn(query) -> "learn.microsoft.com"
            Regex("""(?iu)(wikipedia|википедия)""").containsMatchIn(query) -> "wikipedia.org"
            Regex("""(?iu)(npm)""").containsMatchIn(query) -> "npmjs.com"
            Regex("""(?iu)(pypi)""").containsMatchIn(query) -> "pypi.org"
            Regex("""(?iu)(android developers)""").containsMatchIn(query) -> "developer.android.com"
            Regex("""(?iu)(instagram)""").containsMatchIn(query) -> "instagram.com"
            Regex("""(?iu)(twitter|\\bx\\b)""").containsMatchIn(query) -> "x.com"
            else -> explicitDomain
        }
        return if (target == null) query else "$query site:$target"
    }

    suspend fun search(query: String, limit: Int = 8): List<WebSource> = coroutineScope {
        val clean = AgentQualityRules.normalizeQuery(query)
        if (clean.isBlank()) return@coroutineScope emptyList()
        val targeted = targetQuery(clean)
        val generation = searchGeneration.incrementAndGet()
        val wikipediaGeneration = WikipediaSearch.prepareForSearch()
        val safeLimit = limit.coerceIn(1, 12)
        // Each provider is isolated: one blocked or offline engine cannot kill the full search.
        val tasks = listOf(
            async(Dispatchers.IO) { safeSearch(generation) { searchBing(targeted, safeLimit, generation) } },
            async(Dispatchers.IO) { safeSearch(generation) { searchDuckDuckGo(targeted, safeLimit, generation) } },
            async(Dispatchers.IO) { safeSearch(generation) { searchMojeek(targeted, safeLimit, generation) } },
            async(Dispatchers.IO) { safeSearch(generation) { searchGoogleNews(targeted, safeLimit, generation) } },
            async(Dispatchers.IO) { safeSearch(generation) { searchStartpage(targeted, safeLimit, generation) } },
            async(Dispatchers.IO) { safeSearch(generation) { searchEcosia(targeted, safeLimit, generation) } },
            async(Dispatchers.IO) { safeSearch(generation) { searchYahoo(targeted, safeLimit, generation) } },
            async(Dispatchers.IO) {
                safeSearch(generation) {
                    WikipediaSearch.search(clean, minOf(3, safeLimit), wikipediaGeneration).map {
                        WebSource(it.title, it.url, it.extract, "Wikipedia")
                    }
                }
            }
        )
        val batches = tasks.awaitAll()
        if (searchGeneration.get() != generation) throw CancellationException("Веб-поиск отменён.")
        val safeEvidence = AgentQualityRules.filterSafeEvidence(WebSearchRules.interleave(batches))
        AgentQualityRules.capEvidence(
            AgentQualityRules.deduplicateEvidence(AgentQualityRules.rankEvidence(clean, safeEvidence)),
            safeLimit,
            10_000
        )
    }
    private fun safeSearch(generation: Long, block: () -> List<WebSource>): List<WebSource> = try {
        if (searchGeneration.get() != generation) throw CancellationException("Веб-поиск отменён.")
        block().also {
            if (searchGeneration.get() != generation) throw CancellationException("Веб-поиск отменён.")
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        if (searchGeneration.get() != generation) throw CancellationException("Веб-поиск отменён.")
        emptyList()
    }

    private fun searchBing(query: String, limit: Int, generation: Long): List<WebSource> {
        val address = "https://www.bing.com/search?format=rss&q=" + URLEncoder.encode(query, "UTF-8")
        return parseRss(httpGet(address, generation), "Bing", limit)
    }

    private fun searchStartpage(query: String, limit: Int, generation: Long): List<WebSource> {
        val address = "https://www.startpage.com/sp/search?query=" + URLEncoder.encode(query, "UTF-8")
        return WebSearchRules.parseHtmlResults(httpGet(address, generation), "Startpage", limit)
    }

    private fun searchEcosia(query: String, limit: Int, generation: Long): List<WebSource> {
        val address = "https://www.ecosia.org/search?q=" + URLEncoder.encode(query, "UTF-8")
        return WebSearchRules.parseHtmlResults(httpGet(address, generation), "Ecosia", limit)
    }

    private fun searchYahoo(query: String, limit: Int, generation: Long): List<WebSource> {
        val address = "https://search.yahoo.com/rss?p=" + URLEncoder.encode(query, "UTF-8")
        return parseRss(httpGet(address, generation), "Yahoo", limit)
    }
    private fun searchGoogleNews(query: String, limit: Int, generation: Long): List<WebSource> {
        val address = "https://news.google.com/rss/search?q=" + URLEncoder.encode(query, "UTF-8") +
            "&hl=uk&gl=UA&ceid=UA:uk"
        return parseRss(httpGet(address, generation), "Google News", limit)
    }

    private fun parseRss(xml: String, provider: String, limit: Int): List<WebSource> {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        parser.setInput(StringReader(xml))
        val results = mutableListOf<WebSource>()
        var inItem = false
        var current = ""
        var title = StringBuilder()
        var link = StringBuilder()
        var description = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && results.size < limit) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    current = parser.name.lowercase()
                    if (current == "item") {
                        inItem = true
                        title = StringBuilder()
                        link = StringBuilder()
                        description = StringBuilder()
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (inItem) {
                    when (current) {
                        "title" -> title.append(parser.text)
                        "link" -> link.append(parser.text)
                        "description" -> description.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name.equals("item", true)) {
                    val resultTitle = title.toString().trim()
                    val resultUrl = link.toString().trim()
                    if (resultTitle.isNotBlank() && resultUrl.startsWith("https://", true)) {
                        results.add(WebSource(resultTitle.take(240), resultUrl, cleanText(description.toString()).take(900), provider))
                    }
                    inItem = false
                }
            }
            event = parser.next()
        }
        return results
    }

    private fun searchDuckDuckGo(query: String, limit: Int, generation: Long): List<WebSource> {
        val address = "https://lite.duckduckgo.com/lite/?q=" + URLEncoder.encode(query, "UTF-8")
        return WebSearchRules.parseHtmlResults(httpGet(address, generation), "DuckDuckGo", limit)
    }

    private fun searchMojeek(query: String, limit: Int, generation: Long): List<WebSource> {
        val address = "https://www.mojeek.com/search?q=" + URLEncoder.encode(query, "UTF-8")
        return WebSearchRules.parseHtmlResults(httpGet(address, generation), "Mojeek", limit)
    }

    private fun httpGet(address: String, generation: Long): String {
        val requestedUrl = URL(address)
        require(requestedUrl.protocol == "https") { "Only HTTPS search endpoints are allowed." }
        val connection = requestedUrl.openConnection() as HttpURLConnection
        activeConnections.add(connection)
        if (searchGeneration.get() != generation) {
            activeConnections.remove(connection)
            connection.disconnect()
            throw CancellationException("Веб-поиск отменён.")
        }
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 8000
            connection.readTimeout = 12000
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "OffForgeAI/0.6 (Android; multi-source research)")
            connection.setRequestProperty("Accept", "application/rss+xml, application/xml, text/html;q=0.9, */*;q=0.8")
            val code = connection.responseCode
            if (searchGeneration.get() != generation) throw CancellationException("Веб-поиск отменён.")
            if (code !in 200..299) throw IllegalStateException("Search returned HTTP $code")
            if (!isTrustedSearchRedirect(requestedUrl.host, connection.url.host)) {
                throw IllegalStateException("Search endpoint redirected to an untrusted host.")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLimited(512 * 1024) }
        } finally {
            activeConnections.remove(connection)
            connection.disconnect()
        }
    }

    private fun isTrustedSearchRedirect(originalHost: String, finalHost: String): Boolean {
        val root = when {
            originalHost.endsWith("bing.com", true) -> "bing.com"
            originalHost.endsWith("duckduckgo.com", true) -> "duckduckgo.com"
            originalHost.endsWith("mojeek.com", true) -> "mojeek.com"
            originalHost.endsWith("google.com", true) -> "google.com"
            originalHost.endsWith("startpage.com", true) -> "startpage.com"
            originalHost.endsWith("ecosia.org", true) -> "ecosia.org"
            originalHost.endsWith("yahoo.com", true) -> "yahoo.com"
            else -> return originalHost.equals(finalHost, ignoreCase = true)
        }
        return finalHost.equals(root, true) || finalHost.endsWith(".$root", true)
    }

    private fun isSafeResultUrl(value: String): Boolean = runCatching {
        val url = URL(value)
        url.protocol.equals("https", true) && url.host.isNotBlank() &&
            url.userInfo == null && url.port in listOf(-1, 443)
    }.getOrDefault(false)

    private fun canonicalUrl(value: String): String = runCatching {
        val url = URL(value)
        val stableQuery = url.query.orEmpty().split('&')
            .filter { it.isNotBlank() }
            .filterNot { parameter ->
                val key = parameter.substringBefore('=').lowercase()
                key.startsWith("utm_") || key in setOf("gclid", "fbclid", "mc_cid", "mc_eid", "ref", "ref_src")
            }
            .sorted()
            .joinToString("&")
        buildString {
            append(url.protocol.lowercase()).append("://").append(url.host.lowercase())
            append(url.path.trimEnd('/').ifBlank { "/" })
            if (stableQuery.isNotBlank()) append('?').append(stableQuery)
        }
    }.getOrDefault(value.substringBefore('#'))

    private fun BufferedReader.readLimited(maxChars: Int): String {
        val output = StringBuilder(minOf(maxChars, 8192))
        val buffer = CharArray(8192)
        while (output.length < maxChars) {
            val count = read(buffer, 0, minOf(buffer.size, maxChars - output.length))
            if (count < 0) break
            output.append(buffer, 0, count)
        }
        return output.toString()
    }

    private fun cleanText(value: String): String =
        value.replace(Regex("(?is)<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
}
