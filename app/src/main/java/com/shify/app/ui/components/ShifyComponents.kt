package com.shify.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.shify.app.ui.theme.BricolageFontFamily
import com.shify.app.ui.theme.HapticKind
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyTokens
import com.shify.app.ui.theme.ShifyType
import com.shify.app.ui.theme.rememberShifyHaptics
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val NAV_TABS = listOf("STUDIO", "LOG", "FORMATS", "SETTINGS")

// -------------------------------------------------------------
// 1. FormatPill
// Full-radius chip, bg = family colour, text ink, Space Mono 700 12, padding 6x12
// -------------------------------------------------------------
@Composable
fun FormatPill(
    text: String,
    backgroundColor: Color,
    textColor: Color = ShifyTheme.colors.ink,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val haptics = rememberShifyHaptics()
    val clickableModifier = if (onClick != null) {
        Modifier
            .defaultMinSize(minWidth = ShifyTokens.Size.MinTouchTarget, minHeight = ShifyTokens.Size.MinTouchTarget)
            .pressable(
                onClick = {
                    haptics.perform(HapticKind.Tick)
                    onClick()
                }
            )
    } else Modifier

    Box(
        modifier = modifier.then(clickableModifier),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(ShifyTokens.Radius.Pill))
                .background(backgroundColor)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = text,
                style = ShifyType.monoPill,
                color = textColor
            )
        }
    }
}

// -------------------------------------------------------------
// 2. GhostPill
// Same shape, bg panel, text bone. Min hit target 48dp even though it draws ~30-44 tall.
// -------------------------------------------------------------
@Composable
fun GhostPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = ShifyTokens.Size.MinTouchTarget, minHeight = ShifyTokens.Size.MinTouchTarget)
            .pressable(
                onClick = {
                    haptics.perform(HapticKind.Tick)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(height)
                .clip(RoundedCornerShape(ShifyTokens.Radius.Pill))
                .background(colors.panel)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = ShifyType.monoPill,
                color = colors.text
            )
        }
    }
}

// -------------------------------------------------------------
// 3. PrimaryButton
// h60, radius 30, full width, Bricolage 800 19sp, tracking -0.02em.
// Variants: Lime fill (main CTA), Bone fill (secondary), Outlined (2dp bone border, transparent),
// Icon-square (60x60 panel, e.g. remove X).
// -------------------------------------------------------------
enum class ButtonVariant {
    LIME,
    BONE,
    OUTLINED,
    ICON_SQUARE
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.LIME,
    contentDescriptionText: String? = null
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()

    val bg = when (variant) {
        ButtonVariant.LIME -> colors.lime
        ButtonVariant.BONE -> colors.bone
        ButtonVariant.OUTLINED -> Color.Transparent
        ButtonVariant.ICON_SQUARE -> colors.panel
    }

    val textCol = when (variant) {
        ButtonVariant.LIME -> colors.ink
        ButtonVariant.BONE -> colors.ink
        ButtonVariant.OUTLINED -> colors.text
        ButtonVariant.ICON_SQUARE -> colors.text
    }

    val borderModifier = if (variant == ButtonVariant.OUTLINED) {
        Modifier.border(2.dp, colors.bone, RoundedCornerShape(ShifyTokens.Radius.Button))
    } else Modifier

    val sizeModifier = if (variant == ButtonVariant.ICON_SQUARE) {
        Modifier.size(ShifyTokens.Size.ButtonHeight)
    } else {
        Modifier
            .fillMaxWidth()
            .height(ShifyTokens.Size.ButtonHeight)
    }

    val semanticMod = if (contentDescriptionText != null) {
        Modifier.semantics { contentDescription = contentDescriptionText }
    } else Modifier

