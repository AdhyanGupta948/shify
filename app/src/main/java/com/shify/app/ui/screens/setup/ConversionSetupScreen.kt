package com.shify.app.ui.screens.setup

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shify.app.data.format.AudioChannelsOption
import com.shify.app.data.format.AudioSampleRateOption
import com.shify.app.data.format.ConversionOptions
import com.shify.app.data.format.FormatRegistry
import com.shify.app.data.format.ImageResizePreset
import com.shify.app.data.format.VideoFpsOption
import com.shify.app.data.format.VideoResolutionPreset
import com.shify.app.data.settings.AppSettings
import com.shify.app.data.settings.OutputNaming
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.settings.SettingsRepository
import com.shify.app.data.storage.FolderPermissionStatus
import com.shify.app.data.storage.OutputManager
import com.shify.app.engine.BatchConversionRequest
import com.shify.app.engine.ConversionManager
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import com.shify.app.model.FileRegistry
import com.shify.app.model.SupportedFormatsData
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.FormatChoiceRow
import com.shify.app.ui.components.FormatChoiceState
import com.shify.app.ui.components.FormatPill
import com.shify.app.ui.components.GhostPill
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.QualitySlider
import com.shify.app.ui.components.SegmentedControl
import com.shify.app.ui.components.SettingRow
import com.shify.app.ui.components.ShifyCard
import com.shify.app.ui.components.ShifyToggle
import com.shify.app.ui.components.enterOnce
import com.shify.app.ui.components.pressable
import com.shify.app.ui.navigation.ShifyScreen
import com.shify.app.ui.theme.HapticKind
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyType
import com.shify.app.ui.theme.rememberShifyHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val AUDIO_BITRATE_LABELS = listOf("128K", "192K", "256K", "320K")
private val AUDIO_BITRATE_VALUES = listOf(128, 192, 256, 320)
private val VIDEO_BITRATE_LABELS = listOf("AUTO", "1.5M", "3M", "6M")
private val VIDEO_BITRATE_VALUES = listOf<Int?>(null, 1500, 3000, 6000)
private val DEST_MODE_LABELS = listOf("SHIFY CONV.", "CUSTOM")

