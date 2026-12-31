package com.ljyh.mei.ui.screen.lockscreen

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.icu.util.ChineseCalendar
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.shapes.Capsule
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import com.ljyh.mei.MainActivity
import com.ljyh.mei.data.model.MediaMetadata
import com.ljyh.mei.data.model.mediaId
import com.ljyh.mei.playback.toSystemLyricSong
import com.ljyh.mei.utils.lyric.lyricStorageKey
import com.ljyh.mei.extensions.currentMetadata
import com.ljyh.mei.extensions.togglePlayPause
import com.ljyh.mei.playback.MusicService
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.drawBackdrop
import io.github.neoruaa.glasmio.glass.render.effects.blur
import io.github.neoruaa.glasmio.glass.render.effects.lens
import io.github.neoruaa.glasmio.icons.SfIcon
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * 音乐锁屏。
 *
 * 「双锁屏」的成因与这里的处理：
 * - 界面用 [ComponentActivity.setShowWhenLocked] 贴在系统钥匙屏之上，钥匙屏本身并不会消失，
 *   于是上滑之后又看到一次系统锁屏。这里提供上滑手势：未设置安全锁屏时直接收起系统钥匙屏
 *   （一次上滑就进桌面），设置了安全锁屏才把认证交还给系统。
 * - 拉起路线只保留一条（见 MusicService.showLockScreen），不再同时 startActivity + 全屏通知，
 *   避免两套启动链反复把界面推到最前面造成闪烁。
 */
class LockScreenActivity : ComponentActivity() {

    private var player by mutableStateOf<Player?>(null)
    private var musicService by mutableStateOf<MusicService?>(null)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val svc = (service as MusicService.MusicBinder).service
            musicService = svc
            player = svc.player
            svc.refreshCurrentTrackLike()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            musicService = null
            player = null
        }
    }

    private val userPresentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(transparent),
            navigationBarStyle = SystemBarStyle.dark(transparent),
        )
        setShowWhenLocked(true)
        // 息屏后系统可能刚好在灭屏，要求这次启动顺带点亮屏幕，避免界面挂在熄灭的屏幕上不显示。
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        isVisible = true
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        bindService(Intent(this, MusicService::class.java), connection, BIND_AUTO_CREATE)
        registerReceiver(userPresentReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val currentPlayer = player
                if (currentPlayer != null) {
                    LockScreen(
                        player = currentPlayer,
                        musicService = musicService,
                        onRequestUnlock = ::requestUnlock,
                        onOpenAppHome = ::openAppHome,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isVisible = true
    }

    override fun onStop() {
        isVisible = false
        super.onStop()
    }

    override fun onDestroy() {
        isVisible = false
        runCatching { unregisterReceiver(userPresentReceiver) }
        runCatching { unbindService(connection) }
        super.onDestroy()
    }

    /**
     * 上滑解锁：
     * - 设备没有设置安全锁屏 → 顺手收起系统钥匙屏，用户一步到桌面，等于被这块锁屏接管；
     * - 设备有密码 / 图案 / 生物识别 → 收起本界面，把认证画面让给系统（这一步绕不过去）。
     */
    private fun requestUnlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard != null && keyguard.isKeyguardLocked && !keyguard.isDeviceSecure) {
            runCatching { keyguard.requestDismissKeyguard(this, null) }
        }
        finish()
    }

    private fun openAppHome() {
        val homeIntent = Intent(this, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP,
        )
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isKeyguardLocked) {
            runCatching { startActivity(homeIntent) }
            finish()
            return
        }
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    runCatching { startActivity(homeIntent) }
                    finish()
                }

                override fun onDismissError() {
                    runCatching { startActivity(homeIntent) }
                    finish()
                }
            },
        )
    }

    companion object {
        const val NOTIFICATION_ID = 0x4C4F434B

        /** 供 [MusicService] 判断是否还需要再次拉起，避免重复启动同一块锁屏。 */
        @Volatile
        var isVisible: Boolean = false
            private set
    }
}

private val LOCK_SCREEN_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val LOCK_SCREEN_FALLBACK_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, EEE · yyyy", Locale.ENGLISH)

