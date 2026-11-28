package com.shify.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import com.shify.app.ui.theme.HapticKind
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.rememberShifyHaptics
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Replaces default ripple (Spec A4).
 * On press: scales to 0.97 with snappy spring.
 * On release: springs back with subtle overshoot.
 * Preserves rotation and other graphicsLayer transformations.
 */
fun Modifier.pressable(
    enabled: Boolean = true,
    scaleTarget: Float = 0.97f,
    onClick: (() -> Unit)? = null
): Modifier = composed {
    if (!enabled) return@composed this

    val reducedMotion = LocalReducedMotion.current
    var isPressed by remember { mutableStateOf(false) }
    val currentOnClick by rememberUpdatedState(onClick)

    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) scaleTarget else 1.0f,
        animationSpec = Motion.SpringSpec.snappy(),
        label = "pressable_scale"
    )

    val brightness by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1.0f,
        animationSpec = Motion.enterTween(Motion.Duration.micro),
        label = "pressable_brightness"
    )

    val semanticMod = if (onClick != null) {
        Modifier.semantics(mergeDescendants = true) {
            role = Role.Button
            onClick {
                currentOnClick?.invoke()
                true
            }
        }
    } else Modifier

    this
        .then(semanticMod)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = brightness
        }
        .pointerInput(enabled) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                isPressed = true
                val upOrCancel = waitForUpOrCancellation()
                isPressed = false
                if (upOrCancel != null) {
                    currentOnClick?.invoke()
                }
            }
        }
}

/**
 * Executes a click handler with a debounce window (default 350ms) to prevent double-navigation bugs.
 */
fun Modifier.debouncedClickable(
    debounceMs: Long = 350L,
    enabled: Boolean = true,
    hapticKind: HapticKind? = null,
    onClick: () -> Unit
): Modifier = composed {
    val haptics = rememberShifyHaptics()
    var lastClickTime by remember { mutableLongStateOf(0L) }

    this.clickable(
        enabled = enabled,
        interactionSource = remember { MutableInteractionSource() },
        indication = null
    ) {
        val now = System.currentTimeMillis()
        if (now - lastClickTime >= debounceMs) {
            lastClickTime = now
            hapticKind?.let { haptics.perform(it) }
            onClick()
        }
    }
}

/**
 * Attaches haptic feedback to any click event.
 */
@Composable
fun rememberHapticOnClick(
    kind: HapticKind = HapticKind.Tick,
    onClick: () -> Unit
): () -> Unit {
    val haptics = rememberShifyHaptics()
    return remember(haptics, kind, onClick) {
        {
            haptics.perform(kind)
            onClick()
        }
    }
}

/**
 * Staggered entrance animation for lists, chips, and cards (Spec A4).
 * Plays once on initial appearance, not on recomposition or back-navigation.
 * Staggers 30-50ms per item, capped at 400ms.
 */
fun Modifier.enterOnce(
    index: Int = 0,
    staggerMs: Int = 35,
    capMs: Int = 400,
    riseDp: Float = 16f
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    if (reducedMotion) return@composed this

    var hasAnimated by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (hasAnimated) 1f else 0f) }

    LaunchedEffect(Unit) {
        if (!hasAnimated) {
            val delayDuration = (index * staggerMs).coerceAtMost(capMs).toLong()
            delay(delayDuration)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = Motion.enterTween(Motion.Duration.medium)
            )
            hasAnimated = true
        }
    }

    this
        .graphicsLayer { alpha = progress.value }
        .offset {
            val yOffset = ((1f - progress.value) * riseDp * density).roundToInt()
            IntOffset(0, yOffset)
        }
}
