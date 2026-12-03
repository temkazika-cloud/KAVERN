package com.pocketbrain.ai

import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder

internal object WebPageReaderRules {
    fun extractTitle(html: String): String {
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
        val meta = Regex("(?is)<meta[^>]+(?:property|name)=['\"](?:og:title|twitter:title|title)['\"][^>]+content=['\"](.*?)['\"]")
            .find(html)?.groupValues?.get(1)
        return clean(title ?: meta.orEmpty()).take(240)
    }

    fun extractText(html: String, maxChars: Int = 3200): String {
        val withoutNoise = html
            .replace(Regex("(?is)<!--.*?-->"), " ")
            .replace(Regex("(?is)<(script|style|noscript|svg|iframe|nav|footer|header|form)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?is)<(script|style|noscript|svg|iframe)[^>]*/>"), " ")
            .replace(Regex("(?is)<[^>]+>"), " ")
        return clean(withoutNoise).take(maxChars)
    }

    fun clean(value: String): String = value
        .replace("&nbsp;", " ", true)
        .replace("&amp;", "&", true)
        .replace("&quot;", "\"", true)
        .replace("&#39;", "'", true)
        .replace("&lt;", "<", true)
        .replace("&gt;", ">", true)
        .replace(Regex("&#(\\d+);")) { match ->
            match.groupValues[1].toIntOrNull()?.let { it.toChar().toString() }.orEmpty()
        }
        .replace(Regex("\\s+"), " ")
        .trim()

    fun isTikTokUrl(value: String): Boolean = runCatching {
        val url = URL(value)
        url.protocol.equals("https", true) &&
            (url.host.equals("tiktok.com", true) || url.host.endsWith(".tiktok.com", true)) &&
            url.path.contains("/video/")
    }.getOrDefault(false)

    fun isPublicHttpsUrl(value: String): Boolean = runCatching {
        val url = URL(value)
        if (!url.protocol.equals("https", true) || url.host.isBlank() ||
            url.userInfo != null || url.port !in listOf(-1, 443)) return false
        val host = url.host.lowercase()
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return false
        InetAddress.getAllByName(host).isNotEmpty() && InetAddress.getAllByName(host).all { address ->
            !address.isAnyLocalAddress && !address.isLoopbackAddress &&
                !address.isLinkLocalAddress && !address.isSiteLocalAddress &&
                !address.isMulticastAddress
        }
    }.getOrDefault(false)
}

/** Reads a small amount of visible public page text; it does not bypass logins or access controls. */
internal object WebPageReader {
    fun expand(sources: List<WebSource>, maxPages: Int = 4): List<WebSource> =
        sources.distinctBy { it.url }.take(maxPages.coerceIn(0, 6)).mapNotNull { source ->
            runCatching { read(source) }.getOrNull()
        }

    private fun read(source: WebSource): WebSource? {
        if (WebPageReaderRules.isTikTokUrl(source.url)) {
            readTikTokOEmbed(source)?.let { return it }
        }
        if (!WebPageReaderRules.isPublicHttpsUrl(source.url)) return null
        val url = URL(source.url)
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 7000
            connection.readTimeout = 9000
            connection.instanceFollowRedirects = false
            connection.useCaches = true
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
            connection.setRequestProperty("Accept", "text/html,application/xhtml+xml;q=0.9")
            val code = connection.responseCode
            if (code !in 200..299) return null
            val type = connection.contentType.orEmpty().lowercase()
            if (!type.contains("text/html") && !type.contains("application/xhtml+xml")) return null
            val html = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLimited(350_000) }
            val title = WebPageReaderRules.extractTitle(html).ifBlank { source.title }
            val text = WebPageReaderRules.extractText(html)
            if (text.isBlank()) return null
            return source.copy(
                title = title,
                snippet = text,
                provider = source.provider + " · страница"
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun readTikTokOEmbed(source: WebSource): WebSource? {
        val endpoint = "https://www.tiktok.com/oembed?url=" + URLEncoder.encode(source.url, "UTF-8")
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 7000
            connection.readTimeout = 9000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "KAVERN/1.0 Android")
            val code = connection.responseCode
            if (code !in 200..299) return null
            val json = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLimited(100_000) })
            val title = json.optString("title").ifBlank { source.title }
            val author = json.optString("author_name")
            val authorUrl = json.optString("author_url")
            val description = buildString {
                if (author.isNotBlank()) append("Автор: ").append(author).append(". ")
                if (title.isNotBlank()) append("Описание: ").append(title).append(". ")
                if (authorUrl.startsWith("https://www.tiktok.com/")) append("Профиль: ").append(authorUrl)
            }.trim()
            return source.copy(title = title.take(240), snippet = description.take(1800), provider = "TikTok oEmbed")
        } finally {
            connection.disconnect()
        }
    }

    private fun BufferedReader.readLimited(maxChars: Int): String {
        val output = StringBuilder()
        val buffer = CharArray(8192)
        while (output.length < maxChars) {
            val count = read(buffer, 0, minOf(buffer.size, maxChars - output.length))
            if (count < 0) break
            output.append(buffer, 0, count)
        }
        return output.toString()
    }
}
