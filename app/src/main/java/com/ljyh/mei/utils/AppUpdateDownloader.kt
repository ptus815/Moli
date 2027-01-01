package com.ljyh.mei.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.ljyh.mei.R
import com.ljyh.mei.constants.UserAgent
import com.ljyh.mei.source.update.marketProxyPrefixes
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(
        val progress: Float?,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateDownloadState

    data class ReadyToInstall(val file: File) : UpdateDownloadState
    data class Failed(val message: String) : UpdateDownloadState
}

/** Built-in streaming APK downloader with GitHub mirror fallback and FileProvider installer. */
object AppUpdateDownloader {
    private const val MIN_APK_BYTES = 512L * 1024L
    private const val PROGRESS_INTERVAL_MS = 150L
    private const val BUFFER_SIZE = 16 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val mutableState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val state: StateFlow<UpdateDownloadState> = mutableState.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    fun startDownload(context: Context, rawUrl: String, versionLabel: String) {
        val appContext = context.applicationContext
        activeJob?.cancel()
        mutableState.value = UpdateDownloadState.Downloading(progress = null, downloadedBytes = 0L, totalBytes = -1L)

        activeJob = scope.launch {
            val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { it.delete() }

            val safeName = versionLabel.replace(Regex("[^0-9A-Za-z._-]"), "_").ifEmpty { "latest" }
            val targetFile = File(updatesDir, "Moli-$safeName.apk")
            val partFile = File(updatesDir, "Moli-$safeName.apk.part")

            var lastError = "Network error"
            for (candidateUrl in candidateUrls(rawUrl)) {
                ensureActive()
                partFile.delete()
                try {
                    downloadToFile(candidateUrl, partFile)
                    if (!isValidApkFile(partFile)) {
                        throw IOException("Invalid APK payload")
                    }
                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    mutableState.value = UpdateDownloadState.ReadyToInstall(targetFile)
                    return@launch
                } catch (cancelled: CancellationException) {
                    partFile.delete()
                    mutableState.value = UpdateDownloadState.Idle
                    throw cancelled
                } catch (error: Exception) {
                    partFile.delete()
                    lastError = error.message?.take(120) ?: error.javaClass.simpleName
                }
            }
            mutableState.value = UpdateDownloadState.Failed(lastError)
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        mutableState.value = UpdateDownloadState.Idle
    }

    fun reset() {
        if (mutableState.value !is UpdateDownloadState.Downloading) {
            mutableState.value = UpdateDownloadState.Idle
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.isFile) return false
        if (!context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(context, R.string.about_update_allow_install, Toast.LENGTH_LONG).show()
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return runCatching { context.startActivity(installIntent) }.isSuccess
    }

    private suspend fun downloadToFile(url: String, output: File) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UserAgent)
            .get()
            .build()
        val call = client.newCall(request)
        call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body
            val totalBytes = body.contentLength()
            val buffer = ByteArray(BUFFER_SIZE)
            var downloaded = 0L
            var lastEmitMs = 0L

            body.byteStream().use { input ->
                output.outputStream().use { out ->
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastEmitMs >= PROGRESS_INTERVAL_MS || (totalBytes > 0 && downloaded >= totalBytes)) {
                            lastEmitMs = now
                            val progress = if (totalBytes > 0) (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else null
                            mutableState.value = UpdateDownloadState.Downloading(progress, downloaded, totalBytes)
                        }
                    }
                    out.flush()
                }
            }
        }
    }

    private fun candidateUrls(rawUrl: String): List<String> =
        if (rawUrl.startsWith("https://github.com/")) {
            listOf(rawUrl) + marketProxyPrefixes.map { it + rawUrl }
        } else {
            listOf(rawUrl)
        }

    private fun isValidApkFile(file: File): Boolean {
        if (!file.isFile || file.length() < MIN_APK_BYTES) return false
        val magic = ByteArray(2)
        val count = file.inputStream().use { it.read(magic) }
        return count == 2 && magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()
    }
}
