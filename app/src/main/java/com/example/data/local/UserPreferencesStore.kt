package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.nexusDataStore: DataStore<Preferences> by preferencesDataStore(name = "nexus_hid_prefs")

class UserPreferencesStore(private val context: Context) {

    private object Keys {
        val HYBRID_OVERLAY_ENABLED = booleanPreferencesKey("hybrid_overlay_enabled")
        val ACCESSIBILITY_DISCLOSURE_ACCEPTED = booleanPreferencesKey("accessibility_disclosure_accepted")
        val LOW_BATTERY_THRESHOLD = intPreferencesKey("low_battery_threshold")
        val LOW_BATTERY_ALERTS_ENABLED = booleanPreferencesKey("low_battery_alerts_enabled")
        val ACTIVE_POINTER_PRESET_ID = longPreferencesKey("active_pointer_preset_id")
        val ACTIVE_LASER_MODE = booleanPreferencesKey("active_laser_mode")
        val ACTIVE_SPOTLIGHT_MODE = booleanPreferencesKey("active_spotlight_mode")
        val DARK_THEME_ENABLED = booleanPreferencesKey("dark_theme_enabled")
        val BACKGROUND_TELEMETRY_ENABLED = booleanPreferencesKey("background_telemetry_enabled")
        val ACTIVE_SMART_MODE_NAME = stringPreferencesKey("active_smart_mode_name")
        val FORGOTTEN_ADDRESSES = stringSetPreferencesKey("forgotten_addresses")
        val PREFERRED_HID_PRIMARY = stringPreferencesKey("preferred_hid_primary")
        val HID_ALIASES_JSON = stringPreferencesKey("hid_aliases_json")
    }

    val preferences: Flow<UserPreferences> = context.nexusDataStore.data.map { prefs ->
        val aliasMap = runCatching {
            val raw = prefs[Keys.HID_ALIASES_JSON]
            if (raw.isNullOrBlank()) emptyMap()
            else {
                val obj = JSONObject(raw)
                buildMap {
                    obj.keys().forEach { key ->
                        val v = obj.optString(key, "")
                        if (v.isNotBlank()) put(key, v)
                    }
                }
            }
        }.getOrDefault(emptyMap())

        UserPreferences(
            hybridOverlayEnabled = prefs[Keys.HYBRID_OVERLAY_ENABLED] ?: false,
            accessibilityDisclosureAccepted = prefs[Keys.ACCESSIBILITY_DISCLOSURE_ACCEPTED] ?: false,
            lowBatteryThreshold = prefs[Keys.LOW_BATTERY_THRESHOLD] ?: 20,
            lowBatteryAlertsEnabled = prefs[Keys.LOW_BATTERY_ALERTS_ENABLED] ?: true,
            activePointerPresetId = prefs[Keys.ACTIVE_POINTER_PRESET_ID] ?: 1L,
            activeLaserMode = prefs[Keys.ACTIVE_LASER_MODE] ?: false,
            activeSpotlightMode = prefs[Keys.ACTIVE_SPOTLIGHT_MODE] ?: false,
            darkThemeEnabled = prefs[Keys.DARK_THEME_ENABLED] ?: true,
            backgroundTelemetryEnabled = prefs[Keys.BACKGROUND_TELEMETRY_ENABLED] ?: false,
            activeSmartModeName = prefs[Keys.ACTIVE_SMART_MODE_NAME],
            forgottenAddresses = prefs[Keys.FORGOTTEN_ADDRESSES] ?: emptySet(),
            preferredHidPrimary = prefs[Keys.PREFERRED_HID_PRIMARY],
            hidAliases = aliasMap,
        )
    }

    suspend fun setHybridOverlayEnabled(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.HYBRID_OVERLAY_ENABLED] = enabled }
    }

    suspend fun setAccessibilityDisclosureAccepted(accepted: Boolean) {
        context.nexusDataStore.edit { it[Keys.ACCESSIBILITY_DISCLOSURE_ACCEPTED] = accepted }
    }

    suspend fun setLowBatteryThreshold(threshold: Int) {
        context.nexusDataStore.edit { it[Keys.LOW_BATTERY_THRESHOLD] = threshold.coerceIn(5, 50) }
    }

    suspend fun setLowBatteryAlertsEnabled(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.LOW_BATTERY_ALERTS_ENABLED] = enabled }
    }

    suspend fun setActivePointerPresetId(id: Long) {
        context.nexusDataStore.edit { it[Keys.ACTIVE_POINTER_PRESET_ID] = id }
    }

    suspend fun setActiveLaserMode(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.ACTIVE_LASER_MODE] = enabled }
    }

    suspend fun setActiveSpotlightMode(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.ACTIVE_SPOTLIGHT_MODE] = enabled }
    }

    suspend fun setDarkThemeEnabled(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.DARK_THEME_ENABLED] = enabled }
    }

    suspend fun setBackgroundTelemetryEnabled(enabled: Boolean) {
        context.nexusDataStore.edit { it[Keys.BACKGROUND_TELEMETRY_ENABLED] = enabled }
    }

    suspend fun setActiveSmartModeName(name: String?) {
        context.nexusDataStore.edit { prefs ->
            if (name.isNullOrBlank()) {
                prefs.remove(Keys.ACTIVE_SMART_MODE_NAME)
            } else {
                prefs[Keys.ACTIVE_SMART_MODE_NAME] = name
            }
        }
    }

    suspend fun addForgottenAddress(address: String) {
        val norm = address.uppercase()
        context.nexusDataStore.edit { prefs ->
            val current = prefs[Keys.FORGOTTEN_ADDRESSES] ?: emptySet()
            prefs[Keys.FORGOTTEN_ADDRESSES] = current + norm
        }
    }

    suspend fun removeForgottenAddress(address: String) {
        val norm = address.uppercase()
        context.nexusDataStore.edit { prefs ->
            val current = prefs[Keys.FORGOTTEN_ADDRESSES] ?: emptySet()
            if (norm in current) {
                prefs[Keys.FORGOTTEN_ADDRESSES] = current - norm
            }
        }
    }

    suspend fun setPreferredHidPrimary(address: String?) {
        context.nexusDataStore.edit { prefs ->
            if (address.isNullOrBlank()) {
                prefs.remove(Keys.PREFERRED_HID_PRIMARY)
            } else {
                prefs[Keys.PREFERRED_HID_PRIMARY] = address.uppercase()
            }
        }
    }

    suspend fun setHidAlias(address: String, alias: String?) {
        val norm = address.uppercase()
        context.nexusDataStore.edit { prefs ->
            val obj = runCatching {
                JSONObject(prefs[Keys.HID_ALIASES_JSON].orEmpty().ifBlank { "{}" })
            }.getOrElse { JSONObject() }
            val clean = alias?.takeIf { it.isNotBlank() }
            if (clean == null) {
                obj.remove(norm)
            } else {
                obj.put(norm, clean)
            }
            prefs[Keys.HID_ALIASES_JSON] = obj.toString()
        }
    }
}
