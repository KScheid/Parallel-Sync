package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.SyncMode
import com.example.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.bridgeLineDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bridgeline_device_prefs"
)

data class LocalDeviceSettings(
    val deviceId: String,
    val deviceName: String,
    val syncMode: SyncMode,
    val alertsEnabled: Boolean,
    val smsAlertsEnabled: Boolean = true,
    val missedCallAlertsEnabled: Boolean = true,
    val appNotifAlertsEnabled: Boolean = true,
    val smsSyncEnabled: Boolean,
    val notifSyncEnabled: Boolean,
    val callLogSyncEnabled: Boolean,
    val liveSyncEnabled: Boolean,
    val themeMode: ThemeMode,
    val e2eePassphrase: String,
    val setupCompleted: Boolean,
)

class LocalDevicePreferences(private val context: Context) {

    private val dataStore = context.applicationContext.bridgeLineDataStore

    val settingsFlow: Flow<LocalDeviceSettings> = dataStore.data.map { prefs ->
        LocalDeviceSettings(
            deviceId = prefs[KEY_DEVICE_ID].orEmpty(),
            deviceName = prefs[KEY_DEVICE_NAME] ?: defaultDeviceName(),
            syncMode = SyncMode.fromRaw(prefs[KEY_SYNC_MODE]),
            alertsEnabled = prefs[KEY_ALERTS_ENABLED] ?: true,
            smsAlertsEnabled = prefs[KEY_SMS_ALERTS_ENABLED] ?: true,
            missedCallAlertsEnabled = prefs[KEY_MISSED_CALL_ALERTS_ENABLED] ?: true,
            appNotifAlertsEnabled = prefs[KEY_APP_NOTIF_ALERTS_ENABLED] ?: true,
            smsSyncEnabled = prefs[KEY_SMS_SYNC_ENABLED] ?: true,
            notifSyncEnabled = prefs[KEY_NOTIF_SYNC_ENABLED] ?: true,
            callLogSyncEnabled = prefs[KEY_CALL_LOG_SYNC_ENABLED] ?: true,
            liveSyncEnabled = prefs[KEY_LIVE_SYNC_ENABLED] ?: false,
            themeMode = ThemeMode.fromRaw(prefs[KEY_THEME_MODE]),
            e2eePassphrase = prefs[KEY_E2EE_PASSPHRASE].orEmpty(),
            setupCompleted = prefs[KEY_SETUP_COMPLETED] ?: false,
        )
    }

    suspend fun ensureDeviceId(): String {
        val current = dataStore.data.first()[KEY_DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val generated = "dev_" + UUID.randomUUID().toString().replace("-", "").take(20)
        dataStore.edit { prefs ->
            prefs[KEY_DEVICE_ID] = generated
            if (prefs[KEY_DEVICE_NAME].isNullOrBlank()) {
                prefs[KEY_DEVICE_NAME] = defaultDeviceName()
            }
        }
        return generated
    }

    suspend fun getSnapshot(): LocalDeviceSettings {
        val deviceId = ensureDeviceId()
        return settingsFlow.first().copy(deviceId = deviceId)
    }

    suspend fun saveDeviceSetup(
        deviceName: String,
        syncMode: SyncMode,
        alertsEnabled: Boolean,
        smsSyncEnabled: Boolean,
        notifSyncEnabled: Boolean,
        callLogSyncEnabled: Boolean,
        e2eePassphrase: String,
    ) {
        val sanitizedName = deviceName.trim().take(60).ifEmpty { defaultDeviceName() }
        dataStore.edit { prefs ->
            prefs[KEY_DEVICE_NAME] = sanitizedName
            prefs[KEY_SYNC_MODE] = syncMode.name
            prefs[KEY_ALERTS_ENABLED] = alertsEnabled
            prefs[KEY_SMS_SYNC_ENABLED] = smsSyncEnabled
            prefs[KEY_NOTIF_SYNC_ENABLED] = notifSyncEnabled
            prefs[KEY_CALL_LOG_SYNC_ENABLED] = callLogSyncEnabled
            if (e2eePassphrase.isNotBlank()) {
                prefs[KEY_E2EE_PASSPHRASE] = e2eePassphrase
            }
            prefs[KEY_SETUP_COMPLETED] = true
        }
    }

    suspend fun setAlertPreferences(
        alertsEnabled: Boolean? = null,
        smsAlertsEnabled: Boolean? = null,
        missedCallAlertsEnabled: Boolean? = null,
        appNotifAlertsEnabled: Boolean? = null,
    ) {
        dataStore.edit { prefs ->
            alertsEnabled?.let { prefs[KEY_ALERTS_ENABLED] = it }
            smsAlertsEnabled?.let { prefs[KEY_SMS_ALERTS_ENABLED] = it }
            missedCallAlertsEnabled?.let { prefs[KEY_MISSED_CALL_ALERTS_ENABLED] = it }
            appNotifAlertsEnabled?.let { prefs[KEY_APP_NOTIF_ALERTS_ENABLED] = it }
        }
    }

    suspend fun setSharingPreferences(
        smsSyncEnabled: Boolean? = null,
        notifSyncEnabled: Boolean? = null,
        callLogSyncEnabled: Boolean? = null,
    ) {
        dataStore.edit { prefs ->
            smsSyncEnabled?.let { prefs[KEY_SMS_SYNC_ENABLED] = it }
            notifSyncEnabled?.let { prefs[KEY_NOTIF_SYNC_ENABLED] = it }
            callLogSyncEnabled?.let { prefs[KEY_CALL_LOG_SYNC_ENABLED] = it }
        }
    }

    suspend fun savePassphrase(passphrase: String) {
        dataStore.edit { prefs ->
            prefs[KEY_E2EE_PASSPHRASE] = passphrase
        }
    }

    suspend fun setLiveSyncEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_LIVE_SYNC_ENABLED] = enabled
        }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = themeMode.name
        }
    }

    companion object {
        private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
        private val KEY_DEVICE_NAME = stringPreferencesKey("device_name")
        private val KEY_SYNC_MODE = stringPreferencesKey("sync_mode")
        private val KEY_ALERTS_ENABLED = booleanPreferencesKey("alerts_enabled")
        private val KEY_SMS_ALERTS_ENABLED = booleanPreferencesKey("sms_alerts_enabled")
        private val KEY_MISSED_CALL_ALERTS_ENABLED = booleanPreferencesKey("missed_call_alerts_enabled")
        private val KEY_APP_NOTIF_ALERTS_ENABLED = booleanPreferencesKey("app_notif_alerts_enabled")
        private val KEY_SMS_SYNC_ENABLED = booleanPreferencesKey("sms_sync_enabled")
        private val KEY_NOTIF_SYNC_ENABLED = booleanPreferencesKey("notif_sync_enabled")
        private val KEY_CALL_LOG_SYNC_ENABLED = booleanPreferencesKey("call_log_sync_enabled")
        private val KEY_LIVE_SYNC_ENABLED = booleanPreferencesKey("live_sync_enabled")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_E2EE_PASSPHRASE = stringPreferencesKey("e2ee_passphrase")
        private val KEY_SETUP_COMPLETED = booleanPreferencesKey("setup_completed")

        fun defaultDeviceName(): String {
            val manufacturer = Build.MANUFACTURER.orEmpty().trim()
            val model = Build.MODEL.orEmpty().trim()
            val combined = when {
                model.isBlank() -> "Android Phone"
                manufacturer.isBlank() -> model
                model.startsWith(manufacturer, ignoreCase = true) -> model
                else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
            }
            return combined.take(60)
        }
    }
}
