package com.shify.app.ui.screens.studio

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shify.app.data.format.FileMetadataExtractor
import com.shify.app.data.format.ImportResult
import com.shify.app.model.FileItem
import com.shify.app.model.FileRegistry
import com.shify.app.model.SupportedFormatsData
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.GhostPill
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.ShifyCard
import com.shify.app.ui.components.enterOnce
import com.shify.app.ui.components.pressable
import com.shify.app.ui.theme.BricolageFontFamily
import com.shify.app.ui.theme.HapticKind
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyTokens
import com.shify.app.ui.theme.ShifyType
import com.shify.app.ui.theme.rememberShifyHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StudioScreen(
    onNavigateToInspector: (String) -> Unit,
    onNavigateToSetupBatch: () -> Unit,
    onNavigateToSetupSingle: (String) -> Unit,
    onOpenGallery: () -> Unit
) {
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val context = LocalContext.current
    val queuedFiles by FileRegistry.queuedFiles.collectAsState()

    fun processPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        coroutineScope.launch {
            val outcomes = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: SecurityException) {
                        // Photo picker or transient provider URIs remain readable during active session
                    } catch (_: Exception) {}
                    FileMetadataExtractor.extractMetadataResult(context, uri)
                }
            }
            val validItems = outcomes.mapNotNull { (it as? ImportResult.Success)?.fileItem }
            val errors = outcomes.mapNotNull { it as? ImportResult.Error }

            if (validItems.isNotEmpty()) {
                FileRegistry.enqueueAll(validItems)
                val unsupported = validItems.filterNot { it.isSupportedInput }
                if (unsupported.isEmpty()) {
                    haptics.perform(HapticKind.Confirm)
                } else {
                    haptics.perform(HapticKind.Tick)
                    snackbarHostState.showSnackbar(
                        "${unsupported.first().fullName}: ${unsupported.first().unsupportedReason ?: "Unsupported format"}"
                    )
                }
            }
            if (errors.isNotEmpty()) {
                haptics.perform(HapticKind.Reject)
                val firstErr = errors.first()
                snackbarHostState.showSnackbar("${firstErr.displayName}: ${firstErr.reason}")
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris: List<Uri> ->
        processPickedUris(uris)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        processPickedUris(uris)
    }

    fun launchDocumentPicker() {
        haptics.perform(HapticKind.Tick)
        try {
            documentPickerLauncher.launch(arrayOf("image/*", "audio/*", "video/*", "*/*"))
        } catch (_: Exception) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("No file picker available on this device")
            }
        }
    }

    fun launchGalleryPicker() {
        haptics.perform(HapticKind.Tick)
        try {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        } catch (_: Exception) {
            launchDocumentPicker()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 28.dp)
        ) {
            // Header mono: "STUDIO" left, "N FILES QUEUED" right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .enterOnce(0),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "STUDIO",
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
                val countLabel = if (queuedFiles.size == 1) "1 FILE QUEUED" else "${queuedFiles.size} FILES QUEUED"
                Text(
                    text = countLabel,
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
            }

            // Title: display 54, two lines: "What are we / shifting" + lime "?"
            Row(
                modifier = Modifier
                    .padding(top = 18.dp, bottom = 16.dp)
                    .enterOnce(1)
                    .pressable(
                        onClick = onOpenGallery
                    ),
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "What are we",
                        style = ShifyType.display(54f),
                        color = colors.text
                    )
                    Row {
                        Text(
                            text = "shifting",
                            style = ShifyType.display(54f),
                            color = colors.text
                        )
                        Text(
                            text = "?",
                            style = ShifyType.display(54f),
                            color = colors.lime
                        )
                    }
                }
            }

            if (queuedFiles.isEmpty()) {
                // EMPTY STATE: Large asymmetric dropzone fills remaining space
                EmptyDropzone(
                    onPickFiles = { launchDocumentPicker() },
                    onPickGallery = { launchGalleryPicker() },
                    onPickFilesSAF = { launchDocumentPicker() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = ShifyTokens.Space.NavBottomClearance)
                )
            } else {
                // POPULATED STATE: Compact lime-dashed strip, list of cards, pinned CTA
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = ShifyTokens.Space.NavBottomClearance),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CompactDropzoneStrip(
                        onAddMore = { launchDocumentPicker() }
                    )

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = queuedFiles,
                            key = { it.id },
                            contentType = { "queued_file" }
                        ) { file ->
                            Box(modifier = Modifier.animateItem()) {
                                PickedFileCard(
                                    file = file,
                                    onClick = { onNavigateToInspector(file.id) },
                                    onRemove = {
                                        FileRegistry.removeFromQueue(file.id)
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Removed ${file.fullName}")
                                        }
                                    }
                                )
                            }
                        }
                    }

                    val ctaText = if (queuedFiles.size == 1) {
                        "Shift 1 file →"
                    } else {
                        "Shift ${queuedFiles.size} files →"
                    }
                    PrimaryButton(
                        text = ctaText,
                        variant = ButtonVariant.LIME,
                        onClick = {
                            if (queuedFiles.size == 1) {
                                onNavigateToSetupSingle(queuedFiles.first().id)
                            } else if (queuedFiles.size > 1) {
                                onNavigateToSetupBatch()
                            }
                        }
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 90.dp, start = 22.dp, end = 22.dp)
        ) {
            SnackbarHost(hostState = snackbarHostState)
        }
    }
}

