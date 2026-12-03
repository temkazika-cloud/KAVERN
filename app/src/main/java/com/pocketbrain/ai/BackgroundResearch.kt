package com.pocketbrain.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

internal object BackgroundResearch {
    private const val UNIQUE_WORK = "kavern_background_research"
    private const val PREFS = "kavern_background_research"
    private const val KEY_REPORT = "latest_report"
    const val INPUT_QUERY = "query"

    fun enqueue(context: Context, query: String) {
        val clean = SecurityKernel.validateUserInput(query).take(2000)
        BackgroundWebSearch.cancelActiveRequests()
        val request = OneTimeWorkRequestBuilder<BackgroundResearchWorker>()
            .setInputData(Data.Builder().putString(INPUT_QUERY, clean).build())
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK)
        BackgroundWebSearch.cancelActiveRequests()
    }

    fun latestReport(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_REPORT, null) ?: "Фоновый агент ещё не сохранил результаты."

    internal fun saveReport(context: Context, report: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_REPORT, report.take(24000)).apply()
    }
}

class BackgroundResearchWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val query = inputData.getString(BackgroundResearch.INPUT_QUERY)?.takeIf { it.isNotBlank() }
            ?: return Result.failure()
        return try {
            setForeground(foregroundInfo("Ищу по нескольким поисковым системам…"))
            val sources = BackgroundWebSearch.search(query, 20)
            val report = buildString {
                append("ФОНОВОЕ ИССЛЕДОВАНИЕ KAVERN\nЗапрос: ").append(query)
                append("\nИсточников найдено: ").append(sources.size).append("\n\n")
                if (sources.isEmpty()) append("Поисковые системы не вернули доступных результатов.")
                sources.forEachIndexed { index, source ->
                    append(index + 1).append(". ").append(source.title).append("\n")
                    append("Источник: ").append(source.provider).append("\n")
                    append(source.url).append("\n")
                    if (source.snippet.isNotBlank()) append(source.snippet).append("\n")
                    append("\n")
                }
            }
            BackgroundResearch.saveReport(applicationContext, report)
            notificationManager().notify(NOTIFICATION_ID, buildNotification("Исследование завершено", "Найдено источников: " + sources.size, false))
            Result.success(Data.Builder().putInt("source_count", sources.size).build())
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            notificationManager().notify(NOTIFICATION_ID, buildNotification("Исследование не завершено", error.message ?: "Ошибка поиска", false))
            Result.failure(Data.Builder().putString("error", error.message ?: "Search failed").build())
        }
    }

    private fun foregroundInfo(message: String): ForegroundInfo {
        val notification = buildNotification("KAVERN • Фоновый агент", message, true)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(title: String, message: String, ongoing: Boolean): Notification {
        ensureNotificationChannel()
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(if (ongoing) android.R.drawable.stat_notify_sync else android.R.drawable.stat_sys_download_done)
            .setContentTitle(title).setContentText(message.take(180))
            .setOngoing(ongoing).setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW).build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Фоновая работа KAVERN", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Статус фонового исследования интернета"
            notificationManager().createNotificationChannel(channel)
        }
    }

    private fun notificationManager(): NotificationManager =
        applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        private const val CHANNEL_ID = "kavern_background_research"
        private const val NOTIFICATION_ID = 7314
    }
}

/** Isolated network session: closing MainActivity cannot cancel this worker's requests. */
private object BackgroundWebSearch {
    private val activeConnections = java.util.concurrent.ConcurrentHashMap.newKeySet<HttpURLConnection>()

    fun cancelActiveRequests() {
        activeConnections.forEach { runCatching { it.disconnect() } }
        activeConnections.clear()
    }

    private fun attempt(block: () -> List<WebSource>): List<WebSource> = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

    suspend fun search(query: String, limit: Int): List<WebSource> = coroutineScope {
        val clean = AgentQualityRules.normalizeQuery(query)
        if (clean.isBlank()) return@coroutineScope emptyList()
        val count = limit.coerceIn(1, 20)
        val batches = listOf(
            async(Dispatchers.IO) { attempt { rss("https://www.bing.com/search?format=rss&q=" + URLEncoder.encode(clean, "UTF-8"), "Bing", count) } },
            async(Dispatchers.IO) { attempt { rss("https://news.google.com/rss/search?q=" + URLEncoder.encode(clean, "UTF-8") + "&hl=uk&gl=UA&ceid=UA:uk", "Google News", count) } },
            async(Dispatchers.IO) { attempt { html("https://lite.duckduckgo.com/lite/?q=", clean, "DuckDuckGo", count) } },
            async(Dispatchers.IO) { attempt { html("https://www.mojeek.com/search?q=", clean, "Mojeek", count) } },
            async(Dispatchers.IO) { attempt { html("https://www.startpage.com/sp/search?query=", clean, "Startpage", count) } },
            async(Dispatchers.IO) { attempt { wikipedia(clean, 5) } }
        ).awaitAll()
        val safe = AgentQualityRules.filterSafeEvidence(batches.flatten())
        AgentQualityRules.capEvidence(
            AgentQualityRules.deduplicateEvidence(AgentQualityRules.rankEvidence(clean, safe)), count, 18000
        )
    }

