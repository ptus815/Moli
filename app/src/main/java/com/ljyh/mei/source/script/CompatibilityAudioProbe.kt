package com.ljyh.mei.source.script

import androidx.media3.common.Format
import kotlin.math.abs

internal const val LX_AUDIO_USER_AGENT = "Mozilla/5.0"

internal data class CompatibilityAudioInfo(val durationMs: Long, val format: Format, val length: Long?, val contentId: String) {
    val quality: String get() = when (format.sampleMimeType) {
        "audio/flac", "audio/alac" -> if (format.sampleRate > 48_000) "hires" else "lossless"
        else -> if (format.bitrate >= 256_000) "exhigh" else "standard"
    }

    fun matches(expectedMs: Long): Boolean =
        expectedMs > 0 && abs(durationMs - expectedMs) <= minOf(3_000, maxOf(150, expectedMs / 50))

    fun matchesRelaxed(expectedMs: Long): Boolean =
        expectedMs > 0 && abs(durationMs - expectedMs) <= maxOf(8_000L, expectedMs / 12)
}
