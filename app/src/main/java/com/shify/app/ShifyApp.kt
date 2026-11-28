package com.shify.app

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shify.app.data.format.FileMetadataExtractor
import com.shify.app.data.format.ImportResult
import com.shify.app.data.settings.AnimationPreference
import com.shify.app.data.settings.AppSettings
import com.shify.app.data.settings.SettingsRepository
import com.shify.app.engine.ConversionManager
import com.shify.app.model.FileRegistry
import com.shify.app.ui.components.NavPill
import com.shify.app.ui.navigation.ShifyScreen
import com.shify.app.ui.screens.activity.ActivityScreen
import com.shify.app.ui.screens.complete.ConversionCompleteScreen
import com.shify.app.ui.screens.formats.SupportedFormatsScreen
import com.shify.app.ui.screens.gallery.ComponentGalleryScreen
import com.shify.app.ui.screens.inspector.FileInspectorScreen
import com.shify.app.ui.screens.progress.ConversionProgressScreen
import com.shify.app.ui.screens.settings.SettingsScreen
import com.shify.app.ui.screens.setup.ConversionSetupScreen
import com.shify.app.ui.screens.splash.SplashScreen
import com.shify.app.ui.screens.studio.StudioScreen
import com.shify.app.ui.theme.LocalHapticsEnabled
import com.shify.app.ui.theme.LocalReducedMotion
import com.shify.app.ui.theme.Motion
import com.shify.app.ui.theme.ShifyTheme
import com.shify.app.ui.theme.isReducedMotionEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val TAB_ROUTES = listOf(
    ShifyScreen.Studio.route,
    ShifyScreen.Log.route,
    ShifyScreen.Formats.route,
    ShifyScreen.Settings.route
)

