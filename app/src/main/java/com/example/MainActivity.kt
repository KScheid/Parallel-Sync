package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.EncryptionKeyInputSection
import com.example.auth.PasswordSaveOutcome
import com.example.auth.authStateFlow
import com.example.auth.saveEncryptionKeyToPasswordManager
import com.example.auth.signOutFromBridgeLine
import com.example.data.BridgeLineRepository
import com.example.data.LocalDevicePreferences
import com.example.data.model.CallDirectionType
import com.example.data.model.ThemeMode
import com.example.data.model.UiState
import com.example.sync.BridgeLineSyncService
import com.example.sync.BridgeNotificationHelper
import com.example.sync.DeviceTelemetryHelper
import com.example.ui.AppDestination
import com.example.ui.BridgeLineViewModel
import com.example.ui.components.EncryptionStatusBanner
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CallsTab
import com.example.ui.screens.DeviceSetupDialog
import com.example.ui.screens.DevicesTab
import com.example.ui.screens.MessagesTab
import com.example.ui.screens.NotificationsTab
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.BridgeLineTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var deepLinkTab by mutableStateOf<String?>(null)
    private var deepLinkThreadId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val prefs = remember { LocalDevicePreferences(applicationContext) }
            val localSettings by prefs.settingsFlow.collectAsStateWithLifecycle(initialValue = null)
            val themeMode = localSettings?.themeMode ?: ThemeMode.SYSTEM

            BridgeLineTheme(themeMode = themeMode) {
                BridgeLineRootApp(
                    deepLinkTab = deepLinkTab,
                    deepLinkThreadId = deepLinkThreadId,
                    onConsumeDeepLink = {
                        deepLinkTab = null
                        deepLinkThreadId = null
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val tab = intent.getStringExtra(BridgeNotificationHelper.EXTRA_OPEN_TAB)
        val threadId = intent.getStringExtra(BridgeNotificationHelper.EXTRA_THREAD_ID)
        if (!tab.isNullOrBlank()) {
            deepLinkTab = tab
        }
        if (!threadId.isNullOrBlank()) {
            deepLinkThreadId = threadId
        }
    }
}

@Composable
private fun BridgeLineRootApp(
    deepLinkTab: String?,
    deepLinkThreadId: String?,
    onConsumeDeepLink: () -> Unit,
) {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedBridgeLineApp(
                currentUserId = user.uid,
                userEmail = user.email,
                deepLinkTab = deepLinkTab,
                deepLinkThreadId = deepLinkThreadId,
                onConsumeDeepLink = onConsumeDeepLink,
            )
        }
    }
}

