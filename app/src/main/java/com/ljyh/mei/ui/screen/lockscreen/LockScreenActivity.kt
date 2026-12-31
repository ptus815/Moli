package com.ljyh.mei.ui.screen.lockscreen

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import android.graphics.Typeface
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.shapes.Capsule
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import com.ljyh.mei.MainActivity
import com.ljyh.mei.R
import com.ljyh.mei.data.model.MediaMetadata
import com.ljyh.mei.widget.MusicWidgets
import com.ljyh.mei.data.model.mediaId
import com.ljyh.mei.extensions.currentMetadata
import com.ljyh.mei.extensions.togglePlayPause
import com.ljyh.mei.playback.MusicService
import com.ljyh.mei.playback.toSystemLyricSong
import com.ljyh.mei.utils.lyric.lyricStorageKey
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
 * 音乐锁屏（BitChord / iOS 26 液态玻璃风格）。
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

    /** 锁屏期间如果息屏后又亮屏，不需要干别的；只有真的解锁退出了才关。 */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        isVisible = true
        // 清掉可能残留的锁屏通知。
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        bindService(Intent(this, MusicService::class.java), connection, Context.BIND_AUTO_CREATE)
        registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val activePlayer = player
                if (activePlayer != null) {
                    LockScreen(
                        player = activePlayer,
                        musicService = musicService,
                        onRequestUnlock = ::requestUnlockAndFinish,
                        onOpenPlayer = ::openPlayerAndFinish,
                    )
                } else {
                    Box(Modifier.fillMaxSize().background(Color.Black))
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
        super.onDestroy()
        runCatching { unregisterReceiver(unlockReceiver) }
        runCatching { unbindService(connection) }
    }

    private fun requestUnlockAndFinish() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isKeyguardLocked) {
            finish()
            return
        }
        // 未设置 PIN/图案/生物识别时直接让系统收起钥匙屏，用户不用划两次；
        // 设置了安全锁屏时弹出系统解锁界面，验证通过后自动进桌面。
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    finish()
                }

                override fun onDismissError() {
                    finish()
                }
            },
        )
    }

    private fun openPlayerAndFinish() {
        val openPlayerIntent = Intent(this, MainActivity::class.java).apply {
            action = MusicWidgets.ACTION_OPEN_PLAYER
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isKeyguardLocked) {
            runCatching { startActivity(openPlayerIntent) }
            finish()
            return
        }
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    runCatching { startActivity(openPlayerIntent) }
                    finish()
                }

                override fun onDismissError() {
                    runCatching { startActivity(openPlayerIntent) }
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

        fun launchIntent(context: Context): Intent =
            Intent(context, LockScreenActivity::class.java)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
                        Intent.FLAG_ACTIVITY_NO_USER_ACTION,
                )
    }
}

@Composable
private fun LockScreen(
    player: Player,
    musicService: MusicService?,
    onRequestUnlock: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    var metadata by remember(player) { mutableStateOf(player.currentMetadata) }
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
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

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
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
    val heroArtAlpha by animateFloatAsState(
        targetValue = if (showLyrics) 0.16f else 1f,
        animationSpec = tween(durationMillis = 320),
        label = "lock-screen-art-alpha",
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
        // Full-bleed blurred album backdrop + BitChord smootherstep top/bottom-faded hero artwork.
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
                    .background(Color.Black.copy(alpha = 0.18f)),
            )
            AsyncImage(
                model = metadata?.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.76f)
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        alpha = heroArtAlpha
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = HERO_ARTWORK_EDGE_FADE_BRUSH, blendMode = BlendMode.DstIn)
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
            Spacer(Modifier.height(22.dp))
            LockScreenHeader(backdrop = backdrop)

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
                isBuffering = playbackState == Player.STATE_BUFFERING,
                isLiked = isLiked,
                lyricsActive = showLyrics,
                backdrop = backdrop,
                onToggleLike = { musicService?.toggleCurrentTrackLike() },
                onToggleLyrics = { showLyrics = !showLyrics },
            )

            Spacer(Modifier.height(24.dp))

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
                LockScreenAppIconButton(
                    backdrop = backdrop,
                    onClick = onOpenPlayer,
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

/**
 * BitChord / iOS 26 风格大号液态玻璃锁屏时钟。
 * 独立作用域：仅按分钟对齐刷新，不触发整块锁屏重组。
 */
@Composable
private fun LockScreenHeader(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            val millisToNextMinute = 60_000L - (System.currentTimeMillis() % 60_000L)
            delay(millisToNextMinute + 32L)
            now = LocalDateTime.now()
        }
    }

    val timeText = remember(now.hour, now.minute) { now.format(BITCHORD_CLOCK_TIME_FORMATTER) }
    val dateHeaderText = remember(now.year, now.monthValue, now.dayOfMonth) {
        formatBitChordLockScreenDate(now)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = dateHeaderText,
            style = TextStyle(
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.34f),
                    offset = Offset(0f, 2f),
                    blurRadius = 10f,
                ),
            ),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        GlassClockText(
            text = timeText,
            backdrop = backdrop,
            fontSize = 102.sp,
        )
    }
}

