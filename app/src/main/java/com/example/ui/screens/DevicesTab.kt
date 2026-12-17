package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.LocalDeviceSettings
import com.example.data.model.DeviceProfile
import com.example.data.model.RemoteCommand
import com.example.data.model.RemoteCommandStatus
import com.example.data.model.RemoteCommandType
import com.example.data.model.UiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.SyncModeBadge
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.BridgeMonoSmall

private const val ONLINE_THRESHOLD_MILLIS = 3 * 60_000L
private const val ASLEEP_HINT_THRESHOLD_MILLIS = 5 * 60_000L

@Composable
fun DevicesTab(
    devicesState: UiState<List<DeviceProfile>>,
    remoteCommandsState: UiState<List<RemoteCommand>>,
    localSettings: LocalDeviceSettings,
    onSendRemoteCommand: (targetDeviceId: String, commandType: RemoteCommandType) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var deviceToUnlink by remember { mutableStateOf<DeviceProfile?>(null) }

    val otherDevices = remember(devicesState, localSettings.deviceId) {
        (devicesState as? UiState.Success)?.data
            ?.filter { it.id != localSettings.deviceId }
            .orEmpty()
    }
    val recentCommands = (remoteCommandsState as? UiState.Success)?.data.orEmpty()

    val headerTitle = if (otherDevices.size == 1) otherDevices.first().name else "Paired Phones"
    val headerSubtitle = if (otherDevices.size == 1) {
        "Remote controls & status for ${otherDevices.first().name}"
    } else {
        "Check status and control your paired phones"
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = headerSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("open_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Settings",
                    )
                }
            }
        }

        when (devicesState) {
            is UiState.Loading -> {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
            is UiState.Error -> {
                item {
                    EmptyStatePanel(
                        icon = Icons.Filled.Devices,
                        title = "Couldn't load paired phones",
                        description = devicesState.message,
                    )
                }
            }
            is UiState.Success -> {
                if (otherDevices.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Filled.Devices,
                            title = stringResource(R.string.empty_devices_title),
                            description = stringResource(R.string.empty_devices_body),
                            actionLabel = "Open Settings",
                            onActionClick = onOpenSettings,
                            actionTestTag = "empty_devices_settings_button",
                        )
                    }
                } else {
                    items(otherDevices, key = { it.id }) { device ->
                        RemotePhoneControlCard(
                            device = device,
                            onSendCommand = { cmd -> onSendRemoteCommand(device.id, cmd) },
                            onRequestUnlink = { deviceToUnlink = device },
                        )
                    }
                }
            }
        }

        if (recentCommands.isNotEmpty() && otherDevices.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Recent Actions", style = MaterialTheme.typography.titleSmall)
                        recentCommands.take(5).forEach { cmd ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = cmd.parsedCommandType.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    val subtitle = cmd.resultMessage.ifBlank {
                                        "Sent ${formatRelativeTimestamp(cmd.createdAt)}"
                                    }
                                    Text(
                                        text = subtitle,
                                        style = BridgeMonoSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val (bg, fg) = when (cmd.parsedStatus) {
                                    RemoteCommandStatus.EXECUTED ->
                                        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                                    RemoteCommandStatus.FAILED ->
                                        MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                                    RemoteCommandStatus.PENDING ->
                                        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                                }
                                StatusPill(label = cmd.parsedStatus.label, containerColor = bg, contentColor = fg)
                            }
                        }
                    }
                }
            }
        }
    }

    deviceToUnlink?.let { target ->
        AlertDialog(
            onDismissRequest = { deviceToUnlink = null },
            title = { Text("Unlink ${target.name}?") },
            text = {
                Text("This removes ${target.name} from your paired phones list. You can pair it again anytime by opening Parallel on that phone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.id
                        deviceToUnlink = null
                        onRemoveDevice(id)
                    }
                ) {
                    Text("Unlink", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deviceToUnlink = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemotePhoneControlCard(
    device: DeviceProfile,
    onSendCommand: (RemoteCommandType) -> Unit,
    onRequestUnlink: () -> Unit,
) {
    val lastSeenMillis = device.lastSeenAt?.toDate()?.time ?: 0L
    val ageMillis = if (lastSeenMillis > 0L) (System.currentTimeMillis() - lastSeenMillis).coerceAtLeast(0L) else Long.MAX_VALUE
    val isOnline = device.liveSyncActive && ageMillis <= ONLINE_THRESHOLD_MILLIS
    val maybeAsleep = !isOnline && ageMillis >= ASLEEP_HINT_THRESHOLD_MILLIS

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("paired_device_card_${device.id}"),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(
                            if (isOnline) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhoneAndroid,
                        contentDescription = null,
                        tint = if (isOnline) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (isOnline) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        StatusPill(
                            label = if (isOnline) "Online" else "Last seen ${formatRelativeTimestamp(device.lastSeenAt)}",
                            containerColor = if (isOnline) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = if (isOnline) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (device.platformModel.isNotBlank() && device.platformModel != device.name) {
                        Text(
                            text = device.platformModel,
                            style = BridgeMonoSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                IconButton(
                    onClick = onRequestUnlink,
                    modifier = Modifier.testTag("unlink_device_${device.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Unlink ${device.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (maybeAsleep && device.parsedSyncMode.canActAsBridge) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "${device.name} may be sleeping. Allow \"Stay awake in background\" in Settings on ${device.name} for faster replies.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SyncModeBadge(syncMode = device.parsedSyncMode)
                if (device.batteryPercent >= 0L) {
                    StatusInfoPill(
                        icon = if (device.charging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
                        text = "${device.batteryPercent}%${if (device.charging) " ⚡" else ""}",
                    )
                }
                if (device.networkType.isNotBlank()) {
                    StatusInfoPill(
                        icon = Icons.Filled.Wifi,
                        text = device.networkType,
                    )
                }
                StatusInfoPill(
                    icon = Icons.Filled.VolumeUp,
                    text = device.parsedRingerMode.label,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Actions",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = { onSendCommand(RemoteCommandType.SYNC_SMS_INBOX) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("cmd_sync_sms_${device.id}"),
                ) {
                    Icon(Icons.Filled.Download, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pull Recent Texts")
                }
                FilledTonalButton(
                    onClick = { onSendCommand(RemoteCommandType.SYNC_CALL_LOG) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("cmd_sync_calls_${device.id}"),
                ) {
                    Icon(Icons.Filled.Call, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pull Call History")
                }
                FilledTonalButton(
                    onClick = { onSendCommand(RemoteCommandType.PING_RING) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("cmd_ring_${device.id}"),
                ) {
                    Icon(Icons.Filled.RingVolume, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ring Phone")
                }
                OutlinedButton(
                    onClick = { onSendCommand(RemoteCommandType.SET_RINGER_NORMAL) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Filled.VolumeUp, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sound")
                }
                OutlinedButton(
                    onClick = { onSendCommand(RemoteCommandType.SET_RINGER_VIBRATE) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Filled.Vibration, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Vibrate")
                }
                OutlinedButton(
                    onClick = { onSendCommand(RemoteCommandType.SET_RINGER_SILENT) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Filled.NotificationsOff, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Silent")
                }
                OutlinedButton(
                    onClick = { onSendCommand(RemoteCommandType.REFRESH_STATUS) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Refresh")
                }
            }
        }
    }
}

@Composable
private fun StatusInfoPill(
    icon: ImageVector,
    text: String,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(text = text, style = BridgeMonoSmall)
        }
    }
}
