package com.shify.app.ui.theme

import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.shify.app.R

val BricolageFontFamily = FontFamily(
    Font(R.font.bricolage_grotesque, FontWeight.Normal),
    Font(R.font.bricolage_grotesque, FontWeight.Medium),
    Font(R.font.bricolage_grotesque, FontWeight.SemiBold),
    Font(R.font.bricolage_grotesque, FontWeight.Bold),
    Font(R.font.bricolage_grotesque, FontWeight.ExtraBold)
)

val SpaceMonoFontFamily = FontFamily(
    Font(R.font.space_mono_regular, FontWeight.Normal),
    Font(R.font.space_mono_bold, FontWeight.Bold)
)

object ShifyType {
    private val centeredLineHeight = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )

    @Suppress("DEPRECATION")
    private val noFontPadding = PlatformTextStyle(
        includeFontPadding = false
    )

    fun display(
        sizeSp: Float,
        lineHeightMultiplier: Float = 0.88f,
        isTabular: Boolean = false
    ) = TextStyle(
        fontFamily = BricolageFontFamily,
        fontWeight = FontWeight.ExtraBold, // 800
        fontSize = sizeSp.sp,
        lineHeight = (sizeSp * lineHeightMultiplier).sp,
        lineHeightStyle = centeredLineHeight,
        platformStyle = noFontPadding,
        letterSpacing = (-0.04).em,
        fontFeatureSettings = if (isTabular) "tnum" else null
    )

    fun body(sizeSp: Float = 16f, weight: FontWeight = FontWeight.Medium) = TextStyle(
        fontFamily = BricolageFontFamily,
        fontWeight = weight, // 500
        fontSize = sizeSp.sp,
        lineHeight = (sizeSp * 1.25f).sp,
        platformStyle = noFontPadding
    )

    val monoLabel = TextStyle(
        fontFamily = SpaceMonoFontFamily,
        fontWeight = FontWeight.Normal, // 400
        fontSize = 11.sp,
        lineHeight = (11 * 1.3).sp,
        letterSpacing = 0.08.em,
        fontFeatureSettings = "tnum",
        platformStyle = noFontPadding
    )

    val monoPill = TextStyle(
        fontFamily = SpaceMonoFontFamily,
        fontWeight = FontWeight.Bold, // 700
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
        platformStyle = noFontPadding
    )

    val monoNav = TextStyle(
        fontFamily = SpaceMonoFontFamily,
        fontWeight = FontWeight.Bold, // 700
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.08.em,
        platformStyle = noFontPadding
    )

    val monoSegmented = TextStyle(
        fontFamily = SpaceMonoFontFamily,
        fontWeight = FontWeight.Bold, // 700
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontFeatureSettings = "tnum",
        platformStyle = noFontPadding
    )
}
