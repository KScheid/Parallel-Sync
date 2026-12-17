package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import com.example.data.model.ThemeMode
import com.example.data.model.UiState
import com.example.sync.BridgeNotificationHelper
import com.example.sync.DeviceTelemetryHelper
import com.example.ui.VaultStatus
import com.example.ui.components.E2eeBadge
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.SyncModeBadge
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.BridgeMonoSmall

import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DevicesTab(
    devicesState: UiState<List<DeviceProfile>>,
    remoteCommandsState: UiState<List<RemoteCommand>>,
    localSettings: LocalDeviceSettings,
    vaultStatus: VaultStatus,
    isLiveSyncRunning: Boolean,
    userEmail: String?,
    onEditThisDevice: () -> Unit,
    onOpenPassphraseDialog: () -> Unit,
    onToggleLiveSync: (Boolean) -> Unit,
    onImportLocalSms: () -> Unit,
    onImportLocalCallLogs: () -> Unit,
    onSendRemoteCommand: (targetDeviceId: String, commandType: RemoteCommandType) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasNotifPerm by remember { mutableStateOf(BridgeNotificationHelper.canPostNotifications(context)) }
    var hasSmsPerms by remember {
        mutableStateOf(
            DeviceTelemetryHelper.hasSmsReceivePermission(context) &&
                DeviceTelemetryHelper.hasSmsReadPermission(context) &&
                DeviceTelemetryHelper.hasSmsSendPermission(context)
        )
    }
    var hasCallLogPerm by remember { mutableStateOf(DeviceTelemetryHelper.hasCallLogPermission(context)) }
    var hasListenerAccess by remember {
        mutableStateOf(DeviceTelemetryHelper.isNotificationListenerEnabled(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPerm = BridgeNotificationHelper.canPostNotifications(context)
                hasSmsPerms = DeviceTelemetryHelper.hasSmsReceivePermission(context) &&
                    DeviceTelemetryHelper.hasSmsReadPermission(context) &&
                    DeviceTelemetryHelper.hasSmsSendPermission(context)
                hasCallLogPerm = DeviceTelemetryHelper.hasCallLogPermission(context)
                hasListenerAccess = DeviceTelemetryHelper.isNotificationListenerEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasNotifPerm = granted && BridgeNotificationHelper.canPostNotifications(context)
            if (granted) {
                BridgeNotificationHelper.postTestNotification(context)
            }
        }
    )
    val smsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { grants ->
            hasSmsPerms = grants[Manifest.permission.RECEIVE_SMS] == true &&
                grants[Manifest.permission.READ_SMS] == true &&
                grants[Manifest.permission.SEND_SMS] == true
        }
    )
    val callLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasCallLogPerm = granted }
    )

    val recentCommands = (remoteCommandsState as? UiState.Success)?.data.orEmpty()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(
                    text = "Remote Control & Devices",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Control your paired phone remotely, monitor telemetry & manage AES-256 sync",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Paired Remote Phones Section (Primary Remote Control Surface)
        when (devicesState) {
            is UiState.Loading -> {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
            is UiState.Error -> {
                item {
                    EmptyStatePanel(
                        icon = Icons.Filled.Devices,
                        title = "Unable to load paired phones",
                        description = devicesState.message,
                    )
                }
            }
            is UiState.Success -> {
                val otherDevices = devicesState.data.filter { it.id != localSettings.deviceId }
                if (otherDevices.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text(
                                    text = stringResource(R.string.empty_devices_title),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.empty_devices_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(otherDevices, key = { it.id }) { device ->
                        RemotePhoneControlCard(
                            device = device,
                            onSendCommand = { cmd -> onSendRemoteCommand(device.id, cmd) },
                            onRemove = { onRemoveDevice(device.id) },
                        )
                    }
                }
            }
        }

        // Recent Remote Command Results
        if (recentCommands.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Recent Remote Actions", style = MaterialTheme.typography.titleSmall)
                        recentCommands.take(4).forEach { cmd ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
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

        // This Handset Control Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PhoneAndroid,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "THIS PHONE",
                                style = BridgeMonoSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = localSettings.deviceName,
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        IconButton(
                            onClick = onEditThisDevice,
                            modifier = Modifier.testTag("edit_this_device_button"),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit this phone settings")
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SyncModeBadge(syncMode = localSettings.syncMode)
                        E2eeBadge(unlocked = vaultStatus == VaultStatus.UNLOCKED)
                        StatusPill(
                            label = if (isLiveSyncRunning) "LIVE" else "PAUSED",
                            containerColor = if (isLiveSyncRunning) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = if (isLiveSyncRunning) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Background Live Sync Service", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Auto-sends queued SMS replies, mirrors notifications & listens for commands",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = isLiveSyncRunning,
                            onCheckedChange = onToggleLiveSync,
                            modifier = Modifier.testTag("live_sync_service_switch"),
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PermissionMiniChip(
                            label = "SMS Access",
                            granted = hasSmsPerms,
                            icon = Icons.Filled.Sms,
                            onClick = {
                                smsLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.RECEIVE_SMS,
                                        Manifest.permission.READ_SMS,
                                        Manifest.permission.SEND_SMS,
                                        Manifest.permission.READ_CONTACTS,
                                    )
                                )
                            },
                            modifier = Modifier.testTag("perm_sms_chip"),
                        )
                        PermissionMiniChip(
                            label = "Call Log",
                            granted = hasCallLogPerm,
                            icon = Icons.Filled.Call,
                            onClick = {
                                callLogLauncher.launch(Manifest.permission.READ_CALL_LOG)
                            },
                            modifier = Modifier.testTag("perm_call_log_chip"),
                        )
                        PermissionMiniChip(
                            label = "Notification Access",
                            granted = hasListenerAccess,
                            icon = Icons.Filled.NotificationsActive,
                            onClick = {
                                DeviceTelemetryHelper.openNotificationListenerSettings(context)
                            },
                            modifier = Modifier.testTag("perm_listener_chip"),
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            PermissionMiniChip(
                                label = "Push Alerts",
                                granted = hasNotifPerm,
                                icon = Icons.Filled.NotificationsActive,
                                onClick = {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                modifier = Modifier.testTag("perm_push_chip"),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = onOpenPassphraseDialog,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("change_passphrase_button"),
                        ) {
                            Icon(Icons.Filled.EnhancedEncryption, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("E2EE Key")
                        }
                        OutlinedButton(
                            onClick = {
                                val posted = BridgeNotificationHelper.postTestNotification(context)
                                if (!posted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("test_alert_button"),
                        ) {
                            Icon(Icons.Filled.NotificationsActive, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Test Alert")
                        }
                        if (localSettings.syncMode.canActAsBridge) {
                            Button(
                                onClick = onImportLocalSms,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("import_local_sms_button"),
                            ) {
                                Icon(Icons.Filled.Download, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sync SMS")
                            }
                            Button(
                                onClick = onImportLocalCallLogs,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("import_local_calls_button"),
                            ) {
                                Icon(Icons.Filled.Call, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sync Calls")
                            }
                        }
                    }
                }
            }
        }

        // Theme (System Dark Mode Default) & Account Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Dark Mode & Appearance", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "System mode automatically enables dark theme with Android's system setting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = localSettings.themeMode == mode,
                                onClick = { onThemeModeSelected(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = ThemeMode.entries.size,
                                ),
                                modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}"),
                            ) {
                                Text(mode.label)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Private Encrypted Cloud Sync", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = userEmail ?: "Signed in with Google",
                                style = BridgeMonoSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    OutlinedButton(
                        onClick = onSignOut,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sign_out_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.sign_out))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemotePhoneControlCard(
    device: DeviceProfile,
    onSendCommand: (RemoteCommandType) -> Unit,
    onRemove: () -> Unit,
) {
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
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhoneAndroid,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                    if (device.liveSyncActive) {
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
                    )
                    Text(
                        text = "${device.platformModel} • Seen ${formatRelativeTimestamp(device.lastSeenAt)}",
                        style = BridgeMonoSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag("unlink_device_${device.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Unlink paired phone",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Live Telemetry Strip
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SyncModeBadge(syncMode = device.parsedSyncMode)
                if (device.batteryPercent >= 0L) {
                    TelemetryPill(
                        icon = if (device.charging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
                        text = "${device.batteryPercent}%${if (device.charging) " ⚡" else ""}",
                    )
                }
                if (device.networkType.isNotBlank()) {
                    TelemetryPill(
                        icon = Icons.Filled.Wifi,
                        text = device.networkType,
                    )
                }
                TelemetryPill(
                    icon = Icons.Filled.VolumeUp,
                    text = device.parsedRingerMode.label,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Remote Controls",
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
                    Text("Pull SMS Inbox")
                }
                FilledTonalButton(
                    onClick = { onSendCommand(RemoteCommandType.SYNC_CALL_LOG) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("cmd_sync_calls_${device.id}"),
                ) {
                    Icon(Icons.Filled.Call, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Call Log")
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
private fun TelemetryPill(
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

@Composable
private fun PermissionMiniChip(
    label: String,
    granted: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (granted) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
        },
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Icon(
                imageVector = if (granted) Icons.Filled.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (granted) "$label ✓" else label,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
