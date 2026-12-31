package com.ljyh.mei.ui.component.player.component

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.ljyh.mei.R
import com.ljyh.mei.constants.PlayerHorizontalPadding
import com.ljyh.mei.constants.ProgressBarStyle
import com.ljyh.mei.constants.ProgressBarStyleKey
import com.ljyh.mei.playback.PlayerConnection
import com.ljyh.mei.ui.component.player.component.applemusic.AppleMusicDimensions
import com.ljyh.mei.ui.component.player.component.applemusic.AppleMusicProgressSlider
import com.ljyh.mei.ui.component.player.component.applemusic.playerAdditiveBlend
import com.ljyh.mei.utils.rememberEnumPreference
import io.github.neoruaa.glasmio.icons.SfIcon
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun PlayerControlsSection(
    position: () -> Long,
    duration: () -> Long,
    isPlaying: Boolean,
    playbackState: Int,
    playerConnection: PlayerConnection,
    lyricsVisible: Boolean,
    queueVisible: Boolean,
    onLyricClick: () -> Unit,
    onPlaylistClick: () -> Unit,
    onSleepTimerClick: () -> Unit,
    onAddToPlaylistClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onCommentClick: () -> Unit,
    onMoreClick: () -> Unit,
    isCompact: Boolean = false,
    controlSpacing: Dp? = null,
    onProgressTrackTopChanged: ((Float) -> Unit)? = null,
    onQualityMenuVisibilityChanged: (Boolean) -> Unit = {},
    viewportBounds: Rect? = null,
) {
    val isFM = playerConnection.isFMMode.collectAsStateWithLifecycle()
    val spacerHeight = (controlSpacing ?: if (isCompact) 8.dp else 24.dp).coerceAtMost(24.dp)

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        PlayerProgressSection(
            position,
            duration,
            isPlaying,
            playerConnection,
            onProgressTrackTopChanged,
            onQualityMenuVisibilityChanged,
            viewportBounds = viewportBounds,
        )

        Spacer(Modifier.height(spacerHeight))

        Box(
            modifier = Modifier.fillMaxWidth()
        ) {
            PlayerControls(
                playerConnection = playerConnection,
                canSkipPrevious = !isFM.value || playerConnection.player.hasPreviousMediaItem(),
                canSkipNext = playerConnection.player.hasNextMediaItem(),
                isPlaying = isPlaying,
                playbackState = playbackState,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (!isCompact) {
            Spacer(Modifier.height(22.dp))

            PlayerVolumeSlider(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppleMusicDimensions.progressInset),
            )

            Spacer(Modifier.height(10.dp))

            BitChordBottomActionRow(
                lyricsVisible = lyricsVisible,
                queueVisible = queueVisible,
                onLyricClick = onLyricClick,
                onPlaylistClick = onPlaylistClick,
                modifier = Modifier
                    .padding(horizontal = PlayerHorizontalPadding)
                    .playerAdditiveBlend(),
            )

            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            Spacer(Modifier.height(16.dp))
        } else {
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** BitChord 风格底部音量滑条，双向同步系统媒体音量。 */
@Composable
private fun PlayerVolumeSlider(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val maxVolume = remember(audioManager) {
        (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
    }

    fun readVolumeFraction(): Float {
        val current = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        return (current.toFloat() / maxVolume).coerceIn(0f, 1f)
    }

    var volumeFraction by remember { mutableFloatStateOf(readVolumeFraction()) }
    var dragging by remember { mutableStateOf(false) }

    DisposableEffect(context, audioManager) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (!dragging) {
                    volumeFraction = readVolumeFraction()
                }
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    fun applyVolume(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        volumeFraction = clamped
        val target = (clamped * maxVolume).roundToInt().coerceIn(0, maxVolume)
        runCatching {
            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    val trackHeight by animateFloatAsState(
        targetValue = if (dragging) 8f else 5f,
        animationSpec = tween(150),
        label = "player-volume-height",
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SfIcon(
            systemName = "speaker.fill",
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.56f),
            size = 13.dp,
            weight = FontWeight.Medium,
        )
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(26.dp)
                .pointerInput(maxVolume) {
                    detectTapGestures { offset ->
                        if (size.width <= 0) return@detectTapGestures
                        applyVolume(offset.x / size.width)
                    }
                }
                .pointerInput(maxVolume) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (size.width <= 0) return@detectHorizontalDragGestures
                            dragging = true
                            applyVolume(offset.x / size.width)
                        },
                        onHorizontalDrag = { change, _ ->
                            if (!dragging || size.width <= 0) return@detectHorizontalDragGestures
                            change.consume()
                            applyVolume(change.position.x / size.width)
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val h = trackHeight.dp.toPx()
                val top = (size.height - h) / 2f
                val corner = CornerRadius(h / 2f, h / 2f)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.24f),
                    topLeft = Offset(0f, top),
                    size = Size(size.width, h),
                    cornerRadius = corner,
                )
                val fillW = (size.width * volumeFraction).coerceIn(0f, size.width)
                if (fillW > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.86f),
                        topLeft = Offset(0f, top),
                        size = Size(fillW, h),
                        cornerRadius = corner,
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        SfIcon(
            systemName = "speaker.wave.2.fill",
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.56f),
            size = 15.dp,
            weight = FontWeight.Medium,
        )
    }
}

/** BitChord 风格底部三键栏：歌词 | 音频输出切换 | 播放队列。 */
@Composable
private fun BitChordBottomActionRow(
    lyricsVisible: Boolean,
    queueVisible: Boolean,
    onLyricClick: () -> Unit,
    onPlaylistClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val pressedAlpha = 0.6f

    Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .alpha(0.68f),
    ) {
        PlayerPageActionButton(
            systemName = if (lyricsVisible) "quote.bubble.fill" else "quote.bubble",
            contentDescription = stringResource(R.string.player_action_lyrics),
            isSelected = lyricsVisible,
            pressedAlpha = pressedAlpha,
            onClick = onLyricClick,
        )

        ShadowedIconButton(
            pressedAlpha = pressedAlpha,
            onClick = { openSystemAudioOutputSwitcher(context) },
        ) {
            AirPlayAudioIcon(
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }

        PlayerPageActionButton(
            systemName = "list.bullet",
            contentDescription = stringResource(R.string.player_action_queue),
            isSelected = queueVisible,
            iconSize = 22.dp,
            iconWeight = FontWeight.SemiBold,
            pressedAlpha = pressedAlpha,
            onClick = onPlaylistClick,
        )
    }
}

/** BitChord / Apple Music 同款 AirPlay 音频输出图标（三层同心圆弧 + 底部实心三角）。 */
@Composable
private fun AirPlayAudioIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h * 0.46f
        val strokeWidth = w * 0.082f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

        // Three concentric arcs open at the bottom for the triangle
        val radii = floatArrayOf(w * 0.42f, w * 0.28f, w * 0.14f)
        for (r in radii) {
            drawArc(
                color = tint,
                startAngle = 132f,
                sweepAngle = 276f,
                useCenter = false,
                topLeft = Offset(cx - r, cy - r),
                size = Size(r * 2f, r * 2f),
                style = stroke,
            )
        }

        // Solid upward triangle at the bottom center
        val triPath = Path().apply {
            moveTo(cx, h * 0.57f)
            lineTo(cx - w * 0.23f, h * 0.89f)
            lineTo(cx + w * 0.23f, h * 0.89f)
            close()
        }
        drawPath(path = triPath, color = tint)
    }
}

