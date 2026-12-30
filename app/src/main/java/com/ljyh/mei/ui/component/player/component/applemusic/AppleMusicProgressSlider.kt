package com.ljyh.mei.ui.component.player.component.applemusic

import android.graphics.Paint
import android.view.KeyEvent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljyh.mei.constants.ProgressBarStyle
import com.ljyh.mei.source.api.TrackRefCodec
import com.ljyh.mei.ui.component.player.component.PlayerQualityDropdown
import com.ljyh.mei.ui.component.player.component.playerRailClock
import com.ljyh.mei.ui.component.player.component.rememberAutoMixRailGlow
import com.ljyh.mei.ui.component.sheet.LocalPlayerSheet
import com.ljyh.mei.ui.component.utils.rememberLifecycleStarted
import com.ljyh.mei.ui.local.LocalPlayerConnection
import com.ljyh.mei.ui.theme.LocalInterfaceLetterSpacing
import com.ljyh.mei.utils.TimeUtils.makeTimeString
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

private val autoMixGlowRadius = 4.dp
private val autoMixGlowOutsets = (autoMixGlowRadius * 2).let {
    LayerOutsets(left = it, top = it, right = it, bottom = it)
}
private val notesRailOutsets = LayerOutsets(left = 10.dp, top = 20.dp, right = 10.dp, bottom = 6.dp)
private val haloRailOutsets = LayerOutsets(left = 8.dp, top = 8.dp, right = 8.dp, bottom = 8.dp)

// Cap subtle progress effect pacing (~50fps) to cut additive FBO re-compositing on 120Hz displays.
private const val EFFECT_FRAME_STEP_NS = 20_000_000L

@Stable
private class ProgressEffectClock {
    var timeSec by mutableFloatStateOf(0f)
}

