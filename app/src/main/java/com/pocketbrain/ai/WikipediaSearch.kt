package com.pocketbrain.ai

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class WikipediaSource(
    val title: String,
    val extract: String,
    val url: String
)

object WikipediaSearch {
    private val activeConnections = ConcurrentHashMap.newKeySet<HttpURLConnection>()
    private val requestGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    fun prepareForSearch(): Long = requestGeneration.incrementAndGet()

    fun cancelActiveRequests() {
        requestGeneration.incrementAndGet()
        activeConnections.forEach { it.disconnect() }
        activeConnections.clear()
    }

    fun search(
        query: String,
        limit: Int = 3,
        generation: Long = requestGeneration.incrementAndGet()
    ): List<WikipediaSource> {
        val normalized = query.trim().take(180)
        if (normalized.isEmpty()) return emptyList()
        val languages = when {
            normalized.any { it in "іїєґІЇЄҐ" } -> listOf("uk", "ru", "en")
            normalized.any { it in '\u0400'..'\u04FF' } -> listOf("ru", "uk", "en")
            else -> listOf("en", "ru", "uk")
        }
        for (language in languages) {
            if (requestGeneration.get() != generation) {
                throw java.util.concurrent.CancellationException("Wikipedia search cancelled.")
            }
            val results = searchLanguage(language, normalized, limit, generation)
            if (requestGeneration.get() != generation) {
                throw java.util.concurrent.CancellationException("Wikipedia search cancelled.")
            }
            if (results.isNotEmpty()) return results
        }
        if (requestGeneration.get() != generation) {
            throw java.util.concurrent.CancellationException("Wikipedia search cancelled.")
        }
        return emptyList()
    }

    private fun searchLanguage(
        language: String,
        query: String,
        limit: Int,
        generation: Long
    ): List<WikipediaSource> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val safeLimit = limit.coerceIn(1, 3)
        val searchUrl = "https://$language.wikipedia.org/w/api.php" +
            "?action=query&list=search&srsearch=$encodedQuery" +
            "&srnamespace=0&srlimit=$safeLimit&format=json&utf8=1"

        val searchRoot = JSONObject(httpGet(searchUrl, generation))
        val searchItems = searchRoot.getJSONObject("query").getJSONArray("search")
        if (searchItems.length() == 0) return emptyList()

        val pageIds = (0 until searchItems.length()).mapNotNull { index ->
            searchItems.getJSONObject(index).optInt("pageid").takeIf { it > 0 }
        }
        if (pageIds.isEmpty()) return emptyList()

        val encodedIds = URLEncoder.encode(pageIds.joinToString("|"), "UTF-8")
        val extractUrl = "https://$language.wikipedia.org/w/api.php" +
            "?action=query&prop=extracts&explaintext=1&exintro=1&exchars=900" +
            "&pageids=$encodedIds&format=json&formatversion=2"

        val extractRoot = JSONObject(httpGet(extractUrl, generation))
        val pages = extractRoot.getJSONObject("query").getJSONArray("pages")
        val results = mutableListOf<WikipediaSource>()

        for (index in 0 until pages.length()) {
            val page = pages.getJSONObject(index)
            val pageId = page.optInt("pageid")
            val title = page.optString("title")
            val extract = page.optString("extract").trim()
            if (pageId <= 0 || title.isBlank() || extract.isBlank()) continue

            results.add(
                WikipediaSource(
                    title = title,
                    extract = extract.take(1000),
                    url = "https://$language.wikipedia.org/?curid=$pageId"
                )
            )
        }
        return results.take(safeLimit)
    }

    private fun httpGet(address: String, generation: Long): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        activeConnections.add(connection)
        if (requestGeneration.get() != generation) {
            activeConnections.remove(connection)
            connection.disconnect()
            throw java.util.concurrent.CancellationException("Wikipedia search cancelled.")
        }
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty(
                "User-Agent",
                "PocketBrainAI/0.2 (https://github.com/temkazika-cloud/PocketBrain-AI)"
            )

            val responseCode = connection.responseCode
            if (requestGeneration.get() != generation) {
                throw java.util.concurrent.CancellationException("Wikipedia search cancelled.")
            }
            if (responseCode !in 200..299) {
                throw IOException("Wikipedia API вернул HTTP $responseCode.")
            }
            if (connection.url.protocol != "https" ||
                !connection.url.host.endsWith(".wikipedia.org", ignoreCase = true)) {
                throw IOException("Wikipedia API перенаправил запрос на недоверенный адрес.")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLimited(512 * 1024) }
        } catch (error: Exception) {
            if (requestGeneration.get() != generation) {
                throw java.util.concurrent.CancellationException("Wikipedia search cancelled.")
            }
            throw error
        } finally {
            activeConnections.remove(connection)
            connection.disconnect()
        }
    }

    private fun java.io.BufferedReader.readLimited(maxChars: Int): String {
        val output = StringBuilder(minOf(maxChars, 8192))
        val buffer = CharArray(8192)
        while (output.length < maxChars) {
            val count = read(buffer, 0, minOf(buffer.size, maxChars - output.length))
            if (count < 0) break
            output.append(buffer, 0, count)
        }
        return output.toString()
    }
}
