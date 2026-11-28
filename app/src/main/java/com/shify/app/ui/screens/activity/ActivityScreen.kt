package com.shify.app.ui.screens.activity

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.shify.app.data.db.ConversionHistoryRepository
import com.shify.app.data.storage.OutputManager
import com.shify.app.engine.ConversionManager
import com.shify.app.model.ConversionJobRecord
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import com.shify.app.model.SupportedFormatsData
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.FileRow
import com.shify.app.ui.components.GhostPill
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.ShifyCard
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

enum class LogFilter(val label: String) {
    ALL("ALL"),
    IMG("IMG"),
    AUD("AUD"),
    VID("VID"),
    FAIL("FAIL")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    onNavigateToJobDetail: (ConversionJobRecord) -> Unit,
    onRetryBatchStarted: (batchId: String) -> Unit,
    onGoToStudio: () -> Unit
) {
    val context = LocalContext.current
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current
    val snackbarHostState = remember { SnackbarHostState() }

    val historyRepo = remember(context) { ConversionHistoryRepository.getInstance(context) }
    val conversionManager = remember(context) { ConversionManager.getInstance(context) }
    val dbRecords by historyRepo.historyRecords.collectAsState(initial = null)
    val logRecords = dbRecords ?: emptyList()

    var activeFilter by rememberSaveable { mutableStateOf(LogFilter.ALL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }

    // Genuine weekly savings computation from actual Room history
    val weeklySavedBytes = remember(logRecords) {
        val sevenDaysAgo = System.currentTimeMillis() - (7L * 24L * 3600L * 1000L)
        logRecords
            .filter { !it.isFailed && it.timestampMillis >= sevenDaysAgo }
            .sumOf { (it.originalSizeBytes - it.outputSizeBytes).coerceAtLeast(0L) }
    }
    val weeklySavedLabel = remember(weeklySavedBytes) {
        "${FileItem.formatByteSize(weeklySavedBytes).uppercase()} SAVED THIS WEEK"
    }

    val filteredRecords = remember(activeFilter, searchQuery, logRecords) {
        val byFilter = when (activeFilter) {
            LogFilter.ALL -> logRecords
            LogFilter.IMG -> logRecords.filter { it.family == FileFamily.IMAGE }
            LogFilter.AUD -> logRecords.filter { it.family == FileFamily.AUDIO }
            LogFilter.VID -> logRecords.filter { it.family == FileFamily.VIDEO }
            LogFilter.FAIL -> logRecords.filter { it.isFailed }
        }
        val q = searchQuery.trim()
        if (q.isBlank()) byFilter
        else byFilter.filter { rec ->
            rec.filename.contains(q, ignoreCase = true) ||
                (rec.outputFileName?.contains(q, ignoreCase = true) == true) ||
                rec.pair.contains(q, ignoreCase = true) ||
                rec.settingsSummary.contains(q, ignoreCase = true) ||
                (rec.failReason?.contains(q, ignoreCase = true) == true)
        }
    }

    val todayRecords = remember(filteredRecords) { filteredRecords.filter { it.isToday } }
    val earlierRecords = remember(filteredRecords) { filteredRecords.filter { !it.isToday } }

    fun handleRetry(record: ConversionJobRecord) {
        val histId = record.id.toLongOrNull() ?: return
        coroutineScope.launch {
            val batchId = conversionManager.retryFromHistory(histId)
            if (batchId != null) {
                haptics.perform(HapticKind.Confirm)
                onRetryBatchStarted(batchId)
            } else {
                haptics.perform(HapticKind.Reject)
                snackbarHostState.showSnackbar("Original source file access expired — pick from Studio")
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
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .enterOnce(0),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "LOG", style = ShifyType.monoLabel, color = colors.muted)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = weeklySavedLabel,
                        style = ShifyType.monoLabel,
                        color = colors.muted
                    )
                    if (logRecords.isNotEmpty()) {
                        Text(
                            text = "CLEAR",
                            style = ShifyType.monoLabel,
                            color = colors.errorText,
                            modifier = Modifier.pressable {
                                haptics.perform(HapticKind.Tick)
                                showClearConfirm = true
                            }
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .padding(top = 16.dp, bottom = 12.dp)
                    .enterOnce(1)
            ) {
                Text(text = "Past", style = ShifyType.display(64f), color = colors.text)
                Text(text = "shifts", style = ShifyType.display(64f), color = colors.text)
            }

            // Filter chips with sliding bone pill
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .enterOnce(2)
            ) {
                val filters = LogFilter.entries
                val selectedIdx = filters.indexOf(activeFilter)
                val itemWidth = (maxWidth - (6.dp * (filters.size - 1))) / filters.size

                val slidingPillOffset by animateDpAsState(
                    targetValue = (itemWidth + 6.dp) * selectedIdx,
                    animationSpec = Motion.SpringSpec.snappy(),
                    label = "filter_pill"
                )

                Box(
                    modifier = Modifier
                        .offset { IntOffset(slidingPillOffset.roundToPx(), 0) }
                        .width(itemWidth)
                        .height(34.dp)
                        .clip(RoundedCornerShape(ShifyTokens.Radius.Pill))
                        .background(colors.bone)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    filters.forEach { filter ->
                        val isSelected = filter == activeFilter
                        val textCol = if (isSelected) {
                            colors.ink
                        } else when (filter) {
                            LogFilter.ALL -> colors.muted
                            LogFilter.IMG -> colors.formatImage
                            LogFilter.AUD -> colors.formatAudio
                            LogFilter.VID -> colors.formatVideo
                            LogFilter.FAIL -> colors.errorText
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .semantics {
                                    role = Role.Tab
                                    selected = isSelected
                                }
                                .pressable(
                                    onClick = {
                                        if (filter != activeFilter) {
                                            haptics.perform(HapticKind.Tick)
                                            activeFilter = filter
                                        }
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = filter.label,
                                style = ShifyType.monoPill,
                                color = textCol
                            )
                        }
                    }
                }
            }

            // Clean monospace search box when history exists
            if (logRecords.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(ShifyTokens.Radius.Pill))
                        .background(colors.panel)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "SEARCH FILENAME OR FORMAT...",
                                style = ShifyType.monoLabel,
                                color = colors.muted
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = ShifyType.monoLabel.copy(color = colors.text),
                            cursorBrush = SolidColor(colors.lime),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Text(
                            text = "✕",
                            style = ShifyType.monoLabel,
                            color = colors.muted,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .pressable { searchQuery = "" }
                        )
                    }
                }
            }

            if (dbRecords != null && filteredRecords.isEmpty()) {
                EmptyLogState(
                    hasQuery = searchQuery.isNotBlank() || activeFilter != LogFilter.ALL,
                    onResetFilter = {
                        searchQuery = ""
                        activeFilter = LogFilter.ALL
                    },
                    onGoToStudio = onGoToStudio,
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = ShifyTokens.Space.NavBottomClearance)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = ShifyTokens.Space.NavBottomClearance),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (todayRecords.isNotEmpty()) {
                        item(key = "header_today", contentType = "section_header") {
                            Text(
                                text = "TODAY",
                                style = ShifyType.monoLabel,
                                color = colors.muted,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        items(todayRecords, key = { it.id }, contentType = { "log_record" }) { record ->
                            Box(modifier = Modifier.animateItem()) {
                                SwipeableLogItem(
                                    record = record,
                                    onDelete = {
                                        record.id.toLongOrNull()?.let { rowId ->
                                            coroutineScope.launch {
                                                historyRepo.deleteRecord(rowId)
                                                snackbarHostState.showSnackbar("Deleted ${record.filename}")
                                            }
                                        }
                                    },
                                    onReShift = { handleRetry(record) },
                                    onClick = { onNavigateToJobDetail(record) }
                                )
                            }
                        }
                    }

                    if (earlierRecords.isNotEmpty()) {
                        item(key = "header_earlier", contentType = "section_header") {
                            Text(
                                text = "EARLIER",
                                style = ShifyType.monoLabel,
                                color = colors.muted,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                            )
                        }
                        items(earlierRecords, key = { it.id }, contentType = { "log_record" }) { record ->
                            Box(modifier = Modifier.animateItem()) {
                                SwipeableLogItem(
                                    record = record,
                                    onDelete = {
                                        record.id.toLongOrNull()?.let { rowId ->
                                            coroutineScope.launch {
                                                historyRepo.deleteRecord(rowId)
                                                snackbarHostState.showSnackbar("Deleted ${record.filename}")
                                            }
                                        }
                                    },
                                    onReShift = { handleRetry(record) },
                                    onClick = { onNavigateToJobDetail(record) }
                                )
                            }
                        }
                    }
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

        if (showClearConfirm) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.ink.copy(alpha = 0.78f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showClearConfirm = false }
                    )
                    .padding(22.dp),
                contentAlignment = Alignment.Center
            ) {
                ShifyCard(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = colors.panel
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Clear shift log?",
                            style = ShifyType.display(30f),
                            color = colors.text
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "This removes all conversion history entries from SHIFY. Your converted files remain on device storage.",
                            style = ShifyType.body(14f),
                            color = colors.muted
                        )
                        Spacer(modifier = Modifier.height(22.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                PrimaryButton(
                                    text = "Keep log",
                                    variant = ButtonVariant.LIME,
                                    onClick = { showClearConfirm = false }
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                PrimaryButton(
                                    text = "Clear all",
                                    variant = ButtonVariant.OUTLINED,
                                    onClick = {
                                        showClearConfirm = false
                                        coroutineScope.launch {
                                            historyRepo.clearHistory()
                                            haptics.perform(HapticKind.Confirm)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableLogItem(
    record: ConversionJobRecord,
    onDelete: () -> Unit,
    onReShift: () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val currentOnDelete by rememberUpdatedState(onDelete)
    val currentOnReShift by rememberUpdatedState(onReShift)

    var outputExists by remember(record.id, record.outputUriString) { mutableStateOf(true) }
    LaunchedEffect(record.id, record.outputUriString) {
        if (!record.isFailed && !record.outputUriString.isNullOrBlank()) {
            outputExists = withContext(Dispatchers.IO) {
                OutputManager.doesOutputExist(context, record.outputUriString)
            }
        }
    }

    val dismissState = rememberSwipeToDismissBoxState()

    LaunchedEffect(dismissState.currentValue) {
        when (dismissState.currentValue) {
            SwipeToDismissBoxValue.EndToStart -> {
                haptics.perform(HapticKind.Reject)
                currentOnDelete()
            }
            SwipeToDismissBoxValue.StartToEnd -> {
                haptics.perform(HapticKind.Confirm)
                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                currentOnReShift()
            }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val bg = when (direction) {
                SwipeToDismissBoxValue.EndToStart -> colors.error
                SwipeToDismissBoxValue.StartToEnd -> colors.lime
                SwipeToDismissBoxValue.Settled -> Color.Transparent
            }
            val text = when (direction) {
                SwipeToDismissBoxValue.EndToStart -> "DELETE"
                SwipeToDismissBoxValue.StartToEnd -> "RE-SHIFT"
                SwipeToDismissBoxValue.Settled -> ""
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(ShifyTokens.Radius.Card))
                    .background(bg)
                    .padding(horizontal = 20.dp),
                contentAlignment = if (direction == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart
            ) {
                Text(
                    text = text,
                    style = ShifyType.monoPill,
                    color = colors.ink
                )
            }
        }
    ) {
        val statusSub = when {
            record.isFailed -> "${record.pair} · ${record.failReason ?: record.sizes}"
            !outputExists -> "${record.pair} · File missing"
            !record.outputFileName.isNullOrBlank() && record.settingsSummary.isNotBlank() ->
                "${record.pair} · ${record.sizes} · ${record.outputFileName} · ${record.settingsSummary}"
            !record.outputFileName.isNullOrBlank() ->
                "${record.pair} · ${record.sizes} · ${record.outputFileName}"
            record.settingsSummary.isNotBlank() -> "${record.pair} · ${record.sizes} · ${record.settingsSummary}"
            else -> "${record.pair} · ${record.sizes}"
        }
        FileRow(
            title = record.filename,
            pairAndSizes = statusSub,
            timeOrAction = record.time,
            familyColor = SupportedFormatsData.getFamilyColor(record.family),
            isFailed = record.isFailed,
            onRetryClick = onReShift,
            onClick = onClick
        )
    }
}

@Composable
private fun EmptyLogState(
    hasQuery: Boolean,
    onResetFilter: () -> Unit,
    onGoToStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ShifyTheme.colors
    val reducedMotion = LocalReducedMotion.current

    val strokeProgress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val textAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }

    LaunchedEffect(Unit) {
        if (!reducedMotion) {
            strokeProgress.animateTo(1f, Motion.enterTween(Motion.Duration.long))
            textAlpha.animateTo(1f, Motion.enterTween(Motion.Duration.short))
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ShifyTokens.Radius.Card))
            .background(colors.panel)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 2.dp.toPx()
            val pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
            drawRoundRect(
                color = colors.lime.copy(alpha = strokeProgress.value),
                size = size,
                cornerRadius = CornerRadius(22.dp.toPx()),
                style = Stroke(width = strokeWidth, pathEffect = pathEffect)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp)
                .graphicsLayer { alpha = textAlpha.value },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (hasQuery) "No matching shifts." else "Nothing shifted yet.",
                style = ShifyType.display(36f),
                color = colors.text
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = if (hasQuery) "TRY ANOTHER FILTER OR SEARCH TERM" else "YOUR FIRST CONVERSION LANDS HERE",
                style = ShifyType.monoLabel,
                color = colors.muted
            )

            Spacer(modifier = Modifier.height(18.dp))

            if (hasQuery) {
                GhostPill(
                    text = "RESET FILTERS",
                    onClick = onResetFilter,
                    height = 40.dp
                )
            } else {
                GhostPill(
                    text = "GO TO STUDIO →",
                    onClick = onGoToStudio,
                    height = 40.dp
                )
            }
        }
    }
}
