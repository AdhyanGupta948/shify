package com.shify.app.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.shify.app.data.settings.AnimationPreference
import com.shify.app.data.settings.AppSettings
import com.shify.app.data.settings.OutputNaming
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.settings.SettingsRepository
import com.shify.app.data.settings.SpeedMode
import com.shify.app.data.storage.FolderPermissionStatus
import com.shify.app.data.storage.OutputManager
import com.shify.app.data.storage.StorageStats
import com.shify.app.model.FileItem
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.GhostPill
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.SegmentedControl
import com.shify.app.ui.components.SettingRow
import com.shify.app.ui.components.ShifyCard
import com.shify.app.ui.components.ShifyToggle
import com.shify.app.ui.components.enterOnce
import com.shify.app.ui.components.pressable
import com.shify.app.ui.theme.HapticKind
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyTokens
import com.shify.app.ui.theme.ShifyType
import com.shify.app.ui.theme.rememberShifyHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DESTINATION_MODE_OPTIONS = listOf("SHIFY", "CUSTOM")
private val SPEED_OPTIONS = listOf("BATT", "BALANCED", "MAX")
private val THEME_OPTIONS = listOf("INK", "BONE")
private val QUALITY_PRESET_LABELS = listOf("70", "82", "95")
private val QUALITY_PRESET_VALUES = listOf(70, 82, 95)
private val ANIM_OPTIONS = listOf("SYSTEM", "REDUCED")

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val coroutineScope = rememberCoroutineScope()

    val settingsRepo = remember(context) { SettingsRepository.getInstance(context) }
    val settings by settingsRepo.settingsFlow.collectAsState(initial = AppSettings())

    var storageStats by remember { mutableStateOf<StorageStats?>(null) }
    var storageRefreshTick by remember { mutableIntStateOf(0) }
    var folderStatusRefreshTick by remember { mutableIntStateOf(0) }
    var customFolderStatus by remember { mutableStateOf(FolderPermissionStatus.NOT_SELECTED) }
    var showLicensesSheet by remember { mutableStateOf(false) }

    LaunchedEffect(storageRefreshTick) {
        storageStats = withContext(Dispatchers.IO) {
            OutputManager.computeStorageStats(context)
        }
    }

    LaunchedEffect(settings.customFolderUriString, folderStatusRefreshTick) {
        customFolderStatus = withContext(Dispatchers.IO) {
            OutputManager.checkCustomFolderStatus(context, settings.customFolderUriString)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                folderStatusRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val bannerRotation = remember { Animatable(if (reducedMotion) -1f else -4f) }
    LaunchedEffect(Unit) {
        if (!reducedMotion) {
            bannerRotation.animateTo(-1f, Motion.SpringSpec.bouncy())
        }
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
                folderStatusRefreshTick++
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
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "SETTINGS",
                style = ShifyType.monoLabel,
                color = colors.muted,
                modifier = Modifier.enterOnce(0)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 8.dp)
                    .graphicsLayer { rotationZ = bannerRotation.value }
                    .clip(RoundedCornerShape(26.dp))
                    .background(colors.lime)
                    .padding(18.dp)
                    .enterOnce(1)
            ) {
                Column {
                    Text(
                        text = "Zero network.\nEver.",
                        style = ShifyType.display(36f),
                        color = colors.ink
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "SHIFY has no internet permission. Check it in system settings.",
                        style = ShifyType.body(14f),
                        color = colors.ink
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            ShifyCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .enterOnce(2)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Default save location (SHIFY Conversations MediaStore vs SAF Custom Folder)
                    SettingRow(label = "Default save location") {
                        val selectedDestIdx = if (settings.destinationMode == SaveDestinationMode.CUSTOM_FOLDER) 1 else 0
                        SegmentedControl(
                            options = DESTINATION_MODE_OPTIONS,
                            selectedIndex = selectedDestIdx,
                            onOptionSelected = { idx ->
                                haptics.perform(HapticKind.Tick)
                                if (idx == 0) {
                                    coroutineScope.launch { settingsRepo.setDefaultDestinationToShify() }
                                } else {
                                    if (customFolderStatus == FolderPermissionStatus.OK && !settings.customFolderUriString.isNullOrBlank()) {
                                        coroutineScope.launch { settingsRepo.setDestinationMode(SaveDestinationMode.CUSTOM_FOLDER) }
                                    } else {
                                        try {
                                            folderPickerLauncher.launch(null)
                                        } catch (_: Exception) {}
                                    }
                                }
                            }
                        )
                    }

                    val destStatusText = when {
                        settings.destinationMode == SaveDestinationMode.SHIFY_CONVERSATIONS ->
                            "DCIM/SHIFY CONVERSATIONS · AUDIO IN MUSIC/"
                        customFolderStatus == FolderPermissionStatus.REVOKED ->
                            "PERMISSION REVOKED · TAP TO RE-SELECT ✎"
                        customFolderStatus == FolderPermissionStatus.NOT_SELECTED ->
                            "NO FOLDER SELECTED · TAP TO PICK ✎"
                        else -> settings.customFolderLabel
                    }
                    val isDestWarning = settings.destinationMode == SaveDestinationMode.CUSTOM_FOLDER &&
                        customFolderStatus != FolderPermissionStatus.OK
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AnimatedContent(
                            targetState = destStatusText,
                            transitionSpec = {
                                fadeIn(Motion.enterTween(Motion.Duration.short)) togetherWith
                                    fadeOut(Motion.exitTween(Motion.Duration.shortExit))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (settings.destinationMode == SaveDestinationMode.CUSTOM_FOLDER) {
                                        Modifier.pressable {
                                            try {
                                                folderPickerLauncher.launch(null)
                                            } catch (_: Exception) {}
                                        }
                                    } else Modifier
                                ),
                            label = "folder_path"
                        ) { path ->
                            Text(
                                text = path,
                                style = ShifyType.monoLabel,
                                color = when {
                                    isDestWarning -> colors.errorText
                                    settings.destinationMode == SaveDestinationMode.CUSTOM_FOLDER -> colors.lime
                                    else -> colors.muted
                                }
                            )
                        }

                        if (settings.destinationMode == SaveDestinationMode.CUSTOM_FOLDER &&
                            customFolderStatus == FolderPermissionStatus.OK
                        ) {
                            Text(
                                text = "CHANGE ✎",
                                style = ShifyType.monoLabel,
                                color = colors.lime,
                                modifier = Modifier
                                    .padding(start = 10.dp)
                                    .pressable {
                                        try {
                                            folderPickerLauncher.launch(null)
                                        } catch (_: Exception) {}
                                    }
                            )
                        }
                    }

                    // Filename template (enforced prefix schema)
                    SettingRow(label = "Filename") {
                        Text(
                            text = OutputNaming.TEMPLATE_LABEL,
                            style = ShifyType.monoLabel,
                            color = colors.lime
                        )
                    }

                    // Default output quality
                    SettingRow(label = "Quality") {
                        val selectedQIdx = QUALITY_PRESET_VALUES.indexOfFirst { it == settings.defaultQuality }
                            .let { if (it >= 0) it else 1 }
                        SegmentedControl(
                            options = QUALITY_PRESET_LABELS,
                            selectedIndex = selectedQIdx,
                            onOptionSelected = { idx ->
                                coroutineScope.launch {
                                    settingsRepo.setDefaultQuality(QUALITY_PRESET_VALUES[idx])
                                }
                            }
                        )
                    }

                    // Originals preservation status
                    SettingRow(label = "Originals") {
                        Text(
                            text = "ALWAYS KEPT",
                            style = ShifyType.monoLabel,
                            color = colors.muted
                        )
                    }

                    // Strip metadata (EXIF / tags)
                    SettingRow(label = "Strip EXIF") {
                        ShifyToggle(
                            checked = settings.stripMetadata,
                            onCheckedChange = { checked ->
                                coroutineScope.launch { settingsRepo.setStripMetadata(checked) }
                            },
                            contentDescriptionText = "Strip EXIF metadata"
                        )
                    }

                    // Haptics
                    SettingRow(label = "Haptics") {
                        ShifyToggle(
                            checked = settings.hapticsEnabled,
                            onCheckedChange = { checked ->
                                coroutineScope.launch { settingsRepo.setHapticsEnabled(checked) }
                            },
                            contentDescriptionText = "Haptics"
                        )
                    }

                    // Motion preference
                    SettingRow(label = "Animations") {
                        SegmentedControl(
                            options = ANIM_OPTIONS,
                            selectedIndex = if (settings.animationPreference == AnimationPreference.REDUCED) 1 else 0,
                            onOptionSelected = { idx ->
                                coroutineScope.launch {
                                    settingsRepo.setAnimationPreference(
                                        if (idx == 1) AnimationPreference.REDUCED else AnimationPreference.SYSTEM
                                    )
                                }
                            }
                        )
                    }

                    // Speed
                    SettingRow(label = "Speed") {
                        val speedIdx = SpeedMode.entries.indexOf(settings.speedMode).coerceAtLeast(1)
                        SegmentedControl(
                            options = SPEED_OPTIONS,
                            selectedIndex = speedIdx,
                            onOptionSelected = { idx ->
                                coroutineScope.launch {
                                    settingsRepo.setSpeedMode(SpeedMode.entries[idx])
                                }
                            }
                        )
                    }

                    // Theme
                    SettingRow(label = "Theme") {
                        SegmentedControl(
                            options = THEME_OPTIONS,
                            selectedIndex = if (settings.isBoneTheme) 1 else 0,
                            onOptionSelected = { idx ->
                                coroutineScope.launch { settingsRepo.setBoneTheme(idx == 1) }
                            }
                        )
                    }

                    // Storage & temp cache cleanup
                    val statsText = storageStats?.let { st ->
                        "${FileItem.formatByteSize(st.outputBytes)} OUT · ${FileItem.formatByteSize(st.tempCacheBytes)} TMP"
                    } ?: "CALCULATING..."
                    SettingRow(label = "Storage & cache") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = statsText,
                                style = ShifyType.monoLabel,
                                color = colors.muted
                            )
                            GhostPill(
                                text = "CLEAR",
                                height = 30.dp,
                                onClick = {
                                    coroutineScope.launch {
                                        val freed = withContext(Dispatchers.IO) {
                                            OutputManager.clearTemporaryCache(context)
                                        }
                                        storageRefreshTick++
                                        Toast.makeText(
                                            context,
                                            "Cleared ${FileItem.formatByteSize(freed)} cache",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = ShifyTokens.Space.NavBottomClearance)
                    .pressable { showLicensesSheet = true },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "SHIFY V1.0.0 · OFFLINE FIRST · LICENSES",
                    style = ShifyType.monoLabel,
                    color = colors.muted
                )
            }
        }

        if (showLicensesSheet) {
            val ffmpegVer = remember {
                try {
                    FFmpegKitConfig.getFFmpegVersion()
                } catch (_: Throwable) {
                    "8.1 LTS"
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.ink.copy(alpha = 0.80f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showLicensesSheet = false }
                    )
                    .padding(22.dp),
                contentAlignment = Alignment.Center
            ) {
                ShifyCard(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = colors.panel
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Open Source Licenses",
                            style = ShifyType.display(28f),
                            color = colors.text
                        )
                        Text(
                            text = "FFmpegKit Full ($ffmpegVer · LGPL v3.0, dynamically linked shared libraries, zero GPL components).",
                            style = ShifyType.body(14f),
                            color = colors.text
                        )
                        Text(
                            text = "Codecs: libmp3lame (LGPL), libvorbis & libopus (BSD), libvpx & libaom & dav1d (BSD), OpenH264 & Kvazaar (BSD), Android MediaCodec.",
                            style = ShifyType.monoLabel,
                            color = colors.muted
                        )
                        Text(
                            text = "Jetpack Compose, Room, WorkManager, DataStore, ExifInterface (Apache 2.0) · Bricolage Grotesque & Space Mono (SIL OFL 1.1).",
                            style = ShifyType.monoLabel,
                            color = colors.muted
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        PrimaryButton(
                            text = "Close",
                            variant = ButtonVariant.LIME,
                            onClick = { showLicensesSheet = false }
                        )
                    }
                }
            }
        }
    }
}
