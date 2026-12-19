package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.BridgeCrypto
import com.example.data.BridgeLineRepository
import com.example.data.LocalDevicePreferences
import com.example.data.LocalDeviceSettings
import com.example.data.model.AppAlertMode
import com.example.data.model.AppSyncRule
import com.example.data.model.DeviceProfile
import com.example.data.model.DispatchStatus
import com.example.data.model.MessageDirection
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
import com.example.sync.AppRuleCache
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.SecretKey

enum class AppDestination(val route: String, val label: String) {
    MESSAGES("messages", "Chats"),
    CALLS("calls", "Calls"),
    NOTIFICATIONS("notifications", "Alerts"),
    REMOTE("remote", "Phones"),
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

data class SnackbarEvent(
    val id: Long = System.nanoTime(),
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val onDismiss: (() -> Unit)? = null,
)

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
            smsAlertsEnabled = true,
            missedCallAlertsEnabled = true,
            appNotifAlertsEnabled = true,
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
        .asUiState("Failed to load paired phones")

    val threadsState: StateFlow<UiState<List<MessageThread>>> = repository
        .observeThreads(currentUserId)
        .asUiState("Failed to load text chats")

    val notificationsState: StateFlow<UiState<List<SyncedNotification>>> = repository
        .observeNotifications(currentUserId)
        .asUiState("Failed to load notification history")

    val appSyncRulesState: StateFlow<UiState<List<AppSyncRule>>> = repository
        .observeAppSyncRules(currentUserId)
        .asUiState("Failed to load per-app settings")

    val remoteCommandsState: StateFlow<UiState<List<RemoteCommand>>> = repository
        .observeRemoteCommands(currentUserId)
        .asUiState("Failed to load recent actions")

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

    private val _pendingDeletedNotifIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingDeletedNotifIds: StateFlow<Set<String>> = _pendingDeletedNotifIds.asStateFlow()

    private val _pendingDeletedCallIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingDeletedCallIds: StateFlow<Set<String>> = _pendingDeletedCallIds.asStateFlow()

    private val _snackbarEvent = MutableStateFlow<SnackbarEvent?>(null)
    val snackbarEvent: StateFlow<SnackbarEvent?> = _snackbarEvent.asStateFlow()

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

    private fun postSnackbar(
        message: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
        onDismiss: (() -> Unit)? = null,
    ) {
        _snackbarEvent.value?.onDismiss?.invoke()
        _snackbarEvent.value = SnackbarEvent(
            message = message,
            actionLabel = actionLabel,
            onAction = onAction,
            onDismiss = onDismiss,
        )
    }

    fun clearSnackbar(eventId: Long) {
        if (_snackbarEvent.value?.id == eventId) {
            _snackbarEvent.value = null
        }
    }

    fun showMessage(msg: String) {
        postSnackbar(message = msg)
    }

    fun refreshPermissionsAndObservers(context: Context) {
        BridgeLineSyncService.refreshObservers(context.applicationContext)
    }

    fun selectThread(threadId: String?) {
        _selectedThreadId.value = threadId
        if (!threadId.isNullOrBlank()) {
            val state = threadsState.value
            val thread = (state as? UiState.Success)?.data
                ?.firstOrNull { it.id == threadId }
            if (thread != null && thread.unreadCount > 0L) {
                viewModelScope.launch {
                    repository.markThreadRead(currentUserId, threadId)
                }
            }
        }
    }