    Box(
        modifier = modifier
            .then(sizeModifier)
            .clip(RoundedCornerShape(ShifyTokens.Radius.Button))
            .background(bg)
            .then(borderModifier)
            .pressable(
                onClick = {
                    haptics.perform(HapticKind.Tick)
                    onClick()
                }
            )
            .then(semanticMod),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontFamily = BricolageFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 19.sp,
            letterSpacing = (-0.02).em,
            color = textCol
        )
    }
}

// -------------------------------------------------------------
// 4. Card
// panel bg, radius 22, padding 16.
// -------------------------------------------------------------
@Composable
fun ShifyCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val colors = ShifyTheme.colors
    val bg = backgroundColor ?: colors.panel
    val haptics = rememberShifyHaptics()

    val clickMod = if (onClick != null) {
        Modifier.pressable(
            onClick = {
                haptics.perform(HapticKind.Tick)
                onClick()
            }
        )
    } else Modifier

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(ShifyTokens.Radius.Card))
            .background(bg)
            .then(clickMod)
            .padding(16.dp)
    ) {
        content()
    }
}

// -------------------------------------------------------------
// 5. FormatTile
// panel bg, radius 18, padding 12x14, 6dp top border in family colour,
// format name display 30 + mono line "-> TARGETS".
// Supports lifting (scale 1.04 + hard shadow) and dimming (40% opacity) on tap.
// -------------------------------------------------------------
@Composable
fun FormatTile(
    format: String,
    targets: String,
    familyColor: Color,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    isDimmed: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current

    val scale by animateFloatAsState(
        targetValue = if (isSelected && !reducedMotion) 1.04f else 1.0f,
        animationSpec = Motion.SpringSpec.snappy(),
        label = "tile_scale"
    )

    val alpha by animateFloatAsState(
        targetValue = if (isDimmed) 0.40f else 1.0f,
        animationSpec = Motion.enterTween(Motion.Duration.short),
        label = "tile_alpha"
    )

    val shadowElevation by animateDpAsState(
        targetValue = if (isSelected && !reducedMotion) 6.dp else 0.dp,
        animationSpec = Motion.SpringSpec.snappy(),
        label = "tile_shadow"
    )

    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = {
                haptics.perform(HapticKind.Tick)
                onClick()
            }
        )
    } else Modifier

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
    ) {
        // Hard offset shadow under tile when lifted
        if (shadowElevation > 0.dp) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .offset(x = 4.dp, y = 4.dp)
                    .clip(RoundedCornerShape(ShifyTokens.Radius.Tile))
                    .background(colors.ink)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ShifyTokens.Radius.Tile))
                .background(colors.panel)
                .then(clickMod)
        ) {
            // 6dp top border in family colour
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(familyColor)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = format,
                    style = ShifyType.display(30f),
                    color = colors.text
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = targets,
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
            }
        }
    }
}

// -------------------------------------------------------------
// 6. FormatChoiceRow (Setup)
// Card with name display 34 left, mono detail right.
// Selected row tilts to -1.5° with bouncy spring and lime slab.
// Disabled source row shakes (6dp, 2 cycles) on tap with haptic REJECT.
// -------------------------------------------------------------
enum class FormatChoiceState {
    DEFAULT,
    SELECTED,
    DISABLED
}