/**
 * iOS 26 液态玻璃时钟字形：将时钟文字转为真实矢量字形 Path，
 * 对字形内部采样背景毛玻璃折射，并叠加顶部高光内描边与柔和投影。
 */
@Composable
private fun GlassClockText(
    text: String,
    backdrop: Backdrop,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textSizePx = with(density) { fontSize.toPx() }
    val padPx = with(density) { 8.dp.toPx() }
    val rimStrokePx = with(density) { 2.4.dp.toPx() }
    val shadowOffsetY = with(density) { 4.dp.toPx() }

    val glyphGeometry = remember(text, textSizePx, padPx) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = -0.02f
        }
        val androidPath = android.graphics.Path()
        paint.getTextPath(text, 0, text.length, 0f, 0f, androidPath)
        val bounds = AndroidRect()
        paint.getTextBounds(text, 0, text.length, bounds)

        val widthPx = (bounds.width().toFloat() + padPx * 2f).coerceAtLeast(1f)
        val heightPx = (bounds.height().toFloat() + padPx * 2f).coerceAtLeast(1f)

        androidPath.offset(padPx - bounds.left.toFloat(), padPx - bounds.top.toFloat())
        val composePath = androidPath.asComposePath()
        val shape = GenericShape { _, _ -> addPath(composePath) }
        GlassGlyphGeometry(
            path = composePath,
            shape = shape,
            widthDp = with(density) { widthPx.toDp() },
            heightDp = with(density) { heightPx.toDp() },
        )
    }

    Box(
        modifier = modifier.size(glyphGeometry.widthDp, glyphGeometry.heightDp),
    ) {
        // Soft drop shadow behind the glass numerals for contrast on bright covers.
        Canvas(Modifier.fillMaxSize()) {
            translate(top = shadowOffsetY) {
                drawPath(
                    path = glyphGeometry.path,
                    color = Color.Black.copy(alpha = 0.28f),
                )
            }
        }
        // Frosted liquid-glass backdrop clipped strictly to the numeral glyph outlines.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { glyphGeometry.shape },
                    effects = {
                        blur(14.dp.toPx())
                        lens(
                            refractionHeight = 14.dp.toPx(),
                            refractionAmount = 22.dp.toPx(),
                            chromaticAberration = false,
                        )
                    },
                    onDrawSurface = {
                        drawRect(brush = GLASS_CLOCK_FILL_BRUSH)
                    },
                ),
        )
        // Specular inner rim highlight along glyph contours.
        Canvas(Modifier.fillMaxSize()) {
            clipPath(glyphGeometry.path) {
                drawPath(
                    path = glyphGeometry.path,
                    brush = GLASS_CLOCK_RIM_BRUSH,
                    style = Stroke(width = rimStrokePx),
                )
            }
        }
    }
}

private data class GlassGlyphGeometry(
    val path: Path,
    val shape: GenericShape,
    val widthDp: Dp,
    val heightDp: Dp,
)

