package com.shify.app.ui.screens.formats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shify.app.data.format.FormatRegistry
import com.shify.app.model.FormatTileSpec
import com.shify.app.model.SupportedFormatsData
import com.shify.app.ui.components.FormatTile
import com.shify.app.ui.components.ShifyCard
import com.shify.app.ui.components.enterOnce
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyTokens
import com.shify.app.ui.theme.ShifyType

@Composable
fun SupportedFormatsScreen() {
    val colors = ShifyTheme.colors
    val reducedMotion = LocalReducedMotion.current

    var selectedFormat by rememberSaveable { mutableStateOf<String?>(null) }

    val dashPhaseState: State<Float>? = if (!reducedMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "footer_march")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 18f,
            animationSpec = infiniteRepeatable(
                animation = tween(12000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "footer_dash_phase"
        )
    } else null
    val dashIntervals = remember { floatArrayOf(10f, 8f) }

    fun handleTileClick(fmt: String) {
        selectedFormat = if (selectedFormat == fmt) null else fmt
    }

    val activeTargets = remember(selectedFormat) {
        if (selectedFormat == null) emptyList()
        else FormatRegistry.getCompatibleTargets(selectedFormat!!)
    }

    val selectedSpec = remember(selectedFormat) {
        selectedFormat?.let { FormatRegistry.getFormatSpec(it) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { selectedFormat = null }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 28.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "SUPPORTED · ${SupportedFormatsData.TOTAL_FORMAT_COUNT} FORMATS",
                style = ShifyType.monoLabel,
                color = colors.muted,
                modifier = Modifier.enterOnce(0)
            )

            Column(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 14.dp)
                    .enterOnce(1)
            ) {
                Text(text = "Who can", style = ShifyType.display(58f), color = colors.text)
                Text(text = "become who", style = ShifyType.display(58f), color = colors.text)
            }

            // 1. IMAGE SECTION (JPG, PNG, WEBP, BMP)
            Text(
                text = "Image",
                style = ShifyType.monoLabel,
                color = colors.formatImage,
                modifier = Modifier
                    .padding(bottom = 6.dp)
                    .enterOnce(2)
            )

            FormatGridRows(
                tiles = SupportedFormatsData.IMAGE_FORMATS,
                familyColor = colors.formatImage,
                selectedFormat = selectedFormat,
                activeTargets = activeTargets,
                onTileClick = ::handleTileClick,
                modifier = Modifier
                    .padding(bottom = 14.dp)
                    .enterOnce(3)
            )

            // 2. AUDIO SECTION (MP3, WAV, AAC, FLAC, OGG)
            Text(
                text = "Audio",
                style = ShifyType.monoLabel,
                color = colors.formatAudio,
                modifier = Modifier
                    .padding(bottom = 6.dp)
                    .enterOnce(4)
            )

            FormatGridRows(
                tiles = SupportedFormatsData.AUDIO_FORMATS,
                familyColor = colors.formatAudio,
                selectedFormat = selectedFormat,
                activeTargets = activeTargets,
                onTileClick = ::handleTileClick,
                modifier = Modifier
                    .padding(bottom = 14.dp)
                    .enterOnce(5)
            )

            // 3. VIDEO SECTION (MP4, MOV, MKV, WEBM)
            Text(
                text = "Video",
                style = ShifyType.monoLabel,
                color = colors.formatVideo,
                modifier = Modifier
                    .padding(bottom = 6.dp)
                    .enterOnce(6)
            )

            FormatGridRows(
                tiles = SupportedFormatsData.VIDEO_FORMATS,
                familyColor = colors.formatVideo,
                selectedFormat = selectedFormat,
                activeTargets = activeTargets,
                onTileClick = ::handleTileClick,
                modifier = Modifier
                    .padding(bottom = 14.dp)
                    .enterOnce(7)
            )

            // Selected format detail summary from FormatRegistry
            AnimatedVisibility(
                visible = selectedSpec != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                selectedSpec?.let { spec ->
                    ShifyCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${spec.displayName} · ${spec.engine.label.uppercase()}",
                                style = ShifyType.monoLabel,
                                color = colors.lime
                            )
                            Text(
                                text = buildString {
                                    append(if (spec.supportsLossless && !spec.isLossyByDefault) "Lossless" else if (spec.supportsLossless) "Lossy / Lossless" else "Lossy")
                                    if (spec.supportsAlpha) append(" · Alpha supported")
                                    if (spec.supportedVideoCodecs.isNotEmpty()) {
                                        append(" · Video: ")
                                        append(spec.supportedVideoCodecs.joinToString("/") { it.label })
                                    }
                                    if (spec.supportedAudioCodecs.isNotEmpty()) {
                                        append(" · Audio: ")
                                        append(spec.supportedAudioCodecs.joinToString("/") { it.label })
                                    }
                                },
                                style = ShifyType.body(14f),
                                color = colors.text
                            )
                            spec.limitations.firstOrNull()?.let { note ->
                                Text(
                                    text = note,
                                    style = ShifyType.monoLabel,
                                    color = colors.muted
                                )
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(ShifyTokens.Radius.Tile))
                    .drawWithCache {
                        val strokeWidth = 2.dp.toPx()
                        val corner = CornerRadius(18.dp.toPx())
                        onDrawBehind {
                            val phase = dashPhaseState?.value ?: 0f
                            drawRoundRect(
                                color = colors.muted,
                                size = size,
                                cornerRadius = corner,
                                style = Stroke(
                                    width = strokeWidth,
                                    pathEffect = PathEffect.dashPathEffect(dashIntervals, phase)
                                )
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "ALL 13 FORMATS WORK 100% OFFLINE",
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
            }

            Spacer(modifier = Modifier.height(ShifyTokens.Space.NavBottomClearance))
        }
    }
}

@Composable
private fun FormatGridRows(
    tiles: List<FormatTileSpec>,
    familyColor: Color,
    selectedFormat: String?,
    activeTargets: List<String>,
    onTileClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val rows = tiles.chunked(2)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEach { rowTiles ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowTiles.forEach { tile ->
                    val isSelected = selectedFormat == tile.format
                    val isTarget = activeTargets.contains(tile.format)
                    val isDimmed = selectedFormat != null && !isSelected && !isTarget

                    FormatTile(
                        format = tile.format,
                        targets = tile.targetsDisplay,
                        familyColor = familyColor,
                        isSelected = isSelected,
                        isDimmed = isDimmed,
                        onClick = { onTileClick(tile.format) },
                        modifier = Modifier
                            .weight(1f)
                            .semantics { selected = isSelected }
                    )
                }
                if (rowTiles.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
