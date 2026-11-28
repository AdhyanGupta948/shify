package com.shify.app.data.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.shifySettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "shify_settings")

class SettingsRepository private constructor(
    private val appContext: Context,
    private val dataStore: DataStore<Preferences>
) {

    private object Keys {
        val IS_BONE_THEME = booleanPreferencesKey("is_bone_theme")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val OVERWRITE_ORIGINALS = booleanPreferencesKey("overwrite_originals")
        val SPEED_MODE = stringPreferencesKey("speed_mode")
        val DESTINATION_MODE = stringPreferencesKey("destination_mode")
        val OUTPUT_TREE_URI = stringPreferencesKey("output_tree_uri")
        val OUTPUT_FOLDER_LABEL = stringPreferencesKey("output_folder_label")
        val DEFAULT_QUALITY = intPreferencesKey("default_quality")
        val STRIP_METADATA = booleanPreferencesKey("strip_metadata")
        val ANIMATION_PREF = stringPreferencesKey("animation_pref")
        val HAS_SEEN_SPLASH = booleanPreferencesKey("has_seen_splash")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs -> prefs.toAppSettings() }

    suspend fun getCurrentSettings(): AppSettings = settingsFlow.first()

    suspend fun setHasSeenSplash(seen: Boolean) {
        dataStore.edit { it[Keys.HAS_SEEN_SPLASH] = seen }
    }

    suspend fun setBoneTheme(isBone: Boolean) {
        dataStore.edit { it[Keys.IS_BONE_THEME] = isBone }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setOverwriteOriginals(overwrite: Boolean) {
        dataStore.edit { it[Keys.OVERWRITE_ORIGINALS] = overwrite }
    }

    suspend fun setSpeedMode(mode: SpeedMode) {
        dataStore.edit { it[Keys.SPEED_MODE] = mode.name }
    }

    suspend fun setDefaultDestinationToShify() {
        dataStore.edit { prefs ->
            prefs[Keys.DESTINATION_MODE] = SaveDestinationMode.SHIFY_CONVERSATIONS.name
        }
    }

    /**
     * Persists a user-selected custom SAF tree URI and optionally sets it as the global default mode.
     */
    suspend fun setCustomFolderDestination(
        treeUri: Uri,
        label: String? = null,
        setAsDefaultMode: Boolean = true
    ) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            // Provider may grant transient URI permission or be testable mock
        }

        val resolvedLabel = label?.takeIf { it.isNotBlank() } ?: formatTreeUriLabel(appContext, treeUri)
        dataStore.edit { prefs ->
            prefs[Keys.OUTPUT_TREE_URI] = treeUri.toString()
            prefs[Keys.OUTPUT_FOLDER_LABEL] = resolvedLabel
            if (setAsDefaultMode) {
                prefs[Keys.DESTINATION_MODE] = SaveDestinationMode.CUSTOM_FOLDER.name
            }
        }
    }

    suspend fun setDestinationMode(mode: SaveDestinationMode) {
        dataStore.edit { prefs ->
            prefs[Keys.DESTINATION_MODE] = mode.name
        }
    }

    suspend fun clearCustomFolder() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.OUTPUT_TREE_URI)
            prefs.remove(Keys.OUTPUT_FOLDER_LABEL)
            prefs[Keys.DESTINATION_MODE] = SaveDestinationMode.SHIFY_CONVERSATIONS.name
        }
    }

    suspend fun setDefaultQuality(quality: Int) {
        dataStore.edit { it[Keys.DEFAULT_QUALITY] = quality.coerceIn(10, 100) }
    }

    suspend fun setStripMetadata(strip: Boolean) {
        dataStore.edit { it[Keys.STRIP_METADATA] = strip }
    }

    suspend fun setAnimationPreference(pref: AnimationPreference) {
        dataStore.edit { it[Keys.ANIMATION_PREF] = pref.name }
    }

    private fun Preferences.toAppSettings(): AppSettings {
        val rawTreeUri = this[Keys.OUTPUT_TREE_URI]
        val savedMode = SaveDestinationMode.fromName(this[Keys.DESTINATION_MODE])
        val effectiveMode = if (savedMode == SaveDestinationMode.CUSTOM_FOLDER && rawTreeUri.isNullOrBlank()) {
            SaveDestinationMode.SHIFY_CONVERSATIONS
        } else {
            savedMode
        }
        return AppSettings(
            isBoneTheme = this[Keys.IS_BONE_THEME] ?: false,
            hapticsEnabled = this[Keys.HAPTICS_ENABLED] ?: true,
            overwriteOriginals = this[Keys.OVERWRITE_ORIGINALS] ?: false,
            speedMode = SpeedMode.fromLabel(this[Keys.SPEED_MODE]),
            destinationMode = effectiveMode,
            customFolderUriString = rawTreeUri,
            customFolderLabel = this[Keys.OUTPUT_FOLDER_LABEL] ?: "Select folder",
            defaultQuality = (this[Keys.DEFAULT_QUALITY] ?: 82).coerceIn(10, 100),
            stripMetadata = this[Keys.STRIP_METADATA] ?: false,
            animationPreference = AnimationPreference.fromName(this[Keys.ANIMATION_PREF]),
            hasSeenSplash = this[Keys.HAS_SEEN_SPLASH] ?: false
        )
    }

    companion object {
        @Volatile
        private var INSTANCE: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appCtx = context.applicationContext
                    SettingsRepository(appCtx, appCtx.shifySettingsDataStore).also { INSTANCE = it }
                }
            }
        }

        internal fun createForTest(context: Context, dataStore: DataStore<Preferences>): SettingsRepository {
            return SettingsRepository(context.applicationContext, dataStore)
        }

        fun formatTreeUriLabel(context: Context, treeUri: Uri): String {
            try {
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                if (!docId.isNullOrBlank()) {
                    val cleaned = docId.substringAfter(':').trim('/')
                    if (cleaned.isNotBlank()) return cleaned
                }
            } catch (_: Exception) {}

            return try {
                DocumentFile.fromTreeUri(context, treeUri)?.name
                    ?: treeUri.lastPathSegment?.substringAfterLast(':')?.trim('/')
                    ?: "Custom folder"
            } catch (_: Exception) {
                "Custom folder"
            }
        }
    }
}