    fun markThreadReadIfUnread(threadId: String) {
        val thread = (threadsState.value as? UiState.Success)?.data
            ?.firstOrNull { it.id == threadId }
        if (thread != null && thread.unreadCount > 0L) {
            viewModelScope.launch {
                repository.markThreadRead(currentUserId, threadId)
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
        onCompleted: ((Boolean) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val deviceId = preferences.ensureDeviceId()
                val existingSnapshot = preferences.getSnapshot()
                val effectivePass = e2eePassphrase.trim().ifEmpty { existingSnapshot.e2eePassphrase }

                if (effectivePass.length < 6) {
                    postSnackbar("Passphrase must be at least 6 characters")
                    onCompleted?.invoke(false)
                    return@launch
                }

                val key = withContext(Dispatchers.Default) {
                    BridgeCrypto.deriveKey(effectivePass, currentUserId)
                }
                val vaultResult = repository.getVaultConfig(currentUserId)
                if (vaultResult.isFailure) {
                    postSnackbar("Couldn't verify passphrase online — check your connection and try again")
                    onCompleted?.invoke(false)
                    return@launch
                }
                val cloudVault = vaultResult.getOrNull()
                if (cloudVault != null && cloudVault.keyCheckCiphertext.isNotBlank()) {
                    val matches = BridgeCrypto.verifyKeyCheckToken(cloudVault.keyCheckCiphertext, key)
                    if (!matches) {
                        postSnackbar("Passphrase doesn't match your other paired phone")
                        onCompleted?.invoke(false)
                        return@launch
                    }
                } else {
                    val token = BridgeCrypto.createKeyCheckToken(key)
                    val saveVaultResult = repository.saveVaultConfig(currentUserId, token)
                    if (saveVaultResult.isFailure) {
                        postSnackbar("Couldn't save passphrase check online — check your connection and try again")
                        onCompleted?.invoke(false)
                        return@launch
                    }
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
                        postSnackbar("Saved & connected (${syncMode.shortLabel})")
                        onCompleted?.invoke(true)
                    },
                    onFailure = { error ->
                        postSnackbar(error.localizedMessage ?: "Couldn't save phone settings")
                        onCompleted?.invoke(false)
                    }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun setAlertPreferences(
        context: Context,
        alertsEnabled: Boolean,
        smsAlertsEnabled: Boolean,
        missedCallAlertsEnabled: Boolean,
        appNotifAlertsEnabled: Boolean,
    ) {
        viewModelScope.launch {
            preferences.setAlertPreferences(
                alertsEnabled = alertsEnabled,
                smsAlertsEnabled = smsAlertsEnabled,
                missedCallAlertsEnabled = missedCallAlertsEnabled,
                appNotifAlertsEnabled = appNotifAlertsEnabled,
            )
            val snapshot = preferences.getSnapshot()
            if (snapshot.deviceId.isNotBlank()) {
                val telemetry = DeviceTelemetryHelper.collectTelemetry(context)
                repository.registerOrUpdateDevice(
                    userId = currentUserId,
                    deviceId = snapshot.deviceId,
                    name = snapshot.deviceName,
                    syncMode = snapshot.syncMode,
                    alertsEnabled = alertsEnabled,
                    smsSyncEnabled = snapshot.smsSyncEnabled,
                    notifSyncEnabled = snapshot.notifSyncEnabled,
                    callLogSyncEnabled = snapshot.callLogSyncEnabled,
                    liveSyncActive = BridgeLineSyncService.isRunningFlow.value,
                    platformModel = LocalDevicePreferences.defaultDeviceName(),
                    batteryPercent = telemetry.batteryPercent,
                    charging = telemetry.charging,
                    ringerMode = telemetry.ringerMode,
                    networkType = telemetry.networkType,
                )
            }
        }
    }

    fun setSharingPreferences(
        context: Context,
        smsSyncEnabled: Boolean,
        notifSyncEnabled: Boolean,
        callLogSyncEnabled: Boolean,
    ) {
        viewModelScope.launch {
            preferences.setSharingPreferences(
                smsSyncEnabled = smsSyncEnabled,
                notifSyncEnabled = notifSyncEnabled,
                callLogSyncEnabled = callLogSyncEnabled,
            )
            val snapshot = preferences.getSnapshot()
            if (snapshot.deviceId.isNotBlank()) {
                val telemetry = DeviceTelemetryHelper.collectTelemetry(context)
                repository.registerOrUpdateDevice(
                    userId = currentUserId,
                    deviceId = snapshot.deviceId,
                    name = snapshot.deviceName,
                    syncMode = snapshot.syncMode,
                    alertsEnabled = snapshot.alertsEnabled,
                    smsSyncEnabled = smsSyncEnabled,
                    notifSyncEnabled = notifSyncEnabled,
                    callLogSyncEnabled = callLogSyncEnabled,
                    liveSyncActive = BridgeLineSyncService.isRunningFlow.value,
                    platformModel = LocalDevicePreferences.defaultDeviceName(),
                    batteryPercent = telemetry.batteryPercent,
                    charging = telemetry.charging,
                    ringerMode = telemetry.ringerMode,
                    networkType = telemetry.networkType,
                )
            }
            BridgeLineSyncService.refreshObservers(context.applicationContext)
        }
    }

    fun updateE2eePassphrase(context: Context, passphrase: String, forceResetVault: Boolean = false) {
        viewModelScope.launch {
            val clean = passphrase.trim()
            if (clean.length < 6) {
                postSnackbar("Passphrase must be at least 6 characters")
                return@launch
            }
            _isBusy.value = true
            try {
                val key = withContext(Dispatchers.Default) {
                    BridgeCrypto.deriveKey(clean, currentUserId)
                }
                val vaultResult = repository.getVaultConfig(currentUserId)
                if (vaultResult.isFailure && !forceResetVault) {
                    postSnackbar("Couldn't verify passphrase online — check your connection and try again")
                    return@launch
                }
                val cloudVault = vaultResult.getOrNull()
                if (!forceResetVault && cloudVault != null && cloudVault.keyCheckCiphertext.isNotBlank()) {
                    if (!BridgeCrypto.verifyKeyCheckToken(cloudVault.keyCheckCiphertext, key)) {
                        postSnackbar("That passphrase doesn't match your other phone")
                        return@launch
                    }
                } else {
                    val token = BridgeCrypto.createKeyCheckToken(key)
                    val saveVaultResult = repository.saveVaultConfig(currentUserId, token)
                    if (saveVaultResult.isFailure) {
                        postSnackbar("Couldn't update passphrase check online — check your connection and try again")
                        return@launch
                    }
                }
                val saved = preferences.savePassphrase(clean)
                if (!saved) {
                    postSnackbar("Couldn't securely save passphrase on this device")
                    return@launch
                }
                if (BridgeLineSyncService.isRunningFlow.value) {
                    BridgeLineSyncService.start(context.applicationContext)
                }
                postSnackbar("Passphrase unlocked")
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
                postSnackbar("Background sync started")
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
                postSnackbar("Background sync paused")
            }
        }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch {
            preferences.setThemeMode(themeMode)
        }
    }

    fun setOverrideSilentForFindPhone(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setOverrideSilentForFindPhone(enabled)
        }
    }

    fun setRetentionDays(days: Int) {
        viewModelScope.launch {
            preferences.setRetentionDays(days)
            val label = if (days > 0) "Older items auto-delete after $days days" else "Auto-delete turned off"
            postSnackbar(label)
        }
    }

    fun runRetentionCleanupNow() {
        viewModelScope.launch {
            val days = localSettings.value.retentionDays
            if (days <= 0) {
                postSnackbar("Pick 7 days or 30 days to clean up old history")
                return@launch
            }
            _isBusy.value = true
            try {
                repository.pruneOldSyncedData(currentUserId, days).fold(
                    onSuccess = { count ->
                        preferences.setLastCleanupAtMillis(System.currentTimeMillis())
                        postSnackbar(
                            if (count > 0) "Cleaned up $count old item${if (count == 1) "" else "s"}"
                            else "Nothing older than $days days to clean up"
                        )
                    },
                    onFailure = { err ->
                        postSnackbar(err.localizedMessage ?: "Couldn't clean up old history")
                    }
                )
            } finally {
                _isBusy.value = false
            }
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
                postSnackbar("Enter your passphrase before sending texts")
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
                sentAtMillis = System.currentTimeMillis(),
            )
            result.fold(
                onSuccess = { syncRes ->
                    onSent(syncRes.threadId)
                },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't queue text")
                }
            )
        }
    }

    fun importLocalSmsInboxNow(context: Context) {
        viewModelScope.launch {
            val key = derivedKey.value
            if (key == null || vaultStatus.value != VaultStatus.UNLOCKED) {
                postSnackbar("Enter your passphrase first")
                return@launch
            }
            _isBusy.value = true
            try {
                val snapshot = preferences.getSnapshot()
                val smsResult = withContext(Dispatchers.IO) {
                    DeviceTelemetryHelper.readRecentSmsInbox(context, limit = 25)
                }
                val entries = smsResult.getOrElse { err ->
                    postSnackbar(err.localizedMessage ?: "Allow SMS permission first")
                    return@launch
                }
                var imported = 0
                for (entry in entries) {
                    val msgId = BridgeLineRepository.buildSmsMessageId(
                        phoneNumber = entry.address,
                        direction = if (entry.incoming) MessageDirection.INCOMING_SMS else MessageDirection.OUTGOING_REPLY,
                        sentAtMillis = entry.dateMillis,
                        body = entry.body,
                    )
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
                            sentAtMillis = entry.dateMillis,
                            deterministicMessageId = msgId,
                        )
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
                            sentAtMillis = entry.dateMillis,
                            deterministicMessageId = msgId,
                        )
                    }
                    if (res.getOrNull()?.skipped == false) {
                        imported++
                    }
                }
                postSnackbar(
                    if (imported > 0) "Synced $imported new text${if (imported == 1) "" else "s"}"
                    else "Texts are already up to date"
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun markAllThreadsRead() {
        viewModelScope.launch {
            repository.markAllThreadsRead(currentUserId).fold(
                onSuccess = { count ->
                    if (count > 0) postSnackbar("Marked all chats as read")
                },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't mark chats as read")
                }
            )
        }
    }

    fun deleteThread(threadId: String) {
        viewModelScope.launch {
            if (_selectedThreadId.value == threadId) {
                _selectedThreadId.value = null
            }
            repository.deleteThread(currentUserId, threadId).fold(
                onSuccess = { postSnackbar("Chat deleted") },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't delete chat")
                }
            )
        }
    }

