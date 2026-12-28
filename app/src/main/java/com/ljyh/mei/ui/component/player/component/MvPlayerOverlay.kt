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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.kyant.shapes.Capsule
import com.ljyh.mei.R
import com.ljyh.mei.source.mv.MV_USER_AGENT
import com.ljyh.mei.source.mv.MvInfo
import com.ljyh.mei.source.mv.MvUiState
import com.ljyh.mei.ui.theme.LocalThemeDiyConfig
import com.ljyh.mei.utils.TimeUtils.makeTimeString
import io.github.neoruaa.glasmio.icons.SfIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Pure white MV icon button (no background pill, no "MV" text).
 */
@Composable
fun MvPlayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_mv_play),
            contentDescription = stringResource(R.string.player_mv_button),
            tint = Color.White,
            modifier = Modifier.size(28.dp),
        )
    }
}

/**
 * Direct in-Activity fullscreen MV player overlay.
 *
 * Mounted outside portrait/tablet layout switches so rotating between portrait and landscape
 * never unmounts the player, never resets requestedOrientation, and never interrupts ExoPlayer.
 */
@OptIn(UnstableApi::class)
@Composable
fun MvFullscreenPlayerOverlay(
    mvState: MvUiState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMvFeed: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val diyAccent = LocalThemeDiyConfig.current.effectivePlayerAccent ?: Color.White

    // Default portrait; 1-tap toggle switches cleanly to landscape and restores on close.
    var preferLandscape by remember { mutableStateOf(false) }
    DisposableEffect(activity) {
        val previousOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose {
            activity?.requestedOrientation = previousOrientation
        }
    }
    LaunchedEffect(activity, preferLandscape) {
        activity?.requestedOrientation = if (preferLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    // Hide system bars in landscape fullscreen directly on the Activity window.
    DisposableEffect(activity, view, isLandscape, configuration) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isLandscape) {
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    BackHandler {
        if (preferLandscape) {
            preferLandscape = false
        } else {
            onDismiss()
        }
    }

    var selectedQualityIndex by remember(mvState) { mutableIntStateOf(0) }
    val mvInfo = (mvState as? MvUiState.Ready)?.mv
    val activeStream = mvInfo?.streams?.getOrNull(
        selectedQualityIndex.coerceIn(0, (mvInfo.streams.size - 1).coerceAtLeast(0)),
    )

    val exoPlayer = remember(context, mvInfo?.referer) {
        if (mvInfo == null) null
        else {
            val dataSourceFactory = OkHttpDataSource.Factory(com.ljyh.mei.source.mv.MvRepository.videoHttpClient)
                .setUserAgent(MV_USER_AGENT)
                .setDefaultRequestProperties(mapOf("Referer" to mvInfo.referer))
            val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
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
        val resumePos = player.currentPosition.coerceAtLeast(0L)
        player.setMediaItem(MediaItem.fromUri(stream.url))
        player.prepare()
        if (resumePos > 0L) player.seekTo(resumePos)
        player.playWhenReady = true
    }

    LaunchedEffect(controlsVisible, isVideoPlaying) {
        if (controlsVisible && isVideoPlaying) {
            delay(3500L)
            controlsVisible = false
        }
    }

    val safeInsets = WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.displayCutout)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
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
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CircularProgressIndicator(
                        color = diyAccent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        text = stringResource(R.string.player_mv_loading),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                MvCircleIconButton(
                    systemName = "xmark",
                    contentDescription = stringResource(R.string.player_mv_close),
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(safeInsets)
                        .padding(16.dp),
                )
            }

            is MvUiState.Unavailable -> {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    SfIcon("film", null, size = 38.dp, tint = Color.White.copy(alpha = 0.55f))
                    Text(
                        text = stringResource(R.string.player_mv_unavailable),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MvOverlayPillButton(text = stringResource(R.string.player_mv_retry), onClick = onRetry)
                        if (onOpenMvFeed != null) {
                            MvOverlayPillButton(text = stringResource(R.string.mv_feed_short_label), onClick = onOpenMvFeed)
                        }
                        MvOverlayPillButton(text = stringResource(R.string.player_mv_close), onClick = onDismiss)
                    }
                }
            }

            is MvUiState.Error -> {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    SfIcon("video", null, size = 38.dp, tint = Color.White.copy(alpha = 0.55f))
                    Text(
                        text = stringResource(R.string.player_mv_load_failed),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MvOverlayPillButton(text = stringResource(R.string.player_mv_retry), onClick = onRetry)
                        MvOverlayPillButton(text = stringResource(R.string.player_mv_close), onClick = onDismiss)
                    }
                }
            }

            is MvUiState.Ready -> {
                if (exoPlayer != null) {
                    MvFullscreenVideoContent(
                        exoPlayer = exoPlayer,
                        mvInfo = mvState.mv,
                        selectedQualityIndex = selectedQualityIndex,
                        onCycleQuality = {
                            if (mvState.mv.streams.size > 1) {
                                selectedQualityIndex = (selectedQualityIndex + 1) % mvState.mv.streams.size
                            }
                        },
                        isVideoPlaying = isVideoPlaying,
                        isBuffering = isBuffering,
                        videoAspectRatio = videoAspectRatio,
                        controlsVisible = controlsVisible,
                        isLandscape = isLandscape,
                        safeInsets = safeInsets,
                        onTogglePlayPause = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                        onToggleOrientation = { preferLandscape = !preferLandscape },
                        onOpenMvFeed = onOpenMvFeed,
                        onClose = {
                            if (preferLandscape) preferLandscape = false else onDismiss()
                        },
                        accentColor = diyAccent,
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MvFullscreenVideoContent(
    exoPlayer: ExoPlayer,
    mvInfo: MvInfo,
    selectedQualityIndex: Int,
    onCycleQuality: () -> Unit,
    isVideoPlaying: Boolean,
    isBuffering: Boolean,
    videoAspectRatio: Float,
    controlsVisible: Boolean,
    isLandscape: Boolean,
    safeInsets: WindowInsets,
    onTogglePlayPause: () -> Unit,
    onToggleOrientation: () -> Unit,
    onOpenMvFeed: (() -> Unit)?,
    onClose: () -> Unit,
    accentColor: Color,
) {
    val activeStream = mvInfo.streams.getOrNull(
        selectedQualityIndex.coerceIn(0, (mvInfo.streams.size - 1).coerceAtLeast(0)),
    )

    androidx.compose.foundation.layout.BoxWithConstraints(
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

        AnimatedVisibility(
            visible = controlsVisible || isBuffering || !isVideoPlaying,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.65f),
                            0.28f to Color.Transparent,
                            0.72f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.80f),
                        ),
                    ),
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(safeInsets)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MvCircleIconButton(
                        systemName = "xmark",
                        contentDescription = stringResource(R.string.player_mv_close),
                        onClick = onClose,
                    )
                    Column(modifier = Modifier.weight(1f)) {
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
                    if (onOpenMvFeed != null && !isLandscape) {
                        Row(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(Color.White.copy(alpha = 0.18f))
                                .clickable(onClick = onOpenMvFeed)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SfIcon("play.rectangle.fill", null, size = 12.dp, tint = Color.White)
                            Text(
                                text = stringResource(R.string.mv_feed_short_label),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (activeStream != null) {
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(Color.White.copy(alpha = 0.2f))
                                .clickable(enabled = mvInfo.streams.size > 1, onClick = onCycleQuality)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = activeStream.label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                // Center Play / Pause or Buffering Indicator
                Box(modifier = Modifier.align(Alignment.Center)) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            color = accentColor,
                            strokeWidth = 2.8.dp,
                            modifier = Modifier.size(40.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .clickable(onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon(
                                systemName = if (isVideoPlaying) "pause.fill" else "play.fill",
                                contentDescription = null,
                                size = 26.dp,
                                tint = Color.White,
                            )
                        }
                    }
                }

                // Bottom Controls Bar (isolated progress bar so parent doesn't recompose on ticks)
                MvOverlayProgressBar(
                    exoPlayer = exoPlayer,
                    fallbackDurationMs = mvInfo.durationMs,
                    isVideoPlaying = isVideoPlaying,
                    isLandscape = isLandscape,
                    accentColor = accentColor,
                    onToggleOrientation = onToggleOrientation,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(safeInsets)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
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
    isLandscape: Boolean,
    accentColor: Color,
    onToggleOrientation: () -> Unit,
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
                activeTrackColor = accentColor,
                inactiveTrackColor = Color.White.copy(alpha = 0.28f),
            ),
            modifier = Modifier.fillMaxWidth().height(28.dp),
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${makeTimeString(shownPosition)} / ${makeTimeString(totalDurationMs)}",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp,
            )
            Row(
                modifier = Modifier
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.2f))
                    .clickable(onClick = onToggleOrientation)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SfIcon(
                    systemName = "rectangle.landscape.rotate",
                    contentDescription = null,
                    size = 14.dp,
                    tint = Color.White,
                )
                Text(
                    text = stringResource(if (isLandscape) R.string.mv_feed_portrait else R.string.mv_feed_landscape),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun MvCircleIconButton(
    systemName: String,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(
            systemName = systemName,
            contentDescription = contentDescription,
            size = 15.dp,
            tint = Color.White,
            weight = FontWeight.SemiBold,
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
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
