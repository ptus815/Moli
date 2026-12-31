package com.ljyh.mei.ui.screen.lockscreen

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.os.IBinder
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.kyant.shapes.Capsule
import com.ljyh.mei.extensions.currentMetadata
import com.ljyh.mei.extensions.togglePlayPause
import com.ljyh.mei.playback.MusicService
import io.github.neoruaa.glasmio.icons.SfIcon
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

class LockScreenActivity : ComponentActivity() {

    private var player by mutableStateOf<Player?>(null)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            player = (service as MusicService.MusicBinder).service.player
        }

        override fun onServiceDisconnected(name: ComponentName?) {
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
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        bindService(Intent(this, MusicService::class.java), connection, BIND_AUTO_CREATE)
        registerReceiver(userPresentReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                player?.let { LockScreen(it) }
            }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(userPresentReceiver)
        unbindService(connection)
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 0x4C4F434B
    }
}

@Composable
private fun LockScreen(player: Player) {
    var metadata by remember { mutableStateOf(player.currentMetadata) }
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var positionMs by remember { mutableLongStateOf(player.currentPosition) }
    var scrubFraction by remember { mutableStateOf<Float?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                metadata = player.currentMetadata
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition
            delay(500)
        }
    }

    val durationMs = player.duration.coerceAtLeast(1L)
    val fraction = scrubFraction ?: (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    val context = LocalContext.current
    var torchOn by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(1000)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Full-screen album artwork poster like Apple Music lock screen.
        AsyncImage(
            model = metadata?.coverUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Subtle top and bottom scrims for clock, card, and action legibility without obscuring the poster.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.28f),
                    0.18f to Color.Transparent,
                    0.56f to Color.Transparent,
                    0.80f to Color.Black.copy(alpha = 0.26f),
                    1.0f to Color.Black.copy(alpha = 0.56f),
                ),
            ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = now.format(DateTimeFormatter.ofPattern("HH:mm")),
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = now.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)),
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.weight(1f))

            // Compact Apple Music glass control card.
            val cardShape = RoundedCornerShape(26.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(Color.Black.copy(alpha = 0.16f))
                    .background(Color.White.copy(alpha = 0.16f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.32f), cardShape)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = metadata?.title.orEmpty(),
                            color = Color.White,
                            fontSize = 16.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = metadata?.artists?.joinToString(" / ") { it.name }.orEmpty(),
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                    LockScreenWaveform(
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val elapsedMs = (fraction * durationMs).toLong()
                    Text(
                        text = formatTime(elapsedMs),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.sp,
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
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    )
                    Text(
                        text = "-" + formatTime((durationMs - elapsedMs).coerceAtLeast(0L)),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    LockScreenButton("star", iconSize = 20.dp, touchSize = 40.dp) {}
                    LockScreenButton("backward.fill", iconSize = 26.dp, touchSize = 44.dp) {
                        player.seekToPrevious()
                    }
                    LockScreenButton(
                        systemName = if (isPlaying) "pause.fill" else "play.fill",
                        iconSize = 32.dp,
                        touchSize = 48.dp,
                    ) {
                        player.togglePlayPause()
                    }
                    LockScreenButton("forward.fill", iconSize = 26.dp, touchSize = 44.dp) {
                        player.seekToNext()
                    }
                    LockScreenButton("airplayaudio", iconSize = 20.dp, touchSize = 40.dp) {}
                }
            }

            Spacer(Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LockScreenCircleButton("flashlight.on.fill") {
                    val cameraManager = context.getSystemService(CameraManager::class.java)
                    val cameraId = cameraManager?.cameraIdList?.firstOrNull() ?: return@LockScreenCircleButton
                    runCatching {
                        torchOn = !torchOn
                        cameraManager.setTorchMode(cameraId, torchOn)
                    }
                }
                LockScreenCircleButton("camera.fill") {
                    runCatching {
                        context.startActivity(
                            Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
                    .size(width = 134.dp, height = 5.dp)
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.72f)),
            )
        }
    }
}

@Composable
private fun LockScreenProgressBar(
    fraction: Float,
    onScrub: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragFraction by remember { mutableStateOf(fraction) }
    Box(
        modifier = modifier
            .height(22.dp)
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
                .height(5.dp)
                .clip(Capsule())
                .background(Color.White.copy(alpha = 0.28f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.92f)),
            )
        }
    }
}

@Composable
private fun LockScreenWaveform(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val heights = remember { listOf(5.dp, 10.dp, 14.dp, 9.dp, 5.dp) }
        heights.forEach { barHeight ->
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(barHeight)
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.65f)),
            )
        }
    }
}

@Composable
private fun LockScreenCircleButton(systemName: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.16f))
            .background(Color.White.copy(alpha = 0.18f))
            .border(0.75.dp, Color.White.copy(alpha = 0.32f), CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(systemName = systemName, contentDescription = null, tint = Color.White, size = 22.dp)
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
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
