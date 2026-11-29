package com.shik.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shik.app.security.ConnectionSecretCipher
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.shikPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "shik_user_preferences"
)

data class ShikUserProfile(
    val username: String = "",
    val connectionPassword: String? = null,
    val profilePictureUri: String? = null,
    val presetAvatarId: String = "blue",
    val language: String = "fa",
    val isOnboardingCompleted: Boolean = false,
    val isDarkMode: Boolean = false,
    val batterySaverEnabled: Boolean = false,
    val largeFileThresholdMb: Int = 100,
    val lastOptimizationScanEpochMs: Long = 0L,
    val lastReclaimableBytes: Long = 0L
)

class UserPreferencesRepository(context: Context) {
    private val dataStore = context.applicationContext.shikPreferencesDataStore
    private val secretCipher = ConnectionSecretCipher()

    val profile: Flow<ShikUserProfile> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
            else throw error
        }
        .map { preferences ->
            ShikUserProfile(
                username = preferences[Keys.USERNAME].orEmpty(),
                connectionPassword = preferences[Keys.ENCRYPTED_CONNECTION_PASSWORD]?.let(secretCipher::decrypt),
                profilePictureUri = preferences[Keys.PROFILE_PICTURE_URI],
                presetAvatarId = preferences[Keys.PRESET_AVATAR_ID] ?: "blue",
                language = preferences[Keys.LANGUAGE] ?: "fa",
                isOnboardingCompleted = preferences[Keys.ONBOARDING_COMPLETED] ?: false,
                isDarkMode = preferences[Keys.IS_DARK_MODE] ?: false,
                batterySaverEnabled = preferences[Keys.BATTERY_SAVER_ENABLED] ?: false,
                largeFileThresholdMb = preferences[Keys.LARGE_FILE_THRESHOLD_MB] ?: 100,
                lastOptimizationScanEpochMs = preferences[Keys.LAST_OPTIMIZATION_SCAN_EPOCH_MS] ?: 0L,
                lastReclaimableBytes = preferences[Keys.LAST_RECLAIMABLE_BYTES] ?: 0L
            )
        }

    /** A null or blank password leaves the previously stored password unchanged. */
    suspend fun saveProfile(
        username: String,
        connectionPassword: String?,
        profilePictureUri: String?,
        presetAvatarId: String,
        language: String
    ) {
        if (!connectionPassword.isNullOrBlank()) {
            require(connectionPassword.length >= 8) { "Connection password must contain at least 8 characters." }
        }
        dataStore.edit { preferences ->
            preferences[Keys.USERNAME] = username.trim()
            if (profilePictureUri.isNullOrBlank()) {
                preferences.remove(Keys.PROFILE_PICTURE_URI)
            } else {
                preferences[Keys.PROFILE_PICTURE_URI] = profilePictureUri
            }
            preferences[Keys.PRESET_AVATAR_ID] = presetAvatarId
            preferences[Keys.LANGUAGE] = if (language == "en") "en" else "fa"
            if (!connectionPassword.isNullOrBlank()) {
                preferences[Keys.ENCRYPTED_CONNECTION_PASSWORD] = secretCipher.encrypt(connectionPassword)
            }
        }
    }

    suspend fun updateLanguage(language: String) {
        dataStore.edit { it[Keys.LANGUAGE] = if (language == "en") "en" else "fa" }
    }

    suspend fun updateConnectionPassword(password: String) {
        require(password.length >= 8) { "Connection password must contain at least 8 characters." }
        dataStore.edit { it[Keys.ENCRYPTED_CONNECTION_PASSWORD] = secretCipher.encrypt(password) }
    }

    suspend fun clearConnectionPassword() {
        dataStore.edit { it.remove(Keys.ENCRYPTED_CONNECTION_PASSWORD) }
    }

    suspend fun markOnboardingCompleted() {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = true }
    }

    suspend fun updateDarkMode(enabled: Boolean) {
        dataStore.edit { it[Keys.IS_DARK_MODE] = enabled }
    }

    suspend fun updateBatterySaver(enabled: Boolean) {
        dataStore.edit { it[Keys.BATTERY_SAVER_ENABLED] = enabled }
    }

    suspend fun updateLargeFileThresholdMb(thresholdMb: Int) {
        val clamped = thresholdMb.coerceIn(25, 1000)
        dataStore.edit { it[Keys.LARGE_FILE_THRESHOLD_MB] = clamped }
    }

    suspend fun recordOptimizationScan(reclaimableBytes: Long, timestampMs: Long = System.currentTimeMillis()) {
        dataStore.edit {
            it[Keys.LAST_RECLAIMABLE_BYTES] = reclaimableBytes.coerceAtLeast(0L)
            it[Keys.LAST_OPTIMIZATION_SCAN_EPOCH_MS] = timestampMs
        }
    }

    private object Keys {
        val USERNAME = stringPreferencesKey("username")
        val ENCRYPTED_CONNECTION_PASSWORD = stringPreferencesKey("encrypted_connection_password")
        val PROFILE_PICTURE_URI = stringPreferencesKey("profile_picture_uri")
        val PRESET_AVATAR_ID = stringPreferencesKey("preset_avatar_id")
        val LANGUAGE = stringPreferencesKey("language")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("is_onboarding_completed")
        val IS_DARK_MODE = booleanPreferencesKey("is_dark_mode")
        val BATTERY_SAVER_ENABLED = booleanPreferencesKey("battery_saver_enabled")
        val LARGE_FILE_THRESHOLD_MB = intPreferencesKey("large_file_threshold_mb")
        val LAST_OPTIMIZATION_SCAN_EPOCH_MS = longPreferencesKey("last_optimization_scan_epoch_ms")
        val LAST_RECLAIMABLE_BYTES = longPreferencesKey("last_reclaimable_bytes")
    }
}