@Composable
private fun EmptyDropzone(
    onPickFiles: () -> Unit,
    onPickGallery: () -> Unit,
    onPickFilesSAF: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val reducedMotion = LocalReducedMotion.current

    val dashPhaseState: State<Float>?
    val plusPulseState: State<Float>?
    if (!reducedMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "dropzone_idle")
        dashPhaseState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 28f,
            animationSpec = infiniteRepeatable(
                animation = tween(12000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "dash_phase"
        )
        plusPulseState = infiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(
                animation = tween(1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "plus_pulse"
        )
    } else {
        dashPhaseState = null
        plusPulseState = null
    }
    val dashIntervals = remember { floatArrayOf(16f, 12f) }

    Box(
        modifier = modifier
            .clip(ShifyTokens.Radius.Dropzone)
            .drawWithCache {
                val strokeWidth = 3.dp.toPx()
                val path = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = strokeWidth / 2,
                            top = strokeWidth / 2,
                            right = size.width - strokeWidth / 2,
                            bottom = size.height - strokeWidth / 2,
                            topLeftCornerRadius = CornerRadius(40.dp.toPx()),
                            topRightCornerRadius = CornerRadius(40.dp.toPx()),
                            bottomRightCornerRadius = CornerRadius(120.dp.toPx()),
                            bottomLeftCornerRadius = CornerRadius(40.dp.toPx())
                        )
                    )
                }
                onDrawBehind {
                    val phase = dashPhaseState?.value ?: 0f
                    drawPath(
                        path = path,
                        color = colors.lime,
                        style = Stroke(
                            width = strokeWidth,
                            pathEffect = PathEffect.dashPathEffect(dashIntervals, phase)
                        )
                    )
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val pulse = plusPulseState?.value ?: 1.0f
                        scaleX = pulse
                        scaleY = pulse
                    }
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(colors.lime)
                    .pressable(onClick = onPickFiles)
                    .semantics { contentDescription = "Pick files" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+",
                    fontFamily = BricolageFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 60.sp,
                    color = colors.ink,
                    lineHeight = 60.sp
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Feed me.",
                style = ShifyType.display(46f),
                color = colors.text
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "EMPTY. SUSPICIOUSLY CLEAN.\nTAP TO PICK · IMAGE AUDIO VIDEO",
                style = ShifyType.monoLabel,
                color = colors.muted,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostPill(text = "FILES", onClick = onPickFilesSAF, height = 36.dp)
                GhostPill(text = "GALLERY", onClick = onPickGallery, height = 36.dp)
            }
        }
    }
}

@Composable
private fun CompactDropzoneStrip(
    onAddMore: () -> Unit
) {
    val colors = ShifyTheme.colors
    val reducedMotion = LocalReducedMotion.current

    val dashPhaseState: State<Float>? = if (!reducedMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "compact_dash")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 20f,
            animationSpec = infiniteRepeatable(
                animation = tween(10000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "compact_dash_phase"
        )
    } else null
    val dashIntervals = remember { floatArrayOf(12f, 8f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(ShifyTokens.Radius.Tile))
            .drawWithCache {
                val strokeWidth = 2.dp.toPx()
                val corner = CornerRadius(18.dp.toPx())
                onDrawBehind {
                    val phase = dashPhaseState?.value ?: 0f
                    drawRoundRect(
                        color = colors.lime,
                        size = size,
                        cornerRadius = corner,
                        style = Stroke(
                            width = strokeWidth,
                            pathEffect = PathEffect.dashPathEffect(dashIntervals, phase)
                        )
                    )
                }
            }
            .pressable(onClick = onAddMore)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "+ ADD MORE FILES TO QUEUE",
                style = ShifyType.monoLabel,
                color = colors.lime
            )
        }
    }
}

@Composable
private fun PickedFileCard(
    file: FileItem,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = ShifyTheme.colors
    val barColor = if (!file.isSupportedInput) colors.error else SupportedFormatsData.getFamilyColor(file.family)

    ShifyCard(
        onClick = onClick,
        backgroundColor = if (!file.isSupportedInput) colors.errorBg else colors.panel,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 12.dp, height = 36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(barColor)
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.fullName,
                    style = ShifyType.body(15f, FontWeight.Medium),
                    color = colors.text,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(2.dp))
                val subText = if (file.isSupportedInput) {
                    "${file.extension.uppercase()} · ${file.sizeFormatted}"
                } else {
                    "${file.extension.uppercase().ifBlank { "FILE" }} · ${file.unsupportedReason ?: "Unsupported"}"
                }
                Text(
                    text = subText,
                    style = ShifyType.monoLabel,
                    color = if (file.isSupportedInput) colors.muted else colors.errorText,
                    maxLines = 1
                )
            }

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .pressable(onClick = onRemove)
                    .semantics { contentDescription = "Remove file" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "✕",
                    fontFamily = BricolageFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = colors.muted
                )
            }
        }
    }
}
