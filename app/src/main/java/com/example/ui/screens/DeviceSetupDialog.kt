package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.LocalDeviceSettings
import com.example.data.model.SyncMode
import com.example.sync.BridgeNotificationHelper
import com.example.sync.DeviceTelemetryHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceSetupDialog(
    initialSettings: LocalDeviceSettings,
    hasExistingCloudVault: Boolean,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        deviceName: String,
        syncMode: SyncMode,
        alertsEnabled: Boolean,
        smsSyncEnabled: Boolean,
        notifSyncEnabled: Boolean,
        e2eePassphrase: String,
        startLiveSync: Boolean,
    ) -> Unit,
) {
    val context = LocalContext.current
    var deviceName by remember(initialSettings) { mutableStateOf(initialSettings.deviceName) }
    var selectedMode by remember(initialSettings) { mutableStateOf(initialSettings.syncMode) }
    var alertsEnabled by remember(initialSettings) { mutableStateOf(initialSettings.alertsEnabled) }
    var smsSyncEnabled by remember(initialSettings) { mutableStateOf(initialSettings.smsSyncEnabled) }
    var notifSyncEnabled by remember(initialSettings) { mutableStateOf(initialSettings.notifSyncEnabled) }
    var passphrase by remember(initialSettings) { mutableStateOf(initialSettings.e2eePassphrase) }
    var showPassphrase by remember { mutableStateOf(false) }
    var startLiveSync by remember(initialSettings) { mutableStateOf(true) }

    var hasNotifPerm by remember { mutableStateOf(BridgeNotificationHelper.canPostNotifications(context)) }
    var hasSmsPerms by remember {
        mutableStateOf(
            DeviceTelemetryHelper.hasSmsReceivePermission(context) &&
                DeviceTelemetryHelper.hasSmsReadPermission(context) &&
                DeviceTelemetryHelper.hasSmsSendPermission(context)
        )
    }
    var hasListenerAccess by remember {
        mutableStateOf(DeviceTelemetryHelper.isNotificationListenerEnabled(context))
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasNotifPerm = granted }
    )
    val smsMultiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { grants ->
            hasSmsPerms = grants[Manifest.permission.RECEIVE_SMS] == true &&
                grants[Manifest.permission.READ_SMS] == true &&
                grants[Manifest.permission.SEND_SMS] == true
        }
    )

    Dialog(
        onDismissRequest = { if (canDismiss) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = canDismiss,
            dismissOnClickOutside = canDismiss,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
            ) {
                Text(
                    text = if (canDismiss) "Configure This Phone" else "Set Up BridgeLine",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Name this handset, choose its sync direction, and set the shared AES-256 encryption passphrase used on both phones.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { if (it.length <= 60) deviceName = it },
                    label = { Text("Device Label") },
                    placeholder = { Text("e.g., Phone A (Daily) or Phone B (Bridge)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("device_name_input"),
                )

                Spacer(modifier = Modifier.height(8.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf("Phone A (Controller)", "Phone B (Bridge)", "Work Phone").forEach { preset ->
                        FilterChip(
                            selected = deviceName == preset,
                            onClick = { deviceName = preset },
                            label = { Text(preset) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "End-to-End Encryption Passphrase",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (hasExistingCloudVault) {
                        "Enter the exact same passphrase you created on your other phone to decrypt texts and notifications."
                    } else {
                        "Create a passphrase (min 6 chars). It stays on-device and encrypts all synced texts & notifications over the network."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { if (it.length <= 128) passphrase = it },
                    label = { Text("Sync Passphrase") },
                    leadingIcon = { Icon(Icons.Filled.EnhancedEncryption, null) },
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                imageVector = if (showPassphrase) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = "Toggle passphrase visibility",
                            )
                        }
                    },
                    visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("e2ee_passphrase_input"),
                )

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "Sync Direction",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(modifier = Modifier.height(8.dp))

                SyncMode.entries.forEach { mode ->
                    val isSelected = selectedMode == mode
                    val icon = when (mode) {
                        SyncMode.SEND_ONLY -> Icons.AutoMirrored.Filled.CallMade
                        SyncMode.RECEIVE_ONLY -> Icons.AutoMirrored.Filled.CallReceived
                        SyncMode.TWO_WAY -> Icons.Filled.SyncAlt
                    }
                    Surface(
                        onClick = { selectedMode = mode },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .testTag("sync_mode_${mode.name.lowercase()}"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp),
                        ) {
                            RadioButton(selected = isSelected, onClick = { selectedMode = mode })
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mode.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Permissions & Background Sync",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (selectedMode.canReceiveSyncedData) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Instant Push Alerts", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Alert immediately on synced SMS & app notifications",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = alertsEnabled,
                                    onCheckedChange = { alertsEnabled = it },
                                    modifier = Modifier.testTag("toggle_alerts_enabled"),
                                )
                            }
                            if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                OutlinedButton(
                                    onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Filled.NotificationsActive, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Allow Notifications")
                                }
                            }
                        }

                        if (selectedMode.canActAsBridge) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Automatic SMS Sync & Remote Sending", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Relay incoming SMS & send replies from Phone A via carrier",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = smsSyncEnabled,
                                    onCheckedChange = { smsSyncEnabled = it },
                                    modifier = Modifier.testTag("toggle_sms_sync"),
                                )
                            }
                            if (!hasSmsPerms) {
                                OutlinedButton(
                                    onClick = {
                                        smsMultiLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.RECEIVE_SMS,
                                                Manifest.permission.READ_SMS,
                                                Manifest.permission.SEND_SMS,
                                                Manifest.permission.READ_CONTACTS,
                                            )
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("grant_sms_permissions_button"),
                                ) {
                                    Icon(Icons.Filled.Sms, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Grant SMS & Contacts Permissions")
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("SMS permissions granted", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("App Notification Mirroring", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Capture notifications from apps (filtered per app)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = notifSyncEnabled,
                                    onCheckedChange = { notifSyncEnabled = it },
                                    modifier = Modifier.testTag("toggle_notif_sync"),
                                )
                            }
                            if (!hasListenerAccess) {
                                OutlinedButton(
                                    onClick = {
                                        DeviceTelemetryHelper.openNotificationListenerSettings(context)
                                        hasListenerAccess = DeviceTelemetryHelper.isNotificationListenerEnabled(context)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("open_notif_listener_settings_button"),
                                ) {
                                    Icon(Icons.Filled.NotificationsActive, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Enable Notification Access")
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Notification Access enabled", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Start Live Sync Service", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Keeps encrypted SMS dispatch & remote control online",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = startLiveSync,
                                onCheckedChange = { startLiveSync = it },
                                modifier = Modifier.testTag("toggle_start_live_sync"),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (canDismiss) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("cancel_device_setup_button"),
                        ) {
                            Text("Cancel")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Button(
                        onClick = {
                            onSave(
                                deviceName.trim().ifEmpty { initialSettings.deviceName },
                                selectedMode,
                                alertsEnabled,
                                smsSyncEnabled,
                                notifSyncEnabled,
                                passphrase.trim(),
                                startLiveSync,
                            )
                        },
                        enabled = deviceName.isNotBlank() && passphrase.trim().length >= 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("save_device_setup_button"),
                    ) {
                        Text("Save & Encrypt")
                    }
                }
            }
        }
    }
}
