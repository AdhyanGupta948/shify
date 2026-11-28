package com.shify.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

object ShifyTokens {
    object Radius {
        val Card = 22.dp
        val Tile = 18.dp
        val Pill = 999.dp
        val Button = 30.dp
        val Nav = 32.dp
        val Toggle = 15.dp
        val Polaroid = 6.dp
        val Dropzone = RoundedCornerShape(
            topStart = 40.dp,
            topEnd = 40.dp,
            bottomEnd = 120.dp,
            bottomStart = 40.dp
        )
    }

    object Space {
        val ScreenX = 22.dp
        val ScreenTop = 28.dp
        val NavBottomClearance = 84.dp
        val ListGap = 8.dp
        val StackGap = 10.dp
    }

    object Size {
        val ButtonHeight = 60.dp
        val NavHeight = 64.dp
        val ToggleWidth = 52.dp
        val ToggleHeight = 30.dp
        val MinTouchTarget = 48.dp
    }
}