@Composable
internal fun AppleMusicProgressSlider(
    position: Long,
    duration: Long,
    onPositionChange: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onTrackTopChanged: ((Float) -> Unit)? = null,
    onQualityMenuVisibilityChanged: (Boolean) -> Unit = {},
    viewportBounds: Rect? = null,
    isPlaying: Boolean = false,
    progressBarStyle: ProgressBarStyle = ProgressBarStyle.LINEAR,
) {
    val playerConnection = LocalPlayerConnection.current
    val mediaMetadata = playerConnection?.mediaMetadata?.collectAsStateWithLifecycle()?.value
    val qualityMediaId = mediaMetadata?.trackRef?.let(TrackRefCodec::mediaId)
    val musicQuality = playerConnection?.currentMusicQuality?.collectAsStateWithLifecycle()?.value
    val availableQualities = playerConnection?.availableMusicQualities?.collectAsStateWithLifecycle()?.value.orEmpty()
    val isLoadingQualities = playerConnection?.isLoadingMusicQualities?.collectAsStateWithLifecycle()?.value ?: false
    val localPlaybackInfo = playerConnection?.localPlaybackInfo?.collectAsStateWithLifecycle()?.value
    val isPlayingLocalSource = playerConnection?.isPlayingLocalSource?.collectAsStateWithLifecycle()?.value ?: false
    val rail = playerRailClock(position, duration, qualityMediaId)
    val drag = remember(rail.seekSession) { AppleMusicSeekGesture() }
    val previewFraction = drag.fraction
    var pointerPressed by remember(rail.seekSession) { mutableStateOf(false) }
    var pendingSeek by remember(rail.seekSession) { mutableStateOf<Long?>(null) }
    val displayDuration = rail.durationMs
    val durationValid = displayDuration > 0L
    val onSeek by rememberUpdatedState(onPositionChange)
    val layoutDirection = LocalLayoutDirection.current
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val railGlow = rememberAutoMixRailGlow()
    val haptics = LocalHapticFeedback.current
    val pressed = rail.seekEnabled && pointerPressed

    // Pause effect animations immediately during sheet drag/collapse, popup/dialog focus, pause, or backgrounding.
    val sheet = LocalPlayerSheet.current
    val lifecycleStarted by rememberLifecycleStarted()
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val sheetSettled by remember(sheet) {
        derivedStateOf { sheet == null || (sheet.state.isExpanded && !sheet.isTransitioning) }
    }
    val shouldAnimateEffect = progressBarStyle != ProgressBarStyle.MINIMAL &&
        isPlaying && lifecycleStarted && windowFocused && sheetSettled && !pressed
    val effectClock = remember { ProgressEffectClock() }
    LaunchedEffect(shouldAnimateEffect) {
        if (!shouldAnimateEffect) return@LaunchedEffect
        var lastNanos = 0L
        var lastPublishNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L && frameNanos - lastPublishNanos >= EFFECT_FRAME_STEP_NS) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.08f)
                    val next = effectClock.timeSec + dt
                    effectClock.timeSec = if (next >= 600f) next - 600f else next
                    lastNanos = frameNanos
                    lastPublishNanos = frameNanos
                } else if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    lastPublishNanos = frameNanos
                }
            }
        }
    }
    val effectIntensity = animateFloatAsState(
        targetValue = if (shouldAnimateEffect) 1f else 0f,
        animationSpec = tween(durationMillis = 240),
        label = "ProgressEffectIntensity",
    )

    // Flamingo animates each property separately, with its native completion threshold.
    val scale = animateFloatAsState(
        if (pressed) 1.05f else 1f,
        spring(dampingRatio = 0.6f, stiffness = 200f), label = "AppleMusicProgressScale",
    )
    val opacity = animateFloatAsState(
        if (pressed) 0.62f else 0.45f,
        spring(dampingRatio = 0.6f, stiffness = 200f), label = "AppleMusicProgressOpacity",
    )
    val trackOpacity = animateFloatAsState(
        if (pressed) 0.8f else 0.6f,
        spring(dampingRatio = 0.6f, stiffness = 200f), label = "AppleMusicTrackOpacity",
    )
    val thickness = animateDpAsState(
        if (pressed) 12.dp else 7.dp,
        spring(dampingRatio = 0.6f, stiffness = 200f), label = "AppleMusicProgressThickness",
    )
    val density = LocalDensity.current
    val glowPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            setShadowLayer(with(density) { autoMixGlowRadius.toPx() }, 0f, 0f, android.graphics.Color.WHITE)
        }
    }
    // Pre-allocated Path & Stroke reused across frames (zero allocations inside Canvas).
    val auxPath = remember { Path() }
    val noteFlagStroke = remember(density) {
        Stroke(width = with(density) { 1.35.dp.toPx() }, cap = StrokeCap.Round)
    }

    var trackCenterInRoot by remember { mutableStateOf<Float?>(null) }
    val trackTopListener by rememberUpdatedState(onTrackTopChanged)
    if (onTrackTopChanged != null) LaunchedEffect(density) {
        snapshotFlow {
            trackCenterInRoot?.let { center ->
                center - with(density) { thickness.value.toPx() } * scale.value / 2f
            }
        }.filterNotNull().distinctUntilChanged().collect { trackTopListener?.invoke(it) }
    }
    LaunchedEffect(pendingSeek) {
        if (pendingSeek != null) {
            // Hold the new position until the playback clock acknowledges the seek.
            delay(1000)
            pendingSeek = null
        }
    }
    val waitingFraction = pendingSeek?.takeIf { abs(rail.positionMs - it) > 1000L }
        ?.let { if (durationValid) it.toFloat() / displayDuration else null }
    val fraction = if (durationValid) {
        previewFraction ?: waitingFraction ?: (rail.positionMs.toDouble() / displayDuration).toFloat().coerceIn(0f, 1f)
    } else 0f
    val displayPosition = if (durationValid) {
        ((previewFraction ?: waitingFraction)?.let { (it * displayDuration.toDouble()).roundToLong() }
            ?: rail.positionMs).coerceIn(0L, displayDuration)
    } else if (rail.showingIncoming) rail.positionMs else 0L
    fun seekToFraction(value: Float): Boolean {
        if (!rail.canCommitSeek()) return false
        val target = (value.coerceIn(0f, 1f) * displayDuration.toDouble()).roundToLong().coerceIn(0L, displayDuration)
        pendingSeek = target
        onSeek(target)
        return true
    }

    val petConfig = com.ljyh.mei.ui.screen.pet.rememberPetConfig()
    Column(modifier) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(if (petConfig.enabled) 36.dp else 20.dp),
        ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(20.dp)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    if (rail.seekEnabled) setProgress { value -> seekToFraction(value) }
                    else disabled()
                }
                .onKeyEvent { event ->
                    if (!rail.seekEnabled || event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) false
                    else {
                        val direction = if (isRtl) -1f else 1f
                        val target = when (event.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> fraction - 0.05f * direction
                            KeyEvent.KEYCODE_DPAD_RIGHT -> fraction + 0.05f * direction
                            KeyEvent.KEYCODE_MOVE_HOME -> 0f
                            KeyEvent.KEYCODE_MOVE_END -> 1f
                            else -> return@onKeyEvent false
                        }
                        seekToFraction(target)
                    }
                }
                .focusable(enabled = rail.seekEnabled)
                .pointerInput(rail.seekSession, displayDuration) {
                    if (!rail.seekEnabled) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        pointerPressed = true
                        try {
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                            } while (event.changes.any { it.pressed })
                        } finally {
                            pointerPressed = false
                        }
                    }
                }
                .pointerInput(rail.seekSession, displayDuration, isRtl) {
                    if (!rail.seekEnabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { start ->
                            pendingSeek = null
                            drag.start(start.x, size.width.toFloat(), isRtl)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            drag.update(change.position.x, size.width.toFloat(), isRtl)
                        },
                        onDragEnd = {
                            drag.finish()?.let {
                                if (seekToFraction(it)) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        },
                        onDragCancel = drag::cancel,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .onGloballyPositioned {
                        // AnimatedVisibility can clip the entering rail completely. Its
                        // visible bounds then collapse to zero, unlike its actual position.
                        trackCenterInRoot = it.localToRoot(Offset(0f, it.size.height / 2f)).y
                    }
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                        alpha = trackOpacity.value.coerceIn(0f, 1f)
                        outsets = when {
                            progressBarStyle == ProgressBarStyle.LINEAR && effectIntensity.value > 0.01f -> notesRailOutsets
                            progressBarStyle != ProgressBarStyle.MINIMAL && effectIntensity.value > 0.01f -> haloRailOutsets
                            railGlow.value > 0f -> autoMixGlowOutsets
                            else -> LayerOutsets.Zero
                        }
                    },
            ) {
                val trackHeight = thickness.value.toPx().coerceIn(0f, size.height)
                val top = (size.height - trackHeight) / 2f
                val centerY = size.height / 2f
                val radius = trackHeight / 2f
                val corner = CornerRadius(radius, radius)
                val clampedFraction = fraction.coerceIn(0f, 1f)
                val activeWidth = size.width * clampedFraction
                val activeLeft = if (isRtl) size.width - activeWidth else 0f
                val headX = if (isRtl) size.width - activeWidth else activeWidth
                val glow = railGlow.value

                if (glow > 0f && activeWidth > 0f) {
                    glowPaint.alpha = (glow * 0.45f * 255).toInt()
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawRoundRect(
                            activeLeft, top, activeLeft + activeWidth, top + trackHeight,
                            radius, radius, glowPaint,
                        )
                    }
                }

                if (progressBarStyle == ProgressBarStyle.MINIMAL) {
                    drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(0f, top), Size(size.width, trackHeight), corner)
                    if (activeWidth > 0f) {
                        drawRoundRect(Color.White, Offset(activeLeft, top), Size(activeWidth, trackHeight), corner)
                    }
                    return@Canvas
                }

                val intensity = effectIntensity.value
                val timeSec = if (intensity > 0.01f) effectClock.timeSec else 0f

                when (progressBarStyle) {
                    ProgressBarStyle.LINEAR -> drawLinearNotesTrack(
                        notePath = auxPath,
                        flagStroke = noteFlagStroke,
                        top = top,
                        centerY = centerY,
                        trackHeight = trackHeight,
                        radius = radius,
                        corner = corner,
                        activeLeft = activeLeft,
                        activeWidth = activeWidth,
                        headX = headX,
                        timeSec = timeSec,
                        intensity = intensity,
                    )

                    ProgressBarStyle.NEON_GLOW -> drawNeonGlowTrack(
                        top = top,
                        centerY = centerY,
                        trackHeight = trackHeight,
                        radius = radius,
                        corner = corner,
                        activeLeft = activeLeft,
                        activeWidth = activeWidth,
                        headX = headX,
                        timeSec = timeSec,
                        intensity = intensity,
                    )

                    ProgressBarStyle.SPECTRUM -> drawSpectrumBarsTrack(
                        centerY = centerY,
                        trackHeight = trackHeight,
                        fraction = clampedFraction,
                        isRtl = isRtl,
                        timeSec = timeSec,
                        intensity = intensity,
                    )

                    ProgressBarStyle.STARLIGHT -> drawStarlightTrack(
                        starPath = auxPath,
                        centerY = centerY,
                        trackHeight = trackHeight,
                        activeLeft = activeLeft,
                        activeWidth = activeWidth,
                        headX = headX,
                        isRtl = isRtl,
                        timeSec = timeSec,
                        intensity = intensity,
                    )

                    ProgressBarStyle.MINIMAL -> Unit
                }
            }
        }

        com.ljyh.mei.ui.screen.pet.PetProgressThumb(
            config = petConfig, fraction = fraction, running = isPlaying, trackWidth = maxWidth,
            size = 32.dp,
        )
        }
        val textStyle = MaterialTheme.typography.labelSmall.copy(
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = LocalInterfaceLetterSpacing.current,
        )
        val timeTextStyle = textStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Box(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 1.dp)
                .heightIn(min = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    alpha = opacity.value.coerceIn(0f, 1f)
                },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = makeTimeString(displayPosition),
                    style = timeTextStyle,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (durationValid) "-${makeTimeString(displayDuration - displayPosition)}" else "-:--",
                    style = timeTextStyle,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
            }
            val onQualityMenuOpened = remember(playerConnection) { { playerConnection?.refreshAvailableMusicQualities() ?: Unit } }
            val onQualityPicked = remember(playerConnection) { { q: com.ljyh.mei.constants.MusicQuality -> playerConnection?.changeQuality(q) ?: Unit } }
            val onLocalPicked = remember(playerConnection) { { playerConnection?.useLocalSource() ?: Unit } }
            PlayerQualityDropdown(
                quality = musicQuality,
                mediaId = qualityMediaId,
                availableQualities = availableQualities,
                isLoading = isLoadingQualities,
                localPlaybackInfo = localPlaybackInfo,
                isPlayingLocalSource = isPlayingLocalSource,
                onMenuOpened = onQualityMenuOpened,
                onQualitySelected = onQualityPicked,
                onLocalSourceSelected = onLocalPicked,
                onMenuVisibilityChanged = onQualityMenuVisibilityChanged,
                viewportBounds = viewportBounds,
                style = textStyle.copy(fontSize = 11.sp),
                color = Color.White.copy(alpha = 0.45f),
                backgroundColor = Color(0x14FFFFFF),
                cornerRadius = 5.dp,
            )
        }
    }
}