@Composable
fun FormatChoiceRow(
    format: String,
    detailLine1: String,
    detailLine2: String? = null,
    state: FormatChoiceState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current

    val shakeOffset = remember { Animatable(0f) }

    val rotationTarget = if (state == FormatChoiceState.SELECTED && !reducedMotion) -1.5f else 0f
    val rotation by animateFloatAsState(
        targetValue = rotationTarget,
        animationSpec = Motion.SpringSpec.bouncy(),
        label = "choice_rotation"
    )

    val isSelected = state == FormatChoiceState.SELECTED
    val isDisabled = state == FormatChoiceState.DISABLED

    val bg by animateColorAsState(
        targetValue = if (isSelected) colors.lime else colors.panel,
        animationSpec = Motion.enterTween(Motion.Duration.short),
        label = "choice_bg"
    )

    val textColor by animateColorAsState(
        targetValue = if (isSelected) colors.ink else colors.text,
        animationSpec = Motion.enterTween(Motion.Duration.micro),
        label = "choice_text"
    )

    val monoColor by animateColorAsState(
        targetValue = if (isSelected) colors.ink else colors.muted,
        animationSpec = Motion.enterTween(Motion.Duration.micro),
        label = "choice_mono"
    )

    val alpha = if (isDisabled) 0.55f else 1f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
            .rotate(rotation)
            .clip(RoundedCornerShape(ShifyTokens.Radius.Card))
            .background(bg.copy(alpha = alpha))
            .semantics {
                selected = isSelected
                if (isDisabled) disabled()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    if (isDisabled) {
                        haptics.perform(HapticKind.Reject)
                        if (!reducedMotion) {
                            coroutineScope.launch {
                                // 6dp shake, 2 cycles
                                shakeOffset.animateTo(6f, tween(40))
                                shakeOffset.animateTo(-6f, tween(40))
                                shakeOffset.animateTo(4f, tween(40))
                                shakeOffset.animateTo(-4f, tween(40))
                                shakeOffset.animateTo(0f, tween(30))
                            }
                        }
                    } else {
                        haptics.perform(HapticKind.Tick)
                        onClick()
                    }
                }
            )
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isSelected) "$format ✓" else format,
                style = ShifyType.display(34f),
                color = textColor
            )

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = detailLine1,
                    style = ShifyType.monoLabel,
                    color = monoColor
                )
                if (detailLine2 != null) {
                    Text(
                        text = detailLine2,
                        style = ShifyType.monoLabel,
                        color = monoColor
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------
// 7. FileRow (Log)
// Card, padding 12x14, leading 12x36 rounded bar in family colour,
// title 15/500, mono subline "PAIR · SIZES", trailing mono time or RETRY pill.
// -------------------------------------------------------------
@Composable
fun FileRow(
    title: String,
    pairAndSizes: String,
    timeOrAction: String,
    familyColor: Color,
    isFailed: Boolean = false,
    onRetryClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val barColor = if (isFailed) colors.error else familyColor

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ShifyTokens.Radius.Card))
            .background(colors.panel)
            .pressable(
                enabled = onClick != null,
                onClick = {
                    haptics.perform(HapticKind.Tick)
                    onClick?.invoke()
                }
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 12x36 rounded bar in family colour (or error colour)
            Box(
                modifier = Modifier
                    .size(width = 12.dp, height = 36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(barColor)
            )

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    style = ShifyType.body(15f, FontWeight.Medium),
                    color = colors.text,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = pairAndSizes,
                    style = ShifyType.monoLabel,
                    color = colors.muted,
                    maxLines = 1
                )
            }

            if (isFailed && onRetryClick != null) {
                FormatPill(
                    text = "RETRY",
                    backgroundColor = colors.error,
                    textColor = colors.ink,
                    onClick = onRetryClick
                )
            } else {
                Text(
                    text = timeOrAction,
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
            }
        }
    }
}

// -------------------------------------------------------------
// 8. QueueRow (Progress)
// Card padding 14. Animated transitions for Done pop, Running track, and Failed shake.
// -------------------------------------------------------------
sealed class QueueRowState {
    object Done : QueueRowState()
    data class Running(val progressPercent: Int) : QueueRowState()
    data class Failed(val reason: String) : QueueRowState()
}

