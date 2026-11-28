package com.shify.app.ui.screens.complete

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.shify.app.data.db.ConversionHistoryEntity
import com.shify.app.data.db.ConversionHistoryRepository
import com.shify.app.data.format.FormatRegistry
import com.shify.app.data.settings.OutputNaming
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.storage.OutputManager
import com.shify.app.engine.BatchProgressSnapshot
import com.shify.app.engine.ConversionManager
import com.shify.app.engine.ConversionOptionsCodec
import com.shify.app.engine.JobStatus
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.FormatPill
import com.shify.app.ui.components.GhostPill
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.ShifyCard
import com.shify.app.ui.components.Stamp
import com.shify.app.ui.components.enterOnce
import com.shify.app.ui.components.pressable
import com.shify.app.ui.navigation.ShifyScreen
import com.shify.app.ui.theme.HapticKind
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyTokens
import com.shify.app.ui.theme.ShifyType
import com.shify.app.ui.theme.rememberShifyHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private data class CompletedItemDisplay(
    val id: String,
    val outputName: String,
    val outputPathOrUri: String?,
    val destinationLabel: String,
    val targetFormat: String,
    val sourceSizeBytes: Long,
    val outputSizeBytes: Long,
    val isSuccess: Boolean,
    val failReason: String?,
    val outputExists: Boolean
)

