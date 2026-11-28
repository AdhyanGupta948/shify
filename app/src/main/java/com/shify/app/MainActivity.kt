package com.shify.app

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.shify.app.data.settings.AppSettings
import com.shify.app.data.settings.SettingsRepository
import com.shify.app.engine.ConversionWorker
import com.shify.app.ui.theme.ColorInk
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private var inboundUrisState by mutableStateOf<List<Uri>>(emptyList())
    private var shareRequestIdState by mutableLongStateOf(0L)
    private var initialSettingsState by mutableStateOf<AppSettings?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ConversionWorker.createNotificationChannel(this)

        splashScreen.setKeepOnScreenCondition { initialSettingsState == null }
        splashScreen.setOnExitAnimationListener { splashProvider ->
            splashProvider.view.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction { splashProvider.remove() }
                .start()
        }

        lifecycleScope.launch {
            initialSettingsState = try {
                SettingsRepository.getInstance(applicationContext).getCurrentSettings()
            } catch (_: Exception) {
                AppSettings()
            }
        }

        val initialUris = extractInboundUris(intent)
        if (initialUris.isNotEmpty()) {
            inboundUrisState = initialUris
            shareRequestIdState = 1L
        }

        setContent {
            val loadedSettings = initialSettingsState
            if (loadedSettings == null) {
                Box(modifier = Modifier.fillMaxSize().background(ColorInk))
            } else {
                ShifyApp(
                    initialSettings = loadedSettings,
                    inboundUris = inboundUrisState,
                    shareRequestId = shareRequestIdState
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newUris = extractInboundUris(intent)
        if (newUris.isNotEmpty()) {
            inboundUrisState = newUris
            shareRequestIdState += 1L
        }
    }

    private fun extractInboundUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val uris = mutableListOf<Uri>()

        try {
            when (intent.action) {
                Intent.ACTION_SEND -> {
                    val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    if (uri != null && isSafeInboundUri(uri)) {
                        uris.add(uri)
                    }
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    val list = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    list?.forEach { uri ->
                        if (isSafeInboundUri(uri)) {
                            uris.add(uri)
                        }
                    }
                }
                Intent.ACTION_VIEW -> {
                    val uri = intent.data
                    if (uri != null && isSafeInboundUri(uri)) {
                        uris.add(uri)
                    }
                }
            }
        } catch (_: RuntimeException) {
            // Guard against BadParcelableException or malformed extras from untrusted senders
            return emptyList()
        }
        return uris
    }

    private fun isSafeInboundUri(uri: Uri): Boolean {
        return when (uri.scheme?.lowercase()) {
            ContentResolver.SCHEME_CONTENT -> true
            ContentResolver.SCHEME_FILE -> {
                val path = uri.path ?: return false
                try {
                    val canonicalTarget = File(path).canonicalPath
                    val privateRoots = listOfNotNull(
                        applicationInfo.dataDir,
                        filesDir?.canonicalPath,
                        cacheDir?.canonicalPath
                    )
                    privateRoots.none { root ->
                        val canonicalRoot = File(root).canonicalPath
                        canonicalTarget == canonicalRoot ||
                            canonicalTarget.startsWith(canonicalRoot + File.separator)
                    }
                } catch (_: Exception) {
                    false
                }
            }
            else -> false
        }
    }
}
