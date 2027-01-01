package com.ljyh.mei.ui.component.player.component

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.kyant.capsule.ContinuousRoundedRectangle
import com.ljyh.mei.constants.PlayerActionKey
import com.ljyh.mei.playback.PlayMode
import com.ljyh.mei.playback.SleepTimerState
import com.ljyh.mei.ui.local.LocalPlayerConnection
import com.ljyh.mei.ui.model.PlayerAction
import com.ljyh.mei.ui.model.availableFor
import com.ljyh.mei.utils.TimeUtils.makeTimeString
import com.ljyh.mei.utils.rememberPreference
import io.github.neoruaa.glasmio.icons.SfIcon

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun PlayerActionToolbar(
    modifier: Modifier = Modifier,
    lyricsVisible: Boolean,
    queueVisible: Boolean = false,
    onLyricClick: () -> Unit,
    onPlaylistClick: () -> Unit,
    onSleepTimerClick: () -> Unit,
    onAddToPlaylistClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onCommentClick: () -> Unit,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.SpaceEvenly,
    onMoreClick: () -> Unit,
    topSpacing: Dp = 16.dp,
    onBluetoothClick: (() -> Unit)? = null,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val currentMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val registry = playerConnection.service.sourceRouter.registry
    val sourceRevision by registry.revision.collectAsStateWithLifecycle()
    val owner = remember(registry, currentMetadata?.trackRef, sourceRevision) {
        currentMetadata?.trackRef?.providerId?.let(registry::provider)
    }
    val pressedAlpha = 0.6f

    val (actionString, _) = rememberPreference(
        key = PlayerActionKey,
        defaultValue = PlayerAction.toSettings(PlayerAction.defaultActions),
    )
    val actions = remember(actionString) { PlayerAction.fromSettings(actionString) }
    val visibleActions = remember(actions, currentMetadata, owner) {
        actions.filter { it.availableFor(currentMetadata, owner) }
    }
    val bluetoothSlot = if (onBluetoothClick != null) visibleActions.size / 2 else -1

    val playModeValue by playerConnection.repeatMode.collectAsStateWithLifecycle()
    val playMode = remember(playModeValue) {
        PlayMode.fromInt(playModeValue) ?: PlayMode.REPEAT_MODE_ALL
    }

    val sleepTimer = playerConnection.service.sleepTimer
    val sleepTimerEnabled = sleepTimer.isActive

    if (topSpacing > 0.dp) {
        Spacer(Modifier.height(topSpacing))
    }

    Row(
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().alpha(0.68f),
    ) {
        visibleActions.forEachIndexed { index, action ->
            if (index == bluetoothSlot && onBluetoothClick != null) {
                BluetoothOutputButton(pressedAlpha = pressedAlpha, onClick = onBluetoothClick)
            }
            when (action) {
                PlayerAction.PLAY_MODE -> {
                    PlayerPlayModeButton(
                        playMode = playMode,
                        pressedAlpha = pressedAlpha,
                        onClick = { playerConnection.switchPlayMode() },
                    )
                }

                PlayerAction.QUEUE -> {
                    PlayerPageActionButton(
                        systemName = action.systemName,
                        contentDescription = stringResource(action.labelRes),
                        isSelected = queueVisible,
                        iconSize = 22.dp,
                        iconWeight = FontWeight.SemiBold,
                        pressedAlpha = pressedAlpha,
                        onClick = onPlaylistClick,
                    )
                }

                PlayerAction.LYRICS -> {
                    PlayerPageActionButton(
                        systemName = if (lyricsVisible) "quote.bubble.fill" else action.systemName,
                        contentDescription = stringResource(action.labelRes),
                        isSelected = lyricsVisible,
                        pressedAlpha = pressedAlpha,
                        onClick = onLyricClick,
                    )
                }

                PlayerAction.SLEEP_TIMER -> {
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = sleepTimerEnabled,
                            label = "sleepTimer",
                        ) { isEnabled ->
                            if (isEnabled) {
                                Box(
                                    modifier = Modifier
                                        .clip(ContinuousRoundedRectangle(50))
                                        .background(Color.White.copy(alpha = 0.2f))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = onSleepTimerClick,
                                        )
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = if (sleepTimer.state == SleepTimerState.EndOfTrack) {
                                            stringResource(com.ljyh.mei.R.string.sleep_timer_track_short)
                                        } else {
                                            makeTimeString(((sleepTimer.remainingMillis + 999L) / 1_000L) * 1_000L)
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                }
                            } else {
                                ShadowedIconButton(
                                    pressedAlpha = pressedAlpha,
                                    onClick = onSleepTimerClick,
                                ) {
                                    SfIcon(
                                        action.systemName,
                                        stringResource(action.labelRes),
                                        tint = Color.White,
                                        size = 22.dp,
                                        weight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }

                PlayerAction.ADD_TO_PLAYLIST -> {
                    ShadowedIconButton(
                        pressedAlpha = pressedAlpha,
                        onClick = onAddToPlaylistClick,
                    ) {
                        SfIcon(
                            action.systemName,
                            stringResource(action.labelRes),
                            tint = Color.White,
                            size = 22.dp,
                            weight = FontWeight.Medium,
                        )
                    }
                }

                PlayerAction.DOWNLOAD -> {
                    ShadowedIconButton(
                        pressedAlpha = pressedAlpha,
                        onClick = onDownloadClick,
                    ) {
                        SfIcon(
                            action.systemName,
                            stringResource(action.labelRes),
                            tint = Color.White,
                            size = 22.dp,
                            weight = FontWeight.Medium,
                        )
                    }
                }

                PlayerAction.COMMENT -> {
                    ShadowedIconButton(
                        pressedAlpha = pressedAlpha,
                        onClick = onCommentClick,
                    ) {
                        SfIcon(
                            action.systemName,
                            stringResource(action.labelRes),
                            tint = Color.White,
                            size = 22.dp,
                            weight = FontWeight.Medium,
                        )
                    }
                }

                PlayerAction.MORE -> {
                    ShadowedIconButton(
                        pressedAlpha = pressedAlpha,
                        onClick = onMoreClick,
                    ) {
                        SfIcon(
                            action.systemName,
                            stringResource(action.labelRes),
                            tint = Color.White,
                            size = 22.dp,
                            weight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
        if (visibleActions.isEmpty() && onBluetoothClick != null) {
            BluetoothOutputButton(pressedAlpha = pressedAlpha, onClick = onBluetoothClick)
        }
    }
}

@Composable
private fun BluetoothOutputButton(
    pressedAlpha: Float,
    onClick: () -> Unit,
) {
    ShadowedIconButton(
        pressedAlpha = pressedAlpha,
        onClick = onClick,
    ) {
        AirPlayAudioIcon(
            tint = Color.White,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun AirPlayAudioIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val triPath = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h * 0.46f
        val stroke = Stroke(width = w * 0.082f, cap = StrokeCap.Round)

        val r1 = w * 0.42f
        val r2 = w * 0.28f
        val r3 = w * 0.14f
        drawArc(tint, 132f, 276f, false, Offset(cx - r1, cy - r1), Size(r1 * 2f, r1 * 2f), style = stroke)
        drawArc(tint, 132f, 276f, false, Offset(cx - r2, cy - r2), Size(r2 * 2f, r2 * 2f), style = stroke)
        drawArc(tint, 132f, 276f, false, Offset(cx - r3, cy - r3), Size(r3 * 2f, r3 * 2f), style = stroke)

        triPath.reset()
        triPath.moveTo(cx, h * 0.57f)
        triPath.lineTo(cx - w * 0.23f, h * 0.89f)
        triPath.lineTo(cx + w * 0.23f, h * 0.89f)
        triPath.close()
        drawPath(path = triPath, color = tint)
    }
}

internal fun openSystemBluetooth(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

@Composable
internal fun PlayerPlayModeButton(
    playMode: PlayMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pressedAlpha: Float = 0.3f,
) {
    ShadowedIconButton(
        modifier = modifier,
        pressedAlpha = pressedAlpha,
        onClick = onClick,
    ) {
        val systemName = when (playMode) {
            PlayMode.REPEAT_MODE_ONE -> "repeat.1"
            PlayMode.REPEAT_MODE_ALL -> "repeat"
            PlayMode.SHUFFLE_MODE_ALL -> "shuffle"
        }
        AnimatedContent(targetState = systemName, label = "PlayModeIcon") { target ->
            SfIcon(
                target,
                stringResource(com.ljyh.mei.R.string.player_action_play_mode),
                tint = Color.White,
                weight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun PlayerPageActionButton(
    systemName: String,
    contentDescription: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    iconSize: Dp = 24.dp,
    iconWeight: FontWeight = FontWeight.Medium,
    pressedAlpha: Float = 0.3f,
    enabled: Boolean = true,
    showSelectedBackground: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val selectedBackground = isSelected && showSelectedBackground
    ShadowedIconButton(
        modifier = modifier.semantics { selected = isSelected },
        onClick = onClick,
        enabled = enabled,
        pressedAlpha = pressedAlpha,
        dimOnPress = !selectedBackground,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .then(
                    if (selectedBackground) Modifier.graphicsLayer {
                        // Keep the glyph cutout inside the button background.
                        compositingStrategy = CompositingStrategy.Offscreen
                    } else Modifier
                )
                .background(if (selectedBackground) Color.White else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            SfIcon(
                systemName = systemName,
                contentDescription = contentDescription,
                modifier = if (selectedBackground) Modifier.graphicsLayer {
                    blendMode = BlendMode.DstOut
                    compositingStrategy = CompositingStrategy.Offscreen
                } else Modifier,
                tint = Color.White,
                size = iconSize,
                weight = iconWeight,
            )
        }
    }
}

@Composable
fun ShadowedIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pressedAlpha: Float = 0.3f,
    dimOnPress: Boolean = true,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = modifier
            .size(48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                alpha = if (isPressed && dimOnPress) pressedAlpha else 1f
            }
        ) {
            content()
        }
    }
}