@Composable
private fun AuthenticatedBridgeLineApp(
    currentUserId: String,
    userEmail: String?,
    deepLinkTab: String?,
    deepLinkThreadId: String?,
    onConsumeDeepLink: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: BridgeLineViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                BridgeLineViewModel(
                    repository = BridgeLineRepository(db),
                    preferences = LocalDevicePreferences(app),
                    currentUserId = currentUserId,
                )
            }
        }
    )

    val localSettings by viewModel.localSettings.collectAsStateWithLifecycle()
    val vaultConfig by viewModel.vaultConfigState.collectAsStateWithLifecycle()
    val e2eeKey by viewModel.derivedKey.collectAsStateWithLifecycle()
    val vaultStatus by viewModel.vaultStatus.collectAsStateWithLifecycle()
    val isLiveSyncRunning by viewModel.isLiveSyncRunning.collectAsStateWithLifecycle()
    val devicesState by viewModel.devicesState.collectAsStateWithLifecycle()
    val threadsState by viewModel.threadsState.collectAsStateWithLifecycle()
    val notificationsState by viewModel.notificationsState.collectAsStateWithLifecycle()
    val appSyncRulesState by viewModel.appSyncRulesState.collectAsStateWithLifecycle()
    val remoteCommandsState by viewModel.remoteCommandsState.collectAsStateWithLifecycle()
    val callLogsState by viewModel.callLogsState.collectAsStateWithLifecycle()
    val selectedThreadId by viewModel.selectedThreadId.collectAsStateWithLifecycle()
    val draftChatRecipient by viewModel.draftChatRecipient.collectAsStateWithLifecycle()
    val selectedMessagesState by viewModel.selectedThreadMessagesState.collectAsStateWithLifecycle()
    val pendingDeletedNotifIds by viewModel.pendingDeletedNotifIds.collectAsStateWithLifecycle()
    val pendingDeletedCallIds by viewModel.pendingDeletedCallIds.collectAsStateWithLifecycle()
    val snackbarEvent by viewModel.snackbarEvent.collectAsStateWithLifecycle()

    var currentDestination by remember { mutableStateOf(AppDestination.MESSAGES) }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var showEditDeviceDialog by remember { mutableStateOf(false) }
    var showPassphraseDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPostNotifPerm by remember { mutableStateOf(BridgeNotificationHelper.canPostNotifications(context)) }
    var hasListenerAccess by remember { mutableStateOf(DeviceTelemetryHelper.isNotificationListenerEnabled(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPostNotifPerm = BridgeNotificationHelper.canPostNotifications(context)
                hasListenerAccess = DeviceTelemetryHelper.isNotificationListenerEnabled(context)
                viewModel.refreshPermissionsAndObservers(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val postNotifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasPostNotifPerm = granted && BridgeNotificationHelper.canPostNotifications(context)
        }
    )

    // Keep foreground sync listener running automatically on configured phones
    LaunchedEffect(localSettings.setupCompleted, localSettings.liveSyncEnabled) {
        if (localSettings.setupCompleted &&
            localSettings.liveSyncEnabled &&
            !BridgeLineSyncService.isRunningFlow.value
        ) {
            BridgeLineSyncService.start(context.applicationContext)
        }
    }

    LaunchedEffect(snackbarEvent?.id) {
        val event = snackbarEvent ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = event.message,
            actionLabel = event.actionLabel,
            withDismissAction = event.actionLabel != null,
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) {
            event.onAction?.invoke()
        } else {
            event.onDismiss?.invoke()
        }
        viewModel.clearSnackbar(event.id)
    }

    LaunchedEffect(deepLinkTab, deepLinkThreadId) {
        if (!deepLinkTab.isNullOrBlank()) {
            showSettingsScreen = false
            currentDestination = when (deepLinkTab) {
                BridgeNotificationHelper.TAB_CALLS -> AppDestination.CALLS
                BridgeNotificationHelper.TAB_NOTIFICATIONS -> AppDestination.NOTIFICATIONS
                BridgeNotificationHelper.TAB_REMOTE -> AppDestination.REMOTE
                else -> AppDestination.MESSAGES
            }
        }
        if (!deepLinkThreadId.isNullOrBlank()) {
            showSettingsScreen = false
            viewModel.selectThread(deepLinkThreadId)
        }
        if (deepLinkTab != null || deepLinkThreadId != null) {
            onConsumeDeepLink()
        }
    }

    LaunchedEffect(selectedThreadId, threadsState) {
        val threadId = selectedThreadId ?: return@LaunchedEffect
        viewModel.markThreadReadIfUnread(threadId)
    }

    val visibleNotificationsState = remember(notificationsState, pendingDeletedNotifIds) {
        when (val s = notificationsState) {
            is UiState.Success -> {
                if (pendingDeletedNotifIds.isEmpty()) s
                else UiState.Success(s.data.filterNot { it.id in pendingDeletedNotifIds })
            }
            else -> s
        }
    }
    val visibleCallLogsState = remember(callLogsState, pendingDeletedCallIds) {
        when (val s = callLogsState) {
            is UiState.Success -> {
                if (pendingDeletedCallIds.isEmpty()) s
                else UiState.Success(s.data.filterNot { it.id in pendingDeletedCallIds })
            }
            else -> s
        }
    }

    val unreadMessagesCount = remember(threadsState) {
        (threadsState as? UiState.Success)?.data?.sumOf { it.unreadCount } ?: 0L
    }
    val unreadMissedCallsCount = remember(visibleCallLogsState) {
        (visibleCallLogsState as? UiState.Success)?.data?.count {
            !it.read && it.parsedCallType == CallDirectionType.MISSED
        } ?: 0
    }
    val unreadNotificationsCount = remember(visibleNotificationsState) {
        (visibleNotificationsState as? UiState.Success)?.data?.count { !it.read } ?: 0
    }
    val devicesList = (devicesState as? UiState.Success)?.data.orEmpty()

    val showSetupWizard = !localSettings.setupCompleted && localSettings.deviceId.isNotBlank()

    if (showSettingsScreen) {
        SettingsScreen(
            localSettings = localSettings,
            vaultStatus = vaultStatus,
            isLiveSyncRunning = isLiveSyncRunning,
            userEmail = userEmail,
            onBack = { showSettingsScreen = false },
            onRunSetupGuide = { showEditDeviceDialog = true },
            onOpenPassphraseDialog = { showPassphraseDialog = true },
            onToggleLiveSync = { enable -> viewModel.toggleLiveSync(context, enable) },
            onToggleOverrideSilent = viewModel::setOverrideSilentForFindPhone,
            onUpdateAlertPreferences = { alerts, sms, calls, apps ->
                viewModel.setAlertPreferences(context, alerts, sms, calls, apps)
            },
            onUpdateSharingPreferences = { sms, notifs, calls ->
                viewModel.setSharingPreferences(context, sms, notifs, calls)
            },
            onPermissionsChanged = { viewModel.refreshPermissionsAndObservers(context) },
            onImportLocalSms = { viewModel.importLocalSmsInboxNow(context) },
            onImportLocalCallLogs = { viewModel.importLocalCallLogsNow(context) },
            onRetentionDaysSelected = viewModel::setRetentionDays,
            onCleanUpNow = viewModel::runRetentionCleanupNow,
            onThemeModeSelected = viewModel::setThemeMode,
            onSignOut = {
                showSettingsScreen = false
                signOutFromBridgeLine(
                    credentialManager = credentialManager,
                    scope = scope,
                    beforeSignOut = { viewModel.prepareForSignOut(context) },
                )
            },
            snackbarHostState = snackbarHostState,
        )
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 680.dp

            val isViewingOpenChatThread = currentDestination == AppDestination.MESSAGES &&
                selectedThreadId != null &&
                (threadsState as? UiState.Success)?.data?.any { it.id == selectedThreadId } == true

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useNavRail && !isViewingOpenChatThread) {
                        NavigationBar {
                            AppDestination.entries.forEach { dest ->
                                val selected = currentDestination == dest
                                val label = dest.label
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentDestination = dest },
                                    icon = {
                                        DestinationIconWithBadge(
                                            destination = dest,
                                            label = label,
                                            selected = selected,
                                            unreadMessages = unreadMessagesCount,
                                            unreadCalls = unreadMissedCallsCount,
                                            unreadNotifications = unreadNotificationsCount,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_${dest.route}"),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useNavRail) {
                        NavigationRail {
                            AppDestination.entries.forEach { dest ->
                                val selected = currentDestination == dest
                                val label = dest.label
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentDestination = dest },
                                    icon = {
                                        DestinationIconWithBadge(
                                            destination = dest,
                                            label = label,
                                            selected = selected,
                                            unreadMessages = unreadMessagesCount,
                                            unreadCalls = unreadMissedCallsCount,
                                            unreadNotifications = unreadNotificationsCount,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.testTag("rail_${dest.route}"),
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                        if (localSettings.setupCompleted) {
                            EncryptionStatusBanner(
                                vaultStatus = vaultStatus,
                                onUnlockClick = { showPassphraseDialog = true },
                            )
                            if (localSettings.syncMode.canReceiveSyncedData &&
                                localSettings.alertsEnabled &&
                                !hasPostNotifPerm
                            ) {
                                PermissionAlertBanner(
                                    title = "Alerts are blocked on this phone",
                                    subtitle = "Allow notifications so texts and alerts pop up here.",
                                    buttonLabel = "Allow",
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            postNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            BridgeNotificationHelper.ensureChannels(context)
                                        }
                                    },
                                )
                            } else if (localSettings.syncMode.canActAsBridge &&
                                localSettings.notifSyncEnabled &&
                                !hasListenerAccess
                            ) {
                                PermissionAlertBanner(
                                    title = "Notification Access is off",
                                    subtitle = "Enable Parallel in Notification Access (if greyed out: App Info → ⋮ → Allow restricted settings).",
                                    buttonLabel = "Open",
                                    onClick = { DeviceTelemetryHelper.openNotificationListenerSettings(context) },
                                )
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (currentDestination) {
                                AppDestination.MESSAGES -> MessagesTab(
                                    threadsState = threadsState,
                                    selectedThreadId = selectedThreadId,
                                    selectedThreadMessagesState = selectedMessagesState,
                                    devices = devicesList,
                                    localSettings = localSettings,
                                    e2eeKey = e2eeKey,
                                    vaultStatus = vaultStatus,
                                    draftRecipient = draftChatRecipient,
                                    onConsumeDraftRecipient = viewModel::consumeDraftChatRecipient,
                                    onSelectThread = viewModel::selectThread,
                                    onMarkAllThreadsRead = viewModel::markAllThreadsRead,
                                    onSendRemoteSms = { phone, name, body, targetId ->
                                        viewModel.sendRemoteSms(
                                            phoneNumber = phone,
                                            contactName = name,
                                            body = body,
                                            targetDeviceId = targetId,
                                            onSent = { threadId -> viewModel.selectThread(threadId) },
                                        )
                                    },
                                    onDeleteThread = viewModel::deleteThread,
                                    onOpenSettings = { showSettingsScreen = true },
                                )

                                AppDestination.CALLS -> CallsTab(
                                    callLogsState = visibleCallLogsState,
                                    e2eeKey = e2eeKey,
                                    canSyncLocalCalls = localSettings.syncMode.canActAsBridge,
                                    onSyncLocalCalls = { viewModel.importLocalCallLogsNow(context) },
                                    onMarkCallRead = viewModel::markCallLogRead,
                                    onMarkAllCallsRead = viewModel::markAllCallLogsRead,
                                    onDeleteCall = viewModel::requestDeleteCallLogWithUndo,
                                    onClearAllCalls = viewModel::clearAllCallLogs,
                                    onTextNumber = { phone, name ->
                                        viewModel.openChatForContact(phone, name)
                                        currentDestination = AppDestination.MESSAGES
                                    },
                                    onOpenSettings = { showSettingsScreen = true },
                                )

                                AppDestination.NOTIFICATIONS -> NotificationsTab(
                                    notificationsState = visibleNotificationsState,
                                    appSyncRulesState = appSyncRulesState,
                                    e2eeKey = e2eeKey,
                                    onSetAppAlertMode = viewModel::setAppAlertMode,
                                    onMarkNotificationRead = viewModel::markNotificationRead,
                                    onMarkAllNotificationsRead = viewModel::markAllNotificationsRead,
                                    onDeleteNotification = viewModel::requestDeleteNotificationWithUndo,
                                    onClearAppNotifications = viewModel::clearNotificationsForApp,
                                    onOpenSettings = { showSettingsScreen = true },
                                )

                                AppDestination.REMOTE -> DevicesTab(
                                    devicesState = devicesState,
                                    remoteCommandsState = remoteCommandsState,
                                    localSettings = localSettings,
                                    isLiveSyncRunning = isLiveSyncRunning,
                                    onSendRemoteCommand = viewModel::sendRemoteCommand,
                                    onRemoveDevice = viewModel::removeDevice,
                                    onOpenSettings = { showSettingsScreen = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val accountLabel = userEmail?.takeIf { it.isNotBlank() } ?: "Parallel Passphrase"

    if (showSetupWizard || showEditDeviceDialog) {
        DeviceSetupDialog(
            initialSettings = localSettings,
            accountLabel = accountLabel,
            hasExistingCloudVault = vaultConfig != null,
            canDismiss = showEditDeviceDialog,
            onDismiss = { showEditDeviceDialog = false },
            onSave = { name, mode, alerts, smsSync, notifSync, callLogSync, pass, startSync, saveToPasswordManager, onCompleted ->
                viewModel.saveDeviceConfiguration(
                    context = context,
                    deviceName = name,
                    syncMode = mode,
                    alertsEnabled = alerts,
                    smsSyncEnabled = smsSync,
                    notifSyncEnabled = notifSync,
                    callLogSyncEnabled = callLogSync,
                    e2eePassphrase = pass,
                    startLiveSyncNow = startSync,
                    onCompleted = { succeeded ->
                        onCompleted(succeeded)
                        if (succeeded && saveToPasswordManager && pass.length >= 6) {
                            scope.launch {
                                if (saveEncryptionKeyToPasswordManager(context, accountLabel, pass) is PasswordSaveOutcome.Saved) {
                                    viewModel.showMessage("Passphrase saved to your password manager")
                                }
                            }
                        }
                    },
                )
            },
            onSyncRecentTexts = { viewModel.importLocalSmsInboxNow(context) },
            onSyncRecentCalls = { viewModel.importLocalCallLogsNow(context) },
        )
    }

    if (showPassphraseDialog) {
        PassphraseUnlockDialog(
            initialPassphrase = localSettings.e2eePassphrase,
            accountLabel = accountLabel,
            hasExistingCloudVault = vaultConfig != null,
            onDismiss = { showPassphraseDialog = false },
            onSave = { pass ->
                viewModel.updateE2eePassphrase(context, pass)
                showPassphraseDialog = false
            },
        )
    }
}

@Composable
private fun PermissionAlertBanner(
    title: String,
    subtitle: String,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("permission_alert_banner"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.NotificationsActive,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onClick) {
                Text(buttonLabel)
            }
        }
    }
}

@Composable
private fun DestinationIconWithBadge(
    destination: AppDestination,
    label: String,
    selected: Boolean,
    unreadMessages: Long,
    unreadCalls: Int,
    unreadNotifications: Int,
) {
    val icon = when (destination) {
        AppDestination.MESSAGES -> if (selected) Icons.AutoMirrored.Filled.Chat else Icons.AutoMirrored.Outlined.Chat
        AppDestination.CALLS -> if (selected) Icons.Filled.Call else Icons.Outlined.Call
        AppDestination.NOTIFICATIONS -> if (selected) Icons.Filled.Notifications else Icons.Outlined.Notifications
        AppDestination.REMOTE -> if (selected) Icons.Filled.Devices else Icons.Outlined.Devices
    }
    val badgeCount = when (destination) {
        AppDestination.MESSAGES -> unreadMessages.toInt()
        AppDestination.CALLS -> unreadCalls
        AppDestination.NOTIFICATIONS -> unreadNotifications
        AppDestination.REMOTE -> 0
    }

    if (badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge {
                    Text(if (badgeCount > 99) "99+" else badgeCount.toString())
                }
            }
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = label)
    }
}

@Composable
private fun PassphraseUnlockDialog(
    initialPassphrase: String,
    accountLabel: String,
    hasExistingCloudVault: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var passphrase by remember(initialPassphrase) { mutableStateOf(initialPassphrase) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Shared Passphrase") },
        text = {
            Column {
                Text(
                    text = if (hasExistingCloudVault) {
                        "Fill from your password manager or enter the passphrase from your other phone."
                    } else {
                        "Create a passphrase (min 6 characters) to encrypt the text of synced messages and notifications."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                EncryptionKeyInputSection(
                    passphrase = passphrase,
                    onPassphraseChange = { passphrase = it },
                    accountLabel = accountLabel,
                    hasExistingCloudVault = hasExistingCloudVault,
                    offerSaveOnSubmit = null,
                    onOfferSaveOnSubmitChange = null,
                    fieldTestTag = "unlock_passphrase_input",
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(passphrase.trim()) },
                enabled = passphrase.trim().length >= 6,
                modifier = Modifier.testTag("unlock_passphrase_confirm"),
            ) {
                Text("Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
