package com.example.data

import android.content.Context
import com.example.R
import com.example.data.model.AppAlertMode
import com.example.data.model.AppSyncRule
import com.example.data.model.CallDirectionType
import com.example.data.model.DeviceProfile
import com.example.data.model.DispatchStatus
import com.example.data.model.MessageDirection
import com.example.data.model.MessageThread
import com.example.data.model.RemoteCommand
import com.example.data.model.RemoteCommandStatus
import com.example.data.model.RemoteCommandType
import com.example.data.model.RingerModeState
import com.example.data.model.SyncMode
import com.example.data.model.SyncedCallLog
import com.example.data.model.SyncedMessage
import com.example.data.model.SyncedNotification
import com.example.data.model.VaultConfig
import java.security.MessageDigest
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class BridgeLineRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Parallel.")
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user operation." }
        }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun logStreamErrorIfSignedIn(
        uid: String,
        error: Throwable,
        operationType: OperationType,
        path: String,
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }

    // --- E2EE Vault Key Check ---

    fun observeVaultConfig(userId: String): Flow<VaultConfig?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/vault/config"
        emitAll(
            userDoc(uid).collection("vault").document("config")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            VaultConfig::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    logStreamErrorIfSignedIn(uid, error, OperationType.GET, path)
                    throw error
                }
        )
    }

    suspend fun getVaultConfig(userId: String): Result<VaultConfig?> {
        val path = "users/$userId/vault/config"
        return try {
            val uid = requireUserId(userId)
            val snap = userDoc(uid).collection("vault").document("config").get().await()
            val config = if (snap.exists()) {
                snap.toObject(VaultConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun saveVaultConfig(userId: String, keyCheckCiphertext: String): Result<Unit> {
        val path = "users/$userId/vault/config"
        return try {
            val uid = requireUserId(userId)
            require(keyCheckCiphertext.length in 1..512) { "Invalid encryption verification token." }
            val docRef = userDoc(uid).collection("vault").document("config")
            if (docRef.get().await().exists()) {
                docRef.update(
                    mapOf(
                        "keyCheckCiphertext" to keyCheckCiphertext,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "keyCheckCiphertext" to keyCheckCiphertext,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- Real-Time Observations ---

    fun observeDevices(userId: String): Flow<List<DeviceProfile>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/devices"
        emitAll(
            userDoc(uid).collection("devices")
                .orderBy("lastSeenAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DeviceProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastSeenAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfSignedIn(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeThreads(userId: String): Flow<List<MessageThread>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/threads"
        emitAll(
            userDoc(uid).collection("threads")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        MessageThread::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.effectiveLastMessageAtMillis }
                }
                .catch { error ->
                    logStreamErrorIfSignedIn(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeMessages(userId: String, threadId: String): Flow<List<SyncedMessage>> = flow {
        val uid = requireUserId(userId)
        require(isValidFirestoreId(threadId)) { "Invalid thread ID." }
        val path = "users/$uid/threads/$threadId/messages"
        emitAll(
            userDoc(uid).collection("threads").document(threadId).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncedMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.effectiveSentAtMillis }
                }
                .catch { error ->
                    logStreamErrorIfSignedIn(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeNotifications(userId: String): Flow<List<SyncedNotification>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/notifications"
        emitAll(
            userDoc(uid).collection("notifications")
                .orderBy("postedAt", Query.Direction.DESCENDING)
                .limit(200)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncedNotification::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.effectivePostedAtMillis }
                }
                .catch { error ->
                    logStreamErrorIfSignedIn(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeAppSyncRules(userId: String): Flow<List<AppSyncRule>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/appSyncRules"
        emitAll(
            userDoc(uid).collection("appSyncRules")
                .orderBy("appName", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AppSyncRule::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.appName.lowercase() }
                }
                .catch { error ->
                    logStreamErrorIfSignedIn(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeRemoteCommands(userId: String): Flow<List<RemoteCommand>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/remoteCommands"
        emitAll(
            userDoc(uid).collection("remoteCommands")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(30)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        RemoteCommand::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfSignedIn(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeCallLogs(userId: String): Flow<List<SyncedCallLog>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/callLogs"
        emitAll(
            userDoc(uid).collection("callLogs")
                .orderBy("callTimestampMillis", Query.Direction.DESCENDING)
                .limit(200)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncedCallLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.callTimestampMillis }
                }
                .catch { error ->
                    logStreamErrorIfSignedIn(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    // --- Device & Telemetry Mutations ---

    suspend fun registerOrUpdateDevice(
        userId: String,
        deviceId: String,
        name: String,
        syncMode: SyncMode,
        alertsEnabled: Boolean,
        smsSyncEnabled: Boolean,
        notifSyncEnabled: Boolean,
        callLogSyncEnabled: Boolean,
        liveSyncActive: Boolean,
        platformModel: String,
        batteryPercent: Long,
        charging: Boolean,
        ringerMode: RingerModeState,
        networkType: String,
    ): Result<Unit> {
        val path = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(deviceId)) { "Invalid device ID." }
            val cleanName = name.trim().take(60).ifEmpty { "Android Phone" }
            val cleanModel = platformModel.trim().take(80).ifEmpty { "Android Device" }
            val cleanNet = networkType.trim().take(32)
            val clampedBattery = batteryPercent.coerceIn(-1L, 100L)

            val docRef = userDoc(uid).collection("devices").document(deviceId)
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "name" to cleanName,
                        "syncMode" to syncMode.name,
                        "alertsEnabled" to alertsEnabled,
                        "smsSyncEnabled" to smsSyncEnabled,
                        "notifSyncEnabled" to notifSyncEnabled,
                        "callLogSyncEnabled" to callLogSyncEnabled,
                        "liveSyncActive" to liveSyncActive,
                        "platformModel" to cleanModel,
                        "batteryPercent" to clampedBattery,
                        "charging" to charging,
                        "ringerMode" to ringerMode.name,
                        "networkType" to cleanNet,
                        "lastSeenAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "name" to cleanName,
                        "syncMode" to syncMode.name,
                        "alertsEnabled" to alertsEnabled,
                        "smsSyncEnabled" to smsSyncEnabled,
                        "notifSyncEnabled" to notifSyncEnabled,
                        "callLogSyncEnabled" to callLogSyncEnabled,
                        "liveSyncActive" to liveSyncActive,
                        "platformModel" to cleanModel,
                        "batteryPercent" to clampedBattery,
                        "charging" to charging,
                        "ringerMode" to ringerMode.name,
                        "networkType" to cleanNet,
                        "lastSeenAt" to FieldValue.serverTimestamp(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateTelemetryHeartbeat(
        userId: String,
        deviceId: String,
        liveSyncActive: Boolean,
        batteryPercent: Long,
        charging: Boolean,
        ringerMode: RingerModeState,
        networkType: String,
    ): Result<Unit> {
        val path = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(deviceId)) { "Invalid device ID." }
            val docRef = userDoc(uid).collection("devices").document(deviceId)
            if (docRef.get().await().exists()) {
                docRef.update(
                    mapOf(
                        "liveSyncActive" to liveSyncActive,
                        "batteryPercent" to batteryPercent.coerceIn(-1L, 100L),
                        "charging" to charging,
                        "ringerMode" to ringerMode.name,
                        "networkType" to networkType.trim().take(32),
                        "lastSeenAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeDevice(userId: String, deviceId: String): Result<Unit> {
        val path = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(deviceId)) { "Invalid device ID." }
            userDoc(uid).collection("devices").document(deviceId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Encrypted SMS Chat Mutations ---

    data class SmsSyncResult(
        val threadId: String,
        val messageId: String,
        val skipped: Boolean = false,
    )

    suspend fun syncIncomingSms(
        userId: String,
        phoneNumber: String,
        encryptedContactName: String,
        encryptedBody: String,
        encryptedPreview: String,
        sourceDeviceId: String,
        sourceDeviceName: String,
        incrementUnread: Boolean = true,
        sentAtMillis: Long = System.currentTimeMillis(),
        deterministicMessageId: String? = null,
    ): Result<SmsSyncResult> {
        val cleanPhone = phoneNumber.trim().take(32)
        val threadId = buildThreadId(cleanPhone)
        val path = "users/$userId/threads/$threadId"
        return try {
            val uid = requireUserId(userId)
            require(cleanPhone.isNotEmpty()) { "Phone number is required." }
            require(encryptedContactName.length in 1..512) { "Encrypted contact name out of bounds." }
            require(encryptedBody.length in 1..6000) { "Encrypted message body too large." }
            require(encryptedPreview.length in 1..2048) { "Encrypted preview too large." }
            require(isValidFirestoreId(sourceDeviceId)) { "Invalid source device ID." }
            require(isValidFirestoreId(threadId)) { "Invalid thread ID." }

            val cleanDeviceName = sourceDeviceName.trim().take(60).ifEmpty { "Linked Device" }
            val effectiveSentAt = if (sentAtMillis > 0L) sentAtMillis else System.currentTimeMillis()
            val threadRef = userDoc(uid).collection("threads").document(threadId)
            val messageRef = if (!deterministicMessageId.isNullOrBlank() && isValidFirestoreId(deterministicMessageId)) {
                threadRef.collection("messages").document(deterministicMessageId)
            } else {
                threadRef.collection("messages").document()
            }

            if (!deterministicMessageId.isNullOrBlank() && messageRef.get().await().exists()) {
                return Result.success(SmsSyncResult(threadId = threadId, messageId = messageRef.id, skipped = true))
            }

            val existingThread = threadRef.get().await()
            val batch = db.batch()
            if (existingThread.exists()) {
                val currentUnread = existingThread.getLong("unreadCount") ?: 0L
                val nextUnread = if (incrementUnread) (currentUnread + 1L).coerceAtMost(10000L) else currentUnread
                val currentPending = existingThread.getLong("pendingReplyCount") ?: 0L
                val existingLastAt = existingThread.getLong("lastMessageAtMillis")
                    ?: existingThread.getTimestamp("updatedAt")?.toDate()?.time
                    ?: 0L
                val isNewerOrSame = effectiveSentAt >= existingLastAt

                if (isNewerOrSame) {
                    batch.update(
                        threadRef,
                        mapOf(
                            "phoneNumber" to cleanPhone,
                            "encryptedContactName" to encryptedContactName,
                            "encryptedLastPreview" to encryptedPreview,
                            "lastMessageDirection" to MessageDirection.INCOMING_SMS.name,
                            "lastSenderDeviceId" to sourceDeviceId,
                            "lastSenderDeviceName" to cleanDeviceName,
                            "unreadCount" to nextUnread,
                            "pendingReplyCount" to currentPending,
                            "lastMessageAtMillis" to effectiveSentAt,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                } else if (incrementUnread) {
                    batch.update(
                        threadRef,
                        mapOf(
                            "unreadCount" to nextUnread,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                }
            } else {
                batch.set(
                    threadRef,
                    mapOf(
                        "phoneNumber" to cleanPhone,
                        "encryptedContactName" to encryptedContactName,
                        "encryptedLastPreview" to encryptedPreview,
                        "lastMessageDirection" to MessageDirection.INCOMING_SMS.name,
                        "lastSenderDeviceId" to sourceDeviceId,
                        "lastSenderDeviceName" to cleanDeviceName,
                        "unreadCount" to if (incrementUnread) 1L else 0L,
                        "pendingReplyCount" to 0L,
                        "lastMessageAtMillis" to effectiveSentAt,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
            }

            batch.set(
                messageRef,
                mapOf(
                    "encryptedBody" to encryptedBody,
                    "direction" to MessageDirection.INCOMING_SMS.name,
                    "sourceDeviceId" to sourceDeviceId,
                    "sourceDeviceName" to cleanDeviceName,
                    "targetDeviceId" to "",
                    "dispatchStatus" to DispatchStatus.SYNCED.name,
                    "statusNote" to "",
                    "sentAtMillis" to effectiveSentAt,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            )
            batch.commit().await()
            Result.success(SmsSyncResult(threadId = threadId, messageId = messageRef.id, skipped = false))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendEncryptedReply(
        userId: String,
        phoneNumber: String,
        encryptedContactName: String,
        encryptedBody: String,
        encryptedPreview: String,
        sourceDeviceId: String,
        sourceDeviceName: String,
        targetDeviceId: String = "",
        initialStatus: DispatchStatus = DispatchStatus.PENDING_DISPATCH,
        sentAtMillis: Long = System.currentTimeMillis(),
        deterministicMessageId: String? = null,
    ): Result<SmsSyncResult> {
        val cleanPhone = phoneNumber.trim().take(32)
        val threadId = buildThreadId(cleanPhone)
        val path = "users/$userId/threads/$threadId/messages"
        return try {
            val uid = requireUserId(userId)
            require(cleanPhone.isNotEmpty()) { "Phone number is required." }
            require(encryptedContactName.length in 1..512) { "Encrypted contact name out of bounds." }
            require(encryptedBody.length in 1..6000) { "Encrypted message body too large." }
            require(encryptedPreview.length in 1..2048) { "Encrypted preview too large." }
            require(isValidFirestoreId(sourceDeviceId)) { "Invalid source device ID." }
            require(isValidFirestoreId(threadId)) { "Invalid thread ID." }

            val cleanDeviceName = sourceDeviceName.trim().take(60).ifEmpty { "This Device" }
            val cleanTarget = targetDeviceId.trim().take(128)
            val effectiveSentAt = if (sentAtMillis > 0L) sentAtMillis else System.currentTimeMillis()
            val threadRef = userDoc(uid).collection("threads").document(threadId)
            val messageRef = if (!deterministicMessageId.isNullOrBlank() && isValidFirestoreId(deterministicMessageId)) {
                threadRef.collection("messages").document(deterministicMessageId)
            } else {
                threadRef.collection("messages").document()
            }

            if (!deterministicMessageId.isNullOrBlank() && messageRef.get().await().exists()) {
                return Result.success(SmsSyncResult(threadId = threadId, messageId = messageRef.id, skipped = true))
            }

            val existingThread = threadRef.get().await()
            val addPending = if (initialStatus == DispatchStatus.PENDING_DISPATCH) 1L else 0L
            val batch = db.batch()
            if (existingThread.exists()) {
                val currentPending = existingThread.getLong("pendingReplyCount") ?: 0L
                val nextPending = (currentPending + addPending).coerceAtMost(10000L)
                val existingLastAt = existingThread.getLong("lastMessageAtMillis")
                    ?: existingThread.getTimestamp("updatedAt")?.toDate()?.time
                    ?: 0L
                val isNewerOrSame = effectiveSentAt >= existingLastAt

                if (isNewerOrSame) {
                    batch.update(
                        threadRef,
                        mapOf(
                            "phoneNumber" to cleanPhone,
                            "encryptedContactName" to encryptedContactName,
                            "encryptedLastPreview" to encryptedPreview,
                            "lastMessageDirection" to MessageDirection.OUTGOING_REPLY.name,
                            "lastSenderDeviceId" to sourceDeviceId,
                            "lastSenderDeviceName" to cleanDeviceName,
                            "unreadCount" to 0L,
                            "pendingReplyCount" to nextPending,
                            "lastMessageAtMillis" to effectiveSentAt,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                } else if (addPending > 0L) {
                    batch.update(
                        threadRef,
                        mapOf(
                            "pendingReplyCount" to nextPending,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                }
            } else {
                batch.set(
                    threadRef,
                    mapOf(
                        "phoneNumber" to cleanPhone,
                        "encryptedContactName" to encryptedContactName,
                        "encryptedLastPreview" to encryptedPreview,
                        "lastMessageDirection" to MessageDirection.OUTGOING_REPLY.name,
                        "lastSenderDeviceId" to sourceDeviceId,
                        "lastSenderDeviceName" to cleanDeviceName,
                        "unreadCount" to 0L,
                        "pendingReplyCount" to addPending,
                        "lastMessageAtMillis" to effectiveSentAt,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
            }

            batch.set(
                messageRef,
                mapOf(
                    "encryptedBody" to encryptedBody,
                    "direction" to MessageDirection.OUTGOING_REPLY.name,
                    "sourceDeviceId" to sourceDeviceId,
                    "sourceDeviceName" to cleanDeviceName,
                    "targetDeviceId" to cleanTarget,
                    "dispatchStatus" to initialStatus.name,
                    "statusNote" to "",
                    "sentAtMillis" to effectiveSentAt,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            )
            batch.commit().await()
            Result.success(SmsSyncResult(threadId = threadId, messageId = messageRef.id, skipped = false))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun getPendingRepliesForThread(userId: String, threadId: String): Result<List<SyncedMessage>> {
        val path = "users/$userId/threads/$threadId/messages"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(threadId)) { "Invalid thread ID." }
            val snap = userDoc(uid).collection("threads").document(threadId).collection("messages")
                .whereEqualTo("dispatchStatus", DispatchStatus.PENDING_DISPATCH.name)
                .get()
                .await()
            val msgs = snap.toObjects(
                SyncedMessage::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
            Result.success(msgs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun updateMessageDispatchStatus(
        userId: String,
        threadId: String,
        messageId: String,
        status: DispatchStatus,
        statusNote: String = "",
    ): Result<Unit> {
        val path = "users/$userId/threads/$threadId/messages/$messageId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(threadId)) { "Invalid thread ID." }
            require(isValidFirestoreId(messageId)) { "Invalid message ID." }
            val cleanNote = statusNote.trim().take(240)
            val threadRef = userDoc(uid).collection("threads").document(threadId)
            val msgRef = threadRef.collection("messages").document(messageId)

            db.runTransaction { tx ->
                val msgSnap = tx.get(msgRef)
                val threadSnap = tx.get(threadRef)
                if (!msgSnap.exists()) return@runTransaction
                val current = msgSnap.getString("dispatchStatus")
                if (current == DispatchStatus.DISPATCHED.name) return@runTransaction

                tx.update(
                    msgRef,
                    mapOf(
                        "dispatchStatus" to status.name,
                        "statusNote" to cleanNote,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                if (threadSnap.exists() && current == DispatchStatus.PENDING_DISPATCH.name && status != DispatchStatus.PENDING_DISPATCH) {
                    val currentPending = threadSnap.getLong("pendingReplyCount") ?: 0L
                    tx.update(
                        threadRef,
                        mapOf(
                            "pendingReplyCount" to (currentPending - 1L).coerceAtLeast(0L),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markThreadRead(userId: String, threadId: String): Result<Unit> {
        val path = "users/$userId/threads/$threadId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(threadId)) { "Invalid thread ID." }
            userDoc(uid).collection("threads").document(threadId)
                .update(
                    mapOf(
                        "unreadCount" to 0L,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markAllThreadsRead(userId: String): Result<Int> {
        val path = "users/$userId/threads"
        return try {
            val uid = requireUserId(userId)
            val snap = userDoc(uid).collection("threads")
                .whereGreaterThan("unreadCount", 0L)
                .get()
                .await()
            if (snap.isEmpty) return Result.success(0)
            snap.documents.chunked(250).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { doc ->
                    batch.update(
                        doc.reference,
                        mapOf(
                            "unreadCount" to 0L,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(snap.size())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteThread(userId: String, threadId: String): Result<Unit> {
        val path = "users/$userId/threads/$threadId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(threadId)) { "Invalid thread ID." }
            val threadRef = userDoc(uid).collection("threads").document(threadId)
            val messages = threadRef.collection("messages").get().await()
            messages.documents.chunked(250).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            threadRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Encrypted Notification History & Per-App Sync Rules ---

    suspend fun isAppSyncEnabled(userId: String, packageName: String, appName: String): Boolean {
        val ruleId = buildAppRuleId(packageName)
        return try {
            val uid = requireUserId(userId)
            val ruleRef = userDoc(uid).collection("appSyncRules").document(ruleId)
            val snap = ruleRef.get().await()
            if (snap.exists()) {
                val mode = AppAlertMode.fromRaw(
                    raw = snap.getString("alertMode"),
                    fallbackSyncEnabled = snap.getBoolean("syncEnabled") ?: true,
                )
                mode != AppAlertMode.OFF
            } else {
                ruleRef.set(
                    mapOf(
                        "packageName" to packageName.trim().take(160),
                        "appName" to appName.trim().take(80).ifEmpty { packageName.take(80) },
                        "syncEnabled" to true,
                        "alertMode" to AppAlertMode.ON.name,
                        "notificationCount" to 0L,
                        "lastNotifiedAt" to FieldValue.serverTimestamp(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
                true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "users/$userId/appSyncRules/$ruleId")
            true
        }
    }

    suspend fun recordSyncedNotification(
        userId: String,
        packageName: String,
        appName: String,
        encryptedTitle: String,
        encryptedBody: String,
        sourceDeviceId: String,
        sourceDeviceName: String,
        postedAtMillis: Long = System.currentTimeMillis(),
        knownRuleExists: Boolean = false,
        knownRuleCount: Long? = null,
        knownRuleMode: AppAlertMode? = null,
    ): Result<String> {
        val path = "users/$userId/notifications"
        return try {
            val uid = requireUserId(userId)
            val cleanPkg = packageName.trim().take(160)
            val cleanApp = appName.trim().take(80).ifEmpty { cleanPkg.take(80) }
            val cleanDevice = sourceDeviceName.trim().take(60).ifEmpty { "Linked Device" }
            val effectivePostedAt = if (postedAtMillis > 0L) postedAtMillis else System.currentTimeMillis()
            require(cleanPkg.isNotEmpty()) { "Package name required." }
            require(encryptedTitle.length in 1..1024) { "Encrypted title out of bounds." }
            require(encryptedBody.length in 1..4096) { "Encrypted body out of bounds." }
            require(isValidFirestoreId(sourceDeviceId)) { "Invalid device ID." }

            if (knownRuleMode == AppAlertMode.OFF) {
                return Result.success("muted")
            }

            val ruleId = buildAppRuleId(cleanPkg)
            val ruleRef = userDoc(uid).collection("appSyncRules").document(ruleId)
            val notifRef = userDoc(uid).collection("notifications").document()
            val notifPayload = mapOf(
                "packageName" to cleanPkg,
                "appName" to cleanApp,
                "encryptedTitle" to encryptedTitle,
                "encryptedBody" to encryptedBody,
                "sourceDeviceId" to sourceDeviceId,
                "sourceDeviceName" to cleanDevice,
                "read" to false,
                "postedAtMillis" to effectivePostedAt,
                "postedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            // Fast path: rule already cached in memory, skip redundant ruleRef.get()
            if (knownRuleExists && knownRuleCount != null) {
                try {
                    val fastBatch = db.batch()
                    fastBatch.set(notifRef, notifPayload)
                    fastBatch.update(
                        ruleRef,
                        mapOf(
                            "appName" to cleanApp,
                            "notificationCount" to (knownRuleCount + 1L).coerceAtMost(1000000L),
                            "lastNotifiedAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                    fastBatch.commit().await()
                    return Result.success(notifRef.id)
                } catch (e: FirebaseFirestoreException) {
                    if (e.code != FirebaseFirestoreException.Code.NOT_FOUND) throw e
                    // Rule document was removed remotely; fall through to read-and-create path.
                }
            }

            val ruleSnap = ruleRef.get().await()
            if (ruleSnap.exists()) {
                val mode = AppAlertMode.fromRaw(
                    raw = ruleSnap.getString("alertMode"),
                    fallbackSyncEnabled = ruleSnap.getBoolean("syncEnabled") ?: true,
                )
                if (mode == AppAlertMode.OFF) {
                    return Result.success("muted")
                }
            }

            val batch = db.batch()
            batch.set(notifRef, notifPayload)
            if (ruleSnap.exists()) {
                val currentCount = ruleSnap.getLong("notificationCount") ?: 0L
                batch.update(
                    ruleRef,
                    mapOf(
                        "appName" to cleanApp,
                        "notificationCount" to (currentCount + 1L).coerceAtMost(1000000L),
                        "lastNotifiedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
            } else {
                batch.set(
                    ruleRef,
                    mapOf(
                        "packageName" to cleanPkg,
                        "appName" to cleanApp,
                        "syncEnabled" to true,
                        "alertMode" to AppAlertMode.ON.name,
                        "notificationCount" to 1L,
                        "lastNotifiedAt" to FieldValue.serverTimestamp(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
            }
            batch.commit().await()
            Result.success(notifRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun setAppAlertMode(
        userId: String,
        packageName: String,
        appName: String,
        mode: AppAlertMode,
    ): Result<Unit> {
        val ruleId = buildAppRuleId(packageName)
        val path = "users/$userId/appSyncRules/$ruleId"
        return try {
            val uid = requireUserId(userId)
            val cleanPkg = packageName.trim().take(160)
            val cleanApp = appName.trim().take(80).ifEmpty { cleanPkg.take(80) }
            val syncEnabled = mode != AppAlertMode.OFF
            val ruleRef = userDoc(uid).collection("appSyncRules").document(ruleId)
            if (ruleRef.get().await().exists()) {
                ruleRef.update(
                    mapOf(
                        "syncEnabled" to syncEnabled,
                        "alertMode" to mode.name,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                ruleRef.set(
                    mapOf(
                        "packageName" to cleanPkg,
                        "appName" to cleanApp,
                        "syncEnabled" to syncEnabled,
                        "alertMode" to mode.name,
                        "notificationCount" to 0L,
                        "lastNotifiedAt" to FieldValue.serverTimestamp(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markNotificationRead(userId: String, notifId: String): Result<Unit> {
        val path = "users/$userId/notifications/$notifId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(notifId)) { "Invalid notification ID." }
            userDoc(uid).collection("notifications").document(notifId)
                .update(
                    mapOf(
                        "read" to true,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markAllNotificationsRead(userId: String): Result<Int> {
        val path = "users/$userId/notifications"
        return try {
            val uid = requireUserId(userId)
            val snap = userDoc(uid).collection("notifications")
                .whereEqualTo("read", false)
                .get()
                .await()
            if (snap.isEmpty) return Result.success(0)
            snap.documents.chunked(250).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { doc ->
                    batch.update(
                        doc.reference,
                        mapOf(
                            "read" to true,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(snap.size())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteNotification(userId: String, notifId: String): Result<Unit> {
        val path = "users/$userId/notifications/$notifId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(notifId)) { "Invalid notification ID." }
            userDoc(uid).collection("notifications").document(notifId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun clearNotificationsForApp(userId: String, packageName: String): Result<Unit> {
        val path = "users/$userId/notifications"
        return try {
            val uid = requireUserId(userId)
            val snap = userDoc(uid).collection("notifications")
                .whereEqualTo("packageName", packageName)
                .get()
                .await()
            if (snap.isEmpty) return Result.success(Unit)
            snap.documents.chunked(250).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Retention Cleanup ---

    suspend fun pruneOldSyncedData(userId: String, retentionDays: Int): Result<Int> {
        if (retentionDays <= 0) return Result.success(0)
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val cutoffMillis = System.currentTimeMillis() - (retentionDays * 24L * 60L * 60L * 1000L)
            val cutoffTimestamp = Timestamp(java.util.Date(cutoffMillis))
            var removed = 0

            val oldNotifs = userDoc(uid).collection("notifications")
                .whereLessThan("postedAt", cutoffTimestamp)
                .get()
                .await()
            if (!oldNotifs.isEmpty) {
                oldNotifs.documents.chunked(250).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
                removed += oldNotifs.size()
            }

            val oldCommands = userDoc(uid).collection("remoteCommands")
                .whereLessThan("createdAt", cutoffTimestamp)
                .get()
                .await()
            val removableCommands = oldCommands.documents.filter { doc ->
                val status = doc.getString("status")
                status == RemoteCommandStatus.EXECUTED.name || status == RemoteCommandStatus.FAILED.name
            }
            if (removableCommands.isNotEmpty()) {
                removableCommands.chunked(250).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
                removed += removableCommands.size
            }

            Result.success(removed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Remote Control Commands ---

    suspend fun sendRemoteCommand(
        userId: String,
        targetDeviceId: String,
        sourceDeviceId: String,
        sourceDeviceName: String,
        commandType: RemoteCommandType,
    ): Result<String> {
        val path = "users/$userId/remoteCommands"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(targetDeviceId)) { "Invalid target device ID." }
            require(isValidFirestoreId(sourceDeviceId)) { "Invalid source device ID." }
            val cleanSource = sourceDeviceName.trim().take(60).ifEmpty { "This Device" }
            val docRef = userDoc(uid).collection("remoteCommands").document()
            docRef.set(
                mapOf(
                    "targetDeviceId" to targetDeviceId,
                    "sourceDeviceId" to sourceDeviceId,
                    "sourceDeviceName" to cleanSource,
                    "commandType" to commandType.name,
                    "status" to RemoteCommandStatus.PENDING.name,
                    "resultMessage" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun completeRemoteCommand(
        userId: String,
        commandId: String,
        status: RemoteCommandStatus,
        resultMessage: String,
    ): Result<Unit> {
        val path = "users/$userId/remoteCommands/$commandId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(commandId)) { "Invalid command ID." }
            require(status == RemoteCommandStatus.EXECUTED || status == RemoteCommandStatus.FAILED) {
                "Command completion status must be EXECUTED or FAILED."
            }
            userDoc(uid).collection("remoteCommands").document(commandId)
                .update(
                    mapOf(
                        "status" to status.name,
                        "resultMessage" to resultMessage.trim().take(240),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Encrypted Call Log Sync ---

    data class EncryptedCallLogPayload(
        val callId: String,
        val encryptedPhoneNumber: String,
        val encryptedContactName: String,
        val callType: CallDirectionType,
        val durationSeconds: Long,
        val callTimestampMillis: Long,
    )

    suspend fun syncCallLogEntries(
        userId: String,
        entries: List<EncryptedCallLogPayload>,
        sourceDeviceId: String,
        sourceDeviceName: String,
        markAsRead: Boolean = false,
    ): Result<Int> {
        val path = "users/$userId/callLogs"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(sourceDeviceId)) { "Invalid source device ID." }
            if (entries.isEmpty()) return Result.success(0)

            val cleanDevice = sourceDeviceName.trim().take(60).ifEmpty { "Linked Device" }
            val colRef = userDoc(uid).collection("callLogs")
            val candidateEntries = entries.filter { isValidFirestoreId(it.callId) }
            if (candidateEntries.isEmpty()) return Result.success(0)

            val existingIds = HashSet<String>()
            candidateEntries.map { it.callId }.distinct().chunked(30).forEach { idChunk ->
                val existingSnap = colRef
                    .whereIn(FieldPath.documentId(), idChunk)
                    .get()
                    .await()
                existingSnap.documents.forEach { existingIds.add(it.id) }
            }

            val newEntries = candidateEntries.filter { it.callId !in existingIds }
            if (newEntries.isEmpty()) return Result.success(0)

            var written = 0
            newEntries.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { entry ->
                    if (entry.encryptedPhoneNumber.length in 1..512 &&
                        entry.encryptedContactName.length in 1..512
                    ) {
                        val docRef = colRef.document(entry.callId)
                        batch.set(
                            docRef,
                            mapOf(
                                "encryptedPhoneNumber" to entry.encryptedPhoneNumber,
                                "encryptedContactName" to entry.encryptedContactName,
                                "callType" to entry.callType.name,
                                "durationSeconds" to entry.durationSeconds.coerceIn(0L, 864000L),
                                "callTimestampMillis" to entry.callTimestampMillis.coerceAtLeast(0L),
                                "sourceDeviceId" to sourceDeviceId,
                                "sourceDeviceName" to cleanDevice,
                                "read" to (markAsRead || entry.callType != CallDirectionType.MISSED),
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            )
                        )
                        written++
                    }
                }
                batch.commit().await()
            }
            Result.success(written)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markCallLogRead(userId: String, callId: String): Result<Unit> {
        val path = "users/$userId/callLogs/$callId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(callId)) { "Invalid call ID." }
            userDoc(uid).collection("callLogs").document(callId)
                .update(
                    mapOf(
                        "read" to true,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markAllCallLogsRead(userId: String): Result<Int> {
        val path = "users/$userId/callLogs"
        return try {
            val uid = requireUserId(userId)
            val snap = userDoc(uid).collection("callLogs")
                .whereEqualTo("read", false)
                .get()
                .await()
            if (snap.isEmpty) return Result.success(0)
            snap.documents.chunked(250).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { doc ->
                    batch.update(
                        doc.reference,
                        mapOf(
                            "read" to true,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(snap.size())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCallLog(userId: String, callId: String): Result<Unit> {
        val path = "users/$userId/callLogs/$callId"
        return try {
            val uid = requireUserId(userId)
            require(isValidFirestoreId(callId)) { "Invalid call ID." }
            userDoc(uid).collection("callLogs").document(callId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun clearCallLogs(userId: String): Result<Unit> {
        val path = "users/$userId/callLogs"
        return try {
            val uid = requireUserId(userId)
            val snap = userDoc(uid).collection("callLogs").get().await()
            if (snap.isEmpty) return Result.success(Unit)
            snap.documents.chunked(250).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    companion object {
        private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")

        fun isValidFirestoreId(id: String): Boolean =
            id.length in 1..128 && VALID_ID_REGEX.matches(id)

        fun buildThreadId(phoneNumber: String): String {
            val digitsOnly = phoneNumber.filter { it.isDigit() }
            if (digitsOnly.isNotEmpty()) {
                return "num_${digitsOnly.takeLast(15)}"
            }
            val safe = phoneNumber.lowercase()
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(40)
                .ifEmpty { "unknown" }
            return "num_$safe"
        }

        fun buildSmsMessageId(
            phoneNumber: String,
            direction: MessageDirection,
            sentAtMillis: Long,
            body: String,
        ): String {
            val normPhone = buildThreadId(phoneNumber)
            // 2-second bucket ensures SMS_RECEIVED timestamp & Telephony inbox date match
            val bucketSec = (sentAtMillis.coerceAtLeast(0L)) / 2000L
            val raw = "$normPhone|${direction.name}|$bucketSec|${body.trim()}"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            val hex = digest.joinToString("") { "%02x".format(it) }.take(24)
            return "sms_$hex"
        }

        fun buildAppRuleId(packageName: String): String {
            val safe = packageName.lowercase()
                .replace(Regex("[^a-z0-9_\\-]+"), "_")
                .trim('_')
                .take(110)
                .ifEmpty { "unknown_app" }
            return "app_$safe"
        }

        fun buildCallLogId(sourceDeviceId: String, callTimestampMillis: Long, phoneNumber: String): String {
            val raw = "$sourceDeviceId|$callTimestampMillis|${phoneNumber.trim()}"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            val hex = digest.joinToString("") { "%02x".format(it) }.take(24)
            return "call_$hex"
        }
    }
}