    private fun wikipedia(query: String, limit: Int): List<WebSource> {
        val languages = when {
            query.any { it in "іїєґІЇЄҐ" } -> listOf("uk", "ru", "en")
            query.any { it in '\u0400'..'\u04FF' } -> listOf("ru", "uk", "en")
            else -> listOf("en", "uk", "ru")
        }
        for (language in languages) {
            val address = "https://" + language + ".wikipedia.org/w/api.php?action=query&list=search&srsearch=" +
                URLEncoder.encode(query, "UTF-8") + "&srlimit=" + limit.coerceIn(1, 5) + "&format=json&utf8=1"
            val root = JSONObject(get(address, "Wikipedia"))
            val items = root.optJSONObject("query")?.optJSONArray("search") ?: continue
            if (items.length() == 0) continue
            return (0 until items.length()).mapNotNull { index ->
                val item = items.optJSONObject(index) ?: return@mapNotNull null
                val title = item.optString("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val snippet = item.optString("snippet").replace(Regex("(?is)<[^>]+>"), " ")
                    .replace("&quot;", "\"").replace("&#39;", "'").take(900)
                val page = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
                WebSource(title.take(240), "https://" + language + ".wikipedia.org/wiki/" + page, snippet, "Wikipedia (" + language + ")")
            }
        }
        return emptyList()
    }

    private fun rss(address: String, provider: String, limit: Int): List<WebSource> {
        val xml = get(address, provider)
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        parser.setInput(StringReader(xml))
        val output = mutableListOf<WebSource>()
        var inItem = false
        var field = ""
        var title = StringBuilder()
        var link = StringBuilder()
        var description = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && output.size < limit) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    field = parser.name.lowercase()
                    if (field == "item") { inItem = true; title = StringBuilder(); link = StringBuilder(); description = StringBuilder() }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (inItem) when (field) {
                    "title" -> title.append(parser.text)
                    "link" -> link.append(parser.text)
                    "description" -> description.append(parser.text)
                }
                XmlPullParser.END_TAG -> if (parser.name.equals("item", true)) {
                    val t = title.toString().trim(); val u = link.toString().trim()
                    if (t.isNotBlank() && u.startsWith("https://", true))
                        output += WebSource(t.take(240), u, description.toString().replace(Regex("(?is)<[^>]+>"), " ").take(900), provider)
                    inItem = false
                }
            }
            event = parser.next()
        }
        return output
    }

    private fun html(base: String, query: String, provider: String, limit: Int): List<WebSource> =
        WebSearchRules.parseHtmlResults(get(base + URLEncoder.encode(query, "UTF-8"), provider), provider, limit)

    private fun get(address: String, provider: String): String {
        val requested = URL(address)
        require(requested.protocol == "https")
        val connection = requested.openConnection() as HttpURLConnection
        activeConnections.add(connection)
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 8000
            connection.readTimeout = 12000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "KAVERN/0.5 (Android; public web research)")
            connection.setRequestProperty("Accept", "application/rss+xml, application/xml, text/html;q=0.9, */*;q=0.8")
            val code = connection.responseCode
            check(code in 200..299) { provider + " returned HTTP " + code }
            val host = connection.url.host.lowercase()
            val trusted = when (provider) {
                "Bing" -> host == "bing.com" || host.endsWith(".bing.com")
                "Google News" -> host == "news.google.com" || host.endsWith(".google.com")
                "DuckDuckGo" -> host == "duckduckgo.com" || host.endsWith(".duckduckgo.com")
                "Mojeek" -> host == "mojeek.com" || host.endsWith(".mojeek.com")
                "Startpage" -> host == "startpage.com" || host.endsWith(".startpage.com")
                "Wikipedia" -> host.endsWith(".wikipedia.org")
                else -> false
            }
            check(trusted) { provider + " redirected outside its search domain" }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val out = StringBuilder(); val buffer = CharArray(8192)
                while (out.length < 512 * 1024) {
                    val n = reader.read(buffer, 0, minOf(buffer.size, 512 * 1024 - out.length))
                    if (n < 0) break
                    out.append(buffer, 0, n)
                }
                out.toString()
            }
        } finally {
            activeConnections.remove(connection)
            connection.disconnect()
        }
    }
}
