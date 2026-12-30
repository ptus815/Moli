package com.ljyh.mei.ui.screen.mv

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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import coil3.compose.AsyncImage
import com.kyant.shapes.Capsule
import com.ljyh.mei.R
import com.ljyh.mei.source.mv.MV_USER_AGENT
import com.ljyh.mei.source.mv.MvFeedItem
import com.ljyh.mei.source.mv.MvInfo
import com.ljyh.mei.source.mv.MvRepository
import com.ljyh.mei.source.mv.MvUiState
import com.ljyh.mei.source.mv.NETEASE_REFERER
import com.ljyh.mei.source.mv.formatMvPlayCount
import com.ljyh.mei.ui.local.LocalPlayerConnection
import com.ljyh.mei.utils.TimeUtils.makeTimeString
import io.github.neoruaa.glasmio.icons.SfIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Launches the fullscreen Spotify-style vertical streaming MV feed overlay from anywhere. */
val LocalOpenMvFeed = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * Spotify/Reels-style vertical swipeable MV stream overlay.
 *
 * Performance architecture:
 * - Single shared [ExoPlayer] instance across all pages (zero decoder churn during swipe).
 * - [TextureView] is attached only to `pagerState.settledPage`; adjacent pages show lightweight Coil artwork.
 * - Video progress polling is isolated inside [MvFeedProgressBar] so the pager never recomposes on ticks.
 * - Rendered directly inside MainActivity's window so portrait <-> landscape rotation works reliably everywhere.
 */