/** Zero-allocation straight capsule bar with subtle gliding highlight and 3 floating vector notes. */
private fun DrawScope.drawLinearNotesTrack(
    notePath: Path,
    flagStroke: Stroke,
    top: Float,
    centerY: Float,
    trackHeight: Float,
    radius: Float,
    corner: CornerRadius,
    activeLeft: Float,
    activeWidth: Float,
    headX: Float,
    timeSec: Float,
    intensity: Float,
) {
    drawRoundRect(Color.White.copy(alpha = 0.42f), Offset(0f, top), Size(size.width, trackHeight), corner)
    if (activeWidth > 0f) {
        drawRoundRect(Color.White.copy(alpha = 0.92f), Offset(activeLeft, top), Size(activeWidth, trackHeight), corner)
        if (intensity > 0.01f && activeWidth > trackHeight * 2.5f) {
            val shimmerWidth = (activeWidth * 0.22f).coerceIn(trackHeight * 1.6f, 44.dp.toPx())
            val sweep = (timeSec * 0.45f) % 1f
            val sx = activeLeft + (activeWidth - shimmerWidth) * sweep
            drawRoundRect(
                color = Color.White.copy(alpha = 0.32f * intensity * sin(sweep * PI.toFloat())),
                topLeft = Offset(sx, top),
                size = Size(shimmerWidth, trackHeight),
                cornerRadius = corner,
            )
        }
    }

    if (intensity <= 0.01f || size.width <= 0f) return

    val edgeX = headX.coerceIn(radius, (size.width - radius).coerceAtLeast(radius))
    val pulse = 0.72f + 0.28f * sin(timeSec * 5f)
    drawCircle(
        color = Color.White.copy(alpha = 0.32f * intensity * pulse),
        radius = trackHeight * 0.82f,
        center = Offset(edgeX, centerY),
    )

    val maxRise = 18.dp.toPx()
    val sway = 6.dp.toPx()
    val baseSize = 5.8.dp.toPx()
    val margin = 8.dp.toPx()
    val maxX = (size.width - margin).coerceAtLeast(margin)
    for (i in 0 until 3) {
        val life = ((timeSec / 2.4f) + i * 0.3333f) % 1f
        val fade = ((life / 0.18f).coerceAtMost(1f) * ((1f - life) / 0.38f).coerceAtMost(1f) * 0.9f * intensity)
        if (fade <= 0.02f) continue
        val rise = 1f - (1f - life) * (1f - life)
        val dir = if (i % 2 == 0) 1f else -1f
        val nx = (edgeX + sin(life * 5f + i * 1.4f) * sway * dir + (i - 1) * 3.dp.toPx()).coerceIn(margin, maxX)
        val ny = top - 2.dp.toPx() - rise * maxRise
        val unit = baseSize * (0.75f + 0.3f * sin(life * PI.toFloat()))
        drawMusicNote(notePath, flagStroke, nx, ny, unit, Color.White.copy(alpha = fade), beamed = i == 1)
    }
}

