package net.astreel.andra1n.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Скачивает встроенные ARM64-пресеты по HTTP с поддержкой редиректов,
 * распаковкой ZIP и проверкой pinned SHA-256 (с автоповтором до MAX_HASH_ATTEMPTS).
 */
class PresetDownloader(private val cacheDir: File) {

    companion object {
        const val MAX_HASH_ATTEMPTS = 3
        private const val HASH_RETRY_DELAY_MS = 800L
        private const val MAX_REDIRECTS = 6
    }

    sealed interface DownloadResult {
        data class Success(val file: File) : DownloadResult
        data class HttpError(val code: Int) : DownloadResult
        data object ZipNoElf : DownloadResult
        data class HashMismatch(val attempts: Int) : DownloadResult
        data class ValidationFailed(val result: ElfValidator.ValidationResult) : DownloadResult
        data class NetworkError(val reason: String) : DownloadResult
    }

    suspend fun download(
        preset: PresetBinary,
        destFile: File,
        onProgress: (percent: Int) -> Unit,
        onHashRetry: ((attempt: Int, maxAttempts: Int, actualSha256: String) -> Unit)? = null
    ): DownloadResult = withContext(Dispatchers.IO) {
        val tmp = File(cacheDir, "download_${preset.fileName}.tmp")
        val extracted = File(cacheDir, "extracted_${preset.fileName}.tmp")
        try {
            for (attempt in 1..MAX_HASH_ATTEMPTS) {
                if (tmp.exists()) tmp.delete()
                if (extracted.exists()) extracted.delete()

                val connResult = openWithRedirects(preset.downloadUrl)
                if (connResult !is ConnectionResult.Connected) {
                    return@withContext when (connResult) {
                        is ConnectionResult.HttpError -> DownloadResult.HttpError(connResult.code)
                        ConnectionResult.TooManyRedirects -> DownloadResult.NetworkError("Too many redirects")
                        is ConnectionResult.Connected -> error("unreachable")
                    }
                }

                val activeConn = connResult.connection
                try {
                    val code = activeConn.responseCode
                    if (code != HttpURLConnection.HTTP_OK) {
                        return@withContext DownloadResult.HttpError(code)
                    }
                    streamToFile(activeConn, tmp, onProgress)
                } finally {
                    activeConn.disconnect()
                }

                val binaryTmp = if (preset.isZipArchive || ElfValidator.isZipFile(tmp)) {
                    val ok = ElfValidator.extractFirstElfFromZip(tmp, extracted, cacheDir)
                    tmp.delete()
                    if (!ok) {
                        extracted.delete()
                        return@withContext DownloadResult.ZipNoElf
                    }
                    extracted
                } else {
                    tmp
                }

                val actualSha256 = ElfValidator.computeSha256(binaryTmp)
                if (!actualSha256.equals(preset.sha256, ignoreCase = true)) {
                    binaryTmp.delete()
                    if (attempt < MAX_HASH_ATTEMPTS) {
                        onHashRetry?.invoke(attempt, MAX_HASH_ATTEMPTS, actualSha256)
                        onProgress(0)
                        delay(HASH_RETRY_DELAY_MS)
                        continue
                    }
                    return@withContext DownloadResult.HashMismatch(MAX_HASH_ATTEMPTS)
                }

                val validation = ElfValidator.validateElfArm64(binaryTmp, preset.displayTitle)
                if (validation != ElfValidator.ValidationResult.Valid) {
                    binaryTmp.delete()
                    return@withContext DownloadResult.ValidationFailed(validation)
                }

                if (destFile.exists()) destFile.delete()
                if (!binaryTmp.renameTo(destFile)) {
                    binaryTmp.copyTo(destFile, overwrite = true)
                    binaryTmp.delete()
                }
                destFile.setExecutable(true, false)
                return@withContext DownloadResult.Success(destFile)
            }

            DownloadResult.HashMismatch(MAX_HASH_ATTEMPTS)
        } catch (e: Exception) {
            tmp.delete()
            extracted.delete()
            DownloadResult.NetworkError(e.message ?: "network error")
        }
    }

    private sealed interface ConnectionResult {
        data class Connected(val connection: HttpURLConnection) : ConnectionResult
        data class HttpError(val code: Int) : ConnectionResult
        data object TooManyRedirects : ConnectionResult
    }

    private fun openWithRedirects(initialUrl: String): ConnectionResult {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "andra1n/1.3")
                setRequestProperty("Accept", "application/octet-stream, */*")
            }
            val code = conn.responseCode
            if (code in 301..308 && code != 304) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    return ConnectionResult.HttpError(code)
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
            } else {
                return ConnectionResult.Connected(conn)
            }
        }
        return ConnectionResult.TooManyRedirects
    }

    private fun streamToFile(
        conn: HttpURLConnection,
        dest: File,
        onProgress: (percent: Int) -> Unit
    ) {
        val totalBytes = conn.contentLengthLong
        var downloaded = 0L
        var lastPct = -1

        conn.inputStream.use { input ->
            FileOutputStream(dest).use { output ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    if (totalBytes > 0L) {
                        val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        }
    }
}
