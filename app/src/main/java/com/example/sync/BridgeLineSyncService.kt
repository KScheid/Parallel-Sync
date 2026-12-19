package com.example.sync

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.CallLog
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.crypto.BridgeCrypto
import com.example.data.BridgeLineRepository
import com.example.data.LocalDevicePreferences
import com.example.data.LocalDeviceSettings
import com.example.data.model.AppAlertMode
import com.example.data.model.CallDirectionType
import com.example.data.model.DispatchStatus
import com.example.data.model.MessageDirection
import com.example.data.model.MessageThread
import com.example.data.model.RemoteCommand
import com.example.data.model.RemoteCommandStatus
import com.example.data.model.RemoteCommandType
import com.example.data.model.RingerModeState
import com.example.data.model.SyncedCallLog
import com.example.data.model.SyncedNotification
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey

class BridgeLineSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var preferences: LocalDevicePreferences
    private lateinit var repository: BridgeLineRepository

    private var settingsJob: Job? = null
    private var syncJob: Job? = null
    private var heartbeatJob: Job? = null
    private var callLogSyncDebounceJob: Job? = null
    private var callLogObserver: ContentObserver? = null

    @Volatile
    private var activeUserId: String? = null
    @Volatile
    private var currentSettings: LocalDeviceSettings? = null
    @Volatile
    private var currentKey: SecretKey? = null
    @Volatile
    private var lastListenerConfigSignature: String? = null

    private val processingReplyIds = Collections.synchronizedSet(HashSet<String>())
    private val processingCommandIds = Collections.synchronizedSet(HashSet<String>())
    private val seenNotificationIds = Collections.synchronizedSet(HashSet<String>())
    private val seenCallIds = Collections.synchronizedSet(HashSet<String>())
    private val lastThreadMessageMillisById = ConcurrentHashMap<String, Long>()
    private val appAlertModes = ConcurrentHashMap<String, AppAlertMode>()
    private var threadsHydrated = false
    private var notifsHydrated = false
    private var callsHydrated = false

    override fun onCreate() {
        super.onCreate()
        preferences = LocalDevicePreferences(applicationContext)
        repository = BridgeLineRepository(applicationContext)
        BridgeNotificationHelper.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val previousUid = activeUserId
        activeUserId = uid
        val userChanged = previousUid != null && previousUid != uid
        if (userChanged) {
            AppRuleCache.clear()
            lastListenerConfigSignature = null
            unregisterCallLogObserver()
            syncJob?.cancel()
            settingsJob?.cancel()
            heartbeatJob?.cancel()
        }

        val initialNotification = BridgeNotificationHelper.buildForegroundNotification(
            context = this,
            deviceName = currentSettings?.deviceName ?: LocalDevicePreferences.defaultDeviceName(),
            syncModeLabel = currentSettings?.syncMode?.shortLabel ?: "Live Sync",
            e2eeUnlocked = currentSettings?.e2eePassphrase?.isNotBlank() == true,
        )
        startInForegroundCompat(initialNotification)
        _isRunning.value = true

        if (userChanged || settingsJob == null || settingsJob?.isActive != true) {
            observeSettingsAndRunListeners(uid)
            startHeartbeatLoop(uid)
        } else if (intent?.action == ACTION_REFRESH_OBSERVERS) {
            currentSettings?.let { settings ->
                ensureCallLogObserver(uid, settings, currentKey, forceReattach = false)
            }
        }

        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached (fgsType=$fgsType); stopping gracefully")
        stopSelf()
    }

    private fun observeSettingsAndRunListeners(uid: String) {
        settingsJob?.cancel()
        settingsJob = serviceScope.launch {
            preferences.ensureDeviceId()
            preferences.settingsFlow
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Failed reading settings flow: ${e.message}")
                }
                .collect { settings ->
                    if (settings.deviceId.isBlank()) return@collect
                    currentSettings = settings
                    val key = settings.e2eePassphrase.takeIf { it.isNotBlank() }
                        ?.let { BridgeCrypto.deriveKey(it, uid) }
                    currentKey = key

                    val updatedNotification = BridgeNotificationHelper.buildForegroundNotification(
                        context = this@BridgeLineSyncService,
                        deviceName = settings.deviceName,
                        syncModeLabel = settings.syncMode.shortLabel,
                        e2eeUnlocked = key != null,
                    )
                    startInForegroundCompat(updatedNotification)

                    val telemetry = DeviceTelemetryHelper.collectTelemetry(this@BridgeLineSyncService)
                    repository.registerOrUpdateDevice(
                        userId = uid,
                        deviceId = settings.deviceId,
                        name = settings.deviceName,
                        syncMode = settings.syncMode,
                        alertsEnabled = settings.alertsEnabled,
                        smsSyncEnabled = settings.smsSyncEnabled,
                        notifSyncEnabled = settings.notifSyncEnabled,
                        callLogSyncEnabled = settings.callLogSyncEnabled,
                        liveSyncActive = true,
                        platformModel = LocalDevicePreferences.defaultDeviceName(),
                        batteryPercent = telemetry.batteryPercent,
                        charging = telemetry.charging,
                        ringerMode = telemetry.ringerMode,
                        networkType = telemetry.networkType,
                    )

                    val signature = "${settings.deviceId}|${settings.syncMode.name}|${settings.e2eePassphrase}|${settings.callLogSyncEnabled}"
                    if (signature != lastListenerConfigSignature) {
                        lastListenerConfigSignature = signature
                        startCloudListeners(uid, settings, key)
                        ensureCallLogObserver(uid, settings, key, forceReattach = true)
                    } else {
                        ensureCallLogObserver(uid, settings, key, forceReattach = false)
                    }

                    maybeRunRetentionCleanup(uid, settings)
                }
        }
    }

    private fun maybeRunRetentionCleanup(uid: String, settings: LocalDeviceSettings) {
        if (settings.retentionDays <= 0) return
        val now = System.currentTimeMillis()
        if (now - settings.lastCleanupAtMillis < CLEANUP_INTERVAL_MILLIS) return
        serviceScope.launch {
            preferences.setLastCleanupAtMillis(now)
            repository.pruneOldSyncedData(uid, settings.retentionDays).onSuccess { count ->
                if (count > 0) {
                    Log.i(TAG, "Retention cleanup removed $count expired item(s) older than ${settings.retentionDays}d")
                }
            }
        }
    }

    private fun startInForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                BridgeNotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING,
            )
        } else {
            startForeground(BridgeNotificationHelper.FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    private fun ensureCallLogObserver(
        uid: String,
        settings: LocalDeviceSettings,
        key: SecretKey?,
        forceReattach: Boolean,
    ) {
        val shouldObserve = settings.syncMode.canActAsBridge &&
            settings.callLogSyncEnabled &&
            key != null &&
            DeviceTelemetryHelper.hasCallLogPermission(this)

        if (!shouldObserve) {
            unregisterCallLogObserver()
            return
        }
        if (!forceReattach && callLogObserver != null) {
            return
        }

        unregisterCallLogObserver()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                callLogSyncDebounceJob?.cancel()
                callLogSyncDebounceJob = serviceScope.launch {
                    delay(1_500L)
                    val latestSettings = currentSettings ?: settings
                    val latestKey = currentKey ?: key
                    executeSyncCallLogs(uid, latestSettings, latestKey, limit = 15, markAsRead = false)
                }
            }
        }
        try {
            contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
            callLogObserver = observer
            serviceScope.launch {
                executeSyncCallLogs(uid, settings, key, limit = 30, markAsRead = true)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to observe call log: ${e.message}")
        }
    }

    private fun unregisterCallLogObserver() {
        callLogSyncDebounceJob?.cancel()
        callLogObserver?.let { obs ->
            try {
                contentResolver.unregisterContentObserver(obs)
            } catch (_: Exception) {
            }
        }
        callLogObserver = null
    }

    private fun startCloudListeners(uid: String, settings: LocalDeviceSettings, key: SecretKey?) {
        syncJob?.cancel()
        threadsHydrated = false
        notifsHydrated = false
        callsHydrated = false
        seenNotificationIds.clear()
        seenCallIds.clear()
        lastThreadMessageMillisById.clear()

        syncJob = serviceScope.launch {
            // 0. Per-app alert rules listener (On / Silent / Off)
            launch {
                repository.observeAppSyncRules(uid)
                    .catch { e ->
                        if (e is CancellationException) throw e
                        Log.w(TAG, "App rules listener error: ${e.message}")
                    }
                    .collect { rules ->
                        AppRuleCache.replaceAll(uid, rules)
                        appAlertModes.clear()
                        rules.forEach { rule ->
                            if (rule.packageName.isNotBlank()) {
                                appAlertModes[rule.packageName] = rule.parsedAlertMode
                            }
                        }
                    }
            }

            // 1. Threads listener: alerts receiving phones on new incoming SMS + dispatches queued replies on sending phones
            launch {
                repository.observeThreads(uid)
                    .catch { e ->
                        if (e is CancellationException) throw e
                        Log.w(TAG, "Threads listener error: ${e.message}")
                    }
                    .collect { threads ->
                        val activeSettings = currentSettings ?: settings
                        val activeKey = currentKey ?: key
                        handleThreadsUpdate(uid, threads, activeSettings, activeKey)
                    }
            }

            // 2. Notifications & Call log listeners for receiving phones
            if (settings.syncMode.canReceiveSyncedData) {
                launch {
                    repository.observeNotifications(uid)
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.w(TAG, "Notifications listener error: ${e.message}")
                        }
                        .collect { notifications ->
                            val activeSettings = currentSettings ?: settings
                            val activeKey = currentKey ?: key
                            handleNotificationsUpdate(notifications, activeSettings, activeKey)
                        }
                }

                launch {
                    repository.observeCallLogs(uid)
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.w(TAG, "Call logs listener error: ${e.message}")
                        }
                        .collect { calls ->
                            val activeSettings = currentSettings ?: settings
                            val activeKey = currentKey ?: key
                            handleCallLogsUpdate(calls, activeSettings, activeKey)
                        }
                }
            }

            // 3. Remote Commands listener for sending/two-way phones
            if (settings.syncMode.canActAsBridge) {
                launch {
                    repository.observeRemoteCommands(uid)
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.w(TAG, "Remote commands listener error: ${e.message}")
                        }
                        .collect { commands ->
                            val activeSettings = currentSettings ?: settings
                            val activeKey = currentKey ?: key
                            handleRemoteCommands(uid, commands, activeSettings, activeKey)
                        }
                }
            }
        }
    }

    private suspend fun handleThreadsUpdate(
        uid: String,
        threads: List<MessageThread>,
        settings: LocalDeviceSettings,
        key: SecretKey?,
    ) {
        if (settings.syncMode.canActAsBridge && settings.smsSyncEnabled) {
            threads.filter { it.pendingReplyCount > 0L }.forEach { thread ->
                dispatchPendingRepliesForThread(uid, thread, settings, key)
            }
        }

        if (!threadsHydrated) {
            threads.forEach { t ->
                lastThreadMessageMillisById[t.id] = t.effectiveLastMessageAtMillis
            }
            threadsHydrated = true
            return
        }

        if (!settings.alertsEnabled || !settings.smsAlertsEnabled || !settings.syncMode.canReceiveSyncedData) {
            // Still track latest timestamps so unpausing later doesn't replay old alerts
            threads.forEach { t ->
                val cur = t.effectiveLastMessageAtMillis
                val prev = lastThreadMessageMillisById[t.id] ?: 0L
                if (cur > prev) lastThreadMessageMillisById[t.id] = cur
            }
            return
        }

        val now = System.currentTimeMillis()
        threads.forEach { thread ->
            val currentMsgAt = thread.effectiveLastMessageAtMillis
            val prevMsgAt = lastThreadMessageMillisById[thread.id]
            lastThreadMessageMillisById[thread.id] = maxOf(prevMsgAt ?: 0L, currentMsgAt)

            // Only alert on genuinely new, recent, unread incoming texts from another phone
            val isNewMessage = prevMsgAt == null || currentMsgAt > prevMsgAt
            val isRecent = currentMsgAt <= 0L || (now - currentMsgAt) <= RECENT_ALERT_WINDOW_MILLIS
            if (!isNewMessage ||
                !isRecent ||
                thread.unreadCount <= 0L ||
                thread.lastSenderDeviceId == settings.deviceId
            ) {
                return@forEach
            }

            if (thread.parsedLastDirection == MessageDirection.INCOMING_SMS) {
                val contact = BridgeCrypto.decrypt(thread.encryptedContactName, key)
                    ?.ifBlank { thread.phoneNumber } ?: thread.phoneNumber
                val preview = BridgeCrypto.decryptOrPlaceholder(thread.encryptedLastPreview, key)
                BridgeNotificationHelper.postSmsNotification(
                    context = this,
                    threadId = thread.id,
                    title = "$contact • via ${thread.lastSenderDeviceName}",
                    preview = preview,
                )
            }
        }
    }

    private suspend fun dispatchPendingRepliesForThread(
        uid: String,
        thread: MessageThread,
        settings: LocalDeviceSettings,
        key: SecretKey?,
    ) {
        val pending = repository.getPendingRepliesForThread(uid, thread.id).getOrNull().orEmpty()
        for (msg in pending) {
            if (msg.id.isBlank()) continue
            val targetedElsewhere = msg.targetDeviceId.isNotBlank() && msg.targetDeviceId != settings.deviceId
            if (targetedElsewhere) continue
            if (msg.sourceDeviceId == settings.deviceId && msg.targetDeviceId.isBlank()) continue
            if (!processingReplyIds.add(msg.id)) continue

            try {
                val plaintext = BridgeCrypto.decrypt(msg.encryptedBody, key)
                if (plaintext.isNullOrBlank()) {
                    repository.updateMessageDispatchStatus(
                        userId = uid,
                        threadId = thread.id,
                        messageId = msg.id,
                        status = DispatchStatus.FAILED,
                        statusNote = "Couldn't read reply — check passphrase on ${settings.deviceName}",
                    )
                    continue
                }

                val sendResult = DeviceTelemetryHelper.sendCarrierSms(
                    context = this,
                    phoneNumber = thread.phoneNumber,
                    messageBody = plaintext,
                )
                sendResult.fold(
                    onSuccess = {
                        repository.updateMessageDispatchStatus(
                            userId = uid,
                            threadId = thread.id,
                            messageId = msg.id,
                            status = DispatchStatus.DISPATCHED,
                            statusNote = "Sent via ${settings.deviceName}",
                        )
                    },
                    onFailure = { err ->
                        repository.updateMessageDispatchStatus(
                            userId = uid,
                            threadId = thread.id,
                            messageId = msg.id,
                            status = DispatchStatus.FAILED,
                            statusNote = err.localizedMessage ?: "Couldn't send text",
                        )
                    }
                )
            } finally {
                processingReplyIds.remove(msg.id)
            }
        }
    }

    private fun handleNotificationsUpdate(
        notifications: List<SyncedNotification>,
        settings: LocalDeviceSettings,
        key: SecretKey?,
    ) {
        if (!notifsHydrated) {
            notifications.forEach { if (it.id.isNotBlank()) seenNotificationIds.add(it.id) }
            notifsHydrated = true
            return
        }

        notifications.forEach { notif ->
            if (notif.id.isBlank()) return@forEach
            val isNew = seenNotificationIds.add(notif.id)
            if (!isNew || notif.sourceDeviceId == settings.deviceId) return@forEach

            if (!settings.alertsEnabled || !settings.appNotifAlertsEnabled) return@forEach

            val appMode = appAlertModes[notif.packageName] ?: AppAlertMode.ON
            if (appMode != AppAlertMode.ON) return@forEach

            val title = BridgeCrypto.decryptOrPlaceholder(notif.encryptedTitle, key)
            val body = BridgeCrypto.decryptOrPlaceholder(notif.encryptedBody, key)
            BridgeNotificationHelper.postMirroredAppNotification(
                context = this,
                notifId = notif.id,
                appName = notif.appName,
                sourceDeviceName = notif.sourceDeviceName,
                title = title,
                body = body,
            )
        }
    }

    private fun handleCallLogsUpdate(
        calls: List<SyncedCallLog>,
        settings: LocalDeviceSettings,
        key: SecretKey?,
    ) {
        if (!callsHydrated) {
            calls.forEach { if (it.id.isNotBlank()) seenCallIds.add(it.id) }
            callsHydrated = true
            return
        }

        calls.forEach { call ->
            if (call.id.isBlank()) return@forEach
            val isNew = seenCallIds.add(call.id)
            if (!isNew || call.sourceDeviceId == settings.deviceId) return@forEach

            if (!settings.alertsEnabled || !settings.missedCallAlertsEnabled) return@forEach

            if (!call.read && call.parsedCallType == CallDirectionType.MISSED) {
                val contact = BridgeCrypto.decryptOrPlaceholder(call.encryptedContactName, key)
                val number = BridgeCrypto.decrypt(call.encryptedPhoneNumber, key).orEmpty()
                val display = if (contact != number && number.isNotBlank()) "$contact ($number)" else contact
                BridgeNotificationHelper.postCallLogNotification(
                    context = this,
                    callId = call.id,
                    title = "Missed call on ${call.sourceDeviceName}",
                    body = display,
                )
            }
        }
    }

    private suspend fun handleRemoteCommands(
        uid: String,
        commands: List<RemoteCommand>,
        settings: LocalDeviceSettings,
        key: SecretKey?,
    ) {
        for (cmd in commands) {
            if (cmd.parsedStatus != RemoteCommandStatus.PENDING) continue
            if (cmd.targetDeviceId != settings.deviceId) continue
            if (!processingCommandIds.add(cmd.id)) continue

            try {
                val execResult: Result<String> = when (cmd.parsedCommandType) {
                    RemoteCommandType.SYNC_SMS_INBOX -> executeSyncSmsInbox(uid, settings, key)
                    RemoteCommandType.SYNC_CALL_LOG -> executeSyncCallLogs(uid, settings, key, limit = 40, markAsRead = true)
                    RemoteCommandType.PING_RING -> DeviceTelemetryHelper.playFindPhoneChime(
                        context = this,
                        overrideSilent = settings.overrideSilentForFindPhone,
                    )
                    RemoteCommandType.SET_RINGER_NORMAL ->
                        DeviceTelemetryHelper.setRingerMode(this, RingerModeState.NORMAL)
                    RemoteCommandType.SET_RINGER_VIBRATE ->
                        DeviceTelemetryHelper.setRingerMode(this, RingerModeState.VIBRATE)
                    RemoteCommandType.SET_RINGER_SILENT ->
                        DeviceTelemetryHelper.setRingerMode(this, RingerModeState.SILENT)
                    RemoteCommandType.REFRESH_STATUS -> {
                        val t = DeviceTelemetryHelper.collectTelemetry(this)
                        Result.success("Battery ${t.batteryPercent}%, ${t.networkType}, ${t.ringerMode.label}")
                    }
                }

                val refreshed = DeviceTelemetryHelper.collectTelemetry(this)
                repository.updateTelemetryHeartbeat(
                    userId = uid,
                    deviceId = settings.deviceId,
                    liveSyncActive = true,
                    batteryPercent = refreshed.batteryPercent,
                    charging = refreshed.charging,
                    ringerMode = refreshed.ringerMode,
                    networkType = refreshed.networkType,
                )

                execResult.fold(
                    onSuccess = { msg ->
                        repository.completeRemoteCommand(uid, cmd.id, RemoteCommandStatus.EXECUTED, msg)
                    },
                    onFailure = { err ->
                        repository.completeRemoteCommand(
                            uid,
                            cmd.id,
                            RemoteCommandStatus.FAILED,
                            err.localizedMessage ?: "Action failed"
                        )
                    }
                )
            } finally {
                processingCommandIds.remove(cmd.id)
            }
        }
    }

    private suspend fun executeSyncSmsInbox(
        uid: String,
        settings: LocalDeviceSettings,
        key: SecretKey?,
    ): Result<String> {
        if (key == null) {
            return Result.failure(IllegalStateException("Enter your passphrase on ${settings.deviceName} first"))
        }
        val smsResult = DeviceTelemetryHelper.readRecentSmsInbox(this, limit = 25)
        val entries = smsResult.getOrElse { return Result.failure(it) }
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
                    userId = uid,
                    phoneNumber = entry.address,
                    encryptedContactName = encName,
                    encryptedBody = encBody,
                    encryptedPreview = encPreview,
                    sourceDeviceId = settings.deviceId,
                    sourceDeviceName = settings.deviceName,
                    incrementUnread = false,
                    sentAtMillis = entry.dateMillis,
                    deterministicMessageId = msgId,
                )
            } else {
                repository.sendEncryptedReply(
                    userId = uid,
                    phoneNumber = entry.address,
                    encryptedContactName = encName,
                    encryptedBody = encBody,
                    encryptedPreview = encPreview,
                    sourceDeviceId = settings.deviceId,
                    sourceDeviceName = settings.deviceName,
                    targetDeviceId = settings.deviceId,
                    initialStatus = DispatchStatus.DISPATCHED,
                    sentAtMillis = entry.dateMillis,
                    deterministicMessageId = msgId,
                )
            }
            if (res.getOrNull()?.skipped == false) {
                imported++
            }
        }
        val message = if (imported > 0) {
            "Synced $imported new text${if (imported == 1) "" else "s"}"
        } else {
            "Texts are already up to date"
        }
        return Result.success(message)
    }

    private suspend fun executeSyncCallLogs(
        uid: String,
        settings: LocalDeviceSettings,
        key: SecretKey?,
        limit: Int,
        markAsRead: Boolean,
    ): Result<String> {
        if (key == null) {
            return Result.failure(IllegalStateException("Enter your passphrase on ${settings.deviceName} first"))
        }
        val callResult = DeviceTelemetryHelper.readRecentCallLogs(this, limit = limit)
        val entries = callResult.getOrElse { return Result.failure(it) }
        val payloads = entries.map { entry ->
            val callId = BridgeLineRepository.buildCallLogId(
                sourceDeviceId = settings.deviceId,
                callTimestampMillis = entry.dateMillis,
                phoneNumber = entry.phoneNumber,
            )
            BridgeLineRepository.EncryptedCallLogPayload(
                callId = callId,
                encryptedPhoneNumber = BridgeCrypto.encrypt(entry.phoneNumber.take(80), key),
                encryptedContactName = BridgeCrypto.encrypt(entry.contactName.take(80), key),
                callType = entry.callType,
                durationSeconds = entry.durationSeconds,
                callTimestampMillis = entry.dateMillis,
            )
        }
        val syncedCount = repository.syncCallLogEntries(
            userId = uid,
            entries = payloads,
            sourceDeviceId = settings.deviceId,
            sourceDeviceName = settings.deviceName,
            markAsRead = markAsRead,
        ).getOrElse { return Result.failure(it) }
        val message = if (syncedCount > 0) {
            "Synced $syncedCount new call${if (syncedCount == 1) "" else "s"}"
        } else {
            "Call history is already up to date"
        }
        return Result.success(message)
    }

    private fun startHeartbeatLoop(uid: String) {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (true) {
                delay(60_000L)
                val settings = currentSettings
                val devId = settings?.deviceId.orEmpty()
                if (Firebase.auth.currentUser?.uid == uid) {
                    if (devId.isNotBlank()) {
                        val telemetry = DeviceTelemetryHelper.collectTelemetry(this@BridgeLineSyncService)
                        repository.updateTelemetryHeartbeat(
                            userId = uid,
                            deviceId = devId,
                            liveSyncActive = true,
                            batteryPercent = telemetry.batteryPercent,
                            charging = telemetry.charging,
                            ringerMode = telemetry.ringerMode,
                            networkType = telemetry.networkType,
                        )
                        if (settings != null) {
                            ensureCallLogObserver(uid, settings, currentKey, forceReattach = false)
                        }
                    }
                } else {
                    stopSelf()
                    break
                }
            }
        }
    }

    override fun onDestroy() {
        val generation = ++serviceGeneration
        _isRunning.value = false
        unregisterCallLogObserver()
        settingsJob?.cancel()
        syncJob?.cancel()
        heartbeatJob?.cancel()

        val uid = activeUserId
        val deviceId = currentSettings?.deviceId
        if (!uid.isNullOrBlank() && !deviceId.isNullOrBlank() && Firebase.auth.currentUser?.uid == uid) {
            val telemetry = DeviceTelemetryHelper.collectTelemetry(this)
            CoroutineScope(Dispatchers.IO).launch {
                // Skip marking offline if a newer service instance already started
                if (serviceGeneration != generation || _isRunning.value) return@launch
                repository.updateTelemetryHeartbeat(
                    userId = uid,
                    deviceId = deviceId,
                    liveSyncActive = false,
                    batteryPercent = telemetry.batteryPercent,
                    charging = telemetry.charging,
                    ringerMode = telemetry.ringerMode,
                    networkType = telemetry.networkType,
                )
            }
        }

        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "BridgeLineSyncSvc"
        private const val ACTION_START = "com.example.sync.ACTION_START"
        private const val ACTION_STOP = "com.example.sync.ACTION_STOP"
        private const val ACTION_REFRESH_OBSERVERS = "com.example.sync.ACTION_REFRESH_OBSERVERS"
        private const val RECENT_ALERT_WINDOW_MILLIS = 5 * 60_000L
        private const val CLEANUP_INTERVAL_MILLIS = 12 * 60 * 60_000L

        @Volatile
        private var serviceGeneration = 0L

        private val _isRunning = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            serviceGeneration++
            val intent = Intent(context, BridgeLineSyncService::class.java).apply {
                action = ACTION_START
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start foreground sync service: ${e.message}")
            }
        }

        fun refreshObservers(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, BridgeLineSyncService::class.java).apply {
                action = ACTION_REFRESH_OBSERVERS
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to refresh observers: ${e.message}")
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BridgeLineSyncService::class.java).apply {
                action = ACTION_STOP
            }
            context.stopService(intent)
        }
    }
}