private fun DrawScope.drawMusicNote(
    path: Path,
    flagStroke: Stroke,
    cx: Float,
    cy: Float,
    unit: Float,
    color: Color,
    beamed: Boolean,
) {
    val stemWidth = (unit * 0.2f).coerceAtLeast(1.2f)
    if (!beamed) {
        val hw = unit * 0.72f
        val hh = unit * 0.52f
        drawOval(color, Offset(cx - hw * 0.55f, cy - hh * 0.5f), Size(hw, hh))
        val sx = cx + hw * 0.12f
        val sy = cy - unit * 1.3f
        drawLine(color, Offset(sx, cy), Offset(sx, sy), stemWidth, StrokeCap.Round)
        path.rewind()
        path.moveTo(sx, sy)
        path.quadraticTo(sx + unit * 0.72f, sy + unit * 0.24f, sx + unit * 0.52f, sy + unit * 0.82f)
        drawPath(path, color, style = flagStroke)
    } else {
        val hw = unit * 0.6f
        val hh = unit * 0.44f
        val dx = unit * 0.48f
        val lx = cx - dx
        val ly = cy + unit * 0.08f
        val rx = cx + dx
        val ry = cy - unit * 0.1f
        drawOval(color, Offset(lx - hw * 0.5f, ly - hh * 0.5f), Size(hw, hh))
        drawOval(color, Offset(rx - hw * 0.5f, ry - hh * 0.5f), Size(hw, hh))
        val lsx = lx + hw * 0.26f
        val rsx = rx + hw * 0.26f
        val lty = ly - unit * 1.15f
        val rty = ry - unit * 1.15f
        drawLine(color, Offset(lsx, ly), Offset(lsx, lty), stemWidth, StrokeCap.Round)
        drawLine(color, Offset(rsx, ry), Offset(rsx, rty), stemWidth, StrokeCap.Round)
        drawLine(color, Offset(lsx, lty), Offset(rsx, rty), stemWidth * 1.5f, StrokeCap.Round)
    }
}