@Composable
fun ShifyApp(
    initialSettings: AppSettings = AppSettings(),
    inboundUris: List<Uri> = emptyList(),
    shareRequestId: Long = 0L
) {
    val context = LocalContext.current
    val settingsRepo = remember(context) { SettingsRepository.getInstance(context) }
    val settings by settingsRepo.settingsFlow.collectAsState(initial = initialSettings)

    val conversionManager = remember(context) { ConversionManager.getInstance(context) }

    val systemReducedMotion = isReducedMotionEnabled()
    val reducedMotion = systemReducedMotion || settings.animationPreference == AnimationPreference.REDUCED

    // Recover any interrupted jobs and clean stale temp cache on startup
    LaunchedEffect(Unit) {
        conversionManager.recoverInterruptedStateAsync()
    }

    CompositionLocalProvider(
        LocalReducedMotion provides reducedMotion,
        LocalHapticsEnabled provides settings.hapticsEnabled
    ) {
        ShifyTheme(isBoneTheme = settings.isBoneTheme) {
            val navController = rememberNavController()
            val coroutineScope = rememberCoroutineScope()
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = navBackStackEntry?.destination?.route ?: ShifyScreen.Splash.route

            // Process inbound share files off the main thread and enqueue them
            LaunchedEffect(inboundUris, shareRequestId) {
                if (inboundUris.isNotEmpty()) {
                    val outcomes = withContext(Dispatchers.IO) {
                        inboundUris.map { uri ->
                            try {
                                context.contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            } catch (_: Exception) {}
                            FileMetadataExtractor.extractMetadataResult(context, uri)
                        }
                    }

                    val imported = outcomes.mapNotNull { (it as? ImportResult.Success)?.fileItem }
                    val errors = outcomes.mapNotNull { it as? ImportResult.Error }

                    if (errors.isNotEmpty()) {
                        val firstErr = errors.first()
                        Toast.makeText(
                            context,
                            "${firstErr.displayName}: ${firstErr.reason}",
                            Toast.LENGTH_LONG
                        ).show()
                    }

                    if (imported.isNotEmpty()) {
                        FileRegistry.enqueueAll(imported)
                        if (imported.size == 1) {
                            navController.navigate(ShifyScreen.Inspector.createRoute(imported.first().id)) {
                                popUpTo(ShifyScreen.Studio.route) { inclusive = false }
                                launchSingleTop = true
                            }
                        } else if (currentRoute != ShifyScreen.Studio.route) {
                            navController.navigate(ShifyScreen.Studio.route) {
                                popUpTo(ShifyScreen.Studio.route) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    }
                }
            }

            val isTabScreen = TAB_ROUTES.any { currentRoute.startsWith(it) }

            val currentTab = when {
                currentRoute.startsWith(ShifyScreen.Log.route) -> "LOG"
                currentRoute.startsWith(ShifyScreen.Formats.route) -> "FORMATS"
                currentRoute.startsWith(ShifyScreen.Settings.route) -> "SETTINGS"
                else -> "STUDIO"
            }

            var lastNavTime by remember { mutableLongStateOf(0L) }
            fun safeNavigate(action: () -> Unit) {
                val now = System.currentTimeMillis()
                if (now - lastNavTime >= 250L) {
                    lastNavTime = now
                    action()
                }
            }

            fun safePopBackStack() {
                safeNavigate {
                    if (navController.previousBackStackEntry != null) {
                        navController.popBackStack()
                    }
                }
            }

            fun navigateTab(tabName: String) {
                val route = when (tabName.uppercase()) {
                    "STUDIO" -> ShifyScreen.Studio.route
                    "LOG" -> ShifyScreen.Log.route
                    "FORMATS" -> ShifyScreen.Formats.route
                    "SETTINGS" -> ShifyScreen.Settings.route
                    else -> ShifyScreen.Studio.route
                }
                safeNavigate {
                    navController.navigate(route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }

            fun enterFlowTransition(): EnterTransition {
                return if (reducedMotion) {
                    fadeIn(tween(Motion.Duration.short))
                } else {
                    slideInHorizontally(
                        initialOffsetX = { (it * 0.15f).roundToInt() },
                        animationSpec = Motion.enterTween(Motion.Duration.medium)
                    ) + fadeIn(animationSpec = Motion.enterTween(Motion.Duration.medium))
                }
            }

            fun exitFlowTransition(): ExitTransition {
                return if (reducedMotion) {
                    fadeOut(tween(Motion.Duration.shortExit))
                } else {
                    slideOutHorizontally(
                        targetOffsetX = { (-it * 0.10f).roundToInt() },
                        animationSpec = Motion.exitTween(Motion.Duration.shortExit)
                    ) + fadeOut(animationSpec = Motion.exitTween(Motion.Duration.shortExit))
                }
            }

            fun popEnterFlowTransition(): EnterTransition {
                return if (reducedMotion) {
                    fadeIn(tween(Motion.Duration.short))
                } else {
                    slideInHorizontally(
                        initialOffsetX = { (-it * 0.10f).roundToInt() },
                        animationSpec = Motion.enterTween(Motion.Duration.medium)
                    ) + fadeIn(animationSpec = Motion.enterTween(Motion.Duration.medium))
                }
            }

            fun popExitFlowTransition(): ExitTransition {
                return if (reducedMotion) {
                    fadeOut(tween(Motion.Duration.shortExit))
                } else {
                    slideOutHorizontally(
                        targetOffsetX = { (it * 0.15f).roundToInt() },
                        animationSpec = Motion.exitTween(Motion.Duration.shortExit)
                    ) + fadeOut(animationSpec = Motion.exitTween(Motion.Duration.shortExit))
                }
            }

            fun enterTabTransition(): EnterTransition {
                return if (reducedMotion) {
                    fadeIn(tween(Motion.Duration.short))
                } else {
                    scaleIn(
                        initialScale = 0.98f,
                        animationSpec = tween(210, easing = Motion.Easing.Enter)
                    ) + fadeIn(animationSpec = tween(210, easing = Motion.Easing.Enter))
                }
            }

            fun exitTabTransition(): ExitTransition {
                return fadeOut(animationSpec = tween(90, easing = Motion.Easing.Exit))
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ShifyTheme.colors.background),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 480.dp)
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = if (inboundUris.isNotEmpty() || initialSettings.hasSeenSplash) {
                            ShifyScreen.Studio.route
                        } else {
                            ShifyScreen.Splash.route
                        },
                        enterTransition = { enterFlowTransition() },
                        exitTransition = { exitFlowTransition() },
                        popEnterTransition = { popEnterFlowTransition() },
                        popExitTransition = { popExitFlowTransition() }
                    ) {
                        // 1. Splash Screen
                        composable(
                            route = ShifyScreen.Splash.route,
                            enterTransition = { fadeIn(tween(Motion.Duration.short)) },
                            exitTransition = { fadeOut(tween(Motion.Duration.shortExit)) }
                        ) {
                            SplashScreen(
                                onEnterStudio = {
                                    coroutineScope.launch {
                                        settingsRepo.setHasSeenSplash(true)
                                    }
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Studio.route) {
                                            popUpTo(ShifyScreen.Splash.route) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        // 2. Studio Screen (Tab)
                        composable(
                            route = ShifyScreen.Studio.route,
                            enterTransition = { enterTabTransition() },
                            exitTransition = { exitTabTransition() }
                        ) {
                            StudioScreen(
                                onNavigateToInspector = { fileId ->
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Inspector.createRoute(fileId))
                                    }
                                },
                                onNavigateToSetupBatch = {
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Setup.createBatchRoute())
                                    }
                                },
                                onNavigateToSetupSingle = { fileId ->
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Setup.createRoute(fileId))
                                    }
                                },
                                onOpenGallery = {
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Gallery.route)
                                    }
                                }
                            )
                        }

                        // 3. File Inspector Screen (Flow)
                        composable(
                            route = ShifyScreen.Inspector.route,
                            arguments = listOf(navArgument("fileId") { type = NavType.StringType }),
                            enterTransition = { enterFlowTransition() },
                            exitTransition = { exitFlowTransition() },
                            popEnterTransition = { popEnterFlowTransition() },
                            popExitTransition = { popExitFlowTransition() }
                        ) { backStackEntry ->
                            val fileId = backStackEntry.arguments?.getString("fileId") ?: ""
                            FileInspectorScreen(
                                fileId = fileId,
                                onBack = { safePopBackStack() },
                                onShiftThis = { id ->
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Setup.createRoute(id))
                                    }
                                },
                                onRemoveFile = { id ->
                                    FileRegistry.removeFromQueue(id)
                                }
                            )
                        }

                        // 4. Conversion Setup Screen (Flow: Single or Batch)
                        composable(
                            route = ShifyScreen.Setup.route,
                            arguments = listOf(navArgument("fileId") { type = NavType.StringType }),
                            enterTransition = { enterFlowTransition() },
                            exitTransition = { exitFlowTransition() },
                            popEnterTransition = { popEnterFlowTransition() },
                            popExitTransition = { popExitFlowTransition() }
                        ) { backStackEntry ->
                            val fileId = backStackEntry.arguments?.getString("fileId")
                                ?: ShifyScreen.Setup.BATCH_SENTINEL
                            ConversionSetupScreen(
                                fileId = fileId,
                                onBack = { safePopBackStack() },
                                onStartBatchConversion = { batchId ->
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Progress.createRoute(batchId))
                                    }
                                }
                            )
                        }

                        // 5. Conversion Progress Screen (Flow)
                        composable(
                            route = ShifyScreen.Progress.route,
                            arguments = listOf(navArgument("batchId") { type = NavType.StringType }),
                            enterTransition = { enterFlowTransition() },
                            exitTransition = { exitFlowTransition() },
                            popEnterTransition = { popEnterFlowTransition() },
                            popExitTransition = { popExitFlowTransition() }
                        ) { backStackEntry ->
                            val batchId = backStackEntry.arguments?.getString("batchId") ?: ""
                            ConversionProgressScreen(
                                batchId = batchId,
                                onCancel = { safePopBackStack() },
                                onComplete = { doneBatchId ->
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Complete.createRoute(doneBatchId)) {
                                            popUpTo(ShifyScreen.Studio.route)
                                        }
                                    }
                                }
                            )
                        }

                        // 6. Conversion Complete Screen (Flow + Activity Detail)
                        composable(
                            route = ShifyScreen.Complete.route,
                            arguments = listOf(
                                navArgument("batchId") { type = NavType.StringType },
                                navArgument("historyId") {
                                    type = NavType.LongType
                                    defaultValue = -1L
                                }
                            ),
                            enterTransition = { enterFlowTransition() },
                            exitTransition = { exitFlowTransition() },
                            popEnterTransition = { popEnterFlowTransition() },
                            popExitTransition = { popExitFlowTransition() }
                        ) { backStackEntry ->
                            val batchId = backStackEntry.arguments?.getString("batchId") ?: ""
                            val historyId = backStackEntry.arguments?.getLong("historyId") ?: -1L
                            ConversionCompleteScreen(
                                batchId = batchId,
                                historyId = historyId,
                                onShiftAnother = {
                                    if (batchId != ShifyScreen.Complete.HISTORY_SENTINEL) {
                                        FileRegistry.clearQueue()
                                    }
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Studio.route) {
                                            popUpTo(ShifyScreen.Studio.route) { inclusive = true }
                                        }
                                    }
                                },
                                onRetryHistory = { retryHistId ->
                                    coroutineScope.launch {
                                        val retryBatchId = conversionManager.retryFromHistory(retryHistId)
                                        if (retryBatchId != null) {
                                            safeNavigate {
                                                navController.navigate(ShifyScreen.Progress.createRoute(retryBatchId)) {
                                                    popUpTo(ShifyScreen.Studio.route)
                                                }
                                            }
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Original source file access expired — pick from Studio",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            )
                        }

                        // 7. Activity Log Screen (Tab)
                        composable(
                            route = ShifyScreen.Log.route,
                            enterTransition = { enterTabTransition() },
                            exitTransition = { exitTabTransition() }
                        ) {
                            ActivityScreen(
                                onNavigateToJobDetail = { record ->
                                    record.id.toLongOrNull()?.let { histId ->
                                        safeNavigate {
                                            navController.navigate(ShifyScreen.Complete.createHistoryRoute(histId))
                                        }
                                    }
                                },
                                onRetryBatchStarted = { retryBatchId ->
                                    safeNavigate {
                                        navController.navigate(ShifyScreen.Progress.createRoute(retryBatchId))
                                    }
                                },
                                onGoToStudio = {
                                    navigateTab("STUDIO")
                                }
                            )
                        }

                        // 8. Settings Screen (Tab)
                        composable(
                            route = ShifyScreen.Settings.route,
                            enterTransition = { enterTabTransition() },
                            exitTransition = { exitTabTransition() }
                        ) {
                            SettingsScreen()
                        }

                        // 9. Supported Formats Screen (Tab)
                        composable(
                            route = ShifyScreen.Formats.route,
                            enterTransition = { enterTabTransition() },
                            exitTransition = { exitTabTransition() }
                        ) {
                            SupportedFormatsScreen()
                        }

                        // Component Gallery Screen
                        composable(
                            route = ShifyScreen.Gallery.route,
                            enterTransition = { enterFlowTransition() },
                            exitTransition = { exitFlowTransition() },
                            popEnterTransition = { popEnterFlowTransition() },
                            popExitTransition = { popExitFlowTransition() }
                        ) {
                            ComponentGalleryScreen(
                                onBack = { safePopBackStack() }
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = isTabScreen,
                        enter = slideInVertically(
                            initialOffsetY = { it },
                            animationSpec = Motion.enterTween(Motion.Duration.short)
                        ) + fadeIn(animationSpec = Motion.enterTween(Motion.Duration.short)),
                        exit = slideOutVertically(
                            targetOffsetY = { it },
                            animationSpec = Motion.exitTween(Motion.Duration.shortExit)
                        ) + fadeOut(animationSpec = Motion.exitTween(Motion.Duration.shortExit)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 14.dp)
                    ) {
                        NavPill(
                            currentRoute = currentTab,
                            onNavigate = { tab -> navigateTab(tab) }
                        )
                    }
                }
            }
        }
    }
}
