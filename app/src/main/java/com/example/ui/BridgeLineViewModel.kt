package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.BridgeCrypto
import com.example.data.BridgeLineRepository
import com.example.data.LocalDevicePreferences
import com.example.data.LocalDeviceSettings
import com.example.data.model.AppSyncRule
import com.example.data.model.CallDirectionType
import com.example.data.model.DeviceProfile
import com.example.data.model.DispatchStatus
import com.example.data.model.MessageThread
import com.example.data.model.RemoteCommand
import com.example.data.model.RemoteCommandType
import com.example.data.model.SyncMode
import com.example.data.model.SyncedCallLog
import com.example.data.model.SyncedMessage
import com.example.data.model.SyncedNotification
import com.example.data.model.ThemeMode
import com.example.data.model.UiState
import com.example.data.model.VaultConfig
import com.example.sync.BridgeLineSyncService
import com.example.sync.DeviceTelemetryHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.SecretKey

enum class AppDestination(val route: String, val label: String) {
    MESSAGES("messages", "Chats"),
    CALLS("calls", "Calls"),
    NOTIFICATIONS("notifications", "Alerts"),
    REMOTE("remote", "Remote"),
}

enum class ThreadFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    SENDING("Sending"),
}

enum class VaultStatus {
    NEEDS_SETUP,
    UNLOCKED,
    WRONG_PASSPHRASE,
}