@Composable
fun ConversionCompleteScreen(
    batchId: String,
    historyId: Long = -1L,
    onShiftAnother: () -> Unit,
    onRetryHistory: ((Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val coroutineScope = rememberCoroutineScope()

    val isHistoryView = batchId == ShifyScreen.Complete.HISTORY_SENTINEL && historyId > 0L
    val conversionManager = remember(context) { ConversionManager.getInstance(context) }
    val historyRepo = remember(context) { ConversionHistoryRepository.getInstance(context) }

    var historyEntity by remember(historyId) { mutableStateOf<ConversionHistoryEntity?>(null) }
    var fileCheckTick by remember { mutableIntStateOf(0) }
    var renameOverrideMap by remember { mutableStateOf<Map<String, Pair<String, String>>>(emptyMap()) }
    var renameDialogItem by remember { mutableStateOf<CompletedItemDisplay?>(null) }
    var renameDraftText by remember { mutableStateOf("") }
    var exportPendingItem by remember { mutableStateOf<CompletedItemDisplay?>(null) }

    LaunchedEffect(isHistoryView, historyId) {
        if (isHistoryView) {
            historyEntity = withContext(Dispatchers.IO) {
                historyRepo.getEntityById(historyId)
            }
        }
    }

    val batchSnapshot by conversionManager.observeBatch(batchId).collectAsState(
        initial = BatchProgressSnapshot(batchId, emptyList(), 100, null, 0, 0, 0, 0)
    )

    // Resolve authoritative items either from batch or single history item
    var items by remember { mutableStateOf<List<CompletedItemDisplay>>(emptyList()) }
    LaunchedEffect(isHistoryView, historyEntity, batchSnapshot, fileCheckTick, renameOverrideMap) {
        items = withContext(Dispatchers.IO) {
            if (isHistoryView) {
                val h = historyEntity ?: return@withContext emptyList()
                val override = renameOverrideMap[h.id.toString()]
                val outPath = override?.first ?: h.outputUri
                val exists = OutputManager.doesOutputExist(context, outPath)
                val outName = override?.second
                    ?: h.outputFileName
                    ?: outPath?.let { path ->
                        if (path.startsWith("content://")) {
                            OutputManager.queryDisplayName(context, Uri.parse(path))
                        } else {
                            File(path).name
                        }
                    }
                    ?: OutputNaming.buildDisplayName(h.filename.substringBeforeLast('.'), h.targetFormat)
                val decodedDestLabel = h.optionsPayload?.takeIf { it.isNotBlank() }?.let { payload ->
                    val dec = ConversionOptionsCodec.decode(payload, h.targetFormat)
                    when (dec.destinationMode) {
                        SaveDestinationMode.CUSTOM_FOLDER -> dec.customFolderLabel
                        SaveDestinationMode.SHIFY_CONVERSATIONS -> {
                            val isAudioTarget = (FormatRegistry.getFamily(h.targetFormat)?.name ?: h.family)
                                .equals(FileFamily.AUDIO.name, ignoreCase = true)
                            if (isAudioTarget) "Music/SHIFY Conversations"
                            else SaveDestinationMode.SHIFY_CONVERSATIONS.defaultDisplayPath
                        }
                        null -> null
                    }
                }
                val destLabel = decodedDestLabel
                    ?: h.settingsSummary.split(" · ").lastOrNull()?.takeIf {
                        it.contains("SHIFY Conversations", ignoreCase = true) || it.contains('/')
                    }
                    ?: SaveDestinationMode.SHIFY_CONVERSATIONS.defaultDisplayPath
                listOf(
                    CompletedItemDisplay(
                        id = h.id.toString(),
                        outputName = outName,
                        outputPathOrUri = outPath,
                        destinationLabel = destLabel,
                        targetFormat = h.targetFormat,
                        sourceSizeBytes = h.originalSizeBytes,
                        outputSizeBytes = h.outputSizeBytes,
                        isSuccess = h.status == "SUCCESS",
                        failReason = h.failReason,
                        outputExists = exists
                    )
                )
            } else {
                batchSnapshot.jobs.map { job ->
                    val override = renameOverrideMap[job.jobId]
                    val outPath = override?.first ?: job.outputPath
                    val exists = OutputManager.doesOutputExist(context, outPath)
                    val outName = override?.second
                        ?: job.outputName
                        ?: OutputNaming.buildDisplayName(job.filename.substringBeforeLast('.'), job.targetFormat)
                    val destLabel = job.destinationLabel.ifBlank {
                        SaveDestinationMode.SHIFY_CONVERSATIONS.defaultDisplayPath
                    }
                    CompletedItemDisplay(
                        id = job.jobId,
                        outputName = outName,
                        outputPathOrUri = outPath,
                        destinationLabel = destLabel,
                        targetFormat = job.targetFormat,
                        sourceSizeBytes = job.originalSizeBytes,
                        outputSizeBytes = job.outputSizeBytes,
                        isSuccess = job.state == JobStatus.DONE.name,
                        failReason = job.failReason,
                        outputExists = exists
                    )
                }
            }
        }
    }

    val successfulItems = remember(items) { items.filter { it.isSuccess } }
    val failedItems = remember(items) { items.filter { !it.isSuccess } }

    val origTotalBytes = remember(items) {
        (successfulItems.ifEmpty { items }).sumOf { it.sourceSizeBytes }.coerceAtLeast(1L)
    }
    val afterTotalBytes = remember(successfulItems) {
        successfulItems.sumOf { it.outputSizeBytes }
    }

    val origSizeStr = FileItem.formatByteSize(origTotalBytes)
    val outSizeStr = FileItem.formatByteSize(afterTotalBytes)
    val actualRatio = (afterTotalBytes.toDouble() / origTotalBytes.toDouble()).coerceIn(0.05, 1.0).toFloat()
    val isSizeIncrease = afterTotalBytes > origTotalBytes
    val deltaPct = abs(((1.0 - (afterTotalBytes.toDouble() / origTotalBytes.toDouble())) * 100.0).toInt())

    val timestampMillis = historyEntity?.timestampMillis ?: System.currentTimeMillis()
    val timeFormatted = remember(timestampMillis) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMillis))
    }

    val screenThump = remember { Animatable(0f) }
    val shiftAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val edAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    var animateStamp by remember { mutableStateOf(!reducedMotion) }

    val beforeBarFraction = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val afterBarFraction = remember { Animatable(if (reducedMotion) actualRatio else 0f) }
    val savingsAnim = remember { Animatable(if (reducedMotion) deltaPct.toFloat() else 0f) }
    val confettiAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }

    val saveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destinationUri ->
        val pending = exportPendingItem
        exportPendingItem = null
        val srcPathOrUri = pending?.outputPathOrUri
        if (destinationUri != null && !srcPathOrUri.isNullOrBlank()) {
            haptics.perform(HapticKind.Confirm)
            coroutineScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    OutputManager.exportToSafUri(context, srcPathOrUri, destinationUri)
                }
                val msg = if (ok) "Saved ${pending.outputName}" else "Failed to save ${pending.outputName}"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(actualRatio, deltaPct) {
        if (reducedMotion) {
            beforeBarFraction.snapTo(1f)
            afterBarFraction.snapTo(actualRatio)
            savingsAnim.snapTo(deltaPct.toFloat())
        } else {
            shiftAlpha.animateTo(1f, Motion.enterTween(Motion.Duration.short))
            delay(80)
            edAlpha.animateTo(1f, Motion.enterTween(Motion.Duration.short))
            delay(100)
            animateStamp = true
            launch {
                screenThump.animateTo(4f, Motion.enterTween(40))
                screenThump.animateTo(0f, Motion.exitTween(40))
            }
            launch { confettiAlpha.animateTo(1f, Motion.enterTween(Motion.Duration.medium)) }
            beforeBarFraction.animateTo(1f, Motion.enterTween(Motion.Duration.medium))
            delay(50)
            afterBarFraction.animateTo(actualRatio, Motion.enterTween(Motion.Duration.medium))
            savingsAnim.animateTo(deltaPct.toFloat(), Motion.enterTween(Motion.Duration.medium))
        }
    }

    fun shareItem(item: CompletedItemDisplay) {
        val path = item.outputPathOrUri ?: return
        val mime = FormatRegistry.getMimeType(item.targetFormat)
        try {
            val uri = OutputManager.resolveShareUri(context, path) ?: run {
                Toast.makeText(context, "Output file missing from storage", Toast.LENGTH_SHORT).show()
                return
            }
            val intent = OutputManager.createShareIntentForUri(uri, mime)
            context.startActivity(Intent.createChooser(intent, "Share ${item.outputName}"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No compatible share app found", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareBatch(list: List<CompletedItemDisplay>) {
        val uris = ArrayList<Uri>()
        list.forEach { item ->
            OutputManager.resolveShareUri(context, item.outputPathOrUri)?.let { uris.add(it) }
        }
        if (uris.isEmpty()) {
            Toast.makeText(context, "No output files available to share", Toast.LENGTH_SHORT).show()
            return
        }
        if (uris.size == 1) {
            shareItem(list.first())
            return
        }
        try {
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share ${uris.size} shifted files"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No compatible share app found", Toast.LENGTH_SHORT).show()
        }
    }

    fun openItem(item: CompletedItemDisplay) {
        val path = item.outputPathOrUri ?: return
        val intent = OutputManager.createOpenIntent(context, path, FormatRegistry.getMimeType(item.targetFormat))
        if (intent == null) {
            Toast.makeText(context, "Output file missing from storage", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No viewer app found for ${item.targetFormat}", Toast.LENGTH_SHORT).show()
        }
    }

    val primarySuccess = successfulItems.firstOrNull()
    val stampText = when {
        successfulItems.size > 1 -> "${successfulItems.size} FILES"
        primarySuccess != null -> primarySuccess.targetFormat.uppercase()
        items.isNotEmpty() -> items.first().targetFormat.uppercase()
        else -> "DONE"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .offset { IntOffset(0, (screenThump.value * density).roundToInt()) }
    ) {
        // Confetti shapes
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = confettiAlpha.value }
                .clearAndSetSemantics { }
        ) {
            Box(
                modifier = Modifier
                    .offset(x = 300.dp, y = 70.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.formatAudio)
            )
            Box(
                modifier = Modifier
                    .offset(x = 40.dp, y = 230.dp)
                    .size(26.dp)
                    .rotate(20f)
                    .background(colors.formatImage)
            )
            Box(
                modifier = Modifier
                    .offset(x = 330.dp, y = 330.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(colors.formatVideo)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = if (isHistoryView && primarySuccess == null && failedItems.isNotEmpty()) {
                        "FAILED · $timeFormatted"
                    } else {
                        "DONE · $timeFormatted"
                    },
                    style = ShifyType.monoLabel,
                    color = if (isHistoryView && primarySuccess == null) colors.errorText else colors.muted,
                    modifier = Modifier.enterOnce(0)
                )

                Column(modifier = Modifier.padding(top = 20.dp)) {
                    Text(
                        text = if (isHistoryView && primarySuccess == null) "FAIL" else "SHIFT",
                        style = ShifyType.display(112f),
                        color = if (isHistoryView && primarySuccess == null) colors.error else colors.lime,
                        modifier = Modifier.graphicsLayer { alpha = shiftAlpha.value }
                    )
                    Text(
                        text = "ED.",
                        style = ShifyType.display(112f),
                        color = if (isHistoryView && primarySuccess == null) colors.error else colors.lime,
                        modifier = Modifier.graphicsLayer { alpha = edAlpha.value }
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(x = (-6).dp, y = (-26).dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Stamp(
                        text = stampText,
                        initialRotation = 7f,
                        animateImpact = animateStamp
                    )
                }

                if (successfulItems.isNotEmpty()) {
                    ShifyCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = "BEFORE", style = ShifyType.monoLabel, color = colors.muted)
                                Text(text = origSizeStr, style = ShifyType.monoLabel, color = colors.muted)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(colors.track)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(beforeBarFraction.value)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(colors.muted)
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = "AFTER", style = ShifyType.monoLabel, color = colors.lime)
                                val signPrefix = if (isSizeIncrease) "+" else "−"
                                Text(
                                    text = "$outSizeStr · $signPrefix${savingsAnim.value.toInt()}%",
                                    style = ShifyType.monoLabel,
                                    color = colors.lime
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(colors.track)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(afterBarFraction.value)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(colors.lime)
                                )
                            }
                        }
                    }

                    // Output file name + rename + open/missing indicator
                    // Output file name + destination + rename + open/missing indicator
                    Spacer(modifier = Modifier.height(12.dp))
                    if (primarySuccess != null) {
                        Text(
                            text = "SAVED TO ${primarySuccess.destinationLabel.uppercase()}",
                            style = ShifyType.monoLabel,
                            color = colors.muted,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    items.forEach { item ->
                        ShifyCard(
                            backgroundColor = if (!item.isSuccess) colors.errorBg else colors.panel,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.outputName,
                                        style = ShifyType.body(15f, FontWeight.Medium),
                                        color = colors.text,
                                        maxLines = 1
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val metaText = when {
                                        !item.isSuccess -> item.failReason ?: "Conversion failed"
                                        !item.outputExists -> "Output file moved or deleted"
                                        else -> "${item.targetFormat} · ${FileItem.formatByteSize(item.outputSizeBytes)} · ${item.destinationLabel}"
                                    }
                                    Text(
                                        text = metaText,
                                        style = ShifyType.monoLabel,
                                        color = if (!item.isSuccess || !item.outputExists) colors.errorText else colors.muted,
                                        maxLines = 1
                                    )
                                }

                                if (item.isSuccess && item.outputExists) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (item.outputPathOrUri != null) {
                                            GhostPill(
                                                text = "✎",
                                                height = 32.dp,
                                                onClick = {
                                                    renameDraftText = item.outputName.substringBeforeLast('.', item.outputName)
                                                    renameDialogItem = item
                                                }
                                            )
                                        }
                                        FormatPill(
                                            text = "OPEN",
                                            backgroundColor = colors.lime,
                                            textColor = colors.ink,
                                            onClick = { openItem(item) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (failedItems.isNotEmpty()) {
                    ShifyCard(backgroundColor = colors.errorBg, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = failedItems.first().outputName,
                                style = ShifyType.body(16f, FontWeight.Medium),
                                color = colors.text
                            )
                            Text(
                                text = failedItems.first().failReason ?: "Conversion failed",
                                style = ShifyType.monoLabel,
                                color = colors.errorText
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .enterOnce(3),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val exportablePrimary = successfulItems.firstOrNull { it.outputExists }
                if (exportablePrimary != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            PrimaryButton(
                                text = if (successfulItems.count { it.outputExists } > 1) "Share all" else "Share",
                                variant = ButtonVariant.LIME,
                                onClick = {
                                    haptics.perform(HapticKind.Tick)
                                    shareBatch(successfulItems.filter { it.outputExists })
                                }
                            )
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            PrimaryButton(
                                text = "Save to Files",
                                variant = ButtonVariant.BONE,
                                onClick = {
                                    haptics.perform(HapticKind.Tick)
                                    val src = exportablePrimary.outputPathOrUri
                                    if (!src.isNullOrBlank() && exportablePrimary.outputExists) {
                                        exportPendingItem = exportablePrimary
                                        try {
                                            saveFileLauncher.launch(exportablePrimary.outputName)
                                        } catch (_: Exception) {
                                            exportPendingItem = null
                                        }
                                    } else {
                                        Toast.makeText(context, "Output file missing from storage", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    }
                } else if (isHistoryView && onRetryHistory != null) {
                    PrimaryButton(
                        text = "Retry conversion →",
                        variant = ButtonVariant.LIME,
                        onClick = { onRetryHistory(historyId) }
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .pressable(onClick = onShiftAnother),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isHistoryView) "BACK TO STUDIO →" else "SHIFT ANOTHER →",
                        style = ShifyType.monoPill,
                        color = colors.muted
                    )
                }
            }
        }

        // Rename dialog
        renameDialogItem?.let { item ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.ink.copy(alpha = 0.80f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { renameDialogItem = null }
                    )
                    .padding(22.dp),
                contentAlignment = Alignment.Center
            ) {
                ShifyCard(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = colors.panel
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Rename output",
                            style = ShifyType.display(28f),
                            color = colors.text
                        )
                        BasicTextField(
                            value = renameDraftText,
                            onValueChange = { renameDraftText = it },
                            singleLine = true,
                            textStyle = ShifyType.body(16f).copy(color = colors.text),
                            cursorBrush = SolidColor(colors.lime),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.background)
                                .border(1.dp, colors.track, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                PrimaryButton(
                                    text = "Cancel",
                                    variant = ButtonVariant.OUTLINED,
                                    onClick = { renameDialogItem = null }
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                PrimaryButton(
                                    text = "Save",
                                    variant = ButtonVariant.LIME,
                                    onClick = {
                                        val path = item.outputPathOrUri
                                        val newName = renameDraftText
                                        renameDialogItem = null
                                        if (!path.isNullOrBlank()) {
                                            coroutineScope.launch {
                                                val renamed = withContext(Dispatchers.IO) {
                                                    OutputManager.renameOutput(context, path, newName)
                                                }
                                                if (renamed != null) {
                                                    renameOverrideMap = renameOverrideMap + (item.id to renamed)
                                                    fileCheckTick++
                                                    haptics.perform(HapticKind.Confirm)
                                                } else {
                                                    Toast.makeText(context, "Could not rename file", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
