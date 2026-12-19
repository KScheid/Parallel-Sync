package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class SyncMode(val title: String, val shortLabel: String, val description: String) {
    SEND_ONLY(
        title = "Send from this phone",
        shortLabel = "Send Only",
        description = "Shares texts, calls, and notifications from this phone's SIM."
    ),
    RECEIVE_ONLY(
        title = "Receive on this phone",
        shortLabel = "Receive Only",
        description = "Reads texts, calls, and notifications from your other phone."
    ),
    TWO_WAY(
        title = "Two-Way Sync",
        shortLabel = "Two-Way",
        description = "Both phones share texts, calls, and notifications with each other."
    );

    val canActAsBridge: Boolean
        get() = this == SEND_ONLY || this == TWO_WAY

    val canReceiveSyncedData: Boolean
        get() = this == RECEIVE_ONLY || this == TWO_WAY

    companion object {
        fun fromRaw(raw: String?): SyncMode =
            entries.firstOrNull { it.name == raw } ?: TWO_WAY
    }
}

enum class MessageDirection {
    INCOMING_SMS,
    OUTGOING_REPLY;

    companion object {
        fun fromRaw(raw: String?): MessageDirection =
            entries.firstOrNull { it.name == raw } ?: INCOMING_SMS
    }
}

enum class DispatchStatus(val label: String) {
    SYNCED("Synced"),
    PENDING_DISPATCH("Sending via SIM..."),
    DISPATCHED("Sent"),
    FAILED("Send Failed");

    companion object {
        fun fromRaw(raw: String?): DispatchStatus =
            entries.firstOrNull { it.name == raw } ?: SYNCED
    }
}

enum class RingerModeState(val label: String) {
    NORMAL("Normal"),
    VIBRATE("Vibrate"),
    SILENT("Silent"),
    UNKNOWN("Unknown");

    companion object {
        fun fromRaw(raw: String?): RingerModeState =
            entries.firstOrNull { it.name == raw } ?: UNKNOWN
    }
}

enum class RemoteCommandType(val label: String, val description: String) {
    SYNC_SMS_INBOX("Pull Recent Texts", "Sync recent texts from the other phone"),
    SYNC_CALL_LOG("Pull Call History", "Sync recent incoming, outgoing, and missed calls"),
    PING_RING("Ring Phone", "Play a chime on the other phone to help find it"),
    SET_RINGER_NORMAL("Sound", "Switch the other phone's ringer to Sound"),
    SET_RINGER_VIBRATE("Vibrate", "Switch the other phone's ringer to Vibrate"),
    SET_RINGER_SILENT("Silent", "Mute the other phone's ringer"),
    REFRESH_STATUS("Refresh Status", "Update battery, network, and ringer status now");

    companion object {
        fun fromRaw(raw: String?): RemoteCommandType =
            entries.firstOrNull { it.name == raw } ?: REFRESH_STATUS
    }
}

enum class AppAlertMode(val label: String, val description: String) {
    ON("On", "Save history & alert"),
    SILENT("Silent", "Save history, no alert"),
    OFF("Off", "Don't sync this app");

    companion object {
        fun fromRaw(raw: String?, fallbackSyncEnabled: Boolean = true): AppAlertMode =
            entries.firstOrNull { it.name == raw }
                ?: if (fallbackSyncEnabled) ON else OFF
    }
}

enum class CallDirectionType(val label: String) {
    INCOMING("Incoming"),
    OUTGOING("Outgoing"),
    MISSED("Missed"),
    REJECTED("Declined"),
    BLOCKED("Blocked"),
    VOICEMAIL("Voicemail");

    companion object {
        fun fromRaw(raw: String?): CallDirectionType =
            entries.firstOrNull { it.name == raw } ?: INCOMING
    }
}

enum class RemoteCommandStatus(val label: String) {
    PENDING("Queued"),
    EXECUTED("Done"),
    FAILED("Failed");