@OptIn(UnstableApi::class)
@Composable
fun MvFeedOverlay(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MvFeedViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val scope = rememberCoroutineScope()
    val playerConnection = LocalPlayerConnection.current

    val items by viewModel.items.collectAsStateWithLifecycle()
    val isLoadingInitial by viewModel.isLoadingInitial.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val resolvedStates by viewModel.resolvedStates.collectAsStateWithLifecycle()
    val likedMvIds by viewModel.likedMvIds.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.ensureLoaded()
    }

    // Pause background music while watching the MV feed and restore it on exit if it was playing.
    DisposableEffect(playerConnection) {
        val musicPlayer = playerConnection?.player
        val wasPlaying = musicPlayer?.playWhenReady == true
        if (wasPlaying) musicPlayer.pause()
        onDispose {
            if (wasPlaying) musicPlayer.play()
        }
    }

    // Default portrait; 1-tap toggle to landscape with clean restoration on exit.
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

    // Hide system bars cleanly in landscape fullscreen and restore on exit.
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
            onClose()
        }
    }

    // Single shared ExoPlayer instance for the entire MV stream with tight 8 MB buffer ceiling.
    val exoPlayer = remember(context) {
        val dataSourceFactory = OkHttpDataSource.Factory(MvRepository.videoHttpClient)
            .setUserAgent(MV_USER_AGENT)
            .setDefaultRequestProperties(mapOf("Referer" to NETEASE_REFERER))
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

    var isVideoPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var firstFrameRendered by remember { mutableStateOf(false) }
    var videoAspectRatio by remember { mutableFloatStateOf(16f / 9f) }
    var isMuted by remember { mutableStateOf(false) }
    var selectedQualityIndex by remember { mutableIntStateOf(0) }
    var chromeVisible by remember { mutableStateOf(true) }
    var userPaused by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { items.size },
    )
    val latestItemCount by rememberUpdatedState(items.size)
    val latestPreferLandscape by rememberUpdatedState(preferLandscape)

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isVideoPlaying = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) {
                    val nextPage = pagerState.currentPage + 1
                    if (nextPage < latestItemCount && !latestPreferLandscape) {
                        scope.launch { pagerState.animateScrollToPage(nextPage) }
                    } else {
                        exoPlayer.seekTo(0L)
                        exoPlayer.playWhenReady = true
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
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

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    // Reset to top when category changes or feed is refreshed.
    LaunchedEffect(items.firstOrNull()?.mvId) {
        if (items.isNotEmpty() && pagerState.currentPage >= items.size) {
            pagerState.scrollToPage(0)
        }
    }

    val settledPage = pagerState.settledPage
    val currentItem = items.getOrNull(settledPage)
    val currentResolved = currentItem?.let { resolvedStates[it.mvId] }
    val currentMvInfo = (currentResolved as? MvUiState.Ready)?.mv

    LaunchedEffect(settledPage, items.size) {
        if (items.isNotEmpty() && settledPage in items.indices) {
            selectedQualityIndex = 0
            userPaused = false
            firstFrameRendered = false
            videoAspectRatio = 16f / 9f
            viewModel.onPageSettled(settledPage)
        }
    }

    // Load the active page's resolved stream URL into the single ExoPlayer.
    val activeStream = currentMvInfo?.streams?.getOrNull(
        selectedQualityIndex.coerceIn(0, (currentMvInfo.streams.size - 1).coerceAtLeast(0)),
    )
    var loadedStreamKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(currentItem?.mvId, activeStream?.url) {
        val mvId = currentItem?.mvId
        val streamUrl = activeStream?.url
        if (mvId == null || streamUrl.isNullOrBlank()) {
            exoPlayer.pause()
            return@LaunchedEffect
        }
        val key = "$mvId:$streamUrl"
        if (loadedStreamKey == key) return@LaunchedEffect
        val preservePos = loadedStreamKey?.startsWith("$mvId:") == true
        val resumePos = if (preservePos) exoPlayer.currentPosition.coerceAtLeast(0L) else 0L
        loadedStreamKey = key
        firstFrameRendered = false
        isBuffering = true
        exoPlayer.setMediaItem(MediaItem.fromUri(streamUrl))
        exoPlayer.prepare()
        if (resumePos > 0L) exoPlayer.seekTo(resumePos)
        exoPlayer.playWhenReady = !userPaused
    }

    // Auto-hide overlays in landscape while playing.
    LaunchedEffect(isLandscape, chromeVisible, isVideoPlaying) {
        if (isLandscape && chromeVisible && isVideoPlaying) {
            delay(3200L)
            chromeVisible = false
        } else if (!isLandscape) {
            chromeVisible = true
        }
    }

    val safeInsets = WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.displayCutout)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when {
            isLoadingInitial && items.isEmpty() -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.6.dp,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = stringResource(R.string.mv_feed_loading),
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            errorMessage != null && items.isEmpty() -> {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    SfIcon("film", null, size = 40.dp, tint = Color.White.copy(alpha = 0.55f))
                    Text(
                        text = stringResource(R.string.mv_feed_empty),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    MvFeedPillButton(
                        text = stringResource(R.string.player_mv_retry),
                        onClick = viewModel::shuffleRefresh,
                    )
                }
            }

            else -> {
                VerticalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    userScrollEnabled = !isLandscape,
                    key = { index -> items[index].mvId },
                    modifier = Modifier.fillMaxSize(),
                ) { pageIndex ->
                    val item = items[pageIndex]
                    val isSettled = pageIndex == settledPage
                    val itemState = resolvedStates[item.mvId] ?: MvUiState.Loading
                    val mvInfo = (itemState as? MvUiState.Ready)?.mv
                    val isLiked = item.mvId in likedMvIds

                    MvFeedPageItem(
                        item = item,
                        mvState = itemState,
                        mvInfo = mvInfo,
                        isSettled = isSettled,
                        exoPlayer = exoPlayer,
                        isVideoPlaying = isSettled && isVideoPlaying,
                        isBuffering = isSettled && (isBuffering || itemState is MvUiState.Loading),
                        firstFrameRendered = isSettled && firstFrameRendered,
                        videoAspectRatio = if (isSettled) videoAspectRatio else 16f / 9f,
                        isLandscape = isLandscape,
                        chromeVisible = chromeVisible,
                        isLiked = isLiked,
                        isMuted = isMuted,
                        activeStreamLabel = if (isSettled) activeStream?.label else null,
                        canCycleQuality = isSettled && (mvInfo?.streams?.size ?: 0) > 1,
                        accentColor = Color.White,
                        safeInsets = safeInsets,
                        onTapSurface = {
                            if (isLandscape) {
                                chromeVisible = !chromeVisible
                            } else if (isSettled) {
                                if (exoPlayer.isPlaying) {
                                    userPaused = true
                                    exoPlayer.pause()
                                } else {
                                    userPaused = false
                                    exoPlayer.play()
                                }
                            }
                        },
                        onDoubleTap = { viewModel.toggleLike(item.mvId) },
                        onTogglePlayPause = {
                            if (exoPlayer.isPlaying) {
                                userPaused = true
                                exoPlayer.pause()
                            } else {
                                userPaused = false
                                exoPlayer.play()
                            }
                        },
                        onToggleLike = { viewModel.toggleLike(item.mvId) },
                        onCycleQuality = {
                            val count = mvInfo?.streams?.size ?: 0
                            if (count > 1) selectedQualityIndex = (selectedQualityIndex + 1) % count
                        },
                        onToggleMute = { isMuted = !isMuted },
                        onToggleOrientation = { preferLandscape = !preferLandscape },
                        onRetry = { viewModel.retryResolve(item) },
                        onSkipNext = {
                            val next = pageIndex + 1
                            if (next < items.size) {
                                scope.launch { pagerState.animateScrollToPage(next) }
                            }
                        },
                    )
                }
            }
        }

        // Landscape-only minimal title bar (no X button, no shuffle icon)
        AnimatedVisibility(
            visible = isLandscape && chromeVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.62f),
                            1f to Color.Transparent,
                        ),
                    )
                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = currentItem?.title.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MvFeedPageItem(
    item: MvFeedItem,
    mvState: MvUiState,
    mvInfo: MvInfo?,
    isSettled: Boolean,
    exoPlayer: ExoPlayer,
    isVideoPlaying: Boolean,
    isBuffering: Boolean,
    firstFrameRendered: Boolean,
    videoAspectRatio: Float,
    isLandscape: Boolean,
    chromeVisible: Boolean,
    isLiked: Boolean,
    isMuted: Boolean,
    activeStreamLabel: String?,
    canCycleQuality: Boolean,
    accentColor: Color,
    safeInsets: WindowInsets,
    onTapSurface: () -> Unit,
    onDoubleTap: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleLike: () -> Unit,
    onCycleQuality: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleOrientation: () -> Unit,
    onRetry: () -> Unit,
    onSkipNext: () -> Unit,
) {
    val coverAlpha by animateFloatAsState(
        targetValue = if (isSettled && firstFrameRendered) 0f else 1f,
        animationSpec = tween(durationMillis = 220),
        label = "MvFeedCoverFade",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isLandscape, isSettled) {
                detectTapGestures(
                    onTap = { onTapSurface() },
                    onDoubleTap = { onDoubleTap() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else 16f / 9f
        val safeRatio = videoAspectRatio.coerceIn(0.4f, 3.0f)

        // Exact aspect-ratio fitting in both portrait and landscape (prevents any stretching/distortion).
        val videoFrameModifier = if (containerRatio > safeRatio) {
            Modifier.fillMaxHeight().aspectRatio(safeRatio)
        } else {
            Modifier.fillMaxWidth().aspectRatio(safeRatio)
        }

        Box(
            modifier = videoFrameModifier,
            contentAlignment = Alignment.Center,
        ) {
            if (isSettled && mvState is MvUiState.Ready) {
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
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Cover placeholder stays visible until the first video frame renders (eliminates black flicker).
            if (coverAlpha > 0.01f && !item.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = item.coverUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = coverAlpha },
                )
            }
        }

        // Center Status (Buffering / Paused / Unavailable)
        when {
            isSettled && (mvState is MvUiState.Unavailable || mvState is MvUiState.Error) -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(Capsule())
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.player_mv_load_failed),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MvFeedPillButton(text = stringResource(R.string.player_mv_retry), onClick = onRetry)
                        MvFeedPillButton(text = stringResource(R.string.mv_feed_next), onClick = onSkipNext)
                    }
                }
            }

            isSettled && isBuffering -> {
                CircularProgressIndicator(
                    color = accentColor,
                    strokeWidth = 2.6.dp,
                    modifier = Modifier.align(Alignment.Center).size(36.dp),
                )
            }

            isSettled && (!isVideoPlaying || (isLandscape && chromeVisible)) -> {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onTogglePlayPause,
                        ),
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

        // Right-side vertical floating action rail in portrait mode (Spotify / short-video style)
        if (!isLandscape) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                    .padding(end = 14.dp, bottom = 104.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MvFeedRailAction(
                    systemName = if (isLiked) "heart.fill" else "heart",
                    label = formatMvPlayCount(item.playCount).ifBlank { stringResource(R.string.mv_feed_like) },
                    tint = if (isLiked) Color(0xFFFF3B5C) else Color.White,
                    onClick = onToggleLike,
                )
                if (activeStreamLabel != null) {
                    MvFeedRailAction(
                        systemName = "film",
                        label = activeStreamLabel,
                        tint = Color.White,
                        enabled = canCycleQuality,
                        onClick = onCycleQuality,
                    )
                }
                MvFeedRailAction(
                    systemName = if (isMuted) "speaker.slash.fill" else "speaker.wave.2.fill",
                    label = stringResource(if (isMuted) R.string.mv_feed_muted else R.string.mv_feed_sound),
                    tint = Color.White,
                    onClick = onToggleMute,
                )
                MvFeedRailAction(
                    systemName = "rectangle.landscape.rotate",
                    label = stringResource(R.string.mv_feed_landscape),
                    tint = Color.White,
                    onClick = onToggleOrientation,
                )
            }
        }

        // Bottom Metadata + Isolated Progress Bar
        AnimatedVisibility(
            visible = !isLandscape || chromeVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.85f),
                        ),
                    )
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = 14.dp,
                        top = 20.dp,
                    ),
            ) {
                if (!isLandscape) {
                    Column(modifier = Modifier.fillMaxWidth().padding(end = 60.dp)) {
                        Text(
                            text = mvInfo?.title?.takeIf { it.isNotBlank() } ?: item.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val artist = mvInfo?.artistName?.takeIf { it.isNotBlank() } ?: item.artistName
                        if (artist.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = artist,
                                color = Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (isSettled) {
                    MvFeedProgressBar(
                        exoPlayer = exoPlayer,
                        fallbackDurationMs = mvInfo?.durationMs ?: item.durationMs,
                        isPlaying = isVideoPlaying,
                        accentColor = accentColor,
                        isLandscape = isLandscape,
                        activeStreamLabel = activeStreamLabel,
                        canCycleQuality = canCycleQuality,
                        onCycleQuality = onCycleQuality,
                        onToggleOrientation = onToggleOrientation,
                    )
                }
            }
        }
    }
}

/**
 * Isolated progress bar sub-composable so position polling never recomposes the parent VerticalPager.
 */
@OptIn(UnstableApi::class)
@Composable
private fun MvFeedProgressBar(
    exoPlayer: ExoPlayer,
    fallbackDurationMs: Long,
    isPlaying: Boolean,
    accentColor: Color,
    isLandscape: Boolean,
    activeStreamLabel: String?,
    canCycleQuality: Boolean,
    onCycleQuality: () -> Unit,
    onToggleOrientation: () -> Unit,
) {
    var currentPositionMs by remember(exoPlayer) { mutableLongStateOf(0L) }
    var totalDurationMs by remember(fallbackDurationMs) { mutableLongStateOf(fallbackDurationMs) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(exoPlayer, isPlaying, isScrubbing) {
        while (isActive) {
            if (!isScrubbing) {
                currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (exoPlayer.duration > 0L) totalDurationMs = exoPlayer.duration
            }
            delay(if (isPlaying) 250L else 600L)
        }
    }

    val shownPosition = if (isScrubbing) scrubPositionMs else currentPositionMs
    val maxDuration = totalDurationMs.coerceAtLeast(1L)

    Column(modifier = Modifier.fillMaxWidth()) {
        val petConfig = com.ljyh.mei.ui.screen.pet.rememberPetConfig()
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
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
            modifier = Modifier.fillMaxWidth().height(24.dp),
        )
        com.ljyh.mei.ui.screen.pet.PetProgressThumb(
            config = petConfig,
            fraction = if (maxDuration > 0) shownPosition.toFloat() / maxDuration else 0f,
            running = isPlaying, trackWidth = maxWidth, size = 24.dp,
        )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${makeTimeString(shownPosition)} / ${makeTimeString(totalDurationMs)}",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 11.sp,
            )
            if (isLandscape) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (activeStreamLabel != null) {
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(Color.White.copy(alpha = 0.18f))
                                .clickable(enabled = canCycleQuality, onClick = onCycleQuality)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = activeStreamLabel,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    MvFeedPillButton(
                        text = stringResource(R.string.mv_feed_portrait),
                        onClick = onToggleOrientation,
                    )
                }
            }
        }
    }
}

@Composable
private fun MvFeedRailAction(
    systemName: String,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            enabled = enabled,
            onClick = onClick,
        ),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.42f))
                .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            SfIcon(
                systemName = systemName,
                contentDescription = label,
                size = 19.dp,
                tint = tint,
                weight = FontWeight.SemiBold,
            )
        }
        if (label.isNotBlank()) {
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MvFeedPillButton(
    text: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(Capsule())
            .background(Color.White.copy(alpha = 0.2f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
