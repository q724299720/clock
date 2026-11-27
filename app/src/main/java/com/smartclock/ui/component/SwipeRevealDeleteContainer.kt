package com.smartclock.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class SwipeRevealValue {
    Closed,
    Revealed
}

internal data class DeleteActionVisuals(
    val translationFraction: Float,
    val alpha: Float,
    val scale: Float
)

internal object SwipeRevealMotion {
    fun visualOffset(rawOffset: Float, revealWidthPx: Float): Float {
        if (revealWidthPx <= 0f) return 0f
        return rawOffset.coerceIn(-revealWidthPx, 0f)
    }

    fun revealProgress(visualOffset: Float, revealWidthPx: Float): Float {
        if (revealWidthPx <= 0f) return 0f
        return (-visualOffset / revealWidthPx).coerceIn(0f, 1f)
    }

    fun deleteActionVisuals(progress: Float): DeleteActionVisuals {
        val clampedProgress = progress.coerceIn(0f, 1f)
        return DeleteActionVisuals(
            translationFraction = 1f - clampedProgress,
            alpha = 0.35f + 0.65f * clampedProgress,
            scale = 0.92f + 0.08f * clampedProgress
        )
    }

    fun shouldForceClose(
        isRevealed: Boolean,
        enabled: Boolean,
        isDeleting: Boolean,
        isClosed: Boolean
    ): Boolean = (!isRevealed || !enabled || isDeleting) && !isClosed
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SwipeRevealDeleteContainer(
    itemId: Long,
    isRevealed: Boolean,
    anyItemRevealed: Boolean,
    enabled: Boolean,
    onRevealRequest: (Long?) -> Unit,
    onForegroundClick: () -> Unit,
    onForegroundLongClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    foreground: @Composable (Modifier) -> Unit
) {
    val revealWidth = 88.dp
    val density = LocalDensity.current
    val revealWidthPx = with(density) { revealWidth.toPx() }
    val deleteStartOffsetPx = with(density) { 28.dp.toPx() }
    val velocityThresholdPx = with(density) { 220.dp.toPx() }
    val scope = rememberCoroutineScope()
    val currentIsRevealed by rememberUpdatedState(isRevealed)
    val currentOnRevealRequest by rememberUpdatedState(onRevealRequest)
    val currentOnDelete by rememberUpdatedState(onDelete)
    var isDeleting by remember(itemId) { mutableStateOf(false) }
    var exitVisible by remember(itemId) { mutableStateOf(true) }
    val beginDelete = {
        if (!isDeleting) {
            isDeleting = true
            exitVisible = false
            currentOnRevealRequest(null)
        }
    }
    val revealState = remember(itemId) {
        AnchoredDraggableState(
            initialValue = SwipeRevealValue.Closed,
            positionalThreshold = { distance -> distance * 0.38f },
            velocityThreshold = { velocityThresholdPx },
            animationSpec = spring(
                dampingRatio = 0.84f,
                stiffness = 520f
            )
        )
    }

    SideEffect {
        revealState.updateAnchors(
            DraggableAnchors {
                SwipeRevealValue.Closed at 0f
                SwipeRevealValue.Revealed at -revealWidthPx
            }
        )
    }

    LaunchedEffect(isRevealed, enabled, isDeleting) {
        if (
            SwipeRevealMotion.shouldForceClose(
                isRevealed = isRevealed,
                enabled = enabled,
                isDeleting = isDeleting,
                isClosed = revealState.currentValue == SwipeRevealValue.Closed
            )
        ) {
            revealState.animateTo(SwipeRevealValue.Closed)
        }
    }

    LaunchedEffect(revealState, itemId) {
        snapshotFlow { revealState.currentValue }
            .distinctUntilChanged()
            .collect { value ->
                when (value) {
                    SwipeRevealValue.Revealed -> currentOnRevealRequest(itemId)
                    SwipeRevealValue.Closed -> if (currentIsRevealed) currentOnRevealRequest(null)
                }
            }
    }

    LaunchedEffect(isDeleting) {
        if (isDeleting) {
            delay(340L)
            currentOnDelete()
        }
    }

    AnimatedVisibility(
        visible = exitVisible,
        modifier = modifier.fillMaxWidth(),
        exit = slideOutHorizontally(
            animationSpec = tween(durationMillis = 160),
            targetOffsetX = { -it }
        ) + fadeOut(
            animationSpec = tween(durationMillis = 160)
        ) + shrinkVertically(
            animationSpec = tween(durationMillis = 180, delayMillis = 160),
            shrinkTowards = Alignment.Top,
            clip = true
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(start = 48.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(revealWidth)
                        .clickable(
                            enabled = enabled && isRevealed && !isDeleting,
                            onClick = beginDelete
                        ),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.error,
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val rawOffset = revealState.offset.takeIf { !it.isNaN() } ?: 0f
                                val visualOffset = SwipeRevealMotion.visualOffset(rawOffset, revealWidthPx)
                                val progress = SwipeRevealMotion.revealProgress(visualOffset, revealWidthPx)
                                val deleteVisuals = SwipeRevealMotion.deleteActionVisuals(progress)
                                translationX = deleteStartOffsetPx * deleteVisuals.translationFraction
                                alpha = deleteVisuals.alpha
                                scaleX = deleteVisuals.scale
                                scaleY = deleteVisuals.scale
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null
                        )
                        Text(
                            text = "删除",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            foreground(
                Modifier
                    .fillMaxWidth()
                    .offset {
                        val rawOffset = revealState.offset.takeIf { !it.isNaN() } ?: 0f
                        IntOffset(SwipeRevealMotion.visualOffset(rawOffset, revealWidthPx).roundToInt(), 0)
                    }
                    .anchoredDraggable(
                        state = revealState,
                        orientation = Orientation.Horizontal,
                        enabled = enabled && !isDeleting
                    )
                    .combinedClickable(
                        enabled = !isDeleting,
                        onClick = {
                            if (anyItemRevealed) {
                                onRevealRequest(null)
                                scope.launch { revealState.animateTo(SwipeRevealValue.Closed) }
                            } else {
                                onForegroundClick()
                            }
                        },
                        onLongClick = {
                            if (anyItemRevealed) {
                                onRevealRequest(null)
                                scope.launch { revealState.animateTo(SwipeRevealValue.Closed) }
                            } else {
                                onForegroundLongClick()
                            }
                        }
                    )
            )

        }
    }
}
