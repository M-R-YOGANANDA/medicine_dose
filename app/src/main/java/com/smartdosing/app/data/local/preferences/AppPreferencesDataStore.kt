package com.smartdosing.app.data.local.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smartdosing.app.data.model.LengthUnit
import com.smartdosing.app.data.model.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.appPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "smart_dosing_preferences_v2"
)

data class AppPreferences(
    val themePreference: ThemePreference = ThemePreference.LIGHT,
    val preferredLengthUnit: LengthUnit = LengthUnit.CENTIMETERS,
    val errorAlertsEnabled: Boolean = true,
    val pollingIntervalSeconds: Int = 5
)

class AppPreferencesDataStore(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_preference")
        val LENGTH_UNIT = stringPreferencesKey("preferred_length_unit")
        val ERROR_ALERTS_ENABLED = booleanPreferencesKey("error_alerts_enabled")
        val POLLING_INTERVAL_SEC = intPreferencesKey("polling_interval_sec")
    }

    val preferences: Flow<AppPreferences> = context.appPreferencesDataStore.data.map { prefs ->
        AppPreferences(
            themePreference = prefs[Keys.THEME]?.let {
                runCatching { ThemePreference.valueOf(it) }.getOrNull()
            } ?: ThemePreference.LIGHT,
            preferredLengthUnit = prefs[Keys.LENGTH_UNIT]?.let {
                runCatching { LengthUnit.valueOf(it) }.getOrNull()
            } ?: LengthUnit.CENTIMETERS,
            errorAlertsEnabled = prefs[Keys.ERROR_ALERTS_ENABLED] ?: true,
            pollingIntervalSeconds = (prefs[Keys.POLLING_INTERVAL_SEC] ?: 5).coerceIn(3, 60)
        )
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.appPreferencesDataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setPreferredLengthUnit(unit: LengthUnit) {
        context.appPreferencesDataStore.edit { it[Keys.LENGTH_UNIT] = unit.name }
    }

    suspend fun setErrorAlertsEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[Keys.ERROR_ALERTS_ENABLED] = enabled }
    }

    suspend fun setPollingIntervalSeconds(seconds: Int) {
        context.appPreferencesDataStore.edit {
            it[Keys.POLLING_INTERVAL_SEC] = seconds.coerceIn(3, 60)
        }
    }
}
