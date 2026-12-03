package com.pocketbrain.ai

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal data class GitHubFileEntry(
    val name: String,
    val path: String,
    val type: String,
    val sha: String,
    val size: Long
)

internal data class GitHubFileContent(
    val path: String,
    val sha: String,
    val text: String
)

internal data class GitHubSaveResult(val sha: String, val commitUrl: String)

internal object GitHubRepositoryRules {
    fun parseRepository(value: String): Pair<String, String> {
        val match = Regex("^([A-Za-z0-9_.-]{1,100})/([A-Za-z0-9_.-]{1,100})$").matchEntire(value.trim())
            ?: throw IllegalArgumentException("Укажи репозиторий в формате owner/repository.")
        return match.groupValues[1] to match.groupValues[2]
    }

    fun validatePath(value: String, allowEmpty: Boolean = false): String {
        val path = value.trim().removePrefix("/")
        require((allowEmpty && path.isBlank()) || path.isNotBlank()) { "Укажи путь к файлу." }
        require(path.length <= 500 && !path.contains("\\") &&
            path.split('/').none { it == ".." || it == "." || it.isBlank() }) {
            "Недопустимый путь к файлу."
        }
        return path
    }

    fun isProtectedWorkflowPath(path: String): Boolean =
        path.equals(".github/workflows", true) || path.startsWith(".github/workflows/", true)
}

/** Direct, allowlisted GitHub Contents API client. The token never leaves api.github.com. */
internal class GitHubRepositoryClient(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "offforge_online_agents", Context.MODE_PRIVATE
    )
    private val secrets = AndroidSecretStore(prefs)

    fun hasToken(): Boolean = !secrets.read(TOKEN_ID).isNullOrBlank()

    fun saveToken(token: String) {
        val clean = token.trim()
        require(clean.startsWith("github_pat_") || clean.startsWith("ghp_")) {
            "Ожидается GitHub fine-grained PAT (github_pat_...) или classic PAT (ghp_...)."
        }
        require(clean.length >= 20) { "GitHub token выглядит слишком коротким." }
        secrets.write(TOKEN_ID, clean)
    }

    fun clearToken() = secrets.remove(TOKEN_ID)

    fun listFiles(repository: String, branch: String, directory: String = ""): List<GitHubFileEntry> {
        val (owner, repo) = GitHubRepositoryRules.GitHubRepositoryRules.parseRepository(repository)
        val path = GitHubRepositoryRules.validatePath(directory, allowEmpty = true)
        val suffix = if (path.isBlank()) "" else "/" + encodePath(path)
        val address = "https://api.github.com/repos/$owner/$repo/contents$suffix?ref=" +
            encode(branch.trim().ifBlank { "main" })
        val response = request("GET", address)
        val array = try {
            JSONArray(response)
        } catch (_: Exception) {
            val error = runCatching { JSONObject(response).optString("message") }.getOrNull().orEmpty()
            throw IOException(error.ifBlank { "GitHub вернул неожиданный формат списка файлов." })
        }
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val type = item.optString("type")
            if (type != "file" && type != "dir") return@mapNotNull null
            GitHubFileEntry(
                item.optString("name"),
                item.optString("path"),
                type,
                item.optString("sha"),
                item.optLong("size")
            )
        }.take(100)
    }

    fun readFile(repository: String, branch: String, path: String): GitHubFileContent {
        val (owner, repo) = GitHubRepositoryRules.parseRepository(repository)
        val safePath = GitHubRepositoryRules.GitHubRepositoryRules.validatePath(path)
        val address = "https://api.github.com/repos/$owner/$repo/contents/" +
            encodePath(safePath) + "?ref=" + encode(branch.trim().ifBlank { "main" })
        val response = JSONObject(request("GET", address))
        if (response.optString("type") != "file") throw IOException("Указанный путь не является файлом.")
        val encoded = response.optString("content").replace("\n", "").trim()
        if (encoded.isBlank()) throw IOException("GitHub не вернул содержимое файла.")
        val bytes = try {
            Base64.decode(encoded, Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            throw IOException("Не удалось декодировать содержимое файла GitHub.")
        }
        if (bytes.size > MAX_FILE_BYTES) throw IOException("Файл больше лимита редактора 900 КБ.")
        return GitHubFileContent(safePath, response.optString("sha"), bytes.toString(Charsets.UTF_8))
    }

    fun saveFile(
        repository: String,
        branch: String,
        path: String,
        content: String,
        existingSha: String?,
        message: String
    ): GitHubSaveResult {
        val (owner, repo) = GitHubRepositoryRules.parseRepository(repository)
        val safePath = GitHubRepositoryRules.validatePath(path)
        require(!GitHubRepositoryRules.isProtectedWorkflowPath(safePath)) {
            "KAVERN блокирует прямую запись в GitHub Actions workflows."
        }
        val bytes = content.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FILE_BYTES) { "Файл больше лимита 900 КБ." }
        val body = JSONObject()
            .put("message", message.trim().ifBlank { "Update from KAVERN Code" }.take(180))
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("branch", branch.trim().ifBlank { "main" })
        if (!existingSha.isNullOrBlank()) body.put("sha", existingSha)
        val address = "https://api.github.com/repos/$owner/$repo/contents/" + encodePath(safePath)
        val response = JSONObject(request("PUT", address, body.toString()))
        val newSha = response.optJSONObject("content")?.optString("sha").orEmpty()
        if (newSha.isBlank()) throw IOException("GitHub не вернул SHA сохранённого файла.")
        val commitUrl = response.optJSONObject("commit")?.optString("html_url")
            ?.takeIf { it.startsWith("https://github.com/", true) }.orEmpty()
        return GitHubSaveResult(newSha, commitUrl)
    }

    private fun request(method: String, address: String, body: String? = null): String {
        val token = secrets.read(TOKEN_ID) ?: throw IOException("Сначала подключи GitHub в KAVERN Code.")
        val url = URL(address)
        require(url.protocol == "https" && url.host.equals("api.github.com", true)) {
            "Запрос отклонён: разрешён только официальный GitHub API."
        }
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 12000
            connection.readTimeout = 20000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("User-Agent", "KAVERN-Android")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readLimited(1_400_000) }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(response).optString("message") }.getOrNull().orEmpty()
                throw IOException("GitHub HTTP $code" + if (detail.isBlank()) "" else ": " + detail.take(240))
            }
            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun encodePath(path: String): String =
        path.split('/').joinToString("/") { encode(it) }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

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

    companion object {
        private const val TOKEN_ID = "github_pat"
        private const val MAX_FILE_BYTES = 900 * 1024
    }
}