@Composable
fun ConversionSetupScreen(
    fileId: String,
    onBack: () -> Unit,
    onStartBatchConversion: (batchId: String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val coroutineScope = rememberCoroutineScope()

    val settingsRepo = remember(context) { SettingsRepository.getInstance(context) }
    val settings by settingsRepo.settingsFlow.collectAsState(initial = AppSettings())
    val queuedFiles by FileRegistry.queuedFiles.collectAsState()

    var destPermissionRefreshTick by remember { mutableIntStateOf(0) }
    var customFolderStatus by remember { mutableStateOf(FolderPermissionStatus.NOT_SELECTED) }
    LaunchedEffect(settings.customFolderUriString, destPermissionRefreshTick) {
        customFolderStatus = withContext(Dispatchers.IO) {
            OutputManager.checkCustomFolderStatus(context, settings.customFolderUriString)
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                destPermissionRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            haptics.perform(HapticKind.Confirm)
            coroutineScope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                }
                val label = withContext(Dispatchers.IO) {
                    SettingsRepository.formatTreeUriLabel(context, uri)
                }
                settingsRepo.setCustomFolderDestination(uri, label, setAsDefaultMode = true)
                destPermissionRefreshTick++
            }
        }
    }

    val isBatchMode = fileId == ShifyScreen.Setup.BATCH_SENTINEL
    val activeFiles: List<FileItem> = remember(fileId, queuedFiles) {
        if (isBatchMode) {
            queuedFiles.filter { it.isSupportedInput }.ifEmpty { queuedFiles }
        } else {
            listOf(FileRegistry.getFile(fileId))
        }
    }

    val isMixedFamilies = remember(activeFiles) {
        activeFiles.map { it.family }.toSet().size > 1
    }

    var focusedFileIndex by rememberSaveable(fileId) { mutableIntStateOf(0) }
    val safeFocusIndex = focusedFileIndex.coerceIn(0, (activeFiles.size - 1).coerceAtLeast(0))
    val primaryFile = activeFiles.getOrElse(safeFocusIndex) { activeFiles.first() }

    // Per-file target map so mixed batches configure every file honestly
    val perFileTargets = remember(fileId, activeFiles) {
        mutableStateMapOf<String, String>().apply {
            activeFiles.forEach { item ->
                val targets = FormatRegistry.getCompatibleTargets(item.extension)
                val preferred = when (item.family) {
                    FileFamily.IMAGE -> targets.firstOrNull { it == "WEBP" } ?: targets.firstOrNull()
                    FileFamily.AUDIO -> targets.firstOrNull { it == "MP3" } ?: targets.firstOrNull()
                    FileFamily.VIDEO -> targets.firstOrNull { it == "MP4" } ?: targets.firstOrNull()
                }
                if (preferred != null) {
                    put(item.id, preferred)
                }
            }
        }
    }

    val compatibleTargets = remember(activeFiles, safeFocusIndex, isMixedFamilies) {
        if (!isMixedFamilies && activeFiles.size > 1) {
            FormatRegistry.getCompatibleTargetsForBatch(activeFiles)
        } else {
            FormatRegistry.getCompatibleTargets(primaryFile.extension)
        }
    }

    val selectedTarget = perFileTargets[primaryFile.id]
        ?: compatibleTargets.firstOrNull()
        ?: ""

    fun selectTarget(fmt: String) {
        if (!isMixedFamilies && activeFiles.size > 1) {
            activeFiles.forEach { perFileTargets[it.id] = fmt }
        } else {
            perFileTargets[primaryFile.id] = fmt
        }
    }

    // Conversion options state seeded cleanly from persistent user preferences
    var qualityVal by rememberSaveable(fileId) { mutableIntStateOf(settings.defaultQuality) }
    LaunchedEffect(settings.defaultQuality) {
        qualityVal = settings.defaultQuality
    }
    var imageResizeIdx by rememberSaveable(fileId) { mutableIntStateOf(0) }
    var stripMetadata by rememberSaveable(fileId) { mutableStateOf(settings.stripMetadata) }

    var audioBitrateIdx by rememberSaveable(fileId) { mutableIntStateOf(1) } // 192K
    var audioSrIdx by rememberSaveable(fileId) { mutableIntStateOf(0) }
    var audioChIdx by rememberSaveable(fileId) { mutableIntStateOf(0) }

    var videoResIdx by rememberSaveable(fileId) { mutableIntStateOf(0) } // ORIG
    var videoFpsIdx by rememberSaveable(fileId) { mutableIntStateOf(0) } // ORIG
    var videoBitrateIdx by rememberSaveable(fileId) { mutableIntStateOf(0) } // AUTO
    var videoCodecIdx by rememberSaveable(selectedTarget) { mutableIntStateOf(0) }
    var videoAudioCodecIdx by rememberSaveable(selectedTarget) { mutableIntStateOf(0) }
    var includeVideoAudio by rememberSaveable(fileId) { mutableStateOf(true) }

    val targetSpec = remember(selectedTarget) { FormatRegistry.getFormatSpec(selectedTarget) }
    val videoCodecOptions = remember(selectedTarget) { FormatRegistry.getVideoCodecsForContainer(selectedTarget) }
    val videoAudioCodecOptions = remember(selectedTarget) { FormatRegistry.getAudioCodecsForVideoContainer(selectedTarget) }

    fun buildOptionsForFile(item: FileItem, target: String): ConversionOptions {
        val vCodecs = FormatRegistry.getVideoCodecsForContainer(target)
        val vAudioCodecs = FormatRegistry.getAudioCodecsForVideoContainer(target)
        val chosenVideoCodec = vCodecs.getOrNull(videoCodecIdx)?.id ?: vCodecs.firstOrNull()?.id
        val chosenVideoAudio = vAudioCodecs.getOrNull(videoAudioCodecIdx)?.id ?: vAudioCodecs.firstOrNull()?.id
        return ConversionOptions(
            targetFormat = target,
            qualityPercent = qualityVal,
            resizeMaxEdgePx = ImageResizePreset.entries.getOrNull(imageResizeIdx)?.maxEdgePx,
            stripMetadata = stripMetadata,
            audioBitrateKbps = AUDIO_BITRATE_VALUES.getOrElse(audioBitrateIdx) { 192 },
            audioSampleRateHz = AudioSampleRateOption.entries.getOrNull(audioSrIdx)?.hz,
            audioChannels = AudioChannelsOption.entries.getOrNull(audioChIdx)?.channels,
            videoCodecId = chosenVideoCodec,
            videoResolutionHeight = VideoResolutionPreset.entries.getOrNull(videoResIdx)?.targetHeight,
            videoFps = VideoFpsOption.entries.getOrNull(videoFpsIdx)?.fps,
            videoBitrateKbps = VIDEO_BITRATE_VALUES.getOrNull(videoBitrateIdx),
            includeAudio = includeVideoAudio,
            videoAudioCodecId = chosenVideoAudio,
            speedMode = settings.speedMode,
            destinationMode = settings.destinationMode,
            customFolderUriString = if (settings.destinationMode == SaveDestinationMode.CUSTOM_FOLDER) {
                settings.customFolderUriString
            } else null,
            customFolderLabel = settings.activeDestinationLabel
        )
    }

    val totalOrigBytes = remember(activeFiles) { activeFiles.sumOf { it.sizeBytes.coerceAtLeast(1L) } }
    val totalEstBytes = remember(
        activeFiles, selectedTarget, qualityVal, imageResizeIdx,
        audioBitrateIdx, audioSrIdx, audioChIdx,
        videoResIdx, videoCodecIdx, videoBitrateIdx, includeVideoAudio, videoAudioCodecIdx,
        perFileTargets.toMap()
    ) {
        activeFiles.sumOf { item ->
            val tgt = perFileTargets[item.id] ?: selectedTarget
            if (tgt.isBlank()) item.sizeBytes
            else FormatRegistry.estimateOutputBytes(item, buildOptionsForFile(item, tgt))
        }.coerceAtLeast(1024L)
    }

    val estFormatted = FileItem.formatByteSize(totalEstBytes)
    val origFormatted = FileItem.formatByteSize(totalOrigBytes)
    val deltaPct = ((1.0 - (totalEstBytes.toDouble() / totalOrigBytes.coerceAtLeast(1L).toDouble())) * 100.0).toInt()
    val savingsPillText = if (deltaPct >= 0) "−$deltaPct%" else "+${abs(deltaPct)}%"

    var lastPillQuality by remember { mutableIntStateOf(qualityVal) }
    val pillScale = remember { Animatable(1f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            pillScale.snapTo(1f)
            return@LaunchedEffect
        }
        snapshotFlow { qualityVal }.collect { q ->
            if (abs(q - lastPillQuality) >= 5) {
                lastPillQuality = q
                try {
                    pillScale.animateTo(1.08f, Motion.SpringSpec.snappy())
                    pillScale.animateTo(1.0f, Motion.SpringSpec.snappy())
                } finally {
                    pillScale.snapTo(1f)
                }
            }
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
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .enterOnce(0),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GhostPill(
                        text = if (isBatchMode) "← STUDIO" else "← INSPECT",
                        onClick = onBack,
                        height = 44.dp
                    )

                    val badgeText = if (activeFiles.size > 1) {
                        "${activeFiles.size} FILES · ${primaryFile.family.label.uppercase()}"
                    } else {
                        primaryFile.extension.uppercase().ifBlank { "FILE" }
                    }
                    FormatPill(
                        text = badgeText,
                        backgroundColor = SupportedFormatsData.getFamilyColor(primaryFile.family)
                    )
                }

                // Mixed-batch file selector pills so user can review/configure every file
                if (activeFiles.size > 1 && isMixedFamilies) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        activeFiles.forEachIndexed { idx, item ->
                            val isFocused = idx == safeFocusIndex
                            val tgt = perFileTargets[item.id] ?: "?"
                            FormatPill(
                                text = "${item.extension.uppercase()}→$tgt",
                                backgroundColor = if (isFocused) colors.lime else colors.panel,
                                textColor = if (isFocused) colors.ink else colors.muted,
                                onClick = { focusedFileIndex = idx }
                            )
                        }
                    }
                }

                val sourceHeader = if (activeFiles.size > 1 && !isMixedFamilies) {
                    "${activeFiles.size} ${primaryFile.family.label.uppercase()}"
                } else {
                    primaryFile.extension.uppercase().ifBlank { "FILE" }
                }

                Column(
                    modifier = Modifier
                        .padding(top = 20.dp, bottom = 18.dp)
                        .enterOnce(1)
                ) {
                    Text(
                        text = "Shift $sourceHeader",
                        style = ShifyType.display(54f),
                        color = colors.text
                    )
                    Row {
                        Text(
                            text = "into",
                            style = ShifyType.display(54f),
                            color = colors.text
                        )
                        Text(
                            text = "…",
                            style = ShifyType.display(54f),
                            color = colors.lime
                        )
                    }
                }

                if (!primaryFile.isSupportedInput || compatibleTargets.isEmpty()) {
                    ShifyCard(backgroundColor = colors.errorBg, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = primaryFile.unsupportedReason ?: "No compatible output formats available for ${primaryFile.fullName}",
                            style = ShifyType.monoLabel,
                            color = colors.errorText
                        )
                    }
                } else {
                    // Disabled source indicator when single format
                    val sameSourceFormats = activeFiles.map { FormatRegistry.normalizeFormatId(it.extension) }.toSet()
                    if (sameSourceFormats.size == 1) {
                        Box(modifier = Modifier.enterOnce(2)) {
                            FormatChoiceRow(
                                format = sameSourceFormats.first(),
                                detailLine1 = "You're already here",
                                state = FormatChoiceState.DISABLED,
                                onClick = {},
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }
                    }

                    // Target format cards strictly from Central FormatRegistry
                    compatibleTargets.forEachIndexed { index, target ->
                        val spec = FormatRegistry.getFormatSpec(target)
                        val isSelected = target.equals(selectedTarget, ignoreCase = true)
                        val estForOption = activeFiles.sumOf { item ->
                            FormatRegistry.estimateOutputBytes(item, buildOptionsForFile(item, target))
                        }
                        val line1 = spec?.tagline ?: "Target format"
                        val line2 = "≈ ${FileItem.formatByteSize(estForOption)}"

                        Box(modifier = Modifier.enterOnce(3 + index)) {
                            FormatChoiceRow(
                                format = target,
                                detailLine1 = line1,
                                detailLine2 = line2,
                                state = if (isSelected) FormatChoiceState.SELECTED else FormatChoiceState.DEFAULT,
                                onClick = { selectTarget(target) },
                                modifier = Modifier.padding(bottom = if (isSelected) 16.dp else 10.dp)
                            )
                        }
                    }

                    // Format limitation notice if applicable (e.g. PNG->JPG alpha flatten)
                    val compatNote = FormatRegistry.checkCompatibility(primaryFile.extension, selectedTarget).warnings.firstOrNull()
                        ?: targetSpec?.limitations?.firstOrNull()
                    if (compatNote != null) {
                        Text(
                            text = compatNote.uppercase(),
                            style = ShifyType.monoLabel,
                            color = colors.muted,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }

                    // IMAGE CONTROLS
                    if (primaryFile.family == FileFamily.IMAGE) {
                        AnimatedVisibility(
                            visible = targetSpec?.supportsQualityControl == true,
                            enter = expandVertically(Motion.enterTween(Motion.Duration.medium)) + fadeIn(),
                            exit = shrinkVertically(Motion.exitTween(Motion.Duration.shortExit)) + fadeOut()
                        ) {
                            Column {
                                QualitySlider(
                                    value = qualityVal,
                                    onValueChange = { qualityVal = it }
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "MAX EDGE", style = ShifyType.monoLabel, color = colors.muted)
                            Text(
                                text = ImageResizePreset.entries[imageResizeIdx].label,
                                style = ShifyType.monoLabel,
                                color = colors.lime
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        SegmentedControl(
                            options = ImageResizePreset.entries.map { it.label },
                            selectedIndex = imageResizeIdx,
                            onOptionSelected = { imageResizeIdx = it }
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        if (targetSpec?.supportsMetadata == true) {
                            SettingRow(label = "Strip EXIF") {
                                ShifyToggle(
                                    checked = stripMetadata,
                                    onCheckedChange = { stripMetadata = it },
                                    contentDescriptionText = "Strip EXIF"
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                    }

                    // AUDIO CONTROLS
                    if (primaryFile.family == FileFamily.AUDIO) {
                        AnimatedVisibility(
                            visible = targetSpec?.isLossyByDefault == true,
                            enter = expandVertically(Motion.enterTween(Motion.Duration.medium)) + fadeIn(),
                            exit = shrinkVertically(Motion.exitTween(Motion.Duration.shortExit)) + fadeOut()
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(text = "BITRATE", style = ShifyType.monoLabel, color = colors.muted)
                                    Text(
                                        text = AUDIO_BITRATE_LABELS[audioBitrateIdx],
                                        style = ShifyType.monoLabel,
                                        color = colors.lime
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                SegmentedControl(
                                    options = AUDIO_BITRATE_LABELS,
                                    selectedIndex = audioBitrateIdx,
                                    onOptionSelected = { audioBitrateIdx = it }
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "SAMPLE RATE", style = ShifyType.monoLabel, color = colors.muted)
                            Text(
                                text = AudioSampleRateOption.entries[audioSrIdx].label,
                                style = ShifyType.monoLabel,
                                color = colors.lime
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        SegmentedControl(
                            options = AudioSampleRateOption.entries.map { it.label },
                            selectedIndex = audioSrIdx,
                            onOptionSelected = { audioSrIdx = it }
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "CHANNELS", style = ShifyType.monoLabel, color = colors.muted)
                            Text(
                                text = AudioChannelsOption.entries[audioChIdx].label,
                                style = ShifyType.monoLabel,
                                color = colors.lime
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        SegmentedControl(
                            options = AudioChannelsOption.entries.map { it.label },
                            selectedIndex = audioChIdx,
                            onOptionSelected = { audioChIdx = it }
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // VIDEO CONTROLS
                    if (primaryFile.family == FileFamily.VIDEO) {
                        if (videoCodecOptions.isNotEmpty()) {
                            val safeCodecIdx = videoCodecIdx.coerceIn(0, videoCodecOptions.lastIndex)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = "VIDEO CODEC", style = ShifyType.monoLabel, color = colors.muted)
                                Text(
                                    text = videoCodecOptions[safeCodecIdx].label,
                                    style = ShifyType.monoLabel,
                                    color = colors.lime
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            SegmentedControl(
                                options = videoCodecOptions.map { it.label },
                                selectedIndex = safeCodecIdx,
                                onOptionSelected = { videoCodecIdx = it }
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "RESOLUTION", style = ShifyType.monoLabel, color = colors.muted)
                            Text(
                                text = VideoResolutionPreset.entries[videoResIdx].label,
                                style = ShifyType.monoLabel,
                                color = colors.lime
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        SegmentedControl(
                            options = VideoResolutionPreset.entries.map { it.label },
                            selectedIndex = videoResIdx,
                            onOptionSelected = { videoResIdx = it }
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "BITRATE", style = ShifyType.monoLabel, color = colors.muted)
                            Text(
                                text = VIDEO_BITRATE_LABELS[videoBitrateIdx],
                                style = ShifyType.monoLabel,
                                color = colors.lime
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        SegmentedControl(
                            options = VIDEO_BITRATE_LABELS,
                            selectedIndex = videoBitrateIdx,
                            onOptionSelected = { videoBitrateIdx = it }
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "FRAME RATE", style = ShifyType.monoLabel, color = colors.muted)
                            Text(
                                text = VideoFpsOption.entries[videoFpsIdx].label,
                                style = ShifyType.monoLabel,
                                color = colors.lime
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        SegmentedControl(
                            options = VideoFpsOption.entries.map { it.label },
                            selectedIndex = videoFpsIdx,
                            onOptionSelected = { videoFpsIdx = it }
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        SettingRow(label = "Include audio") {
                            ShifyToggle(
                                checked = includeVideoAudio,
                                onCheckedChange = { includeVideoAudio = it },
                                contentDescriptionText = "Include audio"
                            )
                        }

                        if (includeVideoAudio && videoAudioCodecOptions.size > 1) {
                            val safeAudioIdx = videoAudioCodecIdx.coerceIn(0, videoAudioCodecOptions.lastIndex)
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = "AUDIO STREAM", style = ShifyType.monoLabel, color = colors.muted)
                                Text(
                                    text = videoAudioCodecOptions[safeAudioIdx].label,
                                    style = ShifyType.monoLabel,
                                    color = colors.lime
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            SegmentedControl(
                                options = videoAudioCodecOptions.map { it.label },
                                selectedIndex = safeAudioIdx,
                                onOptionSelected = { videoAudioCodecIdx = it }
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // OUTPUT DESTINATION & FILENAME PREVIEW
                    val isCustomDest = settings.destinationMode == SaveDestinationMode.CUSTOM_FOLDER
                    val isCustomDestReady = customFolderStatus == FolderPermissionStatus.OK &&
                        !settings.customFolderUriString.isNullOrBlank()
                    val hasAudioInBatch = remember(activeFiles) { activeFiles.any { it.family == FileFamily.AUDIO } }
                    val hasVisualInBatch = remember(activeFiles) { activeFiles.any { it.family != FileFamily.AUDIO } }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "DESTINATION", style = ShifyType.monoLabel, color = colors.muted)
                        if (isCustomDest && isCustomDestReady) {
                            Text(
                                text = "CHANGE ✎",
                                style = ShifyType.monoLabel,
                                color = colors.lime,
                                modifier = Modifier.pressable {
                                    try {
                                        folderPickerLauncher.launch(null)
                                    } catch (_: Exception) {}
                                }
                            )
                        } else {
                            Text(
                                text = if (isCustomDest) "ACTION REQUIRED" else "DEFAULT · SAVED",
                                style = ShifyType.monoLabel,
                                color = if (isCustomDest) colors.errorText else colors.muted
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    SegmentedControl(
                        options = DEST_MODE_LABELS,
                        selectedIndex = if (isCustomDest) 1 else 0,
                        onOptionSelected = { idx ->
                            haptics.perform(HapticKind.Tick)
                            if (idx == 0) {
                                coroutineScope.launch { settingsRepo.setDefaultDestinationToShify() }
                            } else {
                                if (isCustomDestReady) {
                                    coroutineScope.launch { settingsRepo.setDestinationMode(SaveDestinationMode.CUSTOM_FOLDER) }
                                } else {
                                    try {
                                        folderPickerLauncher.launch(null)
                                    } catch (_: Exception) {}
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    val destinationDescription = when {
                        !isCustomDest && hasAudioInBatch && hasVisualInBatch ->
                            "DCIM/SHIFY Conversations (Audio → Music/SHIFY Conversations)"
                        !isCustomDest && hasAudioInBatch ->
                            "Music/SHIFY Conversations (MediaStore Audio)"
                        !isCustomDest ->
                            "Internal Storage/DCIM/SHIFY Conversations"
                        customFolderStatus == FolderPermissionStatus.REVOKED ->
                            "Folder permission revoked · Tap to re-select ✎"
                        customFolderStatus == FolderPermissionStatus.NOT_SELECTED ->
                            "No custom folder picked · Tap to select ✎"
                        else -> settings.customFolderLabel
                    }
                    val destWarning = isCustomDest && !isCustomDestReady
                    Text(
                        text = destinationDescription,
                        style = ShifyType.monoLabel,
                        color = when {
                            destWarning -> colors.errorText
                            isCustomDest -> colors.lime
                            else -> colors.muted
                        },
                        modifier = Modifier.then(
                            if (isCustomDest) {
                                Modifier.pressable {
                                    try {
                                        folderPickerLauncher.launch(null)
                                    } catch (_: Exception) {}
                                }
                            } else Modifier
                        )
                    )
                    if (selectedTarget.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        val sampleOutName = if (activeFiles.size > 1) {
                            val extPart = if (isMixedFamilies) "ext" else selectedTarget.lowercase()
                            "shify_converted_<name>.$extPart"
                        } else {
                            OutputNaming.buildDisplayName(primaryFile.name, selectedTarget)
                        }
                        Text(
                            text = "OUTPUT · $sampleOutName",
                            style = ShifyType.monoLabel,
                            color = colors.muted,
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))

                    // Live estimate row
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "$origFormatted →",
                            style = ShifyType.display(28f),
                            color = colors.muted
                        )

                        AnimatedContent(
                            targetState = estFormatted,
                            transitionSpec = {
                                (slideInVertically { it / 2 } + fadeIn()) togetherWith
                                    (slideOutVertically { -it / 2 } + fadeOut())
                            },
                            label = "estimate_roll"
                        ) { est ->
                            Text(
                                text = est,
                                style = ShifyType.display(42f, isTabular = true),
                                color = colors.text
                            )
                        }

                        Box(modifier = Modifier.graphicsLayer {
                            scaleX = pillScale.value
                            scaleY = pillScale.value
                        }) {
                            FormatPill(
                                text = savingsPillText,
                                backgroundColor = colors.lime,
                                textColor = colors.ink
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.padding(top = 24.dp)) {
                val customBlocked = settings.destinationMode == SaveDestinationMode.CUSTOM_FOLDER &&
                    (customFolderStatus != FolderPermissionStatus.OK || settings.customFolderUriString.isNullOrBlank())
                if (primaryFile.isSupportedInput && selectedTarget.isNotBlank()) {
                    if (customBlocked) {
                        val fixLabel = if (customFolderStatus == FolderPermissionStatus.REVOKED) {
                            "Re-select folder →"
                        } else {
                            "Pick custom folder →"
                        }
                        PrimaryButton(
                            text = fixLabel,
                            variant = ButtonVariant.OUTLINED,
                            onClick = {
                                try {
                                    folderPickerLauncher.launch(null)
                                } catch (_: Exception) {}
                            }
                        )
                    } else {
                        val ctaLabel = if (activeFiles.size > 1) {
                            if (isMixedFamilies) "Shift ${activeFiles.size} files →"
                            else "Shift ${activeFiles.size} to $selectedTarget →"
                        } else {
                            "Shift to $selectedTarget →"
                        }
                        AnimatedContent(
                            targetState = ctaLabel,
                            transitionSpec = {
                                (slideInVertically { 8 } + fadeIn()) togetherWith
                                    (slideOutVertically { -8 } + fadeOut())
                            },
                            label = "cta_text_transition"
                        ) { label ->
                            PrimaryButton(
                                text = label,
                                variant = ButtonVariant.LIME,
                                onClick = {
                                    val requests = activeFiles.filter { it.isSupportedInput }.mapNotNull { item ->
                                        val tgt = perFileTargets[item.id] ?: selectedTarget
                                        if (tgt.isBlank()) null
                                        else BatchConversionRequest(item, buildOptionsForFile(item, tgt))
                                    }
                                    if (requests.isNotEmpty()) {
                                        coroutineScope.launch {
                                            val batchId = ConversionManager.getInstance(context).enqueueBatch(requests)
                                            onStartBatchConversion(batchId)
                                        }
                                    }
                                }
                            )
                        }
                    }
                } else {
                    PrimaryButton(
                        text = "Back",
                        variant = ButtonVariant.OUTLINED,
                        onClick = onBack
                    )
                }
            }
        }
    }
}