private val HERO_ARTWORK_FADE_BRUSH = Brush.verticalGradient(
    0.00f to Color.White.copy(alpha = 0.72f),
    0.08f to Color.White,
    0.72f to Color.White,
    0.90f to Color.White.copy(alpha = 0.35f),
    1.00f to Color.Transparent,
)

private val LOCK_SCREEN_SCRIM_BRUSH = Brush.verticalGradient(
    0.00f to Color.Black.copy(alpha = 0.24f),
    0.16f to Color.Transparent,
    0.58f to Color.Transparent,
    0.78f to Color.Black.copy(alpha = 0.20f),
    1.00f to Color.Black.copy(alpha = 0.48f),
)

private val GLASS_RIM_BRUSH = Brush.verticalGradient(
    0.0f to Color.White.copy(alpha = 0.46f),
    0.45f to Color.White.copy(alpha = 0.22f),
    1.0f to Color.White.copy(alpha = 0.30f),
)

private val CLOCK_TEXT_SHADOW = Shadow(
    color = Color.Black.copy(alpha = 0.34f),
    offset = Offset(0f, 1.5f),
    blurRadius = 8f,
)

private val CARD_SHAPE = ContinuousRoundedRectangle(28.dp)

@Composable
private fun LockScreen(
    player: Player,
    musicService: MusicService?,
    onRequestUnlock: () -> Unit,
    onOpenAppHome: () -> Unit,
) {
    var metadata by remember { mutableStateOf(player.currentMetadata) }
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var showLyrics by remember { mutableStateOf(false) }
    val isLiked by if (musicService != null) {
        musicService.currentTrackLiked.collectAsState()
    } else {
        remember { mutableStateOf(false) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                metadata = player.currentMetadata
                musicService?.refreshCurrentTrackLike()
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val context = LocalContext.current
    val cameraManager = remember(context) { context.getSystemService(CameraManager::class.java) }
    val flashCameraId = remember(cameraManager) { findFlashCameraId(cameraManager) }
    var torchOn by remember { mutableStateOf(false) }

    DisposableEffect(cameraManager, flashCameraId) {
        if (cameraManager == null || flashCameraId == null) {
            return@DisposableEffect onDispose {}
        }
        val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (cameraId == flashCameraId) {
                    torchOn = enabled
                }
            }
        }
        runCatching {
            cameraManager.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
        }
        onDispose {
            runCatching { cameraManager.unregisterTorchCallback(callback) }
        }
    }

    val backdrop = rememberLayerBackdrop()

    // 上滑解锁：拖动时跟手，松手判定，未达阈值回弹。
    var dragging by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val settledOffset by animateFloatAsState(
        targetValue = if (dragging) dragOffset else 0f,
        animationSpec = tween(durationMillis = if (dragging) 0 else 220),
        label = "lock-screen-drag",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset { IntOffset(0, settledOffset.roundToInt()) }
            .background(Color.Black)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        if (!dragging) dragging = true
                        dragOffset = (dragOffset + dragAmount).coerceAtMost(0f)
                    },
                    onDragEnd = {
                        val shouldUnlock = dragOffset < -size.height * 0.12f
                        dragging = false
                        dragOffset = 0f
                        if (shouldUnlock) onRequestUnlock()
                    },
                    onDragCancel = {
                        dragging = false
                        dragOffset = 0f
                    },
                )
            },
    ) {
        // Atmospheric blurred album backdrop + cleanly framed hero artwork blended seamlessly
        // so Apple Music lock screen glass cards sample rich frosted artwork behind them.
        // 这里只依赖 metadata，播放进度 / 时钟的变化不再触发这层重绘。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop),
        ) {
            AsyncImage(
                model = metadata?.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(48.dp),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.14f)),
            )
            AsyncImage(
                model = metadata?.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.86f)
                    .align(Alignment.TopCenter)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = HERO_ARTWORK_FADE_BRUSH, blendMode = BlendMode.DstIn)
                    },
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(LOCK_SCREEN_SCRIM_BRUSH),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            LockScreenHeader()

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showLyrics && musicService != null,
                    enter = fadeIn(tween(240)),
                    exit = fadeOut(tween(200)),
                ) {
                    if (musicService != null) {
                        LockScreenLyricsOverlay(
                            player = player,
                            musicService = musicService,
                            metadata = metadata,
                            isPlaying = isPlaying,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp, vertical = 14.dp),
                        )
                    }
                }
            }

            LockScreenControlCard(
                player = player,
                metadata = metadata,
                isPlaying = isPlaying,
                isLiked = isLiked,
                lyricsActive = showLyrics,
                backdrop = backdrop,
                onToggleLike = { musicService?.toggleCurrentTrackLike() },
                onToggleLyrics = { showLyrics = !showLyrics },
            )

            Spacer(Modifier.height(26.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LockScreenCircleButton(
                    systemName = if (torchOn) "flashlight.on.fill" else "flashlight.off.fill",
                    backdrop = backdrop,
                    active = torchOn,
                ) {
                    val manager = cameraManager ?: return@LockScreenCircleButton
                    val cameraId = flashCameraId ?: return@LockScreenCircleButton
                    runCatching {
                        val next = !torchOn
                        manager.setTorchMode(cameraId, next)
                        torchOn = next
                    }
                }
                LockScreenCircleButton(
                    systemName = "camera.fill",
                    backdrop = backdrop,
                    active = false,
                    onClick = onOpenAppHome,
                )
            }

            Spacer(Modifier.height(18.dp))
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
                    .size(width = 136.dp, height = 5.dp)
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.78f)),
            )
        }
    }
}