/** 锁屏实时歌词浮层（点击卡片右下角歌词按钮切换）。 */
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
                color = Color.White.copy(alpha = 0.56f),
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
                    color = if (active) Color.White else Color.White.copy(alpha = 0.42f),
                    fontSize = if (active) 20.sp else 16.sp,
                    lineHeight = if (active) 26.sp else 22.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
                if (!line.translation.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = line.translation.orEmpty(),
                        color = if (active) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.30f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** BitChord 风格底部液态玻璃媒体控制卡片（居中歌名/歌手 + 进度条 + 五键控制栏）。 */
@Composable
private fun LockScreenControlCard(
    player: Player,
    metadata: MediaMetadata?,
    isPlaying: Boolean,
    isBuffering: Boolean,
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
                    blur(28.dp.toPx())
                    lens(
                        refractionHeight = 16.dp.toPx(),
                        refractionAmount = 32.dp.toPx(),
                        chromaticAberration = false,
                    )
                },
                onDrawSurface = {
                    drawRect(Color(0xFF141418).copy(alpha = 0.34f))
                },
            )
            .border(0.75.dp, GLASS_RIM_BRUSH, CARD_SHAPE)
            .padding(horizontal = 22.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = metadata?.title?.ifBlank { "未在播放" } ?: "未在播放",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = metadata?.artists?.joinToString(" / ") { it.name }.orEmpty(),
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(16.dp))

        LockScreenProgressRow(player = player, isPlaying = isPlaying)

        Spacer(Modifier.height(18.dp))

        // BitChord 5-button control row: Star | Prev | Play/Pause/Spinner | Next | Lyrics
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LockScreenActionIcon(
                systemName = if (isLiked) "star.fill" else "star",
                size = 22.dp,
                tint = if (isLiked) Color.White else Color.White.copy(alpha = 0.80f),
                onClick = onToggleLike,
            )
            LockScreenActionIcon(
                systemName = "backward.fill",
                size = 26.dp,
                tint = Color.White,
                onClick = { player.seekToPrevious() },
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { player.togglePlayPause() },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isBuffering) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.6.dp,
                        modifier = Modifier.size(28.dp),
                    )
                } else {
                    SfIcon(
                        systemName = if (isPlaying) "pause.fill" else "play.fill",
                        contentDescription = null,
                        tint = Color.White,
                        size = 34.dp,
                        weight = FontWeight.SemiBold,
                    )
                }
            }
            LockScreenActionIcon(
                systemName = "forward.fill",
                size = 26.dp,
                tint = Color.White,
                onClick = { player.seekToNext() },
            )
            LockScreenActionIcon(
                systemName = if (lyricsActive) "quote.bubble.fill" else "quote.bubble",
                size = 22.dp,
                tint = if (lyricsActive) Color.White else Color.White.copy(alpha = 0.80f),
                onClick = onToggleLyrics,
            )
        }
    }
}

@Composable
private fun LockScreenActionIcon(
    systemName: String,
    size: Dp,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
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
            tint = tint,
            size = size,
            weight = FontWeight.SemiBold,
        )
    }
}

/** 进度条独立成子作用域：只有它在每秒刷新，避免把外面的玻璃卡片也带进去重组。 */
@Composable
private fun LockScreenProgressRow(
    player: Player,
    isPlaying: Boolean,
) {
    var position by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(player, isPlaying) {
        position = player.currentPosition.coerceAtLeast(0L)
        duration = player.duration.coerceAtLeast(0L)
        while (isPlaying) {
            delay(500)
            if (!scrubbing) {
                position = player.currentPosition.coerceAtLeast(0L)
                duration = player.duration.coerceAtLeast(0L)
            }
        }
    }

    val liveFraction = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shownFraction = if (scrubbing) scrubFraction else liveFraction
    val shownPosition = if (scrubbing) (scrubFraction * duration).toLong() else position
    val remaining = (duration - shownPosition).coerceAtLeast(0L)
    val trackHeight by animateFloatAsState(
        targetValue = if (scrubbing) 8f else 5f,
        animationSpec = tween(160),
        label = "lock-progress-height",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatDuration(shownPosition),
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(38.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(24.dp)
                .padding(horizontal = 6.dp)
                .pointerInput(duration) {
                    detectTapGestures { offset ->
                        if (duration <= 0L || size.width <= 0) return@detectTapGestures
                        val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                        val target = (fraction * duration).toLong()
                        position = target
                        player.seekTo(target)
                    }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (duration <= 0L || size.width <= 0) return@detectHorizontalDragGestures
                            scrubbing = true
                            scrubFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            if (!scrubbing || size.width <= 0) return@detectHorizontalDragGestures
                            change.consume()
                            scrubFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            if (!scrubbing) return@detectHorizontalDragGestures
                            val target = (scrubFraction * duration).toLong()
                            position = target
                            player.seekTo(target)
                            scrubbing = false
                        },
                        onDragCancel = { scrubbing = false },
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
                val fillWidth = (size.width * shownFraction).coerceIn(0f, size.width)
                if (fillWidth > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.88f),
                        topLeft = Offset(0f, top),
                        size = Size(fillWidth, h),
                        cornerRadius = corner,
                    )
                }
            }
        }
        Text(
            text = "-${formatDuration(remaining)}",
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(42.dp),
        )
    }
}

