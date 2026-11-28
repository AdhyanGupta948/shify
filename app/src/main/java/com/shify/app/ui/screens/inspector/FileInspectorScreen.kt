package com.shify.app.ui.screens.inspector

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.shify.app.data.format.FilePreviewResult
import com.shify.app.data.format.MediaPreviewLoader
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import com.shify.app.model.FileRegistry
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.GhostPill
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.SettingRow
import com.shify.app.ui.components.ShifyCard
import com.shify.app.ui.components.enterOnce
import com.shify.app.ui.theme.HapticKind
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyType
import com.shify.app.ui.theme.rememberShifyHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun FileInspectorScreen(
    fileId: String,
    onBack: () -> Unit,
    onShiftThis: (String) -> Unit,
    onRemoveFile: (String) -> Unit
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current

    val inspectedFile = remember(fileId) { FileRegistry.getFile(fileId) }
    val queuedFiles by FileRegistry.queuedFiles.collectAsState()
    val sampleFiles = remember(inspectedFile, queuedFiles) {
        if (queuedFiles.isEmpty()) {
            listOf(inspectedFile)
        } else if (queuedFiles.any { it.id == inspectedFile.id }) {
            queuedFiles
        } else {
            listOf(inspectedFile) + queuedFiles
        }
    }
    val initialIndex = remember(fileId, sampleFiles) {
        val idx = sampleFiles.indexOfFirst { it.id == fileId }
        if (idx >= 0) idx else 0
    }

    var currentIndex by rememberSaveable(fileId) { mutableIntStateOf(initialIndex) }
    val safeIndex = currentIndex.coerceIn(0, (sampleFiles.size - 1).coerceAtLeast(0))
    val currentFile = sampleFiles.getOrElse(safeIndex) { inspectedFile }

    val polaroidOffsetY = remember { Animatable(if (reducedMotion) 0f else -60f) }
    val polaroidRotation = remember { Animatable(if (reducedMotion) -3f else 0f) }
    val polaroidShadow = remember { Animatable(if (reducedMotion) 12f else 0f) }

    var dragOffsetX by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        if (!reducedMotion) {
            launch { polaroidOffsetY.animateTo(0f, Motion.SpringSpec.bouncy()) }
            launch { polaroidRotation.animateTo(-3f, Motion.SpringSpec.bouncy()) }
            launch { polaroidShadow.animateTo(12f, Motion.enterTween(Motion.Duration.medium)) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .pointerInput(sampleFiles.size) {
                var totalDrag = 0f
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        totalDrag += dragAmount
                        dragOffsetX = totalDrag
                    },
                    onDragEnd = {
                        val activeIdx = currentIndex.coerceIn(0, (sampleFiles.size - 1).coerceAtLeast(0))
                        if (totalDrag < -60 && activeIdx < sampleFiles.size - 1) {
                            haptics.perform(HapticKind.Tick)
                            currentIndex = activeIdx + 1
                        } else if (totalDrag > 60 && activeIdx > 0) {
                            haptics.perform(HapticKind.Tick)
                            currentIndex = activeIdx - 1
                        }
                        totalDrag = 0f
                        dragOffsetX = 0f
                    },
                    onDragCancel = {
                        totalDrag = 0f
                        dragOffsetX = 0f
                    }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 28.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .enterOnce(0),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GhostPill(
                    text = "← STUDIO",
                    onClick = onBack,
                    height = 44.dp
                )

                Text(
                    text = "FILE ${safeIndex + 1} OF ${sampleFiles.size}",
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .offset { IntOffset(dragOffsetX.roundToInt(), (polaroidOffsetY.value * density).roundToInt()) }
                    .graphicsLayer { rotationZ = polaroidRotation.value },
                contentAlignment = Alignment.Center
            ) {
                PolaroidFrame(
                    file = currentFile,
                    shadowOffsetDpProvider = { polaroidShadow.value }
                )
            }

            if (!currentFile.isSupportedInput && currentFile.unsupportedReason != null) {
                Spacer(modifier = Modifier.height(6.dp))
                ShifyCard(backgroundColor = colors.errorBg, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = currentFile.unsupportedReason,
                        style = ShifyType.monoLabel,
                        color = colors.errorText
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            AnimatedContent(
                targetState = currentFile,
                transitionSpec = {
                    fadeIn(Motion.enterTween(Motion.Duration.short)) togetherWith
                        fadeOut(Motion.exitTween(Motion.Duration.shortExit))
                },
                label = "spec_transition"
            ) { targetFile ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    targetFile.specs.forEachIndexed { idx, spec ->
                        Box(modifier = Modifier.enterOnce(idx)) {
                            SettingRow(label = spec.label) {
                                Text(
                                    text = spec.value,
                                    style = ShifyType.monoLabel,
                                    color = colors.muted
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .enterOnce(3),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (currentFile.isSupportedInput) {
                        PrimaryButton(
                            text = "Shift this →",
                            variant = ButtonVariant.LIME,
                            onClick = { onShiftThis(currentFile.id) }
                        )
                    } else {
                        PrimaryButton(
                            text = "Back to Studio",
                            variant = ButtonVariant.OUTLINED,
                            onClick = onBack
                        )
                    }
                }

                PrimaryButton(
                    text = "✕",
                    variant = ButtonVariant.ICON_SQUARE,
                    contentDescriptionText = "Remove file",
                    onClick = {
                        val remainingCount = sampleFiles.size
                        val wasLastFile = remainingCount <= 1
                        onRemoveFile(currentFile.id)
                        if (wasLastFile) {
                            onBack()
                        } else if (safeIndex >= remainingCount - 1) {
                            currentIndex = remainingCount - 2
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PolaroidFrame(
    file: FileItem,
    shadowOffsetDpProvider: () -> Float
) {
    val colors = ShifyTheme.colors
    val context = LocalContext.current

    var previewResult by remember(file.contentUriString, file.family) {
        mutableStateOf(FilePreviewResult())
    }
    LaunchedEffect(file.contentUriString, file.family) {
        previewResult = withContext(Dispatchers.IO) {
            MediaPreviewLoader.loadPreview(context, file, targetMaxPx = 540)
        }
    }

    val loadedBitmap = remember(previewResult.bitmap) {
        previewResult.bitmap?.asImageBitmap()
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset { IntOffset(0, shadowOffsetDpProvider().dp.roundToPx()) }
                .graphicsLayer { alpha = if (shadowOffsetDpProvider() > 0f) 1f else 0f }
                .clip(RoundedCornerShape(6.dp))
                .background(colors.panel)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFFF2EDE2))
                .padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 36.dp)
        ) {
            if (loadedBitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = loadedBitmap,
                        contentDescription = file.fullName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (file.family == FileFamily.VIDEO) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.ink.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.size(30.dp)) {
                                val p = Path().apply {
                                    moveTo(size.width * 0.25f, size.height * 0.15f)
                                    lineTo(size.width * 0.85f, size.height * 0.50f)
                                    lineTo(size.width * 0.25f, size.height * 0.85f)
                                    close()
                                }
                                drawPath(path = p, color = colors.bone)
                            }
                        }
                    }
                }
            } else {
                when (file.family) {
                    FileFamily.IMAGE -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .background(Color(0xFFFF8A5B)),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawCircle(
                                    color = Color(0xFFF2EDE2),
                                    radius = 45.dp.toPx(),
                                    center = Offset(145.dp.toPx(), 95.dp.toPx())
                                )
                                drawRect(
                                    color = Color(0xFF2B2A5E),
                                    topLeft = Offset(0f, size.height - 70.dp.toPx()),
                                    size = Size(size.width, 70.dp.toPx())
                                )
                            }
                        }
                    }
                    FileFamily.AUDIO -> {
                        val bars = previewResult.waveformBars ?: listOf(
                            0.20f, 0.45f, 0.70f, 0.90f, 0.50f, 0.75f, 1.0f, 0.65f,
                            0.85f, 0.55f, 0.95f, 0.70f, 0.40f, 0.80f, 0.35f, 0.25f
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .background(colors.formatAudio),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val barWidth = 6.dp.toPx()
                                val spacing = 8.dp.toPx()
                                val numBars = bars.size
                                val totalW = numBars * (barWidth + spacing)
                                val startX = (size.width - totalW) / 2
                                val centerY = size.height / 2
                                val maxH = 132.dp.toPx()

                                for (i in 0 until numBars) {
                                    val h = (bars[i].coerceIn(0.15f, 1.0f)) * maxH
                                    val x = startX + i * (barWidth + spacing)
                                    drawRect(
                                        color = colors.ink,
                                        topLeft = Offset(x, centerY - h / 2),
                                        size = Size(barWidth, h)
                                    )
                                }
                            }
                        }
                    }
                    FileFamily.VIDEO -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .background(colors.formatVideo),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val slateWidth = 80.dp.toPx()
                                val slateHeight = 80.dp.toPx()
                                val left = (size.width - slateWidth) / 2
                                val top = (size.height - slateHeight) / 2

                                drawRoundRect(
                                    color = colors.bone,
                                    topLeft = Offset(left, top),
                                    size = Size(slateWidth, slateHeight),
                                    cornerRadius = CornerRadius(8.dp.toPx())
                                )

                                val path = Path().apply {
                                    moveTo(left + 30.dp.toPx(), top + 25.dp.toPx())
                                    lineTo(left + 55.dp.toPx(), top + 40.dp.toPx())
                                    lineTo(left + 30.dp.toPx(), top + 55.dp.toPx())
                                    close()
                                }
                                drawPath(path = path, color = colors.ink)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = file.fullName,
                style = ShifyType.display(24f),
                color = colors.ink
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${file.extension.uppercase()} · ${file.sizeFormatted}",
                style = ShifyType.monoLabel,
                color = Color(0xFF6B665C)
            )
        }
    }
}
