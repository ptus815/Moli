package com.ljyh.mei.ui.screen.lockscreen

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.kyant.shapes.Capsule
import com.ljyh.mei.extensions.currentMetadata
import com.ljyh.mei.extensions.togglePlayPause
import com.ljyh.mei.playback.MusicService
import io.github.neoruaa.glasmio.icons.SfIcon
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

    override fun onResume() {
        super.onResume()
        if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) finish()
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
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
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

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(
            model = metadata?.coverUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(64.dp),
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(96.dp))
            AsyncImage(
                model = metadata?.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(300.dp).clip(RoundedCornerShape(16.dp)),
            )
            Spacer(Modifier.height(40.dp))
            Text(
                text = metadata?.title.orEmpty(),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                text = metadata?.artists?.joinToString(" / ") { it.name }.orEmpty(),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            Slider(
                value = fraction,
                onValueChange = { scrubFraction = it },
                onValueChangeFinished = {
                    scrubFraction?.let { player.seekTo((it * durationMs).toLong()) }
                    scrubFraction = null
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime((fraction * durationMs).toLong()), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                Text("-" + formatTime(durationMs - (fraction * durationMs).toLong()), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            }
            Spacer(Modifier.height(24.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                LockScreenButton("backward.fill", 36.dp) { player.seekToPrevious() }
                LockScreenButton(if (isPlaying) "pause.fill" else "play.fill", 56.dp) { player.togglePlayPause() }
                LockScreenButton("forward.fill", 36.dp) { player.seekToNext() }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.padding(bottom = 12.dp).size(width = 140.dp, height = 5.dp)
                    .clip(Capsule()).background(Color.White.copy(alpha = 0.6f)),
            )
        }
    }
}

@Composable
private fun LockScreenButton(systemName: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(size + 24.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(systemName = systemName, contentDescription = null, tint = Color.White, size = size)
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
