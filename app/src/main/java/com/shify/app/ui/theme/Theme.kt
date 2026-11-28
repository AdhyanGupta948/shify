package com.shify.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class ShifyColorPalette(
    val ink: Color = ColorInk,
    val background: Color = ColorInk,
    val panel: Color = ColorPanel,
    val track: Color = ColorTrack,
    val bone: Color = ColorBone,
    val text: Color = ColorBone,
    val lime: Color = ColorLime,
    val muted: Color = ColorMuted,
    val formatImage: Color = ColorFormatImage,
    val formatAudio: Color = ColorFormatAudio,
    val formatVideo: Color = ColorFormatVideo,
    val error: Color = ColorError,
    val errorBg: Color = ColorErrorBg,
    val errorText: Color = ColorErrorText,
    val isBoneTheme: Boolean = false
)

val InkPalette = ShifyColorPalette(
    ink = ColorInk,
    background = ColorInk,
    panel = ColorPanel,
    track = ColorTrack,
    bone = ColorBone,
    text = ColorBone,
    lime = ColorLime,
    muted = ColorMuted,
    formatImage = ColorFormatImage,
    formatAudio = ColorFormatAudio,
    formatVideo = ColorFormatVideo,
    error = ColorError,
    errorBg = ColorErrorBg,
    errorText = ColorErrorText,
    isBoneTheme = false
)

val BonePalette = ShifyColorPalette(
    ink = ColorInk,
    background = ColorBone,
    panel = ColorBonePanel,
    track = ColorBoneTrack,
    bone = ColorBone,
    text = ColorInk,
    lime = ColorLime,
    muted = ColorBoneMuted,
    formatImage = ColorFormatImage,
    formatAudio = ColorFormatAudio,
    formatVideo = ColorFormatVideo,
    error = ColorError,
    errorBg = Color(0xFFF7D8D8),
    errorText = Color(0xFFB01D00),
    isBoneTheme = true
)

val LocalShifyColors = staticCompositionLocalOf { InkPalette }

@Composable
fun ShifyTheme(
    isBoneTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = if (isBoneTheme) BonePalette else InkPalette

    val materialColors = if (isBoneTheme) {
        lightColorScheme(
            primary = palette.lime,
            onPrimary = palette.ink,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.panel,
            onSurface = palette.text,
            outline = palette.track
        )
    } else {
        darkColorScheme(
            primary = palette.lime,
            onPrimary = palette.ink,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.panel,
            onSurface = palette.text,
            outline = palette.track
        )
    }

    CompositionLocalProvider(
        LocalShifyColors provides palette
    ) {
        MaterialTheme(
            colorScheme = materialColors,
            content = content
        )
    }
}

object ShifyTheme {
    val colors: ShifyColorPalette
        @Composable
        get() = LocalShifyColors.current
}
