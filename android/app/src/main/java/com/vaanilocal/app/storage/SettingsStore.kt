package com.vaanilocal.app.storage

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vaanilocal.app.model.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "vaanilocal_settings")

data class AppSettings(
    val username: String = Build.MODEL,
    val role: Role = Role.EN,
    val endpointSilenceMs: Long = 500L,
    val benchmarkMode: Boolean = false,
    val saveLocalHistory: Boolean = false
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val USERNAME = stringPreferencesKey("username")
        val ROLE = stringPreferencesKey("role")
        val ENDPOINT_MS = longPreferencesKey("endpoint_silence_ms")
        val BENCHMARK_MODE = booleanPreferencesKey("benchmark_mode")
        val SAVE_HISTORY = booleanPreferencesKey("save_local_history")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val roleStr = prefs[Keys.ROLE] ?: Role.EN.code
        AppSettings(
            username = prefs[Keys.USERNAME]?.takeIf { it.isNotBlank() } ?: Build.MODEL,
            role = if (roleStr == Role.HI.code) Role.HI else Role.EN,
            endpointSilenceMs = prefs[Keys.ENDPOINT_MS] ?: 500L,
            benchmarkMode = prefs[Keys.BENCHMARK_MODE] ?: false,
            saveLocalHistory = prefs[Keys.SAVE_HISTORY] ?: false
        )
    }

    suspend fun setUsername(name: String) {
        context.dataStore.edit { it[Keys.USERNAME] = name.trim() }
    }

    suspend fun setRole(role: Role) {
        context.dataStore.edit { it[Keys.ROLE] = role.code }
    }

    suspend fun setEndpointSilenceMs(ms: Long) {
        context.dataStore.edit { it[Keys.ENDPOINT_MS] = ms }
    }

    suspend fun setBenchmarkMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BENCHMARK_MODE] = enabled }
    }
}