    companion object {
        fun fromRaw(raw: String?): RemoteCommandStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromRaw(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

@Keep
@IgnoreExtraProperties
data class VaultConfig(
    @DocumentId val id: String = "",
    val keyCheckCiphertext: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class DeviceProfile(
    @DocumentId val id: String = "",
    val name: String = "",
    val syncMode: String = SyncMode.TWO_WAY.name,
    val alertsEnabled: Boolean = true,
    val smsSyncEnabled: Boolean = true,
    val notifSyncEnabled: Boolean = true,
    val callLogSyncEnabled: Boolean = true,
    val liveSyncActive: Boolean = false,
    val platformModel: String = "",
    val batteryPercent: Long = -1L,
    val charging: Boolean = false,
    val ringerMode: String = RingerModeState.UNKNOWN.name,
    val networkType: String = "",
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedSyncMode: SyncMode
        get() = SyncMode.fromRaw(syncMode)

    val parsedRingerMode: RingerModeState
        get() = RingerModeState.fromRaw(ringerMode)
}

@Keep
@IgnoreExtraProperties
data class MessageThread(
    @DocumentId val id: String = "",
    val phoneNumber: String = "",
    val encryptedContactName: String = "",
    val encryptedLastPreview: String = "",
    val lastMessageDirection: String = MessageDirection.INCOMING_SMS.name,
    val lastSenderDeviceId: String = "",
    val lastSenderDeviceName: String = "",
    val unreadCount: Long = 0L,
    val pendingReplyCount: Long = 0L,
    val lastMessageAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedLastDirection: MessageDirection
        get() = MessageDirection.fromRaw(lastMessageDirection)

    val effectiveLastMessageAtMillis: Long
        get() = if (lastMessageAtMillis > 0L) lastMessageAtMillis
        else (updatedAt ?: createdAt)?.toDate()?.time ?: 0L
}

@Keep
@IgnoreExtraProperties
data class SyncedMessage(
    @DocumentId val id: String = "",
    val encryptedBody: String = "",
    val direction: String = MessageDirection.INCOMING_SMS.name,
    val sourceDeviceId: String = "",
    val sourceDeviceName: String = "",
    val targetDeviceId: String = "",
    val dispatchStatus: String = DispatchStatus.SYNCED.name,
    val statusNote: String = "",
    val sentAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedDirection: MessageDirection
        get() = MessageDirection.fromRaw(direction)

    val parsedDispatchStatus: DispatchStatus
        get() = DispatchStatus.fromRaw(dispatchStatus)

    val effectiveSentAtMillis: Long
        get() = if (sentAtMillis > 0L) sentAtMillis
        else createdAt?.toDate()?.time ?: 0L
}

@Keep
@IgnoreExtraProperties
data class SyncedNotification(
    @DocumentId val id: String = "",
    val packageName: String = "",
    val appName: String = "",
    val encryptedTitle: String = "",
    val encryptedBody: String = "",
    val sourceDeviceId: String = "",
    val sourceDeviceName: String = "",
    val read: Boolean = false,
    val postedAtMillis: Long = 0L,
    @ServerTimestamp val postedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val effectivePostedAtMillis: Long
        get() = if (postedAtMillis > 0L) postedAtMillis
        else postedAt?.toDate()?.time ?: 0L
}

@Keep
@IgnoreExtraProperties
data class AppSyncRule(
    @DocumentId val id: String = "",
    val packageName: String = "",
    val appName: String = "",
    val syncEnabled: Boolean = true,
    val alertMode: String = "",
    val notificationCount: Long = 0L,
    @ServerTimestamp val lastNotifiedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedAlertMode: AppAlertMode
        get() = AppAlertMode.fromRaw(alertMode, fallbackSyncEnabled = syncEnabled)
}

@Keep
@IgnoreExtraProperties
data class RemoteCommand(
    @DocumentId val id: String = "",
    val targetDeviceId: String = "",
    val sourceDeviceId: String = "",
    val sourceDeviceName: String = "",
    val commandType: String = RemoteCommandType.REFRESH_STATUS.name,
    val status: String = RemoteCommandStatus.PENDING.name,
    val resultMessage: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedCommandType: RemoteCommandType
        get() = RemoteCommandType.fromRaw(commandType)

    val parsedStatus: RemoteCommandStatus
        get() = RemoteCommandStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class SyncedCallLog(
    @DocumentId val id: String = "",
    val encryptedPhoneNumber: String = "",
    val encryptedContactName: String = "",
    val callType: String = CallDirectionType.INCOMING.name,
    val durationSeconds: Long = 0L,
    val callTimestampMillis: Long = 0L,
    val sourceDeviceId: String = "",
    val sourceDeviceName: String = "",
    val read: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedCallType: CallDirectionType
        get() = CallDirectionType.fromRaw(callType)
}
