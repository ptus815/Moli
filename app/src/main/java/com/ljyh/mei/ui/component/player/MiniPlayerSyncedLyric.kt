package com.ljyh.mei.ui.component.player

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.ljyh.mei.data.model.MediaMetadata
import com.ljyh.mei.ui.component.sheet.LocalPlayerSheet
import com.ljyh.mei.ui.component.utils.LifecycleStartedEffect
import com.ljyh.mei.ui.local.LocalPlayerConnection
import com.ljyh.mei.ui.model.LyricData
import com.ljyh.mei.ui.model.LyricSource
import com.ljyh.mei.utils.lyric.lyricStorageKey
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeLine
import com.mocharealm.accompanist.lyrics.core.model.synced.SyncedLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Immutable
internal data class MiniLyricCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

internal fun extractMiniLyricCues(data: LyricData?, durationMs: Long): List<MiniLyricCue> {
    val lines = data?.takeUnless {
        it.isPureMusic || it.source == LyricSource.Empty || it.source == LyricSource.Loading
    }?.lyricLine?.lines.orEmpty().sortedBy { it.start }
    if (lines.isEmpty()) return emptyList()
    return buildList(lines.size) {
        for (index in lines.indices) {
            val line = lines[index]
            if (line.start < 0 && line.end <= 0) continue
            val karaoke = line as? KaraokeLine
            val plain = line as? SyncedLine
            val raw = karaoke?.syllables?.joinToString("") { it.content } ?: plain?.content ?: continue
            val text = raw.replace('\r', ' ').replace('\n', ' ').trim()
            if (text.isEmpty()) continue
            val begin = line.start.toLong().coerceAtLeast(0L)
            val end = line.end.toLong().takeIf { it > begin }
                ?: lines.getOrNull(index + 1)?.start?.toLong()?.takeIf { it > begin }
                ?: durationMs.takeIf { it > begin }
                ?: (begin + 3_000L)
            add(MiniLyricCue(begin, end, text))
        }
    }
}

