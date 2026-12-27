package com.notitia.app.domain.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.notitia.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val publishedAt: String?
)

sealed class UpdateCheckResult {
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult()
    data object NoReleasesYet : UpdateCheckResult()
    data object InternetBlocked : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object AppUpdateChecker {
    const val REPO_OWNER = "Cealde"
    const val REPO_NAME = "notitia"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    const val AUTO_CHECK_INTERVAL_MILLIS = 6L * 60L * 60L * 1000L // 6 hours

    @Volatile
    var internetAccessBlocked: Boolean = false

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (internetAccessBlocked) {
            return@withContext UpdateCheckResult.InternetBlocked
        }
        var conn: HttpURLConnection? = null
        try {
            val url = URL(LATEST_RELEASE_API_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Notitia-Android/$currentVersion")
            }
            val code = conn.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    parseLatestReleaseJson(body, currentVersion)
                }
                HttpURLConnection.HTTP_NOT_FOUND -> UpdateCheckResult.NoReleasesYet
                HttpURLConnection.HTTP_FORBIDDEN -> UpdateCheckResult.Error("GitHub rate limit reached. Try again later.")
                else -> UpdateCheckResult.Error("Update check failed (HTTP $code).")
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.localizedMessage ?: "Couldn't reach GitHub.")
        } finally {
            conn?.disconnect()
        }
    }

    fun parseLatestReleaseJson(
        body: String,
        currentVersion: String
    ): UpdateCheckResult {
        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val isDraft = root["draft"]?.jsonPrimitive?.booleanOrNull ?: false
            if (isDraft) return UpdateCheckResult.NoReleasesYet

            val tagName = root["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (tagName.isBlank()) return UpdateCheckResult.NoReleasesYet

            val htmlUrl = root["html_url"]?.jsonPrimitive?.content?.trim().orEmpty()
                .ifBlank { RELEASES_PAGE_URL }
            val releaseNotes = root["body"]?.jsonPrimitive?.content?.trim().orEmpty()
            val publishedAt = root["published_at"]?.jsonPrimitive?.content?.trim()

            val assets = root["assets"]?.jsonArray
            val apkAssetUrl = assets
                ?.mapNotNull { it.jsonObject }
                ?.firstOrNull { asset ->
                    val name = asset["name"]?.jsonPrimitive?.content.orEmpty()
                    name.endsWith(".apk", ignoreCase = true)
                }
                ?.get("browser_download_url")
                ?.jsonPrimitive
                ?.content
                ?.trim()

            val normalizedRemote = normalizeVersion(tagName)
            if (isNewerVersion(tagName, currentVersion)) {
                UpdateCheckResult.UpdateAvailable(
                    AppUpdateInfo(
                        tagName = tagName,
                        versionName = normalizedRemote,
                        releaseNotes = releaseNotes,
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = apkAssetUrl?.takeIf { it.isNotBlank() },
                        publishedAt = publishedAt
                    )
                )
            } else {
                UpdateCheckResult.UpToDate(currentVersion)
            }
        }.getOrElse {
            UpdateCheckResult.Error("Invalid update response from GitHub.")
        }
    }

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteTag)
        val currentParts = parseVersionParts(currentVersion)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun normalizeVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val clean = normalizeVersion(raw)
        if (clean.isBlank()) return emptyList()
        return clean.split('.').map { seg -> seg.toIntOrNull() ?: 0 }
    }

    suspend fun fetchReleaseNotesForVersion(
        versionName: String = BuildConfig.VERSION_NAME
    ): String? = withContext(Dispatchers.IO) {
        if (internetAccessBlocked) return@withContext null
        val clean = normalizeVersion(versionName)
        if (clean.isBlank()) return@withContext null
        val candidates = listOf("v$clean", clean)
        for (tag in candidates) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/tags/$tag")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Notitia-Android/$clean")
                }
                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val root = json.parseToJsonElement(body).jsonObject
                    val notes = root["body"]?.jsonPrimitive?.content?.trim().orEmpty()
                    if (notes.isNotBlank()) return@withContext notes
                }
            } catch (_: Exception) {
                // Fall back silently
            } finally {
                conn?.disconnect()
            }
        }
        null
    }

    fun extractChangelogForVersion(markdown: String, versionName: String): String? {
        val clean = normalizeVersion(versionName)
        if (clean.isBlank() || markdown.isBlank()) return null
        val pattern = Regex(
            pattern = """^##\s+v?${Regex.escape(clean)}\b[^\n]*\n(.*?)(?=^##\s+|\z)""",
            options = setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val match = pattern.find(markdown) ?: return null
        return match.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    fun loadBundledChangelogForVersion(
        context: Context,
        versionName: String = BuildConfig.VERSION_NAME
    ): String? {
        val markdown = runCatching {
            context.assets.open("changelog.md").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return null
        return extractChangelogForVersion(markdown, versionName)
    }

    fun formatReleaseNotesForDisplay(raw: String): String {
        return raw.lines()
            .map { line ->
                val trimmed = line.trim()
                val withoutHeading = when {
                    trimmed.startsWith("### ") -> trimmed.removePrefix("### ").trim()
                    trimmed.startsWith("## ") -> trimmed.removePrefix("## ").trim()
                    trimmed.startsWith("# ") -> trimmed.removePrefix("# ").trim()
                    trimmed.startsWith("* ") -> "• " + trimmed.removePrefix("* ").trim()
                    trimmed.startsWith("- ") -> "• " + trimmed.removePrefix("- ").trim()
                    else -> trimmed
                }
                withoutHeading
                    .replace("**", "")
                    .replace("__", "")
                    .replace("`", "")
            }
            .filterNot { it.startsWith("Full Changelog") }
            .joinToString("\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    fun openUpdateUrl(context: Context, info: AppUpdateInfo): Boolean {
        if (internetAccessBlocked) return false
        val target = info.apkDownloadUrl ?: info.htmlUrl
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun openReleasesPage(context: Context): Boolean {
        if (internetAccessBlocked) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }
}