@Composable
fun QueueRow(
    filename: String,
    state: QueueRowState,
    onRetryClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val coroutineScope = rememberCoroutineScope()
    val shakeOffset = remember { Animatable(0f) }
    val flashAlpha = remember { Animatable(0f) }

    LaunchedEffect(state) {
        when (state) {
            is QueueRowState.Done -> {
                haptics.perform(HapticKind.Confirm)
                if (!reducedMotion) {
                    flashAlpha.snapTo(0.25f)
                    flashAlpha.animateTo(0f, Motion.exitTween(Motion.Duration.shortExit))
                }
            }
            is QueueRowState.Failed -> {
                haptics.perform(HapticKind.Reject)
                if (!reducedMotion) {
                    coroutineScope.launch {
                        shakeOffset.animateTo(8f, tween(40))
                        shakeOffset.animateTo(-8f, tween(40))
                        shakeOffset.animateTo(5f, tween(40))
                        shakeOffset.animateTo(-5f, tween(40))
                        shakeOffset.animateTo(0f, tween(30))
                    }
                }
            }
            is QueueRowState.Running -> {}
        }
    }

    when (state) {
        is QueueRowState.Done -> {
            val pillScale by animateFloatAsState(
                targetValue = 1f,
                animationSpec = Motion.SpringSpec.bouncy(),
                label = "done_pill_scale"
            )

            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(ShifyTokens.Radius.Card))
                    .background(colors.panel)
                    .drawWithContent {
                        drawContent()
                        if (flashAlpha.value > 0f) {
                            drawRect(colors.lime.copy(alpha = flashAlpha.value))
                        }
                    }
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = filename,
                        style = ShifyType.body(15f),
                        color = colors.text
                    )
                    Box(modifier = Modifier.graphicsLayer { scaleX = pillScale; scaleY = pillScale }) {
                        FormatPill(
                            text = "DONE ✓",
                            backgroundColor = colors.lime,
                            textColor = colors.ink
                        )
                    }
                }
            }
        }
        is QueueRowState.Running -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(ShifyTokens.Radius.Card))
                    .background(colors.panel)
                    .padding(14.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = filename,
                            style = ShifyType.body(15f),
                            color = colors.text
                        )
                        Text(
                            text = "${state.progressPercent}%",
                            style = ShifyType.monoLabel,
                            color = colors.muted
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    ProgressTrack(progressPercent = state.progressPercent, height = 8.dp)
                }
            }
        }
        is QueueRowState.Failed -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                    .clip(RoundedCornerShape(ShifyTokens.Radius.Card))
                    .background(colors.errorBg)
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = filename,
                            style = ShifyType.body(15f),
                            color = colors.text
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Failed · ${state.reason}",
                            style = ShifyType.monoLabel,
                            color = colors.errorText
                        )
                    }

                    if (onRetryClick != null) {
                        FormatPill(
                            text = "RETRY",
                            backgroundColor = colors.error,
                            textColor = colors.ink,
                            onClick = onRetryClick
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------
// 9. ProgressTrack
// Smooth animated track fill (Spec A4).
// -------------------------------------------------------------
@Composable
fun ProgressTrack(
    progressPercent: Int,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp
) {
    val colors = ShifyTheme.colors
    val reducedMotion = LocalReducedMotion.current

    val animatedFraction by animateFloatAsState(
        targetValue = progressPercent.coerceIn(0, 100) / 100f,
        animationSpec = if (reducedMotion) tween(0) else Motion.standardTween(Motion.Duration.short),
        label = "track_fill"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(colors.track)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = progressPercent.coerceIn(0, 100) / 100f,
                    range = 0f..1f
                )
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animatedFraction)
                .fillMaxHeight()
                .clip(RoundedCornerShape(height / 2))
                .background(colors.lime)
        )
    }
}

