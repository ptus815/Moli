package com.ljyh.mei.ui.component.player.component

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.TextureView
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.shapes.Capsule
import com.ljyh.mei.R
import com.ljyh.mei.source.mv.MV_USER_AGENT
import com.ljyh.mei.source.mv.MvInfo
import com.ljyh.mei.source.mv.MvRepository
import com.ljyh.mei.source.mv.MvUiState
import com.ljyh.mei.utils.TimeUtils.makeTimeString
import io.github.neoruaa.glasmio.icons.SfIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/**
 * Unified MV player overlay that opens inline as a sleek 16:9 widescreen rectangle over the
 * cover area and switches seamlessly to landscape fullscreen without recreating ExoPlayer or TextureView.
 */
@OptIn(UnstableApi::class)
@Composable
fun MvPlayerOverlay(
    mvState: MvUiState,
    inlineAnchorBounds: Rect?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Default inline rectangular portrait mode; toggle switches to landscape fullscreen and back.
    var isFullscreen by remember { mutableStateOf(false) }

    val isCompactDevice = configuration.smallestScreenWidthDp < 600
    val previousOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = previousOrientation
        }
    }
    LaunchedEffect(activity, isFullscreen, isCompactDevice) {
        activity?.requestedOrientation = when {
            isFullscreen -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            isCompactDevice -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> previousOrientation
        }
    }

    // Hide system bars only in fullscreen mode.
    DisposableEffect(activity, view, isFullscreen, isLandscape) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isFullscreen) {
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    BackHandler {
        if (isFullscreen) {
            isFullscreen = false
        } else {
            onDismiss()
        }
    }

    // Always play the highest available resolution stream (MvRepository sorts descending).
    val mvInfo = (mvState as? MvUiState.Ready)?.mv
    val activeStream = mvInfo?.preferredStream

    val exoPlayer = remember(context, mvInfo?.referer) {
        if (mvInfo == null) null
        else {
            val dataSourceFactory = OkHttpDataSource.Factory(MvRepository.videoHttpClient)
                .setUserAgent(MV_USER_AGENT)
                .setDefaultRequestProperties(mapOf("Referer" to mvInfo.referer))
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(4_000, 12_000, 1_000, 2_000)
                .setTargetBufferBytes(8 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(0, false)
                .build()
            ExoPlayer.Builder(context)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true,
                )
                .build()
        }
    }

    var isVideoPlaying by remember(exoPlayer) { mutableStateOf(false) }
    var isBuffering by remember(exoPlayer) { mutableStateOf(true) }
    var videoAspectRatio by remember(exoPlayer) { mutableFloatStateOf(16f / 9f) }
    var controlsVisible by remember { mutableStateOf(true) }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isVideoPlaying = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val ratio = (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                    if (ratio.isFinite() && ratio > 0f) {
                        videoAspectRatio = ratio.coerceIn(0.4f, 3.0f)
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, activeStream?.url) {
        val player = exoPlayer ?: return@LaunchedEffect
        val stream = activeStream ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(stream.url))
        player.prepare()
        player.playWhenReady = true
    }

    LaunchedEffect(controlsVisible, isVideoPlaying) {
        if (controlsVisible && isVideoPlaying) {
            delay(3500L)
            controlsVisible = false
        }
    }

    val safeInsets = WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.displayCutout)
    val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val inlineShape = remember { ContinuousRoundedRectangle(14.dp) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        val playerContainerModifier = if (isFullscreen) {
            Modifier
                .fillMaxSize()
                .background(Color.Black)
        } else {
            val horizontalMarginPx = with(density) { 12.dp.toPx() }
            val fallbackWidth = (containerWidthPx - horizontalMarginPx * 2f).coerceAtLeast(1f)
            val isCompactWidth = containerWidthPx < with(density) { 600.dp.toPx() }
            val rectWidthPx = (inlineAnchorBounds?.width?.takeIf { it > 1f }
                ?.let { if (isCompactWidth) maxOf(it, fallbackWidth) else it }
                ?: fallbackWidth).coerceAtMost(containerWidthPx)
            val rectHeightPx = (rectWidthPx * 9f / 16f).coerceAtMost(containerHeightPx * 0.55f)
            val centerX = inlineAnchorBounds?.center?.x ?: (containerWidthPx / 2f)
            val centerY = inlineAnchorBounds?.center?.y ?: (containerHeightPx * 0.34f)
            val minTopPx = statusBarTopPx + with(density) { 36.dp.toPx() }
            val leftPx = (centerX - rectWidthPx / 2f).coerceIn(0f, (containerWidthPx - rectWidthPx).coerceAtLeast(0f))
            val topPx = (centerY - rectHeightPx / 2f).coerceIn(minTopPx, (containerHeightPx - rectHeightPx).coerceAtLeast(minTopPx))

            Modifier
                .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
                .size(
                    width = with(density) { rectWidthPx.toDp() },
                    height = with(density) { rectHeightPx.toDp() },
                )
                .shadow(14.dp, inlineShape)
                .clip(inlineShape)
                .background(Color.Black)
        }

        Box(
            modifier = playerContainerModifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { controlsVisible = !controlsVisible },
            ),
            contentAlignment = Alignment.Center,
        ) {
            when (mvState) {
                is MvUiState.Idle, is MvUiState.Loading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(30.dp),
                        )
                        Text(
                            text = stringResource(R.string.player_mv_loading),
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                is MvUiState.Unavailable -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SfIcon("film", null, size = 32.dp, tint = Color.White.copy(alpha = 0.55f))
                        Text(
                            text = stringResource(R.string.player_mv_unavailable),
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MvOverlayPillButton(text = stringResource(R.string.player_mv_retry), onClick = onRetry)
                            MvOverlayPillButton(text = stringResource(R.string.player_mv_close), onClick = onDismiss)
                        }
                    }
                }

                is MvUiState.Error -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SfIcon("video", null, size = 32.dp, tint = Color.White.copy(alpha = 0.55f))
                        Text(
                            text = stringResource(R.string.player_mv_load_failed),
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MvOverlayPillButton(text = stringResource(R.string.player_mv_retry), onClick = onRetry)
                            MvOverlayPillButton(text = stringResource(R.string.player_mv_close), onClick = onDismiss)
                        }
                    }
                }

                is MvUiState.Ready -> {
                    if (exoPlayer != null) {
                        MvVideoSurfaceAndControls(
                            exoPlayer = exoPlayer,
                            mvInfo = mvState.mv,
                            isVideoPlaying = isVideoPlaying,
                            isBuffering = isBuffering,
                            videoAspectRatio = videoAspectRatio,
                            controlsVisible = controlsVisible,
                            isFullscreen = isFullscreen,
                            safeInsets = safeInsets,
                            onTogglePlayPause = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            },
                            onEnterFullscreen = { isFullscreen = true },
                            onExitToPortrait = { isFullscreen = false },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MvVideoSurfaceAndControls(
    exoPlayer: ExoPlayer,
    mvInfo: MvInfo,
    isVideoPlaying: Boolean,
    isBuffering: Boolean,
    videoAspectRatio: Float,
    controlsVisible: Boolean,
    isFullscreen: Boolean,
    safeInsets: WindowInsets,
    onTogglePlayPause: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onExitToPortrait: () -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else 16f / 9f
        val safeRatio = videoAspectRatio.coerceIn(0.4f, 3.0f)
        val videoModifier = if (containerRatio > safeRatio) {
            Modifier.fillMaxHeight().aspectRatio(safeRatio)
        } else {
            Modifier.fillMaxWidth().aspectRatio(safeRatio)
        }
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    exoPlayer.setVideoTextureView(this)
                }
            },
            update = { view ->
                exoPlayer.setVideoTextureView(view)
            },
            onRelease = { view ->
                exoPlayer.clearVideoTextureView(view)
            },
            modifier = videoModifier,
        )

        val scrimBrush = remember(isFullscreen) {
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = if (isFullscreen) 0.55f else 0.35f),
                0.28f to Color.Transparent,
                0.68f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.78f),
            )
        }

        AnimatedVisibility(
            visible = controlsVisible || isBuffering || !isVideoPlaying,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimBrush),
            ) {
                // Clean title in fullscreen only (zero top icons: no close X, no MV feed pill, no quality badge).
                if (isFullscreen) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .windowInsetsPadding(safeInsets)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = mvInfo.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (mvInfo.artistName.isNotBlank()) {
                            Text(
                                text = mvInfo.artistName,
                                color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Center Play / Pause or Buffering Indicator
                Box(modifier = Modifier.align(Alignment.Center)) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.6.dp,
                            modifier = Modifier.size(if (isFullscreen) 40.dp else 32.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(if (isFullscreen) 58.dp else 46.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .clickable(onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon(
                                systemName = if (isVideoPlaying) "pause.fill" else "play.fill",
                                contentDescription = null,
                                size = if (isFullscreen) 24.dp else 20.dp,
                                tint = Color.White,
                            )
                        }
                    }
                }

                // Isolated bottom scrubber + Fullscreen / Portrait mode toggle
                MvOverlayProgressBar(
                    exoPlayer = exoPlayer,
                    fallbackDurationMs = mvInfo.durationMs,
                    isVideoPlaying = isVideoPlaying,
                    isFullscreen = isFullscreen,
                    onEnterFullscreen = onEnterFullscreen,
                    onExitToPortrait = onExitToPortrait,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(if (isFullscreen) Modifier.windowInsetsPadding(safeInsets) else Modifier)
                        .padding(
                            horizontal = if (isFullscreen) 18.dp else 10.dp,
                            vertical = if (isFullscreen) 12.dp else 6.dp,
                        ),
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MvOverlayProgressBar(
    exoPlayer: ExoPlayer,
    fallbackDurationMs: Long,
    isVideoPlaying: Boolean,
    isFullscreen: Boolean,
    onEnterFullscreen: () -> Unit,
    onExitToPortrait: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var currentPositionMs by remember(exoPlayer) { mutableLongStateOf(0L) }
    var totalDurationMs by remember(fallbackDurationMs) { mutableLongStateOf(fallbackDurationMs) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(exoPlayer, isVideoPlaying, isScrubbing) {
        while (isActive) {
            if (!isScrubbing) {
                currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (exoPlayer.duration > 0L) totalDurationMs = exoPlayer.duration
            }
            delay(if (isVideoPlaying) 250L else 600L)
        }
    }

    val shownPosition = if (isScrubbing) scrubPositionMs else currentPositionMs
    val maxDuration = totalDurationMs.coerceAtLeast(1L)

    Column(modifier = modifier) {
        @Suppress("DEPRECATION")
        Slider(
            value = shownPosition.coerceIn(0L, maxDuration).toFloat(),
            onValueChange = {
                isScrubbing = true
                scrubPositionMs = it.toLong()
            },
            onValueChangeFinished = {
                exoPlayer.seekTo(scrubPositionMs)
                currentPositionMs = scrubPositionMs
                isScrubbing = false
            },
            valueRange = 0f..maxDuration.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.28f),
            ),
            modifier = Modifier.fillMaxWidth().height(if (isFullscreen) 26.dp else 22.dp),
        )
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${makeTimeString(shownPosition)} / ${makeTimeString(totalDurationMs)}",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 11.sp,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isFullscreen) {
                    MvModeChip(
                        systemName = "arrow.up.left.and.arrow.down.right",
                        label = stringResource(R.string.player_mv_fullscreen),
                        onClick = onEnterFullscreen,
                    )
                } else {
                    MvModeChip(
                        systemName = "rectangle.portrait",
                        label = stringResource(R.string.mv_feed_portrait),
                        onClick = onExitToPortrait,
                    )
                }
            }
        }
    }
}

@Composable
private fun MvModeChip(
    systemName: String,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(Capsule())
            .background(Color.White.copy(alpha = 0.2f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        SfIcon(
            systemName = systemName,
            contentDescription = null,
            size = 12.dp,
            tint = Color.White,
        )
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun MvOverlayPillButton(
    text: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(Capsule())
            .background(Color.White.copy(alpha = 0.18f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