/** 时间头。独立作用域：只按分钟对齐刷新，不会带着整块锁屏一起重组。 */
@Composable
private fun LockScreenHeader(modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            val millisToNextMinute = 60_000L - (System.currentTimeMillis() % 60_000L)
            delay(millisToNextMinute + 32L)
            now = LocalDateTime.now()
        }
    }

    val timeText = remember(now.hour, now.minute) { now.format(LOCK_SCREEN_TIME_FORMATTER) }
    val dateHeaderText = remember(now.year, now.monthValue, now.dayOfMonth) {
        formatLockScreenDateHeader(now)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = timeText,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                fontFeatureSettings = "tnum",
                shadow = CLOCK_TEXT_SHADOW,
            ),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = dateHeaderText,
            color = Color.White.copy(alpha = 0.96f),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(shadow = CLOCK_TEXT_SHADOW),
        )
    }
}

/** Apple Music Liquid Glass control card matching iOS lock screen layout. */
@Composable
private fun LockScreenControlCard(
    player: Player,
    metadata: MediaMetadata?,
    isPlaying: Boolean,
    isLiked: Boolean,
    lyricsActive: Boolean,
    backdrop: Backdrop,
    onToggleLike: () -> Unit,
    onToggleLyrics: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CARD_SHAPE },
                effects = {
                    blur(26.dp.toPx())
                    lens(
                        refractionHeight = 14.dp.toPx(),
                        refractionAmount = 22.dp.toPx(),
                        depthEffect = true,
                    )
                },
                highlight = null,
                shadow = null,
                onDrawSurface = {
                    drawRect(Color.White.copy(alpha = 0.16f))
                    drawRect(Color.Black.copy(alpha = 0.10f))
                },
            )
            .border(0.8.dp, GLASS_RIM_BRUSH, CARD_SHAPE)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = metadata?.title.orEmpty(),
                    color = Color.White,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = metadata?.artists?.joinToString(" / ") { it.name }.orEmpty(),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
            LockScreenWaveform(
                isPlaying = isPlaying,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }

        Spacer(Modifier.height(14.dp))

        LockScreenProgressRow(player = player)

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LockScreenButton(
                systemName = if (isLiked) "star.fill" else "star",
                iconSize = 22.dp,
                touchSize = 44.dp,
                onClick = onToggleLike,
            )
            LockScreenButton("backward.fill", iconSize = 26.dp, touchSize = 46.dp) {
                player.seekToPrevious()
            }
            LockScreenButton(
                systemName = if (isPlaying) "pause.fill" else "play.fill",
                iconSize = 34.dp,
                touchSize = 52.dp,
            ) {
                player.togglePlayPause()
            }
            LockScreenButton("forward.fill", iconSize = 26.dp, touchSize = 46.dp) {
                player.seekToNext()
            }
            LockScreenButton(
                systemName = if (lyricsActive) "quote.bubble.fill" else "quote.bubble",
                iconSize = 22.dp,
                touchSize = 44.dp,
                onClick = onToggleLyrics,
            )
        }
    }
}

