package com.pocketbrain.ai

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.delay

internal data class GeneratedImage(val file: File, val prompt: String)
internal data class GeneratedModel(val file: File, val thumbnail: File?, val prompt: String)

/** Optional remote creative providers. Keys are encrypted locally; only provider APIs receive them. */
internal class CreativeMediaClient(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("offforge_online_agents", Context.MODE_PRIVATE)
    private val secrets = AndroidSecretStore(prefs)
    private val mediaDir = File(appContext.filesDir, "kavern_media").apply { mkdirs() }
    private val viewerDir = File(appContext.filesDir, "kavern_viewer").apply { mkdirs() }

    fun hasFalKey(): Boolean = !secrets.read(FAL_KEY).isNullOrBlank()
    fun hasMeshyKey(): Boolean = !secrets.read(MESHY_KEY).isNullOrBlank()

    fun saveFalKey(key: String) = saveKey(FAL_KEY, key)
    fun saveMeshyKey(key: String) = saveKey(MESHY_KEY, key)
    fun clearFalKey() = secrets.remove(FAL_KEY)
    fun clearMeshyKey() = secrets.remove(MESHY_KEY)

    private fun saveKey(id: String, value: String) {
        val clean = value.trim()
        require(clean.length >= 12) { "API-ключ слишком короткий." }
        secrets.write(id, clean)
    }

    suspend fun generateImage(prompt: String): GeneratedImage {
        val key = secrets.read(FAL_KEY) ?: throw IOException("Сначала добавь FAL API key.")
        val cleanPrompt = SecurityKernel.validateUserInput(prompt).take(1800)
        require(cleanPrompt.isNotBlank()) { "Опиши изображение." }
        ensureNetwork()
        val privateMediaPolicy = JSONObject()
            .put("expiration_duration_seconds", 604800)
            .put("initial_acl", JSONObject().put("default", "forbid").put("rules", JSONArray()))
            .toString()
        val submitted = requestJson(
            "POST",
            FAL_SUBMIT,
            JSONObject()
                .put("prompt", cleanPrompt)
                .put("image_size", "square_hd")
                .put("num_images", 1)
                .put("output_format", "png")
                .toString(),
            "Key $key",
            "queue.fal.run",
            mapOf("X-Fal-Object-Lifecycle-Preference" to privateMediaPolicy)
        )
        val statusUrl = trustedProviderUrl(submitted.optString("status_url"), "queue.fal.run")
        val responseUrl = trustedProviderUrl(submitted.optString("response_url"), "queue.fal.run")
        if (statusUrl.isBlank() || responseUrl.isBlank()) throw IOException("FAL не вернул адреса статуса и результата.")
        val requestId = submitted.optString("request_id")
        if (requestId.isBlank()) throw IOException("FAL не вернул ID задачи.")
        var completed: JSONObject? = null
        for (attempt in 0 until MAX_POLL_ATTEMPTS) {
            ensureNetwork()
            val state = try {
                requestJson("GET", statusUrl, null, "Key $key", "queue.fal.run")
            } catch (error: Exception) {
                if (isTransientNetworkError(error)) {
                    delay(NETWORK_RETRY_MS)
                    continue
                }
                throw error
            }
            when (state.optString("status").uppercase()) {
                "COMPLETED" -> {
                    val failure = state.optString("error")
                    if (failure.isNotBlank()) throw IOException(failure)
                    completed = requestJson("GET", responseUrl, null, "Key $key", "queue.fal.run")
                    break
                }
                "FAILED", "CANCELLED", "CANCELED" -> throw IOException(
                    state.optString("error").ifBlank { "FAL не смог создать изображение." }
                )
                else -> delay(POLL_INTERVAL_MS)
            }
        }
        val result = completed ?: throw IOException("FAL-задача ещё выполняется. Проверь подключение и повтори запрос.")
        val images = result.optJSONArray("images") ?: JSONArray()
        val imageUrl = images.optJSONObject(0)?.optString("url").orEmpty()
        if (imageUrl.isBlank()) throw IOException("FAL завершил задачу без ссылки на изображение.")
        val file = File(mediaDir, "image_" + requestId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".png")
        val cdnToken = requestJson(
            "POST",
            FAL_CDN_TOKEN,
            "{}",
            "Key $key",
            "rest.fal.ai"
        ).optString("token")
        if (cdnToken.isBlank()) throw IOException("FAL не выдал временный токен для приватного файла.")
        downloadPublicFile(
            imageUrl,
            file,
            30L * 1024L * 1024L,
            allowedHosts = setOf("v3b.fal.media"),
            authorization = "Bearer $cdnToken"
        )
        return GeneratedImage(file, cleanPrompt)
    }

    suspend fun generateModel(prompt: String): GeneratedModel {
        val key = secrets.read(MESHY_KEY) ?: throw IOException("Сначала добавь Meshy API key.")
        val cleanPrompt = SecurityKernel.validateUserInput(prompt).take(780)
        require(cleanPrompt.isNotBlank()) { "Опиши 3D-модель." }
        ensureNetwork()
        val created = requestJson(
            "POST",
            MESHY_CREATE,
            JSONObject()
                .put("prompt", cleanPrompt)
                .put("ai_model", "meshy-7.1")
                .put("should_texture", true)
                                .put("texture_model", "meshy-6-lite")
                .put("should_remesh", true)
                .put("target_polycount", 50000)
                .put("target_formats", JSONArray().put("glb"))
                .put("thumbnail_resolution", 512)
                .toString(),
            "Bearer $key",
            "api.meshy.ai"
        )
        val taskId = created.optString("id").ifBlank { created.optString("result") }
        if (taskId.isBlank() || !taskId.matches(Regex("[A-Za-z0-9_-]{8,100}"))) {
            throw IOException("Meshy вернул некорректный ID задачи.")
        }
        val taskUrl = "https://api.meshy.ai/openapi/v2/tasks/" + taskId
        var modelUrl = ""
        var thumbnailUrl = ""
        var failure = ""
        var succeeded = false
        for (attempt in 0 until MAX_POLL_ATTEMPTS) {
            ensureNetwork()
            val task = try {
                requestJson("GET", taskUrl, null, "Bearer $key", "api.meshy.ai")
            } catch (error: Exception) {
                if (!NetworkState.hasValidatedInternet(appContext)) {
                    delay(NETWORK_RETRY_MS)
                    continue
                }
                throw error
            }
            when (task.optString("status").uppercase()) {
                "SUCCEEDED" -> {
                    val output = task.optJSONObject("output") ?: JSONObject()
                    val modelUrls = output.optJSONObject("model_urls") ?: JSONObject()
                    modelUrl = modelUrls.optString("glb")
                    thumbnailUrl = output.optString("thumbnail_url")
                    succeeded = true
                    break
                }
                "FAILED" -> {
                    failure = task.optJSONObject("task_error")?.optString("message").orEmpty()
                    throw IOException(failure.ifBlank { "Meshy не смог создать модель." })
                }
                "CANCELED", "CANCELLED" -> throw IOException("Создание 3D-модели отменено провайдером.")
                else -> delay(POLL_INTERVAL_MS)
            }
        }
        if (!succeeded || modelUrl.isBlank()) throw IOException("Meshy-задача ещё выполняется. Повтори проверку позже.")
        val safeId = taskId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val modelFile = File(viewerDir, "model_$safeId.glb")
        downloadPublicFile(modelUrl, modelFile, 180L * 1024L * 1024L)
        val thumbnailFile = if (thumbnailUrl.startsWith("https://")) {
            val candidate = File(mediaDir, "model_$safeId.jpg")
            try {
                downloadPublicFile(thumbnailUrl, candidate, 12L * 1024L * 1024L)
                candidate.takeIf { it.exists() && it.length() > 0L }
            } catch (_: Exception) {
                null
            }
        } else null
        try { ensureModelViewerLibrary() } catch (_: Exception) { /* GLB is still usable by other viewers. */ }
        return GeneratedModel(modelFile, thumbnailFile, cleanPrompt)
    }

    suspend fun ensureModelViewerLibrary(): File {
        val library = File(viewerDir, "model-viewer-4.4.0.min.js")
        if (library.exists() && library.length() > 100_000L) return library
        ensureNetwork()
        downloadPublicFile(MODEL_VIEWER_URL, library, 8L * 1024L * 1024L, setOf("cdnjs.cloudflare.com"))
        if (library.length() < 100_000L) throw IOException("Не удалось загрузить библиотеку 3D-просмотра.")
        return library
    }

    private suspend fun ensureNetwork() {
        repeat(600) {
            if (NetworkState.hasValidatedInternet(appContext)) return
            delay(NETWORK_RETRY_MS)
        }
        throw IOException("Нет подтверждённого интернета. Локальные функции KAVERN остаются доступны.")
    }

    private fun requestJson(
        method: String,
        address: String,
        body: String?,
        authorization: String,
        expectedHost: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): JSONObject {
        val url = URL(address)
        require(url.protocol == "https" && url.host.equals(expectedHost, true) && url.userInfo == null) {
            "Запрос отклонён: адрес внешнего API не прошёл проверку."
        }
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15000
            connection.readTimeout = 25000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Authorization", authorization)
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "KAVERN-Android")
            extraHeaders.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readLimited(500_000) }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(text).optString("detail").ifBlank { JSONObject(text).optString("message") } }
                    .getOrNull().orEmpty()
                throw IOException("Внешний API HTTP $code" + if (message.isBlank()) "" else ": " + message.take(300))
            }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun isTransientNetworkError(error: Exception): Boolean =
        error is java.net.SocketException ||
            error is java.net.SocketTimeoutException ||
            error is java.net.UnknownHostException ||
            !NetworkState.hasValidatedInternet(appContext)

    private fun trustedProviderUrl(value: String, host: String): String = runCatching {
        val url = URL(value)
        if (url.protocol == "https" && url.host.equals(host, true) && url.userInfo == null) value else ""
    }.getOrDefault("")

    private suspend fun downloadPublicFile(
        address: String,
        destination: File,
        maxBytes: Long,
        allowedHosts: Set<String>? = null,
        authorization: String? = null
    ) {
        var lastError: Exception? = null
        for (attempt in 0 until 6) {
            ensureNetwork()
            try {
                val url = URL(address)
                require(url.protocol == "https" && url.userInfo == null) { "Ожидалась безопасная HTTPS-ссылка." }
                if (allowedHosts != null) require(url.host in allowedHosts) { "Неожиданный CDN для библиотеки просмотра." }
                val connection = url.openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 15000
                    connection.readTimeout = 30000
                    connection.instanceFollowRedirects = allowedHosts == null && authorization == null
                    connection.setRequestProperty("User-Agent", "KAVERN-Android")
                    if (authorization != null) connection.setRequestProperty("Authorization", authorization)
                    val code = connection.responseCode
                    if (code !in 200..299) throw IOException("Загрузка файла вернула HTTP $code.")
                    val declared = connection.contentLengthLong
                    if (declared > maxBytes) throw IOException("Файл превышает допустимый размер.")
                    destination.parentFile?.mkdirs()
                    connection.inputStream.use { input ->
                        destination.outputStream().use { output ->
                            val buffer = ByteArray(32 * 1024)
                            var total = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > maxBytes) throw IOException("Файл превысил допустимый размер.")
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    if (destination.length() == 0L) throw IOException("Получен пустой файл.")
                    return
                } finally {
                    connection.disconnect()
                }
            } catch (error: Exception) {
                lastError = error
                destination.delete()
                if (!isTransientNetworkError(error)) throw error
                delay(NETWORK_RETRY_MS)
            }
        }
        throw lastError ?: IOException("Не удалось загрузить файл.")
    }

    private fun java.io.BufferedReader.readLimited(maxChars: Int): String {
        val output = StringBuilder()
        val buffer = CharArray(8192)
        while (output.length < maxChars) {
            val count = read(buffer, 0, minOf(buffer.size, maxChars - output.length))
            if (count < 0) break
            output.append(buffer, 0, count)
        }
        return output.toString()
    }

    companion object {
        private const val FAL_KEY = "fal_media_api"
        private const val MESHY_KEY = "meshy_media_api"
        private const val FAL_SUBMIT = "https://queue.fal.run/fal-ai/flux/schnell"
        private const val FAL_CDN_TOKEN = "https://rest.fal.ai/storage/auth/token?storage_type=fal-cdn-v3"
        private const val MESHY_CREATE = "https://api.meshy.ai/openapi/v2/text-to-3d"
        private const val MODEL_VIEWER_URL = "https://cdnjs.cloudflare.com/ajax/libs/model-viewer/4.4.0/model-viewer.min.js"
        private const val POLL_INTERVAL_MS = 4000L
        private const val NETWORK_RETRY_MS = 2500L
        private const val MAX_POLL_ATTEMPTS = 180
    }
}