    // --- Notification History & Per-App Controls ---

    fun setAppAlertMode(packageName: String, appName: String, mode: AppAlertMode) {
        viewModelScope.launch {
            repository.setAppAlertMode(currentUserId, packageName, appName, mode).fold(
                onSuccess = {
                    AppRuleCache.put(currentUserId, packageName, mode)
                    val msg = when (mode) {
                        AppAlertMode.ON -> "$appName alerts turned on"
                        AppAlertMode.SILENT -> "$appName set to Silent (saved, no alert)"
                        AppAlertMode.OFF -> "$appName turned off"
                    }
                    postSnackbar(msg)
                },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't update app setting")
                }
            )
        }
    }

    fun markNotificationRead(notifId: String) {
        viewModelScope.launch {
            repository.markNotificationRead(currentUserId, notifId)
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            repository.markAllNotificationsRead(currentUserId).fold(
                onSuccess = { count ->
                    if (count > 0) postSnackbar("Marked all alerts as read")
                },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't mark alerts as read")
                }
            )
        }
    }

    fun requestDeleteNotificationWithUndo(notifId: String) {
        _pendingDeletedNotifIds.update { it + notifId }
        val handled = AtomicBoolean(false)
        postSnackbar(
            message = "Notification deleted",
            actionLabel = "Undo",
            onAction = {
                if (handled.compareAndSet(false, true)) {
                    _pendingDeletedNotifIds.update { it - notifId }
                }
            },
            onDismiss = {
                if (handled.compareAndSet(false, true)) {
                    viewModelScope.launch {
                        repository.deleteNotification(currentUserId, notifId).onFailure { err ->
                            if (_snackbarEvent.value == null) {
                                postSnackbar(err.localizedMessage ?: "Couldn't delete notification")
                            }
                        }
                        _pendingDeletedNotifIds.update { it - notifId }
                    }
                }
            },
        )
    }

    fun clearNotificationsForApp(packageName: String, appName: String) {
        viewModelScope.launch {
            repository.clearNotificationsForApp(currentUserId, packageName).fold(
                onSuccess = { postSnackbar("Cleared $appName history") },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't clear notifications")
                }
            )
        }
    }

    // --- Call History Sync ---

    fun importLocalCallLogsNow(context: Context) {
        viewModelScope.launch {
            val key = derivedKey.value
            if (key == null || vaultStatus.value != VaultStatus.UNLOCKED) {
                postSnackbar("Enter your passphrase first")
                return@launch
            }
            _isBusy.value = true
            try {
                val snapshot = preferences.getSnapshot()
                val callResult = withContext(Dispatchers.IO) {
                    DeviceTelemetryHelper.readRecentCallLogs(context, limit = 40)
                }
                val entries = callResult.getOrElse { err ->
                    postSnackbar(err.localizedMessage ?: "Allow Call History permission first")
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
                        postSnackbar(
                            if (count > 0) "Synced $count new call${if (count == 1) "" else "s"}"
                            else "Call history is already up to date"
                        )
                    },
                    onFailure = { err ->
                        postSnackbar(err.localizedMessage ?: "Couldn't sync call history")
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

    fun markAllCallLogsRead() {
        viewModelScope.launch {
            repository.markAllCallLogsRead(currentUserId).fold(
                onSuccess = { count ->
                    if (count > 0) postSnackbar("Marked missed calls as read")
                },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't mark calls as read")
                }
            )
        }
    }

    fun requestDeleteCallLogWithUndo(callId: String) {
        _pendingDeletedCallIds.update { it + callId }
        val handled = AtomicBoolean(false)
        postSnackbar(
            message = "Call removed",
            actionLabel = "Undo",
            onAction = {
                if (handled.compareAndSet(false, true)) {
                    _pendingDeletedCallIds.update { it - callId }
                }
            },
            onDismiss = {
                if (handled.compareAndSet(false, true)) {
                    viewModelScope.launch {
                        repository.deleteCallLog(currentUserId, callId).onFailure { err ->
                            if (_snackbarEvent.value == null) {
                                postSnackbar(err.localizedMessage ?: "Couldn't delete call")
                            }
                        }
                        _pendingDeletedCallIds.update { it - callId }
                    }
                }
            },
        )
    }

    fun clearAllCallLogs() {
        viewModelScope.launch {
            repository.clearCallLogs(currentUserId).fold(
                onSuccess = { postSnackbar("Cleared call history") },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't clear call history")
                }
            )
        }
    }

    // --- Remote Control Actions ---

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
                    postSnackbar("Sent '${commandType.label}' to paired phone")
                },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't send action")
                }
            )
        }
    }

    fun removeDevice(deviceId: String) {
        viewModelScope.launch {
            repository.removeDevice(currentUserId, deviceId).fold(
                onSuccess = { postSnackbar("Phone unlinked") },
                onFailure = { err ->
                    postSnackbar(err.localizedMessage ?: "Couldn't unlink phone")
                }
            )
        }
    }

    suspend fun prepareForSignOut(context: Context) {
        AppRuleCache.clear()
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
