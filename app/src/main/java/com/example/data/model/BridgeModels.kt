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
        title = "Bridge / Send Only (Phone B)",
        shortLabel = "Send Only",
        description = "Auto-forwards incoming SMS & app notifications encrypted to the cloud, sends remote SMS replies, and executes remote commands."
    ),
    RECEIVE_ONLY(
        title = "Controller / Receive Only (Phone A)",
        shortLabel = "Receive Only",
        description = "Reads encrypted SMS chats & app notifications from anywhere, sends replies through Phone B, and controls Phone B remotely."
    ),
    TWO_WAY(
        title = "Two-Way Sync",
        shortLabel = "Two-Way",
        description = "Both sends and receives encrypted SMS, notifications, replies, and remote controls symmetrically."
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
    PENDING_DISPATCH("Sending via Phone B..."),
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
    SYNC_SMS_INBOX("Import Recent SMS", "Pull recent texts from Phone B's SMS inbox"),
    PING_RING("Ring Phone B", "Play an audible chime on Phone B to locate it"),
    SET_RINGER_NORMAL("Ringer: Normal", "Switch Phone B ringer to Normal"),
    SET_RINGER_VIBRATE("Ringer: Vibrate", "Switch Phone B ringer to Vibrate"),
    SET_RINGER_SILENT("Ringer: Silent", "Mute Phone B ringer"),
    REFRESH_STATUS("Refresh Telemetry", "Update battery, network & ringer status now");

    companion object {
        fun fromRaw(raw: String?): RemoteCommandType =
            entries.firstOrNull { it.name == raw } ?: REFRESH_STATUS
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
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedLastDirection: MessageDirection
        get() = MessageDirection.fromRaw(lastMessageDirection)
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
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedDirection: MessageDirection
        get() = MessageDirection.fromRaw(direction)

    val parsedDispatchStatus: DispatchStatus
        get() = DispatchStatus.fromRaw(dispatchStatus)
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
    @ServerTimestamp val postedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AppSyncRule(
    @DocumentId val id: String = "",
    val packageName: String = "",
    val appName: String = "",
    val syncEnabled: Boolean = true,
    val notificationCount: Long = 0L,
    @ServerTimestamp val lastNotifiedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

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
