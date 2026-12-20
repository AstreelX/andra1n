package net.astreel.andra1n.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val version: String,
    val tagName: String,
    val htmlUrl: String,
    val apkDownloadUrl: String? = null,
    val changelog: String? = null
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Проверяет наличие новых релизов andra1n на GitHub Releases.
 *
 * Сначала делает лёгкий HEAD-запрос без редиректов на /releases/latest (не расходует лимит GitHub API 60 req/h).
 * Только если найден более новый тег, опционально подтягивает changelog и прямую ссылку на .apk через GitHub API.
 */
class UpdateChecker(private val context: Context) {

    companion object {
        const val LATEST_RELEASE_URL = "https://github.com/AstreelX/andra1n/releases/latest"
        private const val RELEASE_TAG_API_PREFIX = "https://api.github.com/repos/AstreelX/andra1n/releases/tags/"
        private const val RELEASE_TAG_WEB_PREFIX = "https://github.com/AstreelX/andra1n/releases/tag/"

        private const val PREFS_NAME = "andra1n_updates"
        private const val KEY_LAST_CHECK_MS = "last_check_ms"
        private const val KEY_SKIPPED_VERSION = "skipped_version"

        const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
        private const val CONNECT_TIMEOUT_MS = 6000
        private const val READ_TIMEOUT_MS = 6000
        private const val USER_AGENT = "andra1n-android"

        private val TAG_PATH_REGEX = Regex("/releases/tag/([^/?#]+)")
        private val SEMVER_REGEX = Regex("^(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-(.+))?$")
        private val JSON_STRING_FIELD_CACHE = HashMap<String, Regex>()

        fun isAutoCheckDue(
            lastCheckMs: Long,
            nowMs: Long,
            intervalMs: Long = CHECK_INTERVAL_MS
        ): Boolean {
            if (lastCheckMs <= 0L) return true
            if (nowMs < lastCheckMs) return true
            return (nowMs - lastCheckMs) >= intervalMs
        }

        fun extractTagFromRedirectLocation(location: String?): String? {
            if (location.isNullOrBlank()) return null
            val match = TAG_PATH_REGEX.find(location.trim()) ?: return null
            return match.groupValues[1].trim().takeIf { it.isNotEmpty() }
        }

        fun normalizeVersion(raw: String): String {
            return raw.trim().removePrefix("v").removePrefix("V").trim()
        }

        fun isNewerVersion(latestRaw: String, currentRaw: String): Boolean {
            val latest = parseSemver(normalizeVersion(latestRaw)) ?: return false
            val current = parseSemver(normalizeVersion(currentRaw)) ?: return false

            if (latest.major != current.major) return latest.major > current.major
            if (latest.minor != current.minor) return latest.minor > current.minor
            if (latest.patch != current.patch) return latest.patch > current.patch

            // Стабильный релиз новее pre-release той же версии (например, 0.3.8 > 0.3.8-beta1)
            if (latest.preRelease == null && current.preRelease != null) return true
            if (latest.preRelease != null && current.preRelease == null) return false
            if (latest.preRelease != null && current.preRelease != null) {
                return latest.preRelease.compareTo(current.preRelease, ignoreCase = true) > 0
            }
            return false
        }

        private data class Semver(
            val major: Int,
            val minor: Int,
            val patch: Int,
            val preRelease: String?
        )

        private fun parseSemver(value: String): Semver? {
            val match = SEMVER_REGEX.matchEntire(value) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
            val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
            val pre = match.groupValues[4].takeIf { it.isNotBlank() }
            return Semver(major, minor, patch, pre)
        }

        /**
         * Извлекает tag_name, html_url, body и первую .apk ссылку из JSON-ответа GitHub Releases API
         * без зависимости от android.org.json (для 100% совместимости с JVM unit-тестами).
         */
        fun parseReleaseApiJson(
            json: String,
            fallbackTag: String,
            fallbackUrl: String
        ): ReleaseInfo {
            val tagName = extractJsonStringField(json, "tag_name")?.takeIf { it.isNotBlank() } ?: fallbackTag
            val htmlUrl = extractJsonStringField(json, "html_url")?.takeIf { it.startsWith("https://") } ?: fallbackUrl
            val body = extractJsonStringField(json, "body")
                ?.replace("\r\n", "\n")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val apkUrl = extractFirstApkDownloadUrl(json)

            return ReleaseInfo(
                version = normalizeVersion(tagName),
                tagName = tagName,
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                changelog = body
            )
        }

        private fun extractFirstApkDownloadUrl(json: String): String? {
            val regex = Regex("\"browser_download_url\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
            for (match in regex.findAll(json)) {
                val url = unescapeJsonString(match.groupValues[1])
                if (url.startsWith("https://") && url.lowercase().endsWith(".apk")) {
                    return url
                }
            }
            return null
        }

        private fun extractJsonStringField(json: String, field: String): String? {
            val regex = synchronized(JSON_STRING_FIELD_CACHE) {
                JSON_STRING_FIELD_CACHE.getOrPut(field) {
                    Regex("\"${Regex.escape(field)}\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                }
            }
            val match = regex.find(json) ?: return null
            return unescapeJsonString(match.groupValues[1])
        }

        private fun unescapeJsonString(raw: String): String {
            val sb = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (ch == '\\' && i + 1 < raw.length) {
                    when (val next = raw[i + 1]) {
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'u' -> {
                            if (i + 5 < raw.length) {
                                val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                                if (code != null) {
                                    sb.append(code.toChar())
                                    i += 6
                                    continue
                                }
                            }
                            sb.append("\\u")
                        }
                        else -> sb.append(next)
                    }
                    i += 2
                } else {
                    sb.append(ch)
                    i++
                }
            }
            return sb.toString()
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun skipVersion(version: String) {
        prefs.edit().putString(KEY_SKIPPED_VERSION, normalizeVersion(version)).apply()
    }

    fun shouldAutoCheck(nowMs: Long = System.currentTimeMillis()): Boolean {
        val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        return isAutoCheckDue(lastCheck, nowMs)
    }

    suspend fun checkForUpdate(
        currentVersion: String,
        force: Boolean = false
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && !shouldAutoCheck(now)) {
            return@withContext UpdateCheckResult.UpToDate(normalizeVersion(currentVersion))
        }

        val latestTag = try {
            fetchLatestTagViaRedirect()
        } catch (e: Exception) {
            return@withContext UpdateCheckResult.Error(e.message ?: "Network error")
        }

        prefs.edit().putLong(KEY_LAST_CHECK_MS, now).apply()

        if (latestTag == null || !isNewerVersion(latestTag, currentVersion)) {
            return@withContext UpdateCheckResult.UpToDate(normalizeVersion(currentVersion))
        }

        val normalizedLatest = normalizeVersion(latestTag)
        val skipped = prefs.getString(KEY_SKIPPED_VERSION, null)
        if (!force && skipped != null && skipped.equals(normalizedLatest, ignoreCase = true)) {
            return@withContext UpdateCheckResult.UpToDate(normalizeVersion(currentVersion))
        }

        val fallbackUrl = "$RELEASE_TAG_WEB_PREFIX$latestTag"
        val release = fetchReleaseDetailsBestEffort(latestTag, fallbackUrl)
        UpdateCheckResult.UpdateAvailable(release)
    }

    private fun fetchLatestTagViaRedirect(): String? {
        val conn = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return try {
            val code = conn.responseCode
            if (code in 300..399) {
                extractTagFromRedirectLocation(conn.getHeaderField("Location"))
            } else if (code == HttpURLConnection.HTTP_OK) {
                extractTagFromRedirectLocation(conn.url.toString())
            } else {
                throw IllegalStateException("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchReleaseDetailsBestEffort(tag: String, fallbackUrl: String): ReleaseInfo {
        val fallback = ReleaseInfo(
            version = normalizeVersion(tag),
            tagName = tag,
            htmlUrl = fallbackUrl
        )
        return try {
            val conn = (URL("$RELEASE_TAG_API_PREFIX$tag").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return fallback
                val json = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseReleaseApiJson(json, fallbackTag = tag, fallbackUrl = fallbackUrl)
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            fallback
        }
    }
}
