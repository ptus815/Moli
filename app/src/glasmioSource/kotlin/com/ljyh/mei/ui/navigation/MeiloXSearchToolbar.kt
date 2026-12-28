package com.ljyh.mei.ui.navigation

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import io.github.neoruaa.glasmio.scaffold.GlasmioAdaptiveNavigationDefaults
import io.github.neoruaa.glasmio.scaffold.glasmioHorizontalContentPadding
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioSearchTransition
import io.github.neoruaa.glasmio.ui.LocalGlasmioFloatingSearchToolbar
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import io.github.neoruaa.glasmio.core.LocalGlassDimensions
import io.github.neoruaa.glasmio.ui.GlasmioSearchToolbar

@Composable
internal fun searchToolbarSurfaceHeight(): Dp = LocalGlassDimensions.current.iconButtonSize

@Composable
internal fun rememberMeiloXSearchProgress(visible: Boolean): State<Float> =
    rememberGlasmioSearchTransition(visible).progressState

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberMeiloXSearchSideMargin(): Density.() -> Dp {
    val ime = WindowInsets.ime
    val source = WindowInsets.imeAnimationSource
    val target = WindowInsets.imeAnimationTarget
    return remember(ime, source, target) {
        { floatingSearchSideMargin(ime.getBottom(this), source.getBottom(this), target.getBottom(this)) }
    }
}

@Composable
internal fun MeiloXSearchToolbar(
    visible: Boolean,
    progress: State<Float>,
    sideMargin: Density.() -> Dp,
    sourceBounds: androidx.compose.runtime.State<androidx.compose.ui.geometry.Rect?>,
    horizontal: Boolean,
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    onSearch: (String) -> Unit,
    onCancel: () -> Unit,
    cancelLabel: String,
    placeholder: String,
    focusRequester: FocusRequester,
    autoFocus: Boolean,
    topAligned: Boolean,
    modifier: Modifier,
) {
    // Keep MeiloX's result list and player insets outside Glasmio's search bar layer.
    val controlHeight = searchToolbarSurfaceHeight()
    var sourceBoundsInWindow by remember(topAligned, horizontal) { mutableStateOf<Rect?>(null) }
    LaunchedEffect(visible, topAligned, horizontal) {
        if (visible && !topAligned) {
            sourceBoundsInWindow = sourceBounds.value
            withFrameNanos { }
            sourceBounds.value?.let { sourceBoundsInWindow = it }
        }
    }
    if (!visible && progress.value <= 0f) return
    val direction = LocalLayoutDirection.current
    val sidePadding = if (!topAligned) {
        val insets = if (horizontal) {
            Modifier.padding(glasmioHorizontalContentPadding())
        } else {
            Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
        }
        insets.layout { measurable, constraints ->
            // Track the same inset frames as the toolbar's bottom padding.
            val margin = sideMargin(this).roundToPx().coerceAtMost(constraints.maxWidth / 2)
            val child = measurable.measure(constraints.offset(horizontal = -2 * margin))
            layout(child.width + 2 * margin, child.height) { child.place(margin, 0) }
        }
    } else Modifier.padding(glasmioHorizontalContentPadding(PaddingValues(horizontal = 8.dp)))
    var toolbarOriginInWindow by remember { mutableStateOf<Offset?>(null) }
    val source = sourceBoundsInWindow?.takeIf {
        it.width > 0f && it.height > 0f &&
            it.left.isFinite() && it.top.isFinite() && it.right.isFinite() && it.bottom.isFinite()
    }
    Box(modifier.then(sidePadding)) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .onGloballyPositioned { toolbarOriginInWindow = it.positionInWindow() }
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .layout { measurable, constraints ->
                    val targetHeight = controlHeight.roundToPx()
                    val maxWidth = constraints.maxWidth
                    val startWidth = source?.width ?: targetHeight.toFloat()
                    val startHeight = source?.height ?: targetHeight.toFloat()
                    val fraction = progress.value.coerceIn(0f, 1f)
                    val width = (startWidth + (maxWidth - startWidth) * fraction)
                        .roundToInt().coerceIn(1, maxWidth.coerceAtLeast(1))
                    val height = (startHeight + (targetHeight - startHeight) * fraction).roundToInt().coerceAtLeast(1)
                    val envelopeHeight = maxOf(targetHeight, startHeight.roundToInt())
                    val origin = toolbarOriginInWindow
                    val startX = if (source != null && origin != null) source.left - origin.x
                    else if (direction == LayoutDirection.Ltr) maxWidth - startWidth else 0f
                    val startBottom = if (source != null && origin != null) source.bottom - origin.y
                    else envelopeHeight.toFloat()
                    val x = (startX * (1f - fraction)).roundToInt()
                    val bottom = (startBottom + (envelopeHeight - startBottom) * fraction).roundToInt()
                    val placeable = measurable.measure(Constraints.fixed(width, height))
                    layout(maxWidth, envelopeHeight) { placeable.place(x, bottom - height) }
                },
        ) {
            ProvideFloatingSearchToolbarStyle(floating = !topAligned) {
                GlasmioSearchToolbar(
                    query = query,
                    onQueryChange = onQueryChange,
                    onSearch = onSearch,
                    onCancel = onCancel,
                    cancelLabel = cancelLabel,
                    placeholder = placeholder,
                    focusRequester = focusRequester,
                    autoFocus = visible && autoFocus,
                    morphProgress = progress.value,
                    glassFusion = !topAligned,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

internal fun floatingSearchSideMargin(imeBottom: Int, sourceBottom: Int, targetBottom: Int): Dp {
    val resting = GlasmioAdaptiveNavigationDefaults.PortraitLayoutSideMargin
    val keyboard = 8.dp
    if (imeBottom <= 0) return resting
    if (minOf(sourceBottom, targetBottom) > 0) return keyboard
    val fullHeight = maxOf(sourceBottom, targetBottom, 1)
    val fraction = (imeBottom.toFloat() / fullHeight).coerceAtMost(1f)
    return resting + (keyboard - resting) * fraction
}

// GlasmioSearchToolbar reads floating-bar styling only from LocalGlasmioFloatingSearchToolbar.
@SuppressLint("RestrictedApi")
@Composable
private fun ProvideFloatingSearchToolbarStyle(
    floating: Boolean,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalGlasmioFloatingSearchToolbar provides floating, content = content)
}
