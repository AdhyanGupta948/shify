package com.shify.app.ui.screens.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.FormatPill
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.enterOnce
import com.shify.app.ui.theme.BricolageFontFamily
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SplashScreen(
    onEnterStudio: () -> Unit
) {
    val colors = ShifyTheme.colors
    val reducedMotion = LocalReducedMotion.current

    // Choreographed entrance properties (Spec A5.1)
    val shiAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val shiScale = remember { Animatable(if (reducedMotion) 1f else 0.90f) }
    val shiOffset = remember { Animatable(if (reducedMotion) 0f else 24f) }

    val fyRotation = remember { Animatable(if (reducedMotion) -4f else -14f) }
    val fyAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }

    val dotScale = remember { Animatable(if (reducedMotion) 1f else 0f) }

    val tagline1Alpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val tagline2Alpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val ctaOffset = remember { Animatable(if (reducedMotion) 0f else 20f) }
    val ctaAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }

    // Idle looping animations (off for reduced motion)
    val dotBobState: State<Float>?
    val chipDriftState: State<Float>?
    if (!reducedMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "splash_idle")
        dotBobState = infiniteTransition.animateFloat(
            initialValue = -4f,
            targetValue = 4f,
            animationSpec = infiniteRepeatable(
                animation = tween(2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot_bob"
        )
        chipDriftState = infiniteTransition.animateFloat(
            initialValue = -2f,
            targetValue = 2f,
            animationSpec = infiniteRepeatable(
                animation = tween(3000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "chip_drift"
        )
    } else {
        dotBobState = null
        chipDriftState = null
    }

    LaunchedEffect(Unit) {
        if (!reducedMotion) {
            // 1. "SHI" rises from below with slight scale 0.9 -> 1 and fade
            launch {
                shiAlpha.animateTo(1f, Motion.enterTween(Motion.Duration.medium))
            }
            launch {
                shiScale.animateTo(1f, Motion.SpringSpec.bouncy())
            }
            launch {
                shiOffset.animateTo(0f, Motion.enterTween(Motion.Duration.medium))
            }

            // 2. "FY" arrives after 120ms delay from -14° to -4° around its left edge
            delay(120)
            launch {
                fyAlpha.animateTo(1f, Motion.enterTween(Motion.Duration.short))
            }
            launch {
                fyRotation.animateTo(-4f, Motion.SpringSpec.bouncy())
            }

            // 3. Amber dot pops in last (scale 0 -> 1, bouncy)
            delay(180)
            launch {
                dotScale.animateTo(1f, Motion.SpringSpec.bouncy())
            }

            // 4. Tagline lines fade up one after another
            delay(150)
            tagline1Alpha.animateTo(1f, Motion.enterTween(Motion.Duration.short))
            delay(80)
            tagline2Alpha.animateTo(1f, Motion.enterTween(Motion.Duration.short))

            // 5. CTA slides up and fades in last
            delay(60)
            launch {
                ctaAlpha.animateTo(1f, Motion.enterTween(Motion.Duration.short))
            }
            ctaOffset.animateTo(0f, Motion.enterTween(Motion.Duration.medium))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.ink)
            .statusBarsPadding()
            .padding(horizontal = 22.dp, vertical = 28.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top row: "Offline · No cloud" ... "v1.0"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "OFFLINE · NO CLOUD",
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
                Text(
                    text = "V1.0",
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
            }

            // Hero: "SHI" display 176 bone, left offset -6.
            // Below it: "FY" display 176 lime, rotated -4° about left edge, left offset 40, followed by 46dp amber circle.
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "SHI",
                    style = ShifyType.display(176f),
                    color = colors.bone,
                    modifier = Modifier
                        .offset(x = (-6).dp)
                        .graphicsLayer {
                            alpha = shiAlpha.value
                            scaleX = shiScale.value
                            scaleY = shiScale.value
                            translationY = shiOffset.value * density
                        }
                )

                Row(
                    modifier = Modifier
                        .offset(x = 40.dp)
                        .graphicsLayer {
                            alpha = fyAlpha.value
                            rotationZ = fyRotation.value
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "FY",
                        style = ShifyType.display(176f),
                        color = colors.lime
                    )

                    Spacer(modifier = Modifier.width(10.dp))

                    Box(
                        modifier = Modifier
                            .offset {
                                val bob = dotBobState?.value ?: 0f
                                IntOffset(0, (bob * density).roundToInt())
                            }
                            .graphicsLayer {
                                scaleX = dotScale.value
                                scaleY = dotScale.value
                            }
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(colors.formatAudio)
                            .clearAndSetSemantics { }
                    )
                }
            }

            // Format chips wrap: cascading entrance (stagger 30ms, capped) + subtle idle drift
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset {
                        val drift = chipDriftState?.value ?: 0f
                        IntOffset((drift * density).roundToInt(), 0)
                    }
            ) {
                ChipsWrapGrid(colors)
            }

            // Tagline: 24/500, line-height 1.1, tracking -0.02em:
            // "Files change shape." bone, "Nothing ever leaves your phone." muted.
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Files change shape.",
                    fontFamily = BricolageFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 24.sp,
                    lineHeight = (24 * 1.1).sp,
                    letterSpacing = (-0.02).em,
                    color = colors.bone,
                    modifier = Modifier.graphicsLayer { alpha = tagline1Alpha.value }
                )
                Text(
                    text = "Nothing ever leaves your phone.",
                    fontFamily = BricolageFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 24.sp,
                    lineHeight = (24 * 1.1).sp,
                    letterSpacing = (-0.02).em,
                    color = colors.muted,
                    modifier = Modifier.graphicsLayer { alpha = tagline2Alpha.value }
                )
            }

            // Bottom CTA
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = ctaAlpha.value
                        translationY = ctaOffset.value * density
                    }
            ) {
                PrimaryButton(
                    text = "Enter the studio →",
                    variant = ButtonVariant.LIME,
                    onClick = onEnterStudio
                )
            }
        }
    }
}

@Composable
private fun ChipsWrapGrid(colors: com.shify.app.ui.theme.ShifyColorPalette) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormatPill(text = "JPG", backgroundColor = colors.formatImage, modifier = Modifier.enterOnce(0))
            FormatPill(text = "PNG", backgroundColor = colors.formatImage, modifier = Modifier.enterOnce(1))
            FormatPill(text = "WEBP", backgroundColor = colors.formatImage, modifier = Modifier.enterOnce(2))
            FormatPill(text = "BMP", backgroundColor = colors.formatImage, modifier = Modifier.enterOnce(3))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormatPill(text = "MP3", backgroundColor = colors.formatAudio, modifier = Modifier.enterOnce(4))
            FormatPill(text = "WAV", backgroundColor = colors.formatAudio, modifier = Modifier.enterOnce(5))
            FormatPill(text = "FLAC", backgroundColor = colors.formatAudio, modifier = Modifier.enterOnce(6))
            FormatPill(text = "AAC", backgroundColor = colors.formatAudio, modifier = Modifier.enterOnce(7))
            FormatPill(text = "OGG", backgroundColor = colors.formatAudio, modifier = Modifier.enterOnce(8))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormatPill(text = "MP4", backgroundColor = colors.formatVideo, modifier = Modifier.enterOnce(9))
            FormatPill(text = "MOV", backgroundColor = colors.formatVideo, modifier = Modifier.enterOnce(10))
            FormatPill(text = "MKV", backgroundColor = colors.formatVideo, modifier = Modifier.enterOnce(11))
            FormatPill(text = "WEBM", backgroundColor = colors.formatVideo, modifier = Modifier.enterOnce(12))
        }
    }
}