/** Pure GPU soft-halo neon rail (zero CPU blur, zero Brush allocations). */
private fun DrawScope.drawNeonGlowTrack(
    top: Float,
    centerY: Float,
    trackHeight: Float,
    radius: Float,
    corner: CornerRadius,
    activeLeft: Float,
    activeWidth: Float,
    headX: Float,
    timeSec: Float,
    intensity: Float,
) {
    val breathe = 0.75f + 0.25f * sin(timeSec * 3.4f)
    if (activeWidth > 1f) {
        val haloPad = 3.dp.toPx() * (0.7f + 0.3f * intensity * breathe)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.16f + 0.12f * intensity * breathe),
            topLeft = Offset((activeLeft - haloPad).coerceAtLeast(0f), top - haloPad),
            size = Size((activeWidth + haloPad * 2f).coerceAtMost(size.width), trackHeight + haloPad * 2f),
            cornerRadius = CornerRadius(radius + haloPad, radius + haloPad),
        )
    }
    drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(0f, top), Size(size.width, trackHeight), corner)
    if (activeWidth > 0f) {
        drawRoundRect(Color.White.copy(alpha = 0.94f), Offset(activeLeft, top), Size(activeWidth, trackHeight), corner)
    }
    val orbX = headX.coerceIn(radius, (size.width - radius).coerceAtLeast(radius))
    drawCircle(
        color = Color.White.copy(alpha = 0.26f * (0.4f + 0.6f * intensity)),
        radius = trackHeight * (0.85f + 0.2f * intensity * breathe),
        center = Offset(orbX, centerY),
    )
    drawCircle(Color.White, radius = trackHeight * 0.6f, center = Offset(orbX, centerY))
}

