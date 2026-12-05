package com.aqaraassistant.app.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface UpdateCheckResult {
    data object Unavailable : UpdateCheckResult
    data class UpToDate(val remoteVersion: String) : UpdateCheckResult
    data class UpdateAvailable(val manifest: AppUpdateManifest) : UpdateCheckResult
}

sealed interface ApkDownloadResult {
    data class Ready(val file: File, val manifest: AppUpdateManifest) : ApkDownloadResult
    data object HashMismatch : ApkDownloadResult
    data object NetworkError : ApkDownloadResult
}

class AppUpdateChecker(private val context: Context) {

    suspend fun fetchManifest(manifestUrl: String): AppUpdateManifest? = withContext(Dispatchers.IO) {
        if (manifestUrl.isBlank() || !manifestUrl.startsWith("https://")) return@withContext null
        try {
            val connection = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = "GET"
            }
            try {
                if (connection.responseCode !in 200..299) return@withContext null
                connection.inputStream.bufferedReader().use { reader ->
                    AppUpdateManifest.parse(reader.readText())
                }
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun checkForUpdate(manifestUrl: String, currentVersionCode: Int): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val manifest = fetchManifest(manifestUrl) ?: return@withContext UpdateCheckResult.Unavailable
            if (manifest.versionCode > currentVersionCode) {
                UpdateCheckResult.UpdateAvailable(manifest)
            } else {
                UpdateCheckResult.UpToDate(manifest.version)
            }
        }

    suspend fun downloadAndVerify(manifest: AppUpdateManifest): ApkDownloadResult = withContext(Dispatchers.IO) {
        val target = File(context.cacheDir, "update-${manifest.versionCode}.apk")
        try {
            val connection = (URL(manifest.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 300_000
                instanceFollowRedirects = false
                requestMethod = "GET"
            }
            try {
                if (connection.responseCode !in 200..299) return@withContext ApkDownloadResult.NetworkError
                val digest = MessageDigest.getInstance("SHA-256")
                BufferedInputStream(connection.inputStream).use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(16_384)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (hash != manifest.sha256.lowercase()) {
                    target.delete()
                    return@withContext ApkDownloadResult.HashMismatch
                }
                ApkDownloadResult.Ready(target, manifest)
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            target.delete()
            ApkDownloadResult.NetworkError
        }
    }
}