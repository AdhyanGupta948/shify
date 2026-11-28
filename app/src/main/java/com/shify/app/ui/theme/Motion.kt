package com.shify.app.ui.theme

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * Shify Motion System (Spec Section A1)
 * Single source of truth for all animation timing, easings, and springs.
 */
object Motion {
    object Duration {
        const val micro = 120
        const val short = 200
        const val medium = 320
        const val long = 500

        // Exits are ~25% faster than enters
        const val microExit = 90
        const val shortExit = 150
        const val mediumExit = 240
        const val longExit = 375
    }

    object Easing {
        val Enter = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f) // fast start, soft landing
        val Exit = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
        val Standard = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
        val Linear = LinearEasing
    }

    object SpringSpec {
        const val DampingSnappy = 0.75f
        const val StiffnessSnappy = 500f

        const val DampingBouncy = 0.55f
        const val StiffnessBouncy = 300f

        const val DampingGentle = 1.0f
        const val StiffnessGentle = 200f

        fun <T> snappy() = spring<T>(
            dampingRatio = DampingSnappy,
            stiffness = StiffnessSnappy
        )

        fun <T> bouncy() = spring<T>(
            dampingRatio = DampingBouncy,
            stiffness = StiffnessBouncy
        )

        fun <T> gentle() = spring<T>(
            dampingRatio = DampingGentle,
            stiffness = StiffnessGentle
        )
    }

    fun <T> enterTween(durationMillis: Int = Duration.medium) = tween<T>(
        durationMillis = durationMillis,
        easing = Easing.Enter
    )

    fun <T> exitTween(durationMillis: Int = Duration.shortExit) = tween<T>(
        durationMillis = durationMillis,
        easing = Easing.Exit
    )

    fun <T> standardTween(durationMillis: Int = Duration.short) = tween<T>(
        durationMillis = durationMillis,
        easing = Easing.Standard
    )
}

/**
 * Composition local to query whether reduced motion is active.
 * When true: animations skip movement, scale, rotation, marching dashes; instant or short cross-fades only.
 */
val LocalReducedMotion: ProvidableCompositionLocal<Boolean> = compositionLocalOf { false }

/**
 * Composition local to query whether in-app haptics are enabled.
 */
val LocalHapticsEnabled: ProvidableCompositionLocal<Boolean> = compositionLocalOf { true }

@Composable
fun isReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        try {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            )
            scale == 0f
        } catch (e: Exception) {
            false
        }
    }
}

enum class HapticKind {
    Tick,
    SegmentTick,
    ToggleOn,
    ToggleOff,
    Confirm,
    Reject,
    SliderDetent
}

/**
 * Native Android View haptic executor respecting Android versions and fallbacks.
 */
class ShifyHaptics(private val view: View, private val isEnabled: Boolean) {
    fun perform(kind: HapticKind) {
        if (!isEnabled) return
        try {
            when (kind) {
                HapticKind.Tick -> {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                HapticKind.SegmentTick -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                HapticKind.ToggleOn -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        view.performHapticFeedback(HapticFeedbackConstants.TOGGLE_ON)
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                HapticKind.ToggleOff -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        view.performHapticFeedback(HapticFeedbackConstants.TOGGLE_OFF)
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                HapticKind.Confirm -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }
                }
                HapticKind.Reject -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }
                }
                HapticKind.SliderDetent -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
        } catch (_: Exception) {
            // Safe fallback
        }
    }
}

@Composable
fun rememberShifyHaptics(): ShifyHaptics {
    val view = LocalView.current
    val hapticsEnabled = LocalHapticsEnabled.current
    return remember(view, hapticsEnabled) {
        ShifyHaptics(view, hapticsEnabled)
    }
}