/** Segmented vertical pill equalizer bars. */
private fun DrawScope.drawSpectrumBarsTrack(
    centerY: Float,
    trackHeight: Float,
    fraction: Float,
    isRtl: Boolean,
    timeSec: Float,
    intensity: Float,
) {
    if (size.width <= 0f) return
    val stepPx = 7.dp.toPx()
    val barCount = (size.width / stepPx).toInt().coerceIn(20, 48)
    val slotWidth = size.width / barCount
    val barWidth = (slotWidth * 0.54f).coerceIn(2.dp.toPx(), 4.2.dp.toPx())
    val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
    val maxH = (trackHeight * 1.8f).coerceAtLeast(10.dp.toPx())
    val minH = (trackHeight * 0.5f).coerceAtLeast(3.dp.toPx())
    val span = maxH - minH

    for (i in 0 until barCount) {
        val normalized = (i + 0.5f) / barCount
        val logicalPos = if (isRtl) 1f - normalized else normalized
        val isPlayed = logicalPos <= fraction
        val headBoost = (1f - (abs(logicalPos - fraction) * 10f).coerceIn(0f, 1f))
        val env = 0.42f + 0.34f * abs(sin(i * 0.68f + 0.4f)) + 0.24f * abs(cos(i * 1.25f))
        val wave = if (intensity > 0.01f) {
            0.5f + 0.5f * sin(timeSec * (if (isPlayed) 5.2f else 2.2f) - i * 0.5f)
        } else env
        val factor = (1f - intensity) * env + intensity * (env * 0.55f + wave * 0.45f)
        val h = (minH + span * (factor * 0.85f + headBoost * 0.25f)).coerceIn(minH, maxH)
        val x = i * slotWidth + (slotWidth - barWidth) / 2f
        val alpha = if (isPlayed) (0.86f + 0.14f * headBoost).coerceAtMost(1f) else 0.32f
        drawRoundRect(Color.White.copy(alpha = alpha), Offset(x, centerY - h / 2f), Size(barWidth, h), corner)
    }
}

