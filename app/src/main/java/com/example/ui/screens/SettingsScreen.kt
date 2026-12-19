package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.LocalDeviceSettings
import com.example.data.model.ThemeMode
import com.example.sync.BridgeNotificationHelper
import com.example.sync.DeviceTelemetryHelper
import com.example.ui.VaultStatus
import com.example.ui.components.E2eeBadge
import com.example.ui.components.GroupedSectionCard
import com.example.ui.components.SectionLabel
import com.example.ui.components.SectionRowDivider
import com.example.ui.components.StatusPill
import com.example.ui.components.SyncModeBadge
import com.example.ui.theme.BridgeMonoSmall

private val RETENTION_OPTIONS = listOf(
    0 to "Off",
    7 to "7 days",
    30 to "30 days",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    localSettings: LocalDeviceSettings,
    vaultStatus: VaultStatus,
    isLiveSyncRunning: Boolean,
    userEmail: String?,
    onBack: () -> Unit,
    onRunSetupGuide: () -> Unit,
    onOpenPassphraseDialog: () -> Unit,
    onToggleLiveSync: (Boolean) -> Unit,
    onToggleOverrideSilent: (Boolean) -> Unit,
    onUpdateAlertPreferences: (
        alertsEnabled: Boolean,
        smsAlertsEnabled: Boolean,
        missedCallAlertsEnabled: Boolean,
        appNotifAlertsEnabled: Boolean,
    ) -> Unit,
    onUpdateSharingPreferences: (
        smsSyncEnabled: Boolean,
        notifSyncEnabled: Boolean,
        callLogSyncEnabled: Boolean,
    ) -> Unit,
    onPermissionsChanged: () -> Unit,
    onImportLocalSms: () -> Unit,
    onImportLocalCallLogs: () -> Unit,
    onRetentionDaysSelected: (Int) -> Unit,
    onCleanUpNow: () -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onSignOut: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showSignOutConfirm by remember { mutableStateOf(false) }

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
    var hasDndAccess by remember { mutableStateOf(DeviceTelemetryHelper.hasDndAccess(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPerm = BridgeNotificationHelper.canPostNotifications(context)
                hasBatteryUnrestricted = DeviceTelemetryHelper.isIgnoringBatteryOptimizations(context)
                hasSmsPerms = DeviceTelemetryHelper.hasSmsReceivePermission(context) &&
                    DeviceTelemetryHelper.hasSmsReadPermission(context) &&
                    DeviceTelemetryHelper.hasSmsSendPermission(context)
                hasCallLogPerm = DeviceTelemetryHelper.hasCallLogPermission(context)
                hasListenerAccess = DeviceTelemetryHelper.isNotificationListenerEnabled(context)
                hasDndAccess = DeviceTelemetryHelper.hasDndAccess(context)
                onPermissionsChanged()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasNotifPerm = granted && BridgeNotificationHelper.canPostNotifications(context)
        }
    )
    val smsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { grants ->
            hasSmsPerms = grants[Manifest.permission.RECEIVE_SMS] == true &&
                grants[Manifest.permission.READ_SMS] == true &&
                grants[Manifest.permission.SEND_SMS] == true
            if (hasSmsPerms && !localSettings.smsSyncEnabled) {
                onUpdateSharingPreferences(true, localSettings.notifSyncEnabled, localSettings.callLogSyncEnabled)
            }
            onPermissionsChanged()
        }
    )
    val callLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasCallLogPerm = granted
            if (granted) {
                if (!localSettings.callLogSyncEnabled) {
                    onUpdateSharingPreferences(localSettings.smsSyncEnabled, localSettings.notifSyncEnabled, true)
                }
                onPermissionsChanged()
            }
        }
    )

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Text(
                        text = "Settings",
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        }
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
            ) {
                // 1. This Phone
                item(key = "sec_this_phone") {
                    Column {
                        SectionLabel("This Phone")
                        GroupedSectionCard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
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
                                        text = localSettings.deviceName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        SyncModeBadge(syncMode = localSettings.syncMode)
                                        E2eeBadge(unlocked = vaultStatus == VaultStatus.UNLOCKED)
                                        StatusPill(
                                            label = if (isLiveSyncRunning) "Connected" else "Paused",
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
                                }
                            }

                            SectionRowDivider()

                            SettingsToggleRow(
                                title = "Background sync",
                                subtitle = "Keeps texts, calls, alerts, and remote actions connected",
                                checked = isLiveSyncRunning,
                                onCheckedChange = onToggleLiveSync,
                                testTag = "live_sync_service_switch",
                            )

                            SectionRowDivider()

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = onRunSetupGuide,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("edit_this_device_button"),
                                ) {
                                    Icon(Icons.Filled.Tune, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Phone Setup", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onOpenPassphraseDialog,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("change_passphrase_button"),
                                ) {
                                    Icon(Icons.Filled.EnhancedEncryption, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Passphrase", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // 2. Alerts on This Phone
                if (localSettings.syncMode.canReceiveSyncedData) {
                    item(key = "sec_alerts") {
                        Column {
                            SectionLabel("Alerts on This Phone")
                            GroupedSectionCard {
                                SettingsToggleRow(
                                    title = "Pause all alerts",
                                    subtitle = "Quiet synced texts, calls, and app alerts here",
                                    checked = !localSettings.alertsEnabled,
                                    onCheckedChange = { paused ->
                                        onUpdateAlertPreferences(
                                            !paused,
                                            localSettings.smsAlertsEnabled,
                                            localSettings.missedCallAlertsEnabled,
                                            localSettings.appNotifAlertsEnabled,
                                        )
                                    },
                                    testTag = "toggle_pause_all_alerts",
                                )
                                SectionRowDivider()
                                SettingsToggleRow(
                                    title = "Text messages",
                                    subtitle = "Pop up when a text arrives on your other phone",
                                    checked = localSettings.smsAlertsEnabled,
                                    enabled = localSettings.alertsEnabled,
                                    onCheckedChange = { enabled ->
                                        onUpdateAlertPreferences(
                                            localSettings.alertsEnabled,
                                            enabled,
                                            localSettings.missedCallAlertsEnabled,
                                            localSettings.appNotifAlertsEnabled,
                                        )
                                    },
                                    testTag = "toggle_sms_alerts",
                                )
                                SectionRowDivider()
                                SettingsToggleRow(
                                    title = "Missed calls",
                                    subtitle = "Pop up when you miss a call on your other phone",
                                    checked = localSettings.missedCallAlertsEnabled,
                                    enabled = localSettings.alertsEnabled,
                                    onCheckedChange = { enabled ->
                                        onUpdateAlertPreferences(
                                            localSettings.alertsEnabled,
                                            localSettings.smsAlertsEnabled,
                                            enabled,
                                            localSettings.appNotifAlertsEnabled,
                                        )
                                    },
                                    testTag = "toggle_missed_call_alerts",
                                )
                                SectionRowDivider()
                                SettingsToggleRow(
                                    title = "App notifications",
                                    subtitle = "Change individual apps from the Alerts tab",
                                    checked = localSettings.appNotifAlertsEnabled,
                                    enabled = localSettings.alertsEnabled,
                                    onCheckedChange = { enabled ->
                                        onUpdateAlertPreferences(
                                            localSettings.alertsEnabled,
                                            localSettings.smsAlertsEnabled,
                                            localSettings.missedCallAlertsEnabled,
                                            enabled,
                                        )
                                    },
                                    testTag = "toggle_app_notif_alerts",
                                )
                                SectionRowDivider()
                                Row(
                                    horizontalArrangement = Arrangement.End,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    TextButton(
                                        onClick = {
                                            val posted = BridgeNotificationHelper.postTestNotification(context)
                                            if (!posted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        },
                                        modifier = Modifier.testTag("test_alert_button"),
                                    ) {
                                        Icon(Icons.Filled.NotificationsActive, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Send Test Alert")
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Permissions (Filtered strictly by this phone's role)
                item(key = "sec_permissions") {
                    Column {
                        SectionLabel("Permissions")
                        GroupedSectionCard {
                            if (localSettings.syncMode.canReceiveSyncedData &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ) {
                                PermissionSettingRow(
                                    icon = Icons.Filled.NotificationsActive,
                                    title = "Notifications",
                                    subtitle = "Show synced alerts on this phone",
                                    granted = hasNotifPerm,
                                    buttonLabel = "Allow",
                                    onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                    testTag = "perm_push_chip",
                                )
                                SectionRowDivider()
                            }

                            PermissionSettingRow(
                                icon = Icons.Filled.BatterySaver,
                                title = "Stay awake in background",
                                subtitle = "Keeps sync fast when the screen is off",
                                granted = hasBatteryUnrestricted,
                                buttonLabel = "Allow",
                                onClick = { DeviceTelemetryHelper.requestIgnoreBatteryOptimizations(context) },
                                testTag = "perm_battery_chip",
                            )

                            if (localSettings.syncMode.canActAsBridge) {
                                SectionRowDivider()
                                PermissionSettingRow(
                                    icon = Icons.Filled.Sms,
                                    title = "Texts & Contacts",
                                    subtitle = "Sync texts and send replies from this SIM",
                                    granted = hasSmsPerms,
                                    buttonLabel = "Allow",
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
                                    testTag = "perm_sms_chip",
                                )
                                SectionRowDivider()
                                PermissionSettingRow(
                                    icon = Icons.Filled.Call,
                                    title = "Call History",
                                    subtitle = "Syncs calls as soon as allowed",
                                    granted = hasCallLogPerm,
                                    buttonLabel = "Allow",
                                    onClick = { callLogLauncher.launch(Manifest.permission.READ_CALL_LOG) },
                                    testTag = "perm_call_log_chip",
                                )
                                SectionRowDivider()
                                PermissionSettingRow(
                                    icon = Icons.Filled.NotificationsActive,
                                    title = "Notification Access",
                                    subtitle = "Mirrors app notifications to your other phone",
                                    granted = hasListenerAccess,
                                    buttonLabel = "Open",
                                    onClick = { DeviceTelemetryHelper.openNotificationListenerSettings(context) },
                                    testTag = "perm_listener_chip",
                                )
                                if (!hasListenerAccess) {
                                    TextButton(
                                        onClick = { DeviceTelemetryHelper.openAppInfoSettings(context) },
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = "Greyed out? App Info → ⋮ → Allow restricted settings",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                                SectionRowDivider()
                                PermissionSettingRow(
                                    icon = Icons.Filled.DoNotDisturbOn,
                                    title = "Do Not Disturb access",
                                    subtitle = "Needed only to switch this phone to Silent remotely",
                                    granted = hasDndAccess,
                                    buttonLabel = "Open",
                                    onClick = { DeviceTelemetryHelper.openDndAccessSettings(context) },
                                    testTag = "perm_dnd_chip",
                                )
                            }
                        }
                    }
                }

                // 4. Sharing & Find Phone (Only on Sending / Two-Way phones)
                if (localSettings.syncMode.canActAsBridge) {
                    item(key = "sec_sharing") {
                        Column {
                            SectionLabel("What This Phone Shares")
                            GroupedSectionCard {
                                SettingsToggleRow(
                                    title = "Text messages",
                                    subtitle = "Forward texts and send remote replies from this SIM",
                                    checked = localSettings.smsSyncEnabled && hasSmsPerms,
                                    onCheckedChange = { enable ->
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
                                            onUpdateSharingPreferences(
                                                enable,
                                                localSettings.notifSyncEnabled,
                                                localSettings.callLogSyncEnabled,
                                            )
                                        }
                                    },
                                    testTag = "settings_share_sms_switch",
                                )
                                SectionRowDivider()
                                SettingsToggleRow(
                                    title = "App notifications",
                                    subtitle = "Mirror notifications from your apps",
                                    checked = localSettings.notifSyncEnabled && hasListenerAccess,
                                    onCheckedChange = { enable ->
                                        if (enable && !hasListenerAccess) {
                                            DeviceTelemetryHelper.openNotificationListenerSettings(context)
                                        } else {
                                            onUpdateSharingPreferences(
                                                localSettings.smsSyncEnabled,
                                                enable,
                                                localSettings.callLogSyncEnabled,
                                            )
                                        }
                                    },
                                    testTag = "settings_share_notifs_switch",
                                )
                                SectionRowDivider()
                                SettingsToggleRow(
                                    title = "Call history",
                                    subtitle = "Sync incoming, outgoing, and missed calls",
                                    checked = localSettings.callLogSyncEnabled && hasCallLogPerm,
                                    onCheckedChange = { enable ->
                                        if (enable && !hasCallLogPerm) {
                                            callLogLauncher.launch(Manifest.permission.READ_CALL_LOG)
                                        } else {
                                            onUpdateSharingPreferences(
                                                localSettings.smsSyncEnabled,
                                                localSettings.notifSyncEnabled,
                                                enable,
                                            )
                                        }
                                    },
                                    testTag = "settings_share_calls_switch",
                                )
                                SectionRowDivider()
                                SettingsToggleRow(
                                    title = "Ring loudly on Silent or Vibrate",
                                    subtitle = "When another phone rings this one, play on alarm stream",
                                    checked = localSettings.overrideSilentForFindPhone,
                                    onCheckedChange = onToggleOverrideSilent,
                                    testTag = "toggle_override_silent_ring",
                                )
                                SectionRowDivider()
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    FilledTonalButton(
                                        onClick = onImportLocalSms,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("import_local_sms_button"),
                                    ) {
                                        Icon(Icons.Filled.Download, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Sync Texts", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    FilledTonalButton(
                                        onClick = onImportLocalCallLogs,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("import_local_calls_button"),
                                    ) {
                                        Icon(Icons.Filled.Call, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Sync Calls", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. History Retention & Auto-Cleanup
                item(key = "sec_storage") {
                    Column {
                        SectionLabel("History & Cleanup")
                        GroupedSectionCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Text("Auto-delete old history", style = MaterialTheme.typography.titleSmall)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Removes synced alerts and finished remote actions older than this limit.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    RETENTION_OPTIONS.forEachIndexed { index, (days, label) ->
                                        SegmentedButton(
                                            selected = localSettings.retentionDays == days,
                                            onClick = { onRetentionDaysSelected(days) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = RETENTION_OPTIONS.size,
                                            ),
                                            modifier = Modifier.testTag("retention_${days}d"),
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                                if (localSettings.retentionDays > 0) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.End,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        TextButton(
                                            onClick = onCleanUpNow,
                                            modifier = Modifier.testTag("cleanup_now_button"),
                                        ) {
                                            Icon(Icons.Filled.AutoDelete, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Clean up now")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 6. Appearance & Account
                item(key = "sec_appearance_account") {
                    Column {
                        SectionLabel("Appearance & Account")
                        GroupedSectionCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Text("Theme", style = MaterialTheme.typography.titleSmall)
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
                            }

                            SectionRowDivider()

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Account", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = userEmail ?: "Signed in with Google",
                                        style = BridgeMonoSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            SectionRowDivider()

                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                OutlinedButton(
                                    onClick = { showSignOutConfirm = true },
                                    shape = RoundedCornerShape(12.dp),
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

                item(key = "settings_bottom_spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text("Sign out of Parallel?") },
            text = { Text("Background sync will stop on this phone until you sign back in.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirm = false
                        onSignOut()
                    }
                ) {
                    Text("Sign Out", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun PermissionSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else icon,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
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
            StatusPill(
                label = "Allowed",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.testTag(testTag),
            )
        } else {
            FilledTonalButton(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.testTag(testTag),
            ) {
                Text(buttonLabel)
            }
        }
    }
}