@OptIn(ExperimentalCoroutinesApi::class)
class BridgeLineViewModel(
    private val repository: BridgeLineRepository,
    private val preferences: LocalDevicePreferences,
    private val currentUserId: String,
) : ViewModel() {

    val localSettings: StateFlow<LocalDeviceSettings> = preferences.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = LocalDeviceSettings(
            deviceId = "",
            deviceName = LocalDevicePreferences.defaultDeviceName(),
            syncMode = SyncMode.TWO_WAY,
            alertsEnabled = true,
            smsSyncEnabled = true,
            notifSyncEnabled = true,
            callLogSyncEnabled = true,
            liveSyncEnabled = false,
            themeMode = ThemeMode.SYSTEM,
            e2eePassphrase = "",
            setupCompleted = false,
        )
    )

    val isLiveSyncRunning: StateFlow<Boolean> = BridgeLineSyncService.isRunningFlow

    init {
        viewModelScope.launch {
            preferences.ensureDeviceId()
        }
    }

    val vaultConfigState: StateFlow<VaultConfig?> = repository.observeVaultConfig(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Failed observing vault config", firestoreError ?: error)
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null,
        )

    val derivedKey: StateFlow<SecretKey?> = localSettings
        .map { settings ->
            if (settings.e2eePassphrase.isBlank()) null
            else withContext(Dispatchers.Default) {
                BridgeCrypto.deriveKey(settings.e2eePassphrase, currentUserId)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null,
        )

    val vaultStatus: StateFlow<VaultStatus> = combine(derivedKey, vaultConfigState) { key, config ->
        when {
            key == null -> VaultStatus.NEEDS_SETUP
            config == null || config.keyCheckCiphertext.isBlank() -> VaultStatus.UNLOCKED
            BridgeCrypto.verifyKeyCheckToken(config.keyCheckCiphertext, key) -> VaultStatus.UNLOCKED
            else -> VaultStatus.WRONG_PASSPHRASE
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = VaultStatus.NEEDS_SETUP,
    )

    val devicesState: StateFlow<UiState<List<DeviceProfile>>> = repository
        .observeDevices(currentUserId)
        .asUiState("Failed to load paired devices")

    val threadsState: StateFlow<UiState<List<MessageThread>>> = repository
        .observeThreads(currentUserId)
        .asUiState("Failed to load SMS chats")

    val notificationsState: StateFlow<UiState<List<SyncedNotification>>> = repository
        .observeNotifications(currentUserId)
        .asUiState("Failed to load notification history")

    val appSyncRulesState: StateFlow<UiState<List<AppSyncRule>>> = repository
        .observeAppSyncRules(currentUserId)
        .asUiState("Failed to load per-app sync settings")

    val remoteCommandsState: StateFlow<UiState<List<RemoteCommand>>> = repository
        .observeRemoteCommands(currentUserId)
        .asUiState("Failed to load remote command history")

    val callLogsState: StateFlow<UiState<List<SyncedCallLog>>> = repository
        .observeCallLogs(currentUserId)
        .asUiState("Failed to load call history")

    private val _selectedThreadId = MutableStateFlow<String?>(null)
    val selectedThreadId: StateFlow<String?> = _selectedThreadId.asStateFlow()

    private val _draftChatRecipient = MutableStateFlow<Pair<String, String>?>(null)
    val draftChatRecipient: StateFlow<Pair<String, String>?> = _draftChatRecipient.asStateFlow()

    val selectedThreadMessagesState: StateFlow<UiState<List<SyncedMessage>>> = _selectedThreadId
        .flatMapLatest { threadId ->
            if (threadId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(currentUserId, threadId)
                    .map<List<SyncedMessage>, UiState<List<SyncedMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing thread messages", rootError)
                        emit(UiState.Error(rootError.message ?: "Failed to load chat"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private fun <T> Flow<T>.asUiState(fallbackError: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, fallbackError, rootError)
                emit(UiState.Error(rootError.message ?: fallbackError))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun selectThread(threadId: String?) {
        _selectedThreadId.value = threadId
        if (!threadId.isNullOrBlank()) {
            val thread = (threadsState.value as? UiState.Success)?.data
                ?.firstOrNull { it.id == threadId }
            if (thread != null && thread.unreadCount > 0L) {
                viewModelScope.launch {
                    repository.markThreadRead(currentUserId, threadId)
                }
            }
        }
    }

    fun openChatForContact(phoneNumber: String, contactName: String) {
        val threadId = BridgeLineRepository.buildThreadId(phoneNumber)
        val existing = (threadsState.value as? UiState.Success)?.data
            ?.firstOrNull { it.id == threadId }
        if (existing != null) {
            selectThread(existing.id)
        } else {
            _selectedThreadId.value = null
            _draftChatRecipient.value = phoneNumber to contactName
        }
    }

    fun consumeDraftChatRecipient() {
        _draftChatRecipient.value = null
    }

    fun saveDeviceConfiguration(
        context: Context,
        deviceName: String,
        syncMode: SyncMode,
        alertsEnabled: Boolean,
        smsSyncEnabled: Boolean,
        notifSyncEnabled: Boolean,
        callLogSyncEnabled: Boolean,
        e2eePassphrase: String,
        startLiveSyncNow: Boolean,
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val deviceId = preferences.ensureDeviceId()
                val existingSnapshot = preferences.getSnapshot()
                val effectivePass = e2eePassphrase.trim().ifEmpty { existingSnapshot.e2eePassphrase }

                if (effectivePass.length < 6) {
                    _snackbarMessage.value = "Encryption passphrase must be at least 6 characters"
                    return@launch
                }

                val key = withContext(Dispatchers.Default) {
                    BridgeCrypto.deriveKey(effectivePass, currentUserId)
                }
                val cloudVault = repository.getVaultConfig(currentUserId).getOrNull()
                if (cloudVault != null && cloudVault.keyCheckCiphertext.isNotBlank()) {
                    val matches = BridgeCrypto.verifyKeyCheckToken(cloudVault.keyCheckCiphertext, key)
                    if (!matches) {
                        _snackbarMessage.value = "Passphrase doesn't match your other paired phone"
                        return@launch
                    }
                } else {
                    val token = BridgeCrypto.createKeyCheckToken(key)
                    repository.saveVaultConfig(currentUserId, token)
                }

                preferences.saveDeviceSetup(
                    deviceName = deviceName,
                    syncMode = syncMode,
                    alertsEnabled = alertsEnabled,
                    smsSyncEnabled = smsSyncEnabled,
                    notifSyncEnabled = notifSyncEnabled,
                    callLogSyncEnabled = callLogSyncEnabled,
                    e2eePassphrase = effectivePass,
                )
                preferences.setLiveSyncEnabled(startLiveSyncNow)

                val telemetry = DeviceTelemetryHelper.collectTelemetry(context)
                val result = repository.registerOrUpdateDevice(
                    userId = currentUserId,
                    deviceId = deviceId,
                    name = deviceName,
                    syncMode = syncMode,
                    alertsEnabled = alertsEnabled,
                    smsSyncEnabled = smsSyncEnabled,
                    notifSyncEnabled = notifSyncEnabled,
                    callLogSyncEnabled = callLogSyncEnabled,
                    liveSyncActive = startLiveSyncNow,
                    platformModel = LocalDevicePreferences.defaultDeviceName(),
                    batteryPercent = telemetry.batteryPercent,
                    charging = telemetry.charging,
                    ringerMode = telemetry.ringerMode,
                    networkType = telemetry.networkType,
                )

                if (startLiveSyncNow) {
                    BridgeLineSyncService.start(context.applicationContext)
                } else {
                    BridgeLineSyncService.stop(context.applicationContext)
                }

                result.fold(
                    onSuccess = {
                        _snackbarMessage.value = "Saved & E2EE unlocked (${syncMode.shortLabel})"
                    },
                    onFailure = { error ->
                        _snackbarMessage.value = error.localizedMessage ?: "Failed to save device settings"
                    }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun updateE2eePassphrase(context: Context, passphrase: String, forceResetVault: Boolean = false) {
        viewModelScope.launch {
            val clean = passphrase.trim()
            if (clean.length < 6) {
                _snackbarMessage.value = "Passphrase must be at least 6 characters"
                return@launch
            }
            _isBusy.value = true
            try {
                val key = withContext(Dispatchers.Default) {
                    BridgeCrypto.deriveKey(clean, currentUserId)
                }
                val cloudVault = repository.getVaultConfig(currentUserId).getOrNull()
                if (!forceResetVault && cloudVault != null && cloudVault.keyCheckCiphertext.isNotBlank()) {
                    if (!BridgeCrypto.verifyKeyCheckToken(cloudVault.keyCheckCiphertext, key)) {
                        _snackbarMessage.value = "Incorrect passphrase for this account's encrypted data"
                        return@launch
                    }
                } else {
                    val token = BridgeCrypto.createKeyCheckToken(key)
                    repository.saveVaultConfig(currentUserId, token)
                }
                preferences.savePassphrase(clean)
                if (BridgeLineSyncService.isRunningFlow.value) {
                    BridgeLineSyncService.start(context.applicationContext)
                }
                _snackbarMessage.value = "End-to-end encryption unlocked"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleLiveSync(context: Context, enable: Boolean) {
        viewModelScope.launch {
            val snapshot = preferences.getSnapshot()
            preferences.setLiveSyncEnabled(enable)
            val telemetry = DeviceTelemetryHelper.collectTelemetry(context)
            if (enable) {
                BridgeLineSyncService.start(context.applicationContext)
                _snackbarMessage.value = "Live encrypted sync started"
            } else {
                BridgeLineSyncService.stop(context.applicationContext)
                repository.updateTelemetryHeartbeat(
                    userId = currentUserId,
                    deviceId = snapshot.deviceId,
                    liveSyncActive = false,
                    batteryPercent = telemetry.batteryPercent,
                    charging = telemetry.charging,
                    ringerMode = telemetry.ringerMode,
                    networkType = telemetry.networkType,
                )
                _snackbarMessage.value = "Live sync paused"
            }
        }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch {
            preferences.setThemeMode(themeMode)
        }
    }

    fun sendRemoteSms(
        phoneNumber: String,
        contactName: String,
        body: String,
        targetDeviceId: String = "",
        onSent: (threadId: String) -> Unit = {},
    ) {
        val cleanPhone = phoneNumber.trim()
        val cleanBody = body.trim()
        if (cleanPhone.isEmpty() || cleanBody.isEmpty()) return

        viewModelScope.launch {
            val key = derivedKey.value
            if (key == null || vaultStatus.value != VaultStatus.UNLOCKED) {
                _snackbarMessage.value = "Set or unlock your E2EE passphrase before sending encrypted SMS"
                return@launch
            }
            val snapshot = preferences.getSnapshot()
            val resolvedName = contactName.trim().ifEmpty { cleanPhone }.take(80)
            val encName = BridgeCrypto.encrypt(resolvedName, key)
            val encBody = BridgeCrypto.encrypt(cleanBody.take(2000), key)
            val encPreview = BridgeCrypto.encrypt(cleanBody.take(160), key)

            val result = repository.sendEncryptedReply(
                userId = currentUserId,
                phoneNumber = cleanPhone,
                encryptedContactName = encName,
                encryptedBody = encBody,
                encryptedPreview = encPreview,
                sourceDeviceId = snapshot.deviceId,
                sourceDeviceName = snapshot.deviceName,
                targetDeviceId = targetDeviceId,
                initialStatus = DispatchStatus.PENDING_DISPATCH,
            )
            result.fold(
                onSuccess = { (threadId, _) ->
                    onSent(threadId)
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to queue encrypted SMS"
                }
            )
        }
    }

    fun importLocalSmsInboxNow(context: Context) {
        viewModelScope.launch {
            val key = derivedKey.value
            if (key == null || vaultStatus.value != VaultStatus.UNLOCKED) {
                _snackbarMessage.value = "Unlock E2EE passphrase first"
                return@launch
            }
            _isBusy.value = true
            try {
                val snapshot = preferences.getSnapshot()
                val smsResult = withContext(Dispatchers.IO) {
                    DeviceTelemetryHelper.readRecentSmsInbox(context, limit = 25)
                }
                val entries = smsResult.getOrElse { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Grant READ_SMS permission first"
                    return@launch
                }
                var count = 0
                for (entry in entries) {
                    val encName = BridgeCrypto.encrypt(entry.contactName.take(80), key)
                    val encBody = BridgeCrypto.encrypt(entry.body.take(2000), key)
                    val encPreview = BridgeCrypto.encrypt(entry.body.take(160), key)
                    val res = if (entry.incoming) {
                        repository.syncIncomingSms(
                            userId = currentUserId,
                            phoneNumber = entry.address,
                            encryptedContactName = encName,
                            encryptedBody = encBody,
                            encryptedPreview = encPreview,
                            sourceDeviceId = snapshot.deviceId,
                            sourceDeviceName = snapshot.deviceName,
                            incrementUnread = false,
                        ).map { Unit }
                    } else {
                        repository.sendEncryptedReply(
                            userId = currentUserId,
                            phoneNumber = entry.address,
                            encryptedContactName = encName,
                            encryptedBody = encBody,
                            encryptedPreview = encPreview,
                            sourceDeviceId = snapshot.deviceId,
                            sourceDeviceName = snapshot.deviceName,
                            targetDeviceId = snapshot.deviceId,
                            initialStatus = DispatchStatus.DISPATCHED,
                        ).map { Unit }
                    }
                    if (res.isSuccess) count++
                }
                _snackbarMessage.value = "Synced $count encrypted SMS messages from this phone"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun deleteThread(threadId: String) {
        viewModelScope.launch {
            if (_selectedThreadId.value == threadId) {
                _selectedThreadId.value = null
            }
            repository.deleteThread(currentUserId, threadId).fold(
                onSuccess = { _snackbarMessage.value = "Chat deleted" },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to delete chat"
                }
            )
        }
    }

    // --- Notification History & Per-App Sync Controls ---

    fun toggleAppSyncRule(packageName: String, appName: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setAppSyncEnabled(currentUserId, packageName, appName, enabled).fold(
                onSuccess = {
                    _snackbarMessage.value = if (enabled) {
                        "Syncing enabled for $appName"
                    } else {
                        "Syncing turned off for $appName"
                    }
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Could not update app sync rule"
                }
            )
        }
    }

    fun markNotificationRead(notifId: String) {
        viewModelScope.launch {
            repository.markNotificationRead(currentUserId, notifId)
        }
    }

    fun deleteNotification(notifId: String) {
        viewModelScope.launch {
            repository.deleteNotification(currentUserId, notifId).onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete notification"
            }
        }
    }

    fun clearNotificationsForApp(packageName: String, appName: String) {
        viewModelScope.launch {
            repository.clearNotificationsForApp(currentUserId, packageName).fold(
                onSuccess = { _snackbarMessage.value = "Cleared $appName history" },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to clear notifications"
                }
            )
        }
    }

    // --- Encrypted Call Log Sync ---

    fun importLocalCallLogsNow(context: Context) {
        viewModelScope.launch {
            val key = derivedKey.value
            if (key == null || vaultStatus.value != VaultStatus.UNLOCKED) {
                _snackbarMessage.value = "Unlock E2EE passphrase first"
                return@launch
            }
            _isBusy.value = true
            try {
                val snapshot = preferences.getSnapshot()
                val callResult = withContext(Dispatchers.IO) {
                    DeviceTelemetryHelper.readRecentCallLogs(context, limit = 40)
                }
                val entries = callResult.getOrElse { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Grant Call Log permission first"
                    return@launch
                }
                val payloads = entries.map { entry ->
                    BridgeLineRepository.EncryptedCallLogPayload(
                        callId = BridgeLineRepository.buildCallLogId(
                            sourceDeviceId = snapshot.deviceId,
                            callTimestampMillis = entry.dateMillis,
                            phoneNumber = entry.phoneNumber,
                        ),
                        encryptedPhoneNumber = BridgeCrypto.encrypt(entry.phoneNumber.take(80), key),
                        encryptedContactName = BridgeCrypto.encrypt(entry.contactName.take(80), key),
                        callType = entry.callType,
                        durationSeconds = entry.durationSeconds,
                        callTimestampMillis = entry.dateMillis,
                    )
                }
                repository.syncCallLogEntries(
                    userId = currentUserId,
                    entries = payloads,
                    sourceDeviceId = snapshot.deviceId,
                    sourceDeviceName = snapshot.deviceName,
                    markAsRead = true,
                ).fold(
                    onSuccess = { count ->
                        _snackbarMessage.value = if (count > 0) {
                            "Synced $count encrypted call log entries"
                        } else {
                            "Call history is already up to date"
                        }
                    },
                    onFailure = { err ->
                        _snackbarMessage.value = err.localizedMessage ?: "Failed to sync call logs"
                    }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun markCallLogRead(callId: String) {
        viewModelScope.launch {
            repository.markCallLogRead(currentUserId, callId)
        }
    }

    fun deleteCallLog(callId: String) {
        viewModelScope.launch {
            repository.deleteCallLog(currentUserId, callId).onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete call entry"
            }
        }
    }

    fun clearAllCallLogs() {
        viewModelScope.launch {
            repository.clearCallLogs(currentUserId).fold(
                onSuccess = { _snackbarMessage.value = "Cleared call history" },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to clear call history"
                }
            )
        }
    }

    // --- Remote Control Commands ---

    fun sendRemoteCommand(targetDeviceId: String, commandType: RemoteCommandType) {
        viewModelScope.launch {
            val snapshot = preferences.getSnapshot()
            repository.sendRemoteCommand(
                userId = currentUserId,
                targetDeviceId = targetDeviceId,
                sourceDeviceId = snapshot.deviceId,
                sourceDeviceName = snapshot.deviceName,
                commandType = commandType,
            ).fold(
                onSuccess = {
                    _snackbarMessage.value = "Sent '${commandType.label}' to paired phone"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to send remote command"
                }
            )
        }
    }

    fun removeDevice(deviceId: String) {
        viewModelScope.launch {
            repository.removeDevice(currentUserId, deviceId).fold(
                onSuccess = { _snackbarMessage.value = "Device unlinked" },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to unlink device"
                }
            )
        }
    }

    suspend fun prepareForSignOut(context: Context) {
        BridgeLineSyncService.stop(context.applicationContext)
        val snapshot = preferences.getSnapshot()
        if (snapshot.deviceId.isNotBlank()) {
            val telemetry = DeviceTelemetryHelper.collectTelemetry(context)
            repository.updateTelemetryHeartbeat(
                userId = currentUserId,
                deviceId = snapshot.deviceId,
                liveSyncActive = false,
                batteryPercent = telemetry.batteryPercent,
                charging = telemetry.charging,
                ringerMode = telemetry.ringerMode,
                networkType = telemetry.networkType,
            )
        }
    }

    private companion object {
        const val TAG = "BridgeLineVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