/** Binary-searches active cue and returns Pair(activeText, nextBoundaryMs or -1L). */
internal fun findActiveMiniLyric(cues: List<MiniLyricCue>, positionMs: Long): Pair<String?, Long> {
    if (cues.isEmpty()) return null to -1L
    var low = 0
    var high = cues.lastIndex
    var candidate = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (cues[mid].startMs <= positionMs) {
            candidate = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    if (candidate >= 0) {
        val cue = cues[candidate]
        if (positionMs < cue.endMs) {
            val nextStart = cues.getOrNull(candidate + 1)?.startMs
            val nextBoundary = if (nextStart != null && nextStart > positionMs) minOf(cue.endMs, nextStart) else cue.endMs
            return cue.text to nextBoundary
        }
        val next = cues.getOrNull(candidate + 1)
        return null to (next?.startMs ?: -1L)
    }
    return null to cues[0].startMs
}

/**
 * Single-pass custom layout that measures MiniPlayerTitles tightly to its actual text width
 * so the synced lyric fills the entire middle region cleanly (no vertical bar, larger readable text).
 */
@OptIn(UnstableApi::class)
@Composable
internal fun MiniTitleAndLyricSlot(
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    titlesContent: @Composable () -> Unit,
) {
    val playerConnection = LocalPlayerConnection.current
    val sheet = LocalPlayerSheet.current
    val lyricManager = playerConnection?.service?.lyricManager
    val lyricData = lyricManager?.lyricData?.collectAsStateWithLifecycle()?.value
    val expectedKey = mediaMetadata?.lyricStorageKey()
    val cues = remember(expectedKey, lyricManager?.songId, lyricData, mediaMetadata?.duration) {
        if (mediaMetadata == null || lyricManager == null || expectedKey != lyricManager.songId) {
            emptyList()
        } else {
            extractMiniLyricCues(lyricData, mediaMetadata.duration)
        }
    }

    val isTransitioning by remember(sheet) {
        derivedStateOf { sheet?.isTransitioning == true }
    }
    val sheetCollapsed by remember(sheet) {
        derivedStateOf { sheet == null || sheet.state.isCollapsed }
    }
    val player = playerConnection?.player
    var resyncToken by remember(player) { mutableIntStateOf(0) }
    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_POSITION_DISCONTINUITY,
                        Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                    )
                ) {
                    resyncToken++
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    var activeLine by remember(expectedKey) { mutableStateOf<String?>(null) }
    val shouldTrack = isPlaying && mediaMetadata != null && cues.isNotEmpty() && sheetCollapsed && !isTransitioning

    LifecycleStartedEffect(player, cues, shouldTrack, isTransitioning, resyncToken) {
        if (!shouldTrack) {
            if (!isTransitioning) activeLine = null
            return@LifecycleStartedEffect
        }
        val activePlayer = player ?: return@LifecycleStartedEffect
        while (isActive) {
            val pos = activePlayer.currentPosition.coerceAtLeast(0L)
            val (line, nextBoundary) = findActiveMiniLyric(cues, pos)
            activeLine = line
            if (nextBoundary < 0L) break
            val speed = activePlayer.playbackParameters.speed.coerceAtLeast(0.25f)
            val waitMs = ((nextBoundary - pos) / speed).toLong().coerceIn(25L, 1_500L)
            delay(waitMs)
        }
    }

    // Measure actual title/artist natural text width once per track so short titles ("小半/陈粒")
    // do not reserve 44% empty space and the lyric fills the entire middle region seamlessly.
    val baseStyle = LocalTextStyle.current
    val titleStyle = remember(baseStyle) {
        baseStyle.copy(fontSize = 13.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)
    }
    val artistStyle = remember(baseStyle) {
        baseStyle.copy(fontSize = 11.sp)
    }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val titleText = mediaMetadata?.title.orEmpty()
    val artistText = remember(mediaMetadata) { mediaMetadata?.artists?.joinToString { it.name }.orEmpty() }
    val naturalTitleWidthPx = remember(titleText, artistText, titleStyle, artistStyle, density) {
        if (titleText.isEmpty() && artistText.isEmpty()) 0
        else {
            val tWidth = if (titleText.isNotEmpty()) {
                textMeasurer.measure(titleText, style = titleStyle, maxLines = 1, softWrap = false).size.width
            } else 0
            val aWidth = if (artistText.isNotEmpty()) {
                textMeasurer.measure(artistText, style = artistStyle, maxLines = 1, softWrap = false).size.width
            } else 0
            maxOf(tWidth, aWidth) + with(density) { 8.dp.roundToPx() }
        }
    }

    val displayedLine = activeLine
    val lyricColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
    val lyricStyle = remember(baseStyle) {
        baseStyle.copy(
            fontSize = 13.5.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Medium,
        )
    }

    Layout(
        modifier = modifier,
        content = {
            Box { titlesContent() }
            if (displayedLine != null) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = displayedLine,
                        transitionSpec = {
                            (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 3 })
                                .togetherWith(fadeOut(tween(130)) + slideOutVertically(tween(130)) { -it / 3 })
                                .using(SizeTransform(clip = false))
                        },
                        label = "MiniPlayerLyric",
                        modifier = Modifier.fillMaxWidth(),
                    ) { line ->
                        Text(
                            text = line,
                            style = lyricStyle,
                            color = lyricColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val maxWidth = constraints.maxWidth
        val minWidthForLyric = 160.dp.roundToPx()
        val gapPx = 8.dp.roundToPx()
        val minLyricWidth = 72.dp.roundToPx()

        if (measurables.size < 2 || maxWidth < minWidthForLyric) {
            val titlesPlaceable = measurables[0].measure(constraints.copy(minWidth = 0))
            val height = titlesPlaceable.height.coerceIn(constraints.minHeight, constraints.maxHeight)
            return@Layout layout(maxWidth, height) {
                titlesPlaceable.placeRelative(0, (height - titlesPlaceable.height) / 2)
            }
        }

        val maxTitlesCap = (maxWidth - gapPx - minLyricWidth)
            .coerceAtMost((maxWidth * 0.36f).toInt().coerceAtLeast(64.dp.roundToPx()))
            .coerceAtLeast(0)
        val desiredTitlesWidth = naturalTitleWidthPx
            .coerceIn(40.dp.roundToPx().coerceAtMost(maxTitlesCap), maxTitlesCap)
        val titlesPlaceable = measurables[0].measure(
            Constraints(
                minWidth = 0,
                maxWidth = desiredTitlesWidth,
                minHeight = 0,
                maxHeight = constraints.maxHeight,
            ),
        )
        val remainingWidth = (maxWidth - titlesPlaceable.width - gapPx).coerceAtLeast(minLyricWidth)
        val lyricPlaceable = measurables[1].measure(
            Constraints(
                minWidth = remainingWidth,
                maxWidth = remainingWidth,
                minHeight = 0,
                maxHeight = constraints.maxHeight,
            ),
        )
        val height = maxOf(titlesPlaceable.height, lyricPlaceable.height)
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(maxWidth, height) {
            titlesPlaceable.placeRelative(0, (height - titlesPlaceable.height) / 2)
            lyricPlaceable.placeRelative(titlesPlaceable.width + gapPx, (height - lyricPlaceable.height) / 2)
        }
    }
}