/** Dotted starlight rail with glowing active line and 4-point star playhead (zero Brush allocations). */
private fun DrawScope.drawStarlightTrack(
    starPath: Path,
    centerY: Float,
    trackHeight: Float,
    activeLeft: Float,
    activeWidth: Float,
    headX: Float,
    isRtl: Boolean,
    timeSec: Float,
    intensity: Float,
) {
    val dotSpacing = 8.dp.toPx()
    val dotCount = (size.width / dotSpacing).toInt().coerceAtLeast(1)
    val dotRadius = (trackHeight * 0.22f).coerceIn(1.3.dp.toPx(), 2.4.dp.toPx())
    for (i in 0..dotCount) {
        val x = (i * dotSpacing).coerceAtMost(size.width)
        val unplayed = if (isRtl) x < headX else x > headX
        if (!unplayed) continue
        val twinkle = if (intensity > 0.01f) 0.68f + 0.32f * sin(timeSec * 3f + i * 1.15f) else 1f
        drawCircle(Color.White.copy(alpha = 0.36f * twinkle), dotRadius, Offset(x, centerY))
    }

    val slimH = (trackHeight * 0.7f).coerceAtLeast(3.5.dp.toPx())
    val slimR = slimH / 2f
    if (activeWidth > 0.5f) {
        drawRoundRect(
            color = Color.White.copy(alpha = 0.9f),
            topLeft = Offset(activeLeft, centerY - slimR),
            size = Size(activeWidth, slimH),
            cornerRadius = CornerRadius(slimR, slimR),
        )
    }

    val starX = headX.coerceIn(slimR, (size.width - slimR).coerceAtLeast(slimR))
    val starOuter = (trackHeight * 0.84f).coerceAtLeast(5.2.dp.toPx()) * (1f + 0.12f * intensity * sin(timeSec * 4.5f))
    val starInner = starOuter * 0.34f
    drawCircle(Color.White.copy(alpha = 0.24f + 0.12f * intensity), starOuter * 1.15f, Offset(starX, centerY))

    starPath.rewind()
    for (p in 0 until 8) {
        val angle = (p * PI / 4.0).toFloat() + timeSec * 0.45f * intensity
        val r = if (p % 2 == 0) starOuter else starInner
        val px = starX + cos(angle) * r
        val py = centerY + sin(angle) * r
        if (p == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
    }
    starPath.close()
    drawPath(starPath, Color.White)
}

/** Map the finger to the full rail, with no Material thumb inset or endpoint gap. */
internal fun appleMusicSeekFraction(x: Float, width: Float, isRtl: Boolean): Float {
    if (width <= 0f || !width.isFinite() || !x.isFinite()) return 0f
    val fraction = (x / width).coerceIn(0f, 1f)
    return if (isRtl) 1f - fraction else fraction
}

/** Own one drag preview; only a completed drag may produce a seek. */
internal class AppleMusicSeekGesture {
    var fraction by mutableStateOf<Float?>(null)
        private set

    fun start(x: Float, width: Float, isRtl: Boolean) {
        fraction = appleMusicSeekFraction(x, width, isRtl)
    }

    fun update(x: Float, width: Float, isRtl: Boolean) {
        if (fraction != null) fraction = appleMusicSeekFraction(x, width, isRtl)
    }

    fun finish(): Float? = fraction.also { fraction = null }

    fun cancel() {
        fraction = null
    }
}