@Composable
private fun LockScreenCircleButton(
    systemName: String,
    backdrop: Backdrop,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    blur(22.dp.toPx())
                    lens(
                        refractionHeight = 12.dp.toPx(),
                        refractionAmount = 22.dp.toPx(),
                        chromaticAberration = false,
                    )
                },
                onDrawSurface = {
                    drawRect(
                        if (active) Color.White.copy(alpha = 0.88f)
                        else Color(0xFF141418).copy(alpha = 0.34f),
                    )
                },
            )
            .border(0.75.dp, GLASS_RIM_BRUSH, CircleShape)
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
            tint = if (active) Color.Black else Color.White.copy(alpha = 0.90f),
            size = 21.dp,
            weight = FontWeight.Medium,
        )
    }
}

@Composable
private fun LockScreenAppIconButton(
    backdrop: Backdrop,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    blur(22.dp.toPx())
                    lens(
                        refractionHeight = 12.dp.toPx(),
                        refractionAmount = 22.dp.toPx(),
                        chromaticAberration = false,
                    )
                },
                onDrawSurface = {
                    drawRect(Color(0xFF141418).copy(alpha = 0.34f))
                },
            )
            .border(0.75.dp, GLASS_RIM_BRUSH, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_notification_app),
            contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.90f)),
            modifier = Modifier.size(24.dp),
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

private fun findFlashCameraId(cameraManager: CameraManager?): String? {
    cameraManager ?: return null
    return runCatching {
        cameraManager.cameraIdList.firstOrNull { id ->
            val c = cameraManager.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()
}

private val BITCHORD_CLOCK_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")
private val LOCK_SCREEN_FALLBACK_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, EEE · yyyy", Locale.ENGLISH)
private val BITCHORD_ENGLISH_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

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

internal fun formatBitChordLockScreenDate(
    dateTime: LocalDateTime,
    locale: Locale = Locale.getDefault(),
): String = if (locale.language.equals("zh", ignoreCase = true)) {
    val weekday = formatChineseWeekdayShort(dateTime.dayOfWeek)
    "${dateTime.monthValue}月${dateTime.dayOfMonth}日$weekday"
} else {
    dateTime.format(BITCHORD_ENGLISH_DATE_FORMATTER.withLocale(locale))
}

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

private val CARD_SHAPE = ContinuousRoundedRectangle(30.dp)

/** Smootherstep top & bottom fade matching BitChord's ART_TOP_FADE_FRACTION (0.20) & ART_FADE_FRACTION (0.42). */
private val HERO_ARTWORK_EDGE_FADE_BRUSH = Brush.verticalGradient(
    0.00f to Color.Transparent,
    0.05f to Color.Black.copy(alpha = 0.16f),
    0.11f to Color.Black.copy(alpha = 0.56f),
    0.16f to Color.Black.copy(alpha = 0.88f),
    0.20f to Color.Black,
    0.58f to Color.Black,
    0.66f to Color.Black.copy(alpha = 0.90f),
    0.75f to Color.Black.copy(alpha = 0.62f),
    0.84f to Color.Black.copy(alpha = 0.28f),
    0.93f to Color.Black.copy(alpha = 0.06f),
    1.00f to Color.Transparent,
)

private val LYRICS_VERTICAL_FADE_BRUSH = Brush.verticalGradient(
    0.00f to Color.Transparent,
    0.14f to Color.Black,
    0.86f to Color.Black,
    1.00f to Color.Transparent,
)

private val LOCK_SCREEN_SCRIM_BRUSH = Brush.verticalGradient(
    0.00f to Color.Black.copy(alpha = 0.28f),
    0.24f to Color.Transparent,
    0.60f to Color.Transparent,
    1.00f to Color.Black.copy(alpha = 0.52f),
)

private val GLASS_CLOCK_FILL_BRUSH = Brush.verticalGradient(
    0.00f to Color.White.copy(alpha = 0.36f),
    0.48f to Color.White.copy(alpha = 0.20f),
    1.00f to Color.White.copy(alpha = 0.30f),
)

private val GLASS_CLOCK_RIM_BRUSH = Brush.verticalGradient(
    0.00f to Color.White.copy(alpha = 0.66f),
    0.45f to Color.White.copy(alpha = 0.20f),
    1.00f to Color.White.copy(alpha = 0.44f),
)

private val GLASS_RIM_BRUSH = Brush.verticalGradient(
    0.00f to Color.White.copy(alpha = 0.38f),
    0.45f to Color.White.copy(alpha = 0.14f),
    1.00f to Color.White.copy(alpha = 0.24f),
)