// -------------------------------------------------------------
// 10. QualitySlider
// Thumb scales to 1.2 during drag, continuous value updates, ticks haptics at round 10s.
// -------------------------------------------------------------
@Composable
fun QualitySlider(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val clampedValue = value.coerceIn(0, 100)
    val fraction = clampedValue / 100f

    var isDragging by remember { mutableStateOf(false) }
    var lastHapticValue by remember { mutableIntStateOf(clampedValue / 10) }

    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging && !reducedMotion) 1.2f else 1.0f,
        animationSpec = Motion.SpringSpec.snappy(),
        label = "thumb_scale"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "Quality, $clampedValue"
                progressBarRangeInfo = ProgressBarRangeInfo(clampedValue.toFloat(), 0f..100f)
                setProgress { target ->
                    val newVal = target.roundToInt().coerceIn(0, 100)
                    if (newVal != currentValue) {
                        currentOnValueChange(newVal)
                        true
                    } else {
                        false
                    }
                }
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "QUALITY", style = ShifyType.monoLabel, color = colors.muted)
            Text(text = clampedValue.toString(), style = ShifyType.monoLabel, color = colors.lime)
        }

        Spacer(modifier = Modifier.height(12.dp))

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false }
                    ) { change, _ ->
                        change.consume()
                        val width = size.width.coerceAtLeast(1)
                        val newPct = (change.position.x / width).coerceIn(0f, 1f)
                        val newVal = (newPct * 100).roundToInt()
                        if (newVal != currentValue) {
                            val bucket = newVal / 10
                            if (bucket != lastHapticValue) {
                                lastHapticValue = bucket
                                haptics.perform(HapticKind.SliderDetent)
                            }
                            currentOnValueChange(newVal)
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val trackHeight = 10.dp
            val thumbSize = 28.dp

            // Track background
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(RoundedCornerShape(5.dp))
                    .background(colors.track)
            ) {
                // Lime fill
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                        .background(colors.lime)
                )
            }

            // Bone thumb circle with scaling
            val thumbOffset = ((maxWidth - thumbSize) * fraction)
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(thumbSize)
                    .graphicsLayer {
                        scaleX = thumbScale
                        scaleY = thumbScale
                    }
                    .clip(CircleShape)
                    .background(colors.bone)
            )
        }
    }
}

// -------------------------------------------------------------
// 11. Toggle
// 52x30, radius 15. Off = track bg, muted knob at left (22x22, 4dp inset).
// On = lime bg, ink knob at right. Squash and stretch: knob stretches 4dp on press.
// -------------------------------------------------------------
@Composable
fun ShifyToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    contentDescriptionText: String = "Toggle"
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    var isPressed by remember { mutableStateOf(false) }

    val bg by animateColorAsState(
        targetValue = if (checked) colors.lime else colors.track,
        animationSpec = Motion.enterTween(Motion.Duration.micro),
        label = "toggle_bg"
    )

    val knobColor by animateColorAsState(
        targetValue = if (checked) colors.ink else colors.muted,
        animationSpec = Motion.enterTween(Motion.Duration.micro),
        label = "toggle_knob_color"
    )

    val knobOffset by animateFloatAsState(
        targetValue = if (checked) 26f else 4f,
        animationSpec = Motion.SpringSpec.snappy(),
        label = "knob_pos"
    )

    val knobWidthExtra by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 4f else 0f,
        animationSpec = Motion.SpringSpec.snappy(),
        label = "knob_squash"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = ShifyTokens.Size.MinTouchTarget, minHeight = ShifyTokens.Size.MinTouchTarget)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    val upOrCancel = waitForUpOrCancellation()
                    isPressed = false
                    if (upOrCancel != null) {
                        val nextState = !currentChecked
                        if (nextState) {
                            haptics.perform(HapticKind.ToggleOn)
                        } else {
                            haptics.perform(HapticKind.ToggleOff)
                        }
                        currentOnCheckedChange(nextState)
                    }
                }
            }
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
                contentDescription = "$contentDescriptionText, ${if (checked) "on" else "off"}"
                onClick {
                    val nextState = !currentChecked
                    if (nextState) {
                        haptics.perform(HapticKind.ToggleOn)
                    } else {
                        haptics.perform(HapticKind.ToggleOff)
                    }
                    currentOnCheckedChange(nextState)
                    true
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = ShifyTokens.Size.ToggleWidth, height = ShifyTokens.Size.ToggleHeight)
                .clip(RoundedCornerShape(ShifyTokens.Radius.Toggle))
                .background(bg)
                .padding(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(knobOffset.dp.roundToPx(), 0) }
                    .size(width = (22f + knobWidthExtra).dp, height = 22.dp)
                    .clip(CircleShape)
                    .background(knobColor)
            )
        }
    }
}

