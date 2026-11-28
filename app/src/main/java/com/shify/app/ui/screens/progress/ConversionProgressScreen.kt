package com.shify.app.ui.screens.progress

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shify.app.engine.BatchProgressSnapshot
import com.shify.app.engine.ConversionManager
import com.shify.app.engine.JobStatus
import com.shify.app.ui.components.ButtonVariant
import com.shify.app.ui.components.OutlineFillWord
import com.shify.app.ui.components.PrimaryButton
import com.shify.app.ui.components.QueueRow
import com.shify.app.ui.components.QueueRowState
import com.shify.app.ui.components.ShifyCard
import com.shify.app.ui.components.enterOnce
import com.shify.app.ui.theme.HapticKind
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.ShifyType
import com.shify.app.ui.theme.rememberShifyHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ConversionProgressScreen(
    batchId: String,
    onCancel: () -> Unit,
    onComplete: (batchId: String) -> Unit
) {
    val context = LocalContext.current
    val colors = ShifyTheme.colors
    val haptics = rememberShifyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val coroutineScope = rememberCoroutineScope()

    val conversionManager = remember(context) { ConversionManager.getInstance(context) }
    val snapshot by conversionManager.observeBatch(batchId).collectAsState(
        initial = BatchProgressSnapshot(
            batchId = batchId,
            jobs = emptyList(),
            overallProgressPercent = 0,
            activeJob = null,
            completedCount = 0,
            failedCount = 0,
            cancelledCount = 0,
            runningOrQueuedCount = 1
        )
    )

    var showCancelDialog by remember { mutableStateOf(false) }
    var navigatedComplete by remember(batchId) { mutableStateOf(false) }

    BackHandler(enabled = !snapshot.isFinished) {
        showCancelDialog = true
    }

    val targetPercent = snapshot.overallProgressPercent.toFloat()
    val smoothProgress by animateFloatAsState(
        targetValue = targetPercent,
        animationSpec = if (reducedMotion) Motion.standardTween(0) else Motion.standardTween(Motion.Duration.short),
        label = "smooth_progress"
    )

    LaunchedEffect(snapshot.isFinished, snapshot.completedCount, snapshot.isAllFailed) {
        if (snapshot.isFinished && !navigatedComplete) {
            if (snapshot.completedCount > 0 && snapshot.cancelledCount == 0) {
                haptics.perform(HapticKind.Confirm)
                delay(260)
                navigatedComplete = true
                onComplete(batchId)
            } else if (snapshot.isAllFailed) {
                haptics.perform(HapticKind.Reject)
            }
        }
    }

    val activeJob = snapshot.activeJob
    val activeTargetWord = activeJob?.targetFormat ?: "SHIFT"
    val activeSubline = activeJob?.let {
        "${it.sourceFormat} → ${it.targetFormat} · ${it.filename} · ${it.stepDescription}"
    } ?: "Preparing conversion queue..."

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
                    Text(
                        text = if (snapshot.isAllFailed) "STOPPED" else "SHIFTING",
                        style = ShifyType.monoLabel,
                        color = if (snapshot.isAllFailed) colors.errorText else colors.muted
                    )
                    val total = snapshot.totalCount.coerceAtLeast(1)
                    Text(
                        text = if (total == 1) "1 FILE" else "$total FILES",
                        style = ShifyType.monoLabel,
                        color = colors.muted
                    )
                }

                if (!snapshot.isAllFailed) {
                    Row(
                        modifier = Modifier
                            .padding(top = 26.dp)
                            .enterOnce(1),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        val currentPct = smoothProgress.toInt()
                        AnimatedContent(
                            targetState = currentPct,
                            transitionSpec = {
                                if (targetState > initialState) {
                                    (slideInVertically { it / 2 } + fadeIn()) togetherWith
                                        (slideOutVertically { -it / 2 } + fadeOut())
                                } else {
                                    fadeIn() togetherWith fadeOut()
                                }
                            },
                            label = "progress_digit_roll"
                        ) { pct ->
                            Text(
                                text = "$pct",
                                style = ShifyType.display(150f, isTabular = true),
                                color = colors.lime
                            )
                        }

                        Text(
                            text = "%",
                            style = ShifyType.display(60f),
                            color = colors.lime,
                            modifier = Modifier.padding(bottom = 18.dp, start = 4.dp)
                        )
                    }

                    Text(
                        text = activeSubline,
                        style = ShifyType.monoLabel,
                        color = colors.muted,
                        maxLines = 2,
                        modifier = Modifier
                            .padding(top = 18.dp, bottom = 4.dp)
                            .enterOnce(2)
                    )

                    Box(modifier = Modifier.enterOnce(3)) {
                        OutlineFillWord(
                            word = activeTargetWord.uppercase(),
                            progressPercent = smoothProgress.toInt(),
                            fontSizeSp = 104f
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .padding(top = 26.dp)
                            .enterOnce(1)
                    ) {
                        Text(
                            text = "Shift failed.",
                            style = ShifyType.display(58f),
                            color = colors.error
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "REVIEW ERRORS BELOW OR RETRY ALL",
                            style = ShifyType.monoLabel,
                            color = colors.muted
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    snapshot.jobs.forEachIndexed { idx, job ->
                        val rowState = when (JobStatus.fromString(job.state)) {
                            JobStatus.DONE -> QueueRowState.Done
                            JobStatus.FAILED -> QueueRowState.Failed(job.failReason ?: "Conversion failed")
                            JobStatus.CANCELLED -> QueueRowState.Failed("Cancelled")
                            JobStatus.QUEUED -> QueueRowState.Running(0)
                            JobStatus.RUNNING -> QueueRowState.Running((job.progress * 100f).toInt().coerceIn(0, 99))
                        }

                        Box(
                            modifier = Modifier
                                .enterOnce(minOf(4 + idx, 8))
                                .semantics {
                                    liveRegion = if (rowState is QueueRowState.Failed) {
                                        LiveRegionMode.Assertive
                                    } else {
                                        LiveRegionMode.Polite
                                    }
                                }
                        ) {
                            QueueRow(
                                filename = job.filename,
                                state = rowState,
                                onRetryClick = {
                                    coroutineScope.launch {
                                        conversionManager.retryBatchJobs(batchId, job.jobId)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (snapshot.isAllFailed) {
                    PrimaryButton(
                        text = "Retry all →",
                        variant = ButtonVariant.LIME,
                        onClick = {
                            coroutineScope.launch {
                                conversionManager.retryBatchJobs(batchId)
                            }
                        }
                    )
                    PrimaryButton(
                        text = "Back to setup",
                        variant = ButtonVariant.OUTLINED,
                        onClick = onCancel
                    )
                } else if (snapshot.isFinished && snapshot.completedCount > 0) {
                    PrimaryButton(
                        text = "View results →",
                        variant = ButtonVariant.LIME,
                        onClick = { onComplete(batchId) }
                    )
                } else if (snapshot.isCancelledWithoutSuccess) {
                    PrimaryButton(
                        text = "Back to setup",
                        variant = ButtonVariant.OUTLINED,
                        onClick = onCancel
                    )
                } else {
                    PrimaryButton(
                        text = "Cancel remaining",
                        variant = ButtonVariant.OUTLINED,
                        onClick = { showCancelDialog = true }
                    )
                }
            }
        }

        if (showCancelDialog) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.ink.copy(alpha = 0.78f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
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
                            text = "Cancel conversion?",
                            style = ShifyType.display(32f),
                            color = colors.text
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Any unfinished files in this shift queue will be stopped immediately. Converted files remain saved.",
                            style = ShifyType.body(14f),
                            color = colors.muted
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                PrimaryButton(
                                    text = "Keep going",
                                    variant = ButtonVariant.LIME,
                                    onClick = { showCancelDialog = false }
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                PrimaryButton(
                                    text = "Yes, cancel",
                                    variant = ButtonVariant.OUTLINED,
                                    onClick = {
                                        showCancelDialog = false
                                        conversionManager.cancelBatch(batchId)
                                        haptics.perform(HapticKind.Reject)
                                        if (snapshot.completedCount > 0) {
                                            onComplete(batchId)
                                        } else {
                                            onCancel()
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
