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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.LocalDeviceSettings
import com.example.data.model.DeviceProfile
import com.example.data.model.RemoteCommand
import com.example.data.model.RemoteCommandStatus
import com.example.data.model.RemoteCommandType
import com.example.data.model.RingerModeState
import com.example.data.model.UiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.GroupedSectionCard
import com.example.ui.components.ParallelTabTopBar
import com.example.ui.components.SectionLabel
import com.example.ui.components.SectionRowDivider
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
    isLiveSyncRunning: Boolean,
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

    Column(modifier = Modifier.fillMaxSize()) {
        ParallelTabTopBar(
            title = "Phones",
            actions = {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("open_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Settings",
                    )
                }
            },
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Subtle "This Phone" strip so it's immediately clear which phone is this phone vs paired phone(s)
            item(key = "this_phone_summary") {
                Surface(
                    onClick = onOpenSettings,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("this_phone_summary_card"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhoneAndroid,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "This phone: ${localSettings.deviceName}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${localSettings.syncMode.shortLabel} • ${if (isLiveSyncRunning) "Connected" else "Paused"}",
                                style = BridgeMonoSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Open settings for this phone",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "paired_section_label") {
                SectionLabel(
                    text = if (otherDevices.size <= 1) "Paired Phone" else "Paired Phones",
                )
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
                item(key = "recent_actions_section") {
                    Column {
                        SectionLabel("Recent Actions")
                        GroupedSectionCard {
                            val shown = recentCommands.take(4)
                            shown.forEachIndexed { idx, cmd ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 11.dp),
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
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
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
                                if (idx < shown.lastIndex) {
                                    SectionRowDivider()
                                }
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
                Text("This removes ${target.name} from your paired phones list. You can link it again anytime by opening Parallel on that phone.")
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun RemotePhoneControlCard(
    device: DeviceProfile,
    onSendCommand: (RemoteCommandType) -> Unit,
    onRequestUnlink: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    val lastSeenMillis = device.lastSeenAt?.toDate()?.time ?: 0L
    val ageMillis = if (lastSeenMillis > 0L) (System.currentTimeMillis() - lastSeenMillis).coerceAtLeast(0L) else Long.MAX_VALUE
    val isOnline = device.liveSyncActive && ageMillis <= ONLINE_THRESHOLD_MILLIS
    val maybeAsleep = !isOnline && ageMillis >= ASLEEP_HINT_THRESHOLD_MILLIS

    GroupedSectionCard(
        modifier = Modifier.testTag("paired_device_card_${device.id}"),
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
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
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
                        if (device.platformModel.isNotBlank() && device.platformModel != device.name) {
                            Text(
                                text = device.platformModel,
                                style = BridgeMonoSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { onSendCommand(RemoteCommandType.REFRESH_STATUS) },
                    modifier = Modifier.testTag("cmd_refresh_${device.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh status for ${device.name}",
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.testTag("device_menu_${device.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options for ${device.name}",
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Unlink ${device.name}", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                menuOpen = false
                                onRequestUnlink()
                            },
                        )
                    }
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
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Ringer & Find Phone",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))

            val ringerOptions = listOf(
                RingerModeState.NORMAL to Pair("Sound", RemoteCommandType.SET_RINGER_NORMAL),
                RingerModeState.VIBRATE to Pair("Vibrate", RemoteCommandType.SET_RINGER_VIBRATE),
                RingerModeState.SILENT to Pair("Silent", RemoteCommandType.SET_RINGER_SILENT),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ringerOptions.forEachIndexed { index, (state, pair) ->
                    val (label, cmd) = pair
                    SegmentedButton(
                        selected = device.parsedRingerMode == state,
                        onClick = { onSendCommand(cmd) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = ringerOptions.size,
                        ),
                        modifier = Modifier.testTag("cmd_ringer_${state.name.lowercase()}_${device.id}"),
                    ) {
                        Text(label)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FilledTonalButton(
                onClick = { onSendCommand(RemoteCommandType.PING_RING) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("cmd_ring_${device.id}"),
            ) {
                Icon(Icons.Filled.RingVolume, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Ring ${device.name}")
            }

            if (device.parsedSyncMode.canActAsBridge) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Sync from ${device.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilledTonalButton(
                        onClick = { onSendCommand(RemoteCommandType.SYNC_SMS_INBOX) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cmd_sync_sms_${device.id}"),
                    ) {
                        Icon(Icons.Filled.Download, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pull Texts", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = { onSendCommand(RemoteCommandType.SYNC_CALL_LOG) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cmd_sync_calls_${device.id}"),
                    ) {
                        Icon(Icons.Filled.Call, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pull Calls", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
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