// -------------------------------------------------------------
// 12. SegmentedControl
// Single sliding bone background pill under the options (Spec A4).
// -------------------------------------------------------------
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onOptionSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val safeSelectedIndex = if (options.isEmpty()) 0 else selectedIndex.coerceIn(0, options.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.track)
            .padding(3.dp)
    ) {
        val totalWidth = maxWidth
        val segmentWidth = totalWidth / options.size.coerceAtLeast(1)

        val slidingOffset by animateDpAsState(
            targetValue = segmentWidth * safeSelectedIndex,
            animationSpec = Motion.SpringSpec.snappy(),
            label = "segmented_indicator"
        )

        // Single sliding bone background pill
        Box(
            modifier = Modifier
                .offset { IntOffset(slidingOffset.roundToPx(), 0) }
                .width(segmentWidth)
                .height(34.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(colors.bone)
        )

        // Options row on top
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { index, option ->
                val isSelected = index == safeSelectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (index != safeSelectedIndex) {
                                    haptics.perform(HapticKind.SegmentTick)
                                    onOptionSelected(index)
                                }
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) colors.ink else colors.muted,
                        animationSpec = Motion.enterTween(Motion.Duration.micro),
                        label = "segment_text_color"
                    )
                    Text(
                        text = option,
                        style = ShifyType.monoSegmented,
                        color = textColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------
// 13. NavPill
// Persistent floating pill with a single sliding lime pill under active tab.
// -------------------------------------------------------------
@Composable
fun NavPill(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val activeIndex = NAV_TABS.indexOfFirst { it.equals(currentRoute, ignoreCase = true) }.coerceAtLeast(0)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(ShifyTokens.Size.NavHeight)
            .clip(RoundedCornerShape(ShifyTokens.Radius.Nav))
            .background(colors.panel)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val totalUsableWidth = maxWidth
        val tabWidth = totalUsableWidth / NAV_TABS.size

        val slidingIndicatorOffset by animateDpAsState(
            targetValue = tabWidth * activeIndex,
            animationSpec = Motion.SpringSpec.gentle(),
            label = "nav_indicator"
        )

        // Single sliding lime pill
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset((slidingIndicatorOffset + 4.dp).roundToPx(), 0) }
                .width(tabWidth - 8.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(colors.lime)
        )

        // Tab items on top
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NAV_TABS.forEachIndexed { index, tab ->
                val isSelected = index == activeIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .pressable(
                            onClick = {
                                if (!isSelected) {
                                    haptics.perform(HapticKind.Tick)
                                    onNavigate(tab)
                                }
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) colors.ink else colors.muted,
                        animationSpec = Motion.enterTween(Motion.Duration.micro),
                        label = "nav_text_color"
                    )
                    Text(
                        text = tab,
                        style = ShifyType.monoNav,
                        color = textColor
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------
// 14. SettingRow
// min-h 52, label 16/500 left, value or control right, 1dp track-colour divider.
// -------------------------------------------------------------
@Composable
fun SettingRow(
    label: String,
    modifier: Modifier = Modifier,
    trailingContent: @Composable () -> Unit
) {
    val colors = ShifyTheme.colors

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = ShifyType.body(16f, FontWeight.Medium),
                color = colors.text,
                modifier = Modifier.padding(end = 12.dp)
            )
            trailingContent()
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.track)
        )
    }
}

