package com.shify.app.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val ShifyShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

val TechnoCornerShape = CutCornerShape(
    topStart = 0.dp,
    topEnd = 12.dp,
    bottomEnd = 0.dp,
    bottomStart = 12.dp
)

val GeometricBadgeShape = CutCornerShape(6.dp)
val PillShape = RoundedCornerShape(percent = 50)
