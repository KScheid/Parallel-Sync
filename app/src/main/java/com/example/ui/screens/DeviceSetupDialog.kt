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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.auth.EncryptionKeyInputSection
import com.example.data.LocalDeviceSettings
import com.example.data.model.SyncMode
import com.example.sync.BridgeNotificationHelper
import com.example.sync.DeviceTelemetryHelper
import com.example.ui.components.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceSetupDialog(
    initialSettings: LocalDeviceSettings,
    accountLabel: String,
    hasExistingCloudVault: Boolean,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        deviceName: String,
        syncMode: SyncMode,
        alertsEnabled: Boolean,
        smsSyncEnabled: Boolean,
        notifSyncEnabled: Boolean,
        callLogSyncEnabled: Boolean,
        e2eePassphrase: String,
        startLiveSync: Boolean,
        saveToPasswordManager: Boolean,
        onCompleted: (Boolean) -> Unit,
    ) -> Unit,
    onSyncRecentTexts: () -> Unit = {},
    onSyncRecentCalls: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var step by remember { mutableIntStateOf(0) } // 0: Name & Role, 1: Passphrase, 2: Permissions, 3: Test & Finish
    var deviceName by remember(initialSettings) { mutableStateOf(initialSettings.deviceName) }
    var selectedMode by remember(initialSettings) { mutableStateOf(initialSettings.syncMode) }
    var passphrase by remember(initialSettings) { mutableStateOf(initialSettings.e2eePassphrase) }
    var offerSaveToPasswordManager by remember(hasExistingCloudVault) { mutableStateOf(!hasExistingCloudVault) }

    var hasNotifPerm by remember { mutableStateOf(BridgeNotificationHelper.canPostNotifications(context)) }
    var hasBatteryUnrestricted by remember { mutableStateOf(DeviceTelemetryHelper.isIgnoringBatteryOptimizations(context)) }
    var hasSmsPerms by remember {
        mutableStateOf(
            DeviceTelemetryHelper.hasSmsReceivePermission(context) &&
                DeviceTelemetryHelper.hasSmsReadPermission(context) &&
                DeviceTelemetryHelper.hasSmsSendPermission(context)
        )
    }
    var hasCallLogPerm by remember { mutableStateOf(DeviceTelemetryHelper.hasCallLogPermission(context)) }
    var hasListenerAccess by remember { mutableStateOf(DeviceTelemetryHelper.isNotificationListenerEnabled(context)) }

    // Switches only start ON if Android has actually granted the corresponding permission
    var alertsEnabled by remember(initialSettings) {
        mutableStateOf(initialSettings.alertsEnabled && BridgeNotificationHelper.canPostNotifications(context))
    }
    var smsSyncEnabled by remember(initialSettings) {
        mutableStateOf(
            initialSettings.smsSyncEnabled &&
                DeviceTelemetryHelper.hasSmsReceivePermission(context) &&
                DeviceTelemetryHelper.hasSmsReadPermission(context) &&
                DeviceTelemetryHelper.hasSmsSendPermission(context)
        )
    }
    var notifSyncEnabled by remember(initialSettings) {
        mutableStateOf(
            initialSettings.notifSyncEnabled &&
                DeviceTelemetryHelper.isNotificationListenerEnabled(context)
        )
    }
    var callLogSyncEnabled by remember(initialSettings) {
        mutableStateOf(
            initialSettings.callLogSyncEnabled &&
                DeviceTelemetryHelper.hasCallLogPermission(context)
        )
    }

    var isSaving by remember { mutableStateOf(false) }
    var testAlertSent by remember { mutableStateOf(false) }
    var testSyncTriggered by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowNotif = BridgeNotificationHelper.canPostNotifications(context)
                val nowBattery = DeviceTelemetryHelper.isIgnoringBatteryOptimizations(context)
                val nowSms = DeviceTelemetryHelper.hasSmsReceivePermission(context) &&
                    DeviceTelemetryHelper.hasSmsReadPermission(context) &&
                    DeviceTelemetryHelper.hasSmsSendPermission(context)
                val nowCall = DeviceTelemetryHelper.hasCallLogPermission(context)
                val nowListener = DeviceTelemetryHelper.isNotificationListenerEnabled(context)

                if (!hasNotifPerm && nowNotif) alertsEnabled = true
                if (!hasSmsPerms && nowSms) smsSyncEnabled = true
                if (!hasCallLogPerm && nowCall) callLogSyncEnabled = true
                if (!hasListenerAccess && nowListener) notifSyncEnabled = true

                hasNotifPerm = nowNotif
                hasBatteryUnrestricted = nowBattery
                hasSmsPerms = nowSms
                hasCallLogPerm = nowCall
                hasListenerAccess = nowListener
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasNotifPerm = granted && BridgeNotificationHelper.canPostNotifications(context)
            if (hasNotifPerm) alertsEnabled = true
        }
    )
    val smsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { grants ->
            hasSmsPerms = grants[Manifest.permission.RECEIVE_SMS] == true &&
                grants[Manifest.permission.READ_SMS] == true &&
                grants[Manifest.permission.SEND_SMS] == true
            if (hasSmsPerms) smsSyncEnabled = true
        }
    )
    val callLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasCallLogPerm = granted
            if (granted) callLogSyncEnabled = true
        }
    )

    val hasAnyRelevantPermission = remember(
        selectedMode,
        hasNotifPerm,
        hasSmsPerms,
        hasCallLogPerm,
        hasListenerAccess,
    ) {
        when (selectedMode) {
            SyncMode.RECEIVE_ONLY -> hasNotifPerm
            SyncMode.SEND_ONLY -> hasSmsPerms || hasCallLogPerm || hasListenerAccess
            SyncMode.TWO_WAY -> hasNotifPerm || hasSmsPerms || hasCallLogPerm || hasListenerAccess
        }
    }

    Dialog(
        onDismissRequest = { if (canDismiss || step == 3) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = canDismiss || step == 3,
            dismissOnClickOutside = canDismiss && step != 3,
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Step ${step + 1} of 4",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (canDismiss && step < 3) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("cancel_device_setup_button"),
                        ) {
                            Text("Close")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (step + 1) / 4f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(16.dp))

                when (step) {
                    0 -> {
                        Text(
                            text = "Set Up This Phone",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Give this phone a clear name and pick what it should do.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        OutlinedTextField(
                            value = deviceName,
                            onValueChange = { if (it.length <= 60) deviceName = it },
                            label = { Text("Phone Name") },
                            placeholder = { Text("e.g., Pixel 5 or Galaxy S24+") },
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
                            listOf("Daily Carry", "Primary SIM", "Work Phone").forEach { preset ->
                                FilterChip(
                                    selected = deviceName == preset,
                                    onClick = { deviceName = preset },
                                    label = { Text(preset) },
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        Text("How should this phone work?", style = MaterialTheme.typography.titleSmall)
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
                                            text = mode.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        Text(
                            text = "Shared Passphrase",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (hasExistingCloudVault) {
                                "Use the exact same passphrase from your other phone to unlock your synced messages and alerts."
                            } else {
                                "Create a passphrase (at least 6 characters). Message text, notifications, and call details are encrypted with it. Chat phone numbers aren't."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        EncryptionKeyInputSection(
                            passphrase = passphrase,
                            onPassphraseChange = { passphrase = it },
                            accountLabel = accountLabel,
                            hasExistingCloudVault = hasExistingCloudVault,
                            offerSaveOnSubmit = offerSaveToPasswordManager,
                            onOfferSaveOnSubmitChange = { offerSaveToPasswordManager = it },
                            fieldTestTag = "e2ee_passphrase_input",
                        )
                    }

                    2 -> {
                        Text(
                            text = "Allow Permissions",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Only the permissions needed for ${selectedMode.title.lowercase()} are shown below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (selectedMode.canReceiveSyncedData) {
                                WizardPermissionCard(
                                    icon = Icons.Filled.NotificationsActive,
                                    title = "Show Alerts",
                                    subtitle = "Pop up alerts when texts, calls, or app notifications arrive",
                                    granted = hasNotifPerm,
                                    enabled = alertsEnabled && hasNotifPerm,
                                    onToggle = { enable ->
                                        if (enable && !hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            alertsEnabled = enable
                                        }
                                    },
                                    actionLabel = "Allow",
                                    onRequestPermission = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            hasNotifPerm = true
                                            alertsEnabled = true
                                        }
                                    },
                                    switchTag = "toggle_alerts_enabled",
                                )
                            }

                            if (selectedMode.canActAsBridge) {
                                WizardPermissionCard(
                                    icon = Icons.Filled.Sms,
                                    title = "Text Messages & Contacts",
                                    subtitle = "Share incoming texts and send replies through this phone's SIM",
                                    granted = hasSmsPerms,
                                    enabled = smsSyncEnabled && hasSmsPerms,
                                    onToggle = { enable ->
                                        if (enable && !hasSmsPerms) {
                                            smsLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.RECEIVE_SMS,
                                                    Manifest.permission.READ_SMS,
                                                    Manifest.permission.SEND_SMS,
                                                    Manifest.permission.READ_CONTACTS,
                                                )
                                            )
                                        } else {
                                            smsSyncEnabled = enable
                                        }
                                    },
                                    actionLabel = "Allow",
                                    onRequestPermission = {
                                        smsLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.RECEIVE_SMS,
                                                Manifest.permission.READ_SMS,
                                                Manifest.permission.SEND_SMS,
                                                Manifest.permission.READ_CONTACTS,
                                            )
                                        )
                                    },
                                    switchTag = "toggle_sms_sync",
                                )

                                WizardPermissionCard(
                                    icon = Icons.Filled.Call,
                                    title = "Call History",
                                    subtitle = "Sync incoming, outgoing, and missed calls automatically",
                                    granted = hasCallLogPerm,
                                    enabled = callLogSyncEnabled && hasCallLogPerm,
                                    onToggle = { enable ->
                                        if (enable && !hasCallLogPerm) {
                                            callLogLauncher.launch(Manifest.permission.READ_CALL_LOG)
                                        } else {
                                            callLogSyncEnabled = enable
                                        }
                                    },
                                    actionLabel = "Allow",
                                    onRequestPermission = {
                                        callLogLauncher.launch(Manifest.permission.READ_CALL_LOG)
                                    },
                                    switchTag = "toggle_call_log_sync",
                                )

                                WizardPermissionCard(
                                    icon = Icons.Filled.NotificationsActive,
                                    title = "App Notifications",
                                    subtitle = "Mirror app notifications (if greyed out, allow restricted settings in App Info)",
                                    granted = hasListenerAccess,
                                    enabled = notifSyncEnabled && hasListenerAccess,
                                    onToggle = { enable ->
                                        if (enable && !hasListenerAccess) {
                                            DeviceTelemetryHelper.openNotificationListenerSettings(context)
                                        } else {
                                            notifSyncEnabled = enable
                                        }
                                    },
                                    actionLabel = "Open",
                                    onRequestPermission = {
                                        DeviceTelemetryHelper.openNotificationListenerSettings(context)
                                    },
                                    secondaryLabel = if (!hasListenerAccess) "App Info" else null,
                                    onSecondaryClick = { DeviceTelemetryHelper.openAppInfoSettings(context) },
                                    switchTag = "toggle_notif_sync",
                                )
                            }

                            // Battery optimization exemption (prevents phone from falling asleep!)
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(14.dp),
                                ) {
                                    Icon(
                                        imageVector = if (hasBatteryUnrestricted) Icons.Filled.CheckCircle else Icons.Filled.BatterySaver,
                                        contentDescription = null,
                                        tint = if (hasBatteryUnrestricted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text("Keep Running in Background", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "Recommended so this phone doesn't fall asleep while locked",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (hasBatteryUnrestricted) {
                                        StatusPill(
                                            label = "Allowed",
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    } else {
                                        FilledTonalButton(
                                            onClick = { DeviceTelemetryHelper.requestIgnoreBatteryOptimizations(context) },
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier.testTag("wizard_allow_battery"),
                                        ) {
                                            Text("Allow")
                                        }
                                    }
                                }
                            }
                        }

                        if (!hasAnyRelevantPermission) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Allow at least one permission above so Parallel can start syncing right away.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    else -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(28.dp),
                            )
                            Text(
                                text = "Connected & Ready",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${deviceName.trim().ifEmpty { initialSettings.deviceName }} is set to ${selectedMode.title}. Run a quick test below to make sure everything works.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (selectedMode.canReceiveSyncedData) {
                                FilledTonalButton(
                                    onClick = {
                                        testAlertSent = BridgeNotificationHelper.postTestNotification(context)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("wizard_test_alert_button"),
                                ) {
                                    Icon(Icons.Filled.NotificationsActive, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (testAlertSent) "Test Alert Sent ✓" else "Send Test Alert")
                                }
                            }

                            if (selectedMode.canActAsBridge) {
                                if (hasSmsPerms) {
                                    FilledTonalButton(
                                        onClick = {
                                            onSyncRecentTexts()
                                            testSyncTriggered = true
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("wizard_test_sms_button"),
                                    ) {
                                        Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Sync Recent Texts Now")
                                    }
                                }
                                if (hasCallLogPerm) {
                                    OutlinedButton(
                                        onClick = {
                                            onSyncRecentCalls()
                                            testSyncTriggered = true
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("wizard_test_calls_button"),
                                    ) {
                                        Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Sync Call History Now")
                                    }
                                }
                            }

                            if (testAlertSent) {
                                Text(
                                    text = "You should see a test notification from Parallel at the top of your screen.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                            if (testSyncTriggered) {
                                Text(
                                    text = "Sync started — your recent history will appear on both phones shortly.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (step in 1..2) {
                        TextButton(
                            onClick = { step -= 1 },
                            enabled = !isSaving,
                        ) {
                            Text("Back")
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    when (step) {
                        0 -> {
                            Button(
                                onClick = { step = 1 },
                                enabled = deviceName.isNotBlank(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("wizard_next_step_1"),
                            ) {
                                Text("Next")
                            }
                        }
                        1 -> {
                            Button(
                                onClick = { step = 2 },
                                enabled = passphrase.trim().length >= 6,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("wizard_next_step_2"),
                            ) {
                                Text("Next")
                            }
                        }
                        2 -> {
                            Button(
                                onClick = {
                                    isSaving = true
                                    onSave(
                                        deviceName.trim().ifEmpty { initialSettings.deviceName },
                                        selectedMode,
                                        if (selectedMode.canReceiveSyncedData) alertsEnabled && hasNotifPerm else false,
                                        if (selectedMode.canActAsBridge) smsSyncEnabled && hasSmsPerms else false,
                                        if (selectedMode.canActAsBridge) notifSyncEnabled && hasListenerAccess else false,
                                        if (selectedMode.canActAsBridge) callLogSyncEnabled && hasCallLogPerm else false,
                                        passphrase.trim(),
                                        true,
                                        offerSaveToPasswordManager && !hasExistingCloudVault,
                                    ) { succeeded ->
                                        isSaving = false
                                        if (succeeded) {
                                            step = 3
                                        }
                                    }
                                },
                                enabled = !isSaving && deviceName.isNotBlank() && passphrase.trim().length >= 6,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("save_device_setup_button"),
                            ) {
                                Text(if (isSaving) "Saving..." else if (hasAnyRelevantPermission) "Save & Test" else "Skip for Now")
                            }
                        }
                        else -> {
                            Button(
                                onClick = onDismiss,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("wizard_done_button"),
                            ) {
                                Text("Done")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardPermissionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    actionLabel: String,
    onRequestPermission: () -> Unit,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    switchTag: String,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = if (granted) Icons.Filled.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (granted) {
                    Switch(
                        checked = enabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier.testTag(switchTag),
                    )
                } else {
                    FilledTonalButton(
                        onClick = onRequestPermission,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag(switchTag),
                    ) {
                        Text(actionLabel)
                    }
                }
            }
            if (!granted && secondaryLabel != null && onSecondaryClick != null) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(
                    onClick = onSecondaryClick,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text(secondaryLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