private fun openSystemAudioOutputSwitcher(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val panelIntent = Intent(Settings.Panel.ACTION_VOLUME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(panelIntent) }.isSuccess) return
    }
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
    runCatching {
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_SAME,
            AudioManager.FLAG_SHOW_UI,
        )
    }
}

private val ProgressAdditiveOutsets: Density.(Size) -> LayerOutsets = { size ->
    // Keep the portrait blend while allowing the pressed rail and labels to grow.
    val horizontalOutset = (size.width * 0.05f).toDp()
    LayerOutsets(
        left = horizontalOutset, right = horizontalOutset,
        top = 8.dp, bottom = 8.dp,
    )
}

private val LinearNotesAdditiveOutsets: Density.(Size) -> LayerOutsets = { size ->
    val horizontalOutset = (size.width * 0.05f).toDp()
    LayerOutsets(
        left = horizontalOutset, right = horizontalOutset,
        top = 20.dp, bottom = 8.dp,
    )
}

@OptIn(UnstableApi::class)
@Composable
internal fun PlayerProgressSection(
    position: () -> Long,
    duration: () -> Long,
    isPlaying: Boolean,
    playerConnection: PlayerConnection,
    onProgressTrackTopChanged: ((Float) -> Unit)? = null,
    onQualityMenuVisibilityChanged: (Boolean) -> Unit = {},
    horizontalPadding: Dp? = null,
    viewportBounds: Rect? = null,
) {
    // Read the ticking position here so only progress recomposes, leaving the
    // title, sheet and glass playback controls outside this update boundary.
    val progressBarStyle = rememberEnumPreference(
        key = ProgressBarStyleKey,
        defaultValue = ProgressBarStyle.LINEAR,
    ).value
    val currentPosition = position()
    val currentDuration = duration()
    val progressPadding = horizontalPadding ?: AppleMusicDimensions.progressInset
    val outsets = if (progressBarStyle == ProgressBarStyle.LINEAR) LinearNotesAdditiveOutsets else ProgressAdditiveOutsets
    val modifier = Modifier
        .fillMaxWidth()
        .playerAdditiveLayer(layerOutsets = outsets)
        .padding(horizontal = progressPadding)
    val seek: (Long) -> Unit = { playerConnection.player.seekTo(it) }
    AppleMusicProgressSlider(
        position = currentPosition,
        duration = currentDuration,
        onPositionChange = seek,
        modifier = modifier,
        onTrackTopChanged = onProgressTrackTopChanged,
        onQualityMenuVisibilityChanged = onQualityMenuVisibilityChanged,
        viewportBounds = viewportBounds,
        isPlaying = isPlaying,
        progressBarStyle = progressBarStyle,
    )
}
