package com.ljyh.mei.utils.log

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件日志。调用方只负责入队，格式化、写盘和轮转都由单个后台协程串行完成，
 * 不会占用主线程，也不需要给时间格式加锁。
 */
class FileLoggingTree(context: Context) : Timber.Tree() {

    private val logDir = File(context.applicationContext.filesDir, "app_logs")
    private val entries = Channel<String>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val timestampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    init {
        scope.launch {
            for (entry in entries) writeEntry(entry)
        }
    }

    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        if (priority == Log.VERBOSE) return
        val level = when (priority) {
            Log.DEBUG -> "D"
            Log.INFO -> "I"
            Log.WARN -> "W"
            Log.ERROR -> "E"
            else -> "V"
        }
        val entry = buildString {
            append(level).append('/').append(tag).append(": ").append(message).append('\n')
            if (t != null) append(Log.getStackTraceString(t))
        }
        entries.trySend(entry)
    }

    private fun writeEntry(entry: String) {
        try {
            if (!logDir.exists()) logDir.mkdirs()
            val now = Date()
            val file = File(logDir, "log-${dayFormat.format(now)}.txt")
            FileWriter(file, true).use { writer ->
                writer.append(timestampFormat.format(now)).append(' ').append(entry)
            }
            rotateIfNeeded(file)
        } catch (e: Exception) {
            Log.e("FileLoggingTree", "Error writing log to file", e)
        }
    }

    private fun rotateIfNeeded(current: File) {
        if (current.length() > MAX_FILE_BYTES) {
            current.renameTo(File(logDir, "${current.nameWithoutExtension}-${System.currentTimeMillis()}.txt"))
        }
        logDir.listFiles { file -> file.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(MAX_FILES)
            ?.forEach { it.delete() }
    }

    private companion object {
        const val MAX_FILE_BYTES = 1L * 1024 * 1024
        const val MAX_FILES = 5
    }
}