// -------------------------------------------------------------
// 15. OutlineFillWord
// Stroke base text with 2dp bone stroke, clipped lime fill overlay.
// Animate progress smoothly with spring/tween; subtle indeterminate shimmer when running.
// -------------------------------------------------------------
@Composable
fun OutlineFillWord(
    word: String,
    progressPercent: Int,
    fontSizeSp: Float = 104f,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val strokeWidthPx = with(LocalDensity.current) { 2.dp.toPx() }

    val smoothProgress by animateFloatAsState(
        targetValue = progressPercent.coerceIn(0, 100) / 100f,
        animationSpec = if (reducedMotion) tween(0) else Motion.standardTween(Motion.Duration.short),
        label = "outline_progress"
    )

    // Optional shimmer along fill edge when active and not complete
    val shimmerAlphaState: State<Float>? = if (progressPercent in 1..99 && !reducedMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
        infiniteTransition.animateFloat(
            initialValue = 0.6f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "shimmer_alpha"
        )
    } else null

    Box(
        modifier = modifier
    ) {
        val displayStyle = ShifyType.display(fontSizeSp)

        // Base Stroke Text
        Text(
            text = word,
            style = displayStyle.copy(
                drawStyle = Stroke(
                    width = strokeWidthPx,
                    join = StrokeJoin.Round,
                    cap = StrokeCap.Round
                ),
                color = colors.text
            ),
            modifier = Modifier.fillMaxWidth()
        )

        // Clipped Lime Fill Overlay on identical layout
        Text(
            text = word,
            style = displayStyle.copy(color = colors.lime),
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = shimmerAlphaState?.value ?: 1.0f
                }
                .drawWithContent {
                    val clipWidth = size.width * smoothProgress
                    clipRect(right = clipWidth) {
                        this@drawWithContent.drawContent()
                    }
                }
        )
    }
}

// -------------------------------------------------------------
// 16. Stamp
// bone rounded-rect (radius 18, padding 14x22), ink display 44 text, rotated +7°.
// Bouncy slam animation from scale 1.5 -> 1.0 with haptic CONFIRM on impact.
// -------------------------------------------------------------
@Composable
fun Stamp(
    text: String,
    modifier: Modifier = Modifier,
    initialRotation: Float = 7f,
    animateImpact: Boolean = false,
    onImpact: (() -> Unit)? = null
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current

    val scale = remember { Animatable(if (animateImpact && !reducedMotion) 1.5f else 1.0f) }
    val rotation = remember { Animatable(if (animateImpact && !reducedMotion) 0f else initialRotation) }

    LaunchedEffect(animateImpact) {
        if (animateImpact && !reducedMotion) {
            launch {
                rotation.animateTo(initialRotation, Motion.SpringSpec.bouncy())
            }
            scale.animateTo(1.0f, Motion.SpringSpec.bouncy())
            haptics.perform(HapticKind.Confirm)
            onImpact?.invoke()
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                rotationZ = rotation.value
            }
            .clip(RoundedCornerShape(ShifyTokens.Radius.Tile))
            .background(colors.bone)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = ShifyType.display(44f),
            color = colors.ink
        )
    }
}

// -------------------------------------------------------------
// 17. ShifyWordmark
// Horizontal brand lockup using bundled Bricolage 800 text ("SHI" bone + -4 deg lime "FY" + 20dp amber dot)
// -------------------------------------------------------------
@Composable
fun ShifyWordmark(
    modifier: Modifier = Modifier,
    fontSizeSp: Float = 64f,
    dotSizeDp: Dp = 20.dp
) {
    val colors = ShifyTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = "SHI",
            style = ShifyType.display(fontSizeSp),
            color = colors.bone
        )
        Text(
            text = "FY",
            style = ShifyType.display(fontSizeSp),
            color = colors.lime,
            modifier = Modifier.graphicsLayer {
                rotationZ = -4f
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .padding(bottom = (fontSizeSp * 0.08f).dp)
                .size(dotSizeDp)
                .clip(CircleShape)
                .background(colors.formatAudio)
                .clearAndSetSemantics { }
        )
    }
}