/**
 * 进度条。进度状态留在这一层：每 500ms 只重组这块，不再带着整块玻璃卡片重绘。
 */
@Composable
private fun LockScreenProgressRow(player: Player) {
    var positionMs by remember { mutableLongStateOf(player.currentPosition) }
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var scrubFraction by remember { mutableStateOf<Float?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player, isPlaying) {
        while (true) {
            positionMs = player.currentPosition
            delay(if (isPlaying) 500 else 1_000)
        }
    }

    val durationMs = player.duration.coerceAtLeast(1L)
    val fraction = scrubFraction ?: (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    val elapsedMs = (fraction * durationMs).toLong()

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatTime(elapsedMs),
            color = Color.White.copy(alpha = 0.76f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        LockScreenProgressBar(
            fraction = fraction,
            onScrub = { scrubFraction = it },
            onScrubFinished = { target ->
                player.seekTo((target * durationMs).toLong())
                scrubFraction = null
            },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
        )
        Text(
            text = "-" + formatTime((durationMs - elapsedMs).coerceAtLeast(0L)),
            color = Color.White.copy(alpha = 0.76f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun LockScreenProgressBar(
    fraction: Float,
    onScrub: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragFraction by remember { mutableFloatStateOf(fraction) }
    Box(
        modifier = modifier
            .height(24.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val target = (offset.x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    onScrubFinished(target)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val target = (offset.x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        dragFraction = target
                        onScrub(target)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val target = (change.position.x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        dragFraction = target
                        onScrub(target)
                    },
                    onDragEnd = { onScrubFinished(dragFraction) },
                    onDragCancel = { onScrubFinished(dragFraction) },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(Capsule())
                .background(Color.White.copy(alpha = 0.26f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.94f)),
            )
        }
    }
}

@Composable
private fun LockScreenWaveform(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    // 相位只在绘制阶段读取：动画每帧只重画 6 根柱子，不再重组 6 条 Modifier 链、也不触发布局。
    val transition = if (isPlaying) rememberInfiniteTransition(label = "lockscreen-waveform") else null
    val phase = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "waveform-phase",
    )
    val barColor = Color.White.copy(alpha = 0.68f)
    Canvas(modifier = modifier.size(width = 22.dp, height = 16.dp)) {
        val barWidth = 2.dp.toPx()
        val gap = 2.dp.toPx()
        val progress = phase?.value ?: 0.35f
        VALID_WAVEFORM_HEIGHTS.forEachIndexed { index, base ->
            val factor = if (isPlaying) {
                val wave = if (index % 2 == 0) progress else 1f - progress
                0.55f + 0.55f * wave
            } else {
                0.65f
            }
            val barHeight = (base * factor).coerceIn(3f, 16f).dp.toPx()
            drawRoundRect(
                color = barColor,
                topLeft = Offset(index * (barWidth + gap), (size.height - barHeight) / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

private val VALID_WAVEFORM_HEIGHTS = listOf(5f, 10f, 14f, 11f, 6f, 4f)

@Composable
private fun LockScreenCircleButton(
    systemName: String,
    backdrop: Backdrop,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    blur(22.dp.toPx())
                    lens(
                        refractionHeight = 10.dp.toPx(),
                        refractionAmount = 16.dp.toPx(),
                        depthEffect = true,
                    )
                },
                highlight = null,
                shadow = null,
                onDrawSurface = {
                    if (active) {
                        drawRect(Color.White.copy(alpha = 0.88f))
                    } else {
                        drawRect(Color.White.copy(alpha = 0.18f))
                        drawRect(Color.Black.copy(alpha = 0.10f))
                    }
                },
            )
            .border(0.8.dp, GLASS_RIM_BRUSH, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(
            systemName = systemName,
            contentDescription = null,
            tint = if (active) Color.Black.copy(alpha = 0.86f) else Color.White,
            size = 24.dp,
        )
    }
}

@Composable
private fun LockScreenButton(
    systemName: String,
    iconSize: Dp,
    touchSize: Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(touchSize)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(systemName = systemName, contentDescription = null, tint = Color.White, size = iconSize)
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    return "${totalSeconds / 60}:$seconds"
}

private val HEAVENLY_STEMS = charArrayOf('甲', '乙', '丙', '丁', '戊', '己', '庚', '辛', '壬', '癸')
private val EARTHLY_BRANCHES = charArrayOf('子', '丑', '寅', '卯', '辰', '巳', '午', '未', '申', '酉', '戌', '亥')
private val LUNAR_MONTH_NAMES = arrayOf(
    "正月", "二月", "三月", "四月", "五月", "六月",
    "七月", "八月", "九月", "十月", "十一月", "腊月",
)
private val LUNAR_DAY_NAMES = arrayOf(
    "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
    "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
    "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
)

internal fun formatChineseWeekdayShort(dayOfWeek: java.time.DayOfWeek): String = when (dayOfWeek) {
    java.time.DayOfWeek.MONDAY -> "周一"
    java.time.DayOfWeek.TUESDAY -> "周二"
    java.time.DayOfWeek.WEDNESDAY -> "周三"
    java.time.DayOfWeek.THURSDAY -> "周四"
    java.time.DayOfWeek.FRIDAY -> "周五"
    java.time.DayOfWeek.SATURDAY -> "周六"
    java.time.DayOfWeek.SUNDAY -> "周日"
}

internal fun formatChineseLunarPart(
    cycleYear: Int,
    monthZeroBased: Int,
    dayOfMonth: Int,
    isLeapMonth: Boolean,
): String {
    val idx = (cycleYear - 1).mod(60)
    val ganzhi = "${HEAVENLY_STEMS[idx % 10]}${EARTHLY_BRANCHES[idx % 12]}年"
    val leapPrefix = if (isLeapMonth) "闰" else ""
    val monthText = LUNAR_MONTH_NAMES[monthZeroBased.coerceIn(0, 11)]
    val dayText = LUNAR_DAY_NAMES[(dayOfMonth - 1).coerceIn(0, 29)]
    return "$ganzhi$leapPrefix$monthText$dayText"
}

internal fun formatLockScreenDateHeader(
    now: LocalDateTime,
    locale: Locale = Locale.getDefault(),
): String {
    if (locale.language != "zh") {
        return now.format(LOCK_SCREEN_FALLBACK_DATE_FORMATTER)
    }
    val weekday = formatChineseWeekdayShort(now.dayOfWeek)
    val lunarPart = runCatching {
        val epochMillis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val cal = ChineseCalendar(java.util.Date(epochMillis))
        formatChineseLunarPart(
            cycleYear = cal.get(ChineseCalendar.YEAR),
            monthZeroBased = cal.get(ChineseCalendar.MONTH),
            dayOfMonth = cal.get(ChineseCalendar.DAY_OF_MONTH),
            isLeapMonth = cal.get(ChineseCalendar.IS_LEAP_MONTH) == 1,
        )
    }.getOrNull()
    return if (lunarPart != null) {
        "${now.monthValue}月${now.dayOfMonth}日$weekday · $lunarPart"
    } else {
        "${now.year}年${now.monthValue}月${now.dayOfMonth}日$weekday"
    }
}

private fun findFlashCameraId(cameraManager: CameraManager?): String? {
    val manager = cameraManager ?: return null
    var fallbackId: String? = null
    for (id in runCatching { manager.cameraIdList }.getOrNull().orEmpty()) {
        val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
        val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        if (!hasFlash) continue
        if (chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
            return id
        }
        if (fallbackId == null) fallbackId = id
    }
    return fallbackId
}

private val OEM_CAMERA_PACKAGES = listOf(
    "com.android.camera",
    "com.miui.camera",
    "com.oplus.camera",
    "com.oppo.camera",
    "com.vivo.camera",
    "com.huawei.camera",
    "com.sec.android.app.camera",
    "com.google.android.GoogleCamera",
)

private fun resolveCameraIntent(context: Context, preferSecure: Boolean): Intent? {
    val pm = context.packageManager
    val actions = if (preferSecure) {
        listOf(
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE,
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,
        )
    } else {
        listOf(
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE,
        )
    }
    for (action in actions) {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null) {
            return intent
        }
    }
    for (pkg in OEM_CAMERA_PACKAGES) {
        val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return launch
    }
    val capture = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    return capture.takeIf { pm.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY) != null }
}

private fun launchSystemCamera(activity: ComponentActivity) {
    val keyguard = activity.getSystemService(KeyguardManager::class.java)
    val isLocked = keyguard?.isKeyguardLocked == true

    // 1. Over lock screen, launch Android's official secure camera action directly so
    //    MIUI / HyperOS / Pixel / Samsung / OPPO / vivo cameras open immediately without unlocking.
    if (isLocked) {
        val secureIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (runCatching { activity.startActivity(secureIntent) }.isSuccess) return
    }

    // 2. Try resolved camera intent directly when unlocked (or if secure action wasn't handled).
    val directIntent = resolveCameraIntent(activity, preferSecure = isLocked)
    if (!isLocked && directIntent != null) {
        if (runCatching { activity.startActivity(directIntent) }.isSuccess) return
    }

    // 3. When locked and no secure camera handled the intent, request keyguard dismiss then open camera.
    if (isLocked && keyguard != null) {
        val fallbackIntent = directIntent ?: Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        keyguard.requestDismissKeyguard(activity, null)
        runCatching { activity.startActivity(fallbackIntent) }
        return
    }

    // 4. Last-resort direct launch without PackageManager resolution gate.
    val lastResort = listOf(
        MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,
        MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE,
        MediaStore.ACTION_IMAGE_CAPTURE,
    )
    for (action in lastResort) {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (runCatching { activity.startActivity(intent) }.isSuccess) return
    }
}


private val LYRICS_VERTICAL_FADE_BRUSH = Brush.verticalGradient(
    0.00f to Color.Transparent,
    0.14f to Color.Black,
    0.86f to Color.Black,
    1.00f to Color.Transparent,
)

@Composable
private fun LockScreenLyricsOverlay(
    player: Player,
    musicService: MusicService,
    metadata: MediaMetadata?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val lyricData by musicService.lyricManager.lyricData.collectAsState()
    LaunchedEffect(metadata?.mediaId) {
        val current = metadata ?: return@LaunchedEffect
        if (musicService.lyricManager.songId != current.lyricStorageKey()) {
            musicService.lyricManager.loadLyrics(current)
        }
    }

    val lines = remember(metadata?.mediaId, lyricData) {
        val current = metadata ?: return@remember emptyList()
        if (musicService.lyricManager.songId != current.lyricStorageKey()) return@remember emptyList()
        current.toSystemLyricSong(lyricData).lyrics.orEmpty().filter { !it.text.isNullOrBlank() }
    }

    var currentIndex by remember(lines) { mutableIntStateOf(-1) }
    LaunchedEffect(player, lines, isPlaying) {
        if (lines.isEmpty()) {
            currentIndex = -1
            return@LaunchedEffect
        }
        while (true) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            val idx = lines.indexOfLast { pos >= it.begin }
            if (idx != currentIndex) currentIndex = idx
            if (!isPlaying) break
            delay(180L)
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(currentIndex) {
        if (currentIndex >= 0) {
            listState.animateScrollToItem((currentIndex - 1).coerceAtLeast(0))
        }
    }

    if (lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "暂无歌词",
                color = Color.White.copy(alpha = 0.64f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(brush = LYRICS_VERTICAL_FADE_BRUSH, blendMode = BlendMode.DstIn)
            },
        contentPadding = PaddingValues(vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(lines) { index, line ->
            val active = index == currentIndex
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { player.seekTo(line.begin.coerceAtLeast(0L)) }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = line.text.orEmpty(),
                    color = if (active) Color.White else Color.White.copy(alpha = 0.45f),
                    fontSize = if (active) 20.sp else 16.sp,
                    lineHeight = if (active) 26.sp else 22.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
                if (!line.translation.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = line.translation.orEmpty(),
                        color = if (active) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.32f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
