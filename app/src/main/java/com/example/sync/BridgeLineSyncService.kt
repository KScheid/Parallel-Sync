package com.example.sync

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.crypto.BridgeCrypto
import com.example.data.BridgeLineRepository
import com.example.data.LocalDevicePreferences
import com.example.data.LocalDeviceSettings
import com.example.data.model.DispatchStatus
import com.example.data.model.MessageDirection
import com.example.data.model.MessageThread
import com.example.data.model.RemoteCommand
import com.example.data.model.RemoteCommandStatus
import com.example.data.model.RemoteCommandType
import com.example.data.model.RingerModeState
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
import javax.crypto.SecretKey

class BridgeLineSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var preferences: LocalDevicePreferences
    private lateinit var repository: BridgeLineRepository

    private var syncJob: Job? = null
    private var heartbeatJob: Job? = null

    @Volatile
    private var activeUserId: String? = null
    @Volatile
    private var currentSettings: LocalDeviceSettings? = null

    private val processingReplyIds = Collections.synchronizedSet(HashSet<String>())
    private val processingCommandIds = Collections.synchronizedSet(HashSet<String>())
    private val seenNotificationIds = Collections.synchronizedSet(HashSet<String>())
    private val lastThreadTimestampById = HashMap<String, Long>()
    private var threadsHydrated = false
    private var notifsHydrated = false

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
        activeUserId = uid

        val initialNotification = BridgeNotificationHelper.buildForegroundNotification(
            context = this,
            deviceName = LocalDevicePreferences.defaultDeviceName(),
            syncModeLabel = "Live Sync",
            e2eeUnlocked = false,
        )
        startInForegroundCompat(initialNotification)
        _isRunning.value = true

        serviceScope.launch {
            val settings = preferences.getSnapshot()
            currentSettings = settings
            val telemetry = DeviceTelemetryHelper.collectTelemetry(this@BridgeLineSyncService)

            val updatedNotification = BridgeNotificationHelper.buildForegroundNotification(
                context = this@BridgeLineSyncService,
                deviceName = settings.deviceName,
                syncModeLabel = settings.syncMode.shortLabel,
                e2eeUnlocked = settings.e2eePassphrase.isNotBlank(),
            )
            startInForegroundCompat(updatedNotification)

            repository.registerOrUpdateDevice(
                userId = uid,
                deviceId = settings.deviceId,
                name = settings.deviceName,
                syncMode = settings.syncMode,
                alertsEnabled = settings.alertsEnabled,
                smsSyncEnabled = settings.smsSyncEnabled,
                notifSyncEnabled = settings.notifSyncEnabled,
                liveSyncActive = true,
                platformModel = LocalDevicePreferences.defaultDeviceName(),
                batteryPercent = telemetry.batteryPercent,
                charging = telemetry.charging,
                ringerMode = telemetry.ringerMode,
                networkType = telemetry.networkType,
            )

            val key = settings.e2eePassphrase.takeIf { it.isNotBlank() }
                ?.let { BridgeCrypto.deriveKey(it, uid) }

            startCloudListeners(uid, settings, key)
            startHeartbeatLoop(uid, settings.deviceId)
        }

        return START_STICKY
    }

    private fun startInForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                BridgeNotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(BridgeNotificationHelper.FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    private fun startCloudListeners(uid: String, settings: LocalDeviceSettings, key: SecretKey?) {
        syncJob?.cancel()
        threadsHydrated = false
        notifsHydrated = false
        seenNotificationIds.clear()
        lastThreadTimestampById.clear()

        syncJob = serviceScope.launch {
            // 1. Threads listener: alerts receiving devices on incoming SMS + auto-sends queued replies on relay hosts
            launch {
                repository.observeThreads(uid)
                    .catch { e ->
                        if (e is CancellationException) throw e
                        Log.w(TAG, "Threads listener error: ${e.message}")
                    }
                    .collect { threads ->
                        handleThreadsUpdate(uid, threads, settings, key)
                    }
            }

            // 2. Notifications listener: mirrors encrypted app notifications from paired devices
            if (settings.syncMode.canReceiveSyncedData) {
                launch {
                    repository.observeNotifications(uid)
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.w(TAG, "Notifications listener error: ${e.message}")
                        }
                        .collect { notifications ->
                            handleNotificationsUpdate(notifications, settings, key)
                        }
                }
            }

            // 3. Remote Commands listener: executes remote control actions sent from linked devices
            if (settings.syncMode.canActAsBridge) {
                launch {
                    repository.observeRemoteCommands(uid)
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.w(TAG, "Remote commands listener error: ${e.message}")
                        }
                        .collect { commands ->
                            handleRemoteCommands(uid, commands, settings, key)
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
        // On relay-capable devices (Send Only / Two-Way), immediately auto-dispatch any pending remote replies!
        if (settings.syncMode.canActAsBridge && settings.smsSyncEnabled) {
            threads.filter { it.pendingReplyCount > 0L }.forEach { thread ->
                dispatchPendingRepliesForThread(uid, thread, settings, key)
            }
        }

        if (!threadsHydrated) {
            threads.forEach { t ->
                lastThreadTimestampById[t.id] = t.updatedAt?.toDate()?.time ?: 0L
            }
            threadsHydrated = true
            return
        }

        if (!settings.alertsEnabled || !settings.syncMode.canReceiveSyncedData) return

        threads.forEach { thread ->
            val currentTs = thread.updatedAt?.toDate()?.time ?: 0L
            val prevTs = lastThreadTimestampById[thread.id]
            lastThreadTimestampById[thread.id] = currentTs
            val isFresh = prevTs == null || currentTs > prevTs
            if (!isFresh || thread.lastSenderDeviceId == settings.deviceId) return@forEach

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
            // If originated from this same device and not explicitly targeted to self, skip unless Two-Way self-send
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
                        statusNote = "Could not decrypt reply — check E2EE passphrase on ${settings.deviceName}",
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
                            statusNote = err.localizedMessage ?: "Carrier SMS send failed",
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
            notifications.forEach { seenNotificationIds.add(it.id) }
            notifsHydrated = true
            return
        }
        if (!settings.alertsEnabled) return

        notifications.forEach { notif ->
            if (notif.id.isNotBlank() &&
                seenNotificationIds.add(notif.id) &&
                notif.sourceDeviceId != settings.deviceId
            ) {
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
                    RemoteCommandType.PING_RING -> DeviceTelemetryHelper.playFindPhoneChime(this)
                    RemoteCommandType.SET_RINGER_NORMAL ->
                        DeviceTelemetryHelper.setRingerMode(this, RingerModeState.NORMAL)
                    RemoteCommandType.SET_RINGER_VIBRATE ->
                        DeviceTelemetryHelper.setRingerMode(this, RingerModeState.VIBRATE)
                    RemoteCommandType.SET_RINGER_SILENT ->
                        DeviceTelemetryHelper.setRingerMode(this, RingerModeState.SILENT)
                    RemoteCommandType.REFRESH_STATUS -> {
                        val t = DeviceTelemetryHelper.collectTelemetry(this)
                        repository.updateTelemetryHeartbeat(
                            userId = uid,
                            deviceId = settings.deviceId,
                            liveSyncActive = true,
                            batteryPercent = t.batteryPercent,
                            charging = t.charging,
                            ringerMode = t.ringerMode,
                            networkType = t.networkType,
                        )
                        Result.success("Battery ${t.batteryPercent}%, ${t.networkType}, ${t.ringerMode.label}")
                    }
                }

                // Refresh telemetry right after ringer or status actions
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
                            err.localizedMessage ?: "Command failed"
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
            return Result.failure(IllegalStateException("Set E2EE passphrase on ${settings.deviceName} first"))
        }
        val smsResult = DeviceTelemetryHelper.readRecentSmsInbox(this, limit = 25)
        val entries = smsResult.getOrElse { return Result.failure(it) }
        var imported = 0
        for (entry in entries) {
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
                ).map { Unit }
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
                ).map { Unit }
            }
            if (res.isSuccess) imported++
        }
        return Result.success("Imported $imported encrypted SMS messages")
    }

    private fun startHeartbeatLoop(uid: String, deviceId: String) {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (true) {
                delay(60_000L)
                if (Firebase.auth.currentUser?.uid == uid) {
                    val telemetry = DeviceTelemetryHelper.collectTelemetry(this@BridgeLineSyncService)
                    repository.updateTelemetryHeartbeat(
                        userId = uid,
                        deviceId = deviceId,
                        liveSyncActive = true,
                        batteryPercent = telemetry.batteryPercent,
                        charging = telemetry.charging,
                        ringerMode = telemetry.ringerMode,
                        networkType = telemetry.networkType,
                    )
                } else {
                    stopSelf()
                    break
                }
            }
        }
    }

    override fun onDestroy() {
        _isRunning.value = false
        syncJob?.cancel()
        heartbeatJob?.cancel()

        val uid = activeUserId
        val deviceId = currentSettings?.deviceId
        if (!uid.isNullOrBlank() && !deviceId.isNullOrBlank() && Firebase.auth.currentUser?.uid == uid) {
            val telemetry = DeviceTelemetryHelper.collectTelemetry(this)
            CoroutineScope(Dispatchers.IO).launch {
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

        private val _isRunning = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, BridgeLineSyncService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BridgeLineSyncService::class.java).apply {
                action = ACTION_STOP
            }
            context.stopService(intent)
        }
    }
}
