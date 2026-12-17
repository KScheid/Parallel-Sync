package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.NotificationsPaused
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.crypto.BridgeCrypto
import com.example.data.model.AppAlertMode
import com.example.data.model.AppSyncRule
import com.example.data.model.SyncedNotification
import com.example.data.model.UiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.BridgeMonoSmall
import javax.crypto.SecretKey

private enum class AlertSortMode(val label: String) {
    NEWEST("Newest"),
    UNREAD("Unread"),
    BY_APP("By App"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsTab(
    notificationsState: UiState<List<SyncedNotification>>,
    appSyncRulesState: UiState<List<AppSyncRule>>,
    e2eeKey: SecretKey?,
    onSetAppAlertMode: (packageName: String, appName: String, mode: AppAlertMode) -> Unit,
    onMarkNotificationRead: (String) -> Unit,
    onMarkAllNotificationsRead: () -> Unit,
    onDeleteNotification: (String) -> Unit,
    onClearAppNotifications: (packageName: String, appName: String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedPackageFilter by remember { mutableStateOf<String?>(null) }
    var sortMode by remember { mutableStateOf(AlertSortMode.NEWEST) }
    var showAppRulesSheet by remember { mutableStateOf(false) }
    var appToClear by remember { mutableStateOf<Pair<String, String>?>(null) }

    val allNotifications = (notificationsState as? UiState.Success)?.data.orEmpty()
    val appRules = (appSyncRulesState as? UiState.Success)?.data.orEmpty()
    val ruleByPackage = remember(appRules) { appRules.associateBy { it.packageName } }
    val unreadCount = remember(allNotifications) { allNotifications.count { !it.read } }

    // Distinct apps sorted alphabetically by friendly app name (no raw package names in UI)
    val distinctApps = remember(allNotifications, appRules) {
        val map = LinkedHashMap<String, String>()
        appRules.forEach { map[it.packageName] = it.appName }
        allNotifications.forEach { map.putIfAbsent(it.packageName, it.appName) }
        map.entries.sortedBy { it.value.lowercase() }
    }

    val filteredNotifications = remember(allNotifications, searchQuery, selectedPackageFilter, e2eeKey, sortMode) {
        val filtered = allNotifications.filter { notif ->
            val matchesApp = selectedPackageFilter == null || notif.packageName == selectedPackageFilter
            val decryptedTitle = BridgeCrypto.decrypt(notif.encryptedTitle, e2eeKey).orEmpty()
            val decryptedBody = BridgeCrypto.decrypt(notif.encryptedBody, e2eeKey).orEmpty()
            val matchesQuery = searchQuery.isBlank() ||
                notif.appName.contains(searchQuery, ignoreCase = true) ||
                decryptedTitle.contains(searchQuery, ignoreCase = true) ||
                decryptedBody.contains(searchQuery, ignoreCase = true)
            matchesApp && matchesQuery
        }
        when (sortMode) {
            AlertSortMode.NEWEST -> filtered.sortedByDescending { it.postedAt?.toDate()?.time ?: 0L }
            AlertSortMode.UNREAD -> filtered.sortedWith(
                compareBy<SyncedNotification> { it.read }
                    .thenByDescending { it.postedAt?.toDate()?.time ?: 0L }
            )
            AlertSortMode.BY_APP -> filtered
        }
    }

    val groupedByApp = remember(filteredNotifications, sortMode) {
        if (sortMode != AlertSortMode.BY_APP) emptyList()
        else filteredNotifications
            .groupBy { it.packageName }
            .entries
            .sortedBy { (_, items) -> items.first().appName.lowercase() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Alerts",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = when {
                        unreadCount > 0 -> "$unreadCount unread • Tap any alert to mark read"
                        else -> "Synced app notifications"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (unreadCount > 0) {
                    IconButton(
                        onClick = onMarkAllNotificationsRead,
                        modifier = Modifier.testTag("mark_all_alerts_read_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DoneAll,
                            contentDescription = "Mark all alerts as read",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showAppRulesSheet = true },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("open_app_sync_filters_button"),
                ) {
                    Icon(Icons.Filled.Tune, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Apps (${distinctApps.size})")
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

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search notifications or apps") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("notifications_search_input"),
        )

        Spacer(modifier = Modifier.height(10.dp))

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            AlertSortMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = sortMode == mode,
                    onClick = { sortMode = mode },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = AlertSortMode.entries.size,
                    ),
                    modifier = Modifier.testTag("alerts_sort_${mode.name.lowercase()}"),
                ) {
                    Text(mode.label)
                }
            }
        }

        if (distinctApps.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = selectedPackageFilter == null,
                        onClick = { selectedPackageFilter = null },
                        label = { Text("All Apps") },
                        modifier = Modifier.testTag("notif_filter_all"),
                    )
                }
                items(distinctApps, key = { it.key }) { (pkg, appName) ->
                    val mode = ruleByPackage[pkg]?.parsedAlertMode ?: AppAlertMode.ON
                    val chipText = when (mode) {
                        AppAlertMode.ON -> appName
                        AppAlertMode.SILENT -> "$appName (Silent)"
                        AppAlertMode.OFF -> "$appName (Off)"
                    }
                    FilterChip(
                        selected = selectedPackageFilter == pkg,
                        onClick = {
                            selectedPackageFilter = if (selectedPackageFilter == pkg) null else pkg
                        },
                        label = { Text(chipText) },
                        leadingIcon = if (mode != AppAlertMode.ON) {
                            {
                                Icon(
                                    imageVector = if (mode == AppAlertMode.SILENT) {
                                        Icons.Filled.NotificationsPaused
                                    } else {
                                        Icons.Filled.NotificationsOff
                                    },
                                    contentDescription = mode.label,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else null,
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(8.dp))
        }

        when (notificationsState) {
            is UiState.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> {
                EmptyStatePanel(
                    icon = Icons.Filled.NotificationsPaused,
                    title = "Couldn't load alerts",
                    description = notificationsState.message,
                )
            }
            is UiState.Success -> {
                if (filteredNotifications.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Filled.Apps,
                        title = if (searchQuery.isNotBlank() || selectedPackageFilter != null) {
                            "No matching alerts"
                        } else {
                            stringResource(R.string.empty_notifs_title)
                        },
                        description = if (searchQuery.isNotBlank() || selectedPackageFilter != null) {
                            "Try clearing your search or selecting All Apps."
                        } else {
                            stringResource(R.string.empty_notifs_body)
                        },
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 24.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (sortMode == AlertSortMode.BY_APP) {
                            groupedByApp.forEach { (packageName, itemsForApp) ->
                                val appName = itemsForApp.first().appName
                                val alertMode = ruleByPackage[packageName]?.parsedAlertMode ?: AppAlertMode.ON

                                item(key = "header_$packageName") {
                                    AppGroupHeaderCard(
                                        appName = appName,
                                        packageName = packageName,
                                        count = itemsForApp.size,
                                        alertMode = alertMode,
                                        onChangeMode = { nextMode ->
                                            onSetAppAlertMode(packageName, appName, nextMode)
                                        },
                                        onRequestClear = {
                                            appToClear = packageName to appName
                                        },
                                    )
                                }

                                items(itemsForApp, key = { it.id }) { notif ->
                                    SyncedNotificationCard(
                                        notif = notif,
                                        e2eeKey = e2eeKey,
                                        showAppBadge = false,
                                        appAlertMode = alertMode,
                                        onClick = {
                                            if (!notif.read) onMarkNotificationRead(notif.id)
                                        },
                                        onDelete = { onDeleteNotification(notif.id) },
                                    )
                                }
                            }
                        } else {
                            items(filteredNotifications, key = { it.id }) { notif ->
                                val alertMode = ruleByPackage[notif.packageName]?.parsedAlertMode ?: AppAlertMode.ON
                                SyncedNotificationCard(
                                    notif = notif,
                                    e2eeKey = e2eeKey,
                                    showAppBadge = true,
                                    appAlertMode = alertMode,
                                    onClick = {
                                        if (!notif.read) onMarkNotificationRead(notif.id)
                                    },
                                    onDelete = { onDeleteNotification(notif.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAppRulesSheet) {
        PerAppSyncRulesSheet(
            distinctApps = distinctApps,
            ruleByPackage = ruleByPackage,
            onSetAppAlertMode = onSetAppAlertMode,
            onDismiss = { showAppRulesSheet = false },
        )
    }

    appToClear?.let { (pkg, appName) ->
        AlertDialog(
            onDismissRequest = { appToClear = null },
            title = { Text("Clear $appName alerts?") },
            text = { Text("This deletes all saved notifications from $appName across your paired phones.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        appToClear = null
                        onClearAppNotifications(pkg, appName)
                    }
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { appToClear = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppGroupHeaderCard(
    appName: String,
    packageName: String,
    count: Int,
    alertMode: AppAlertMode,
    onChangeMode: (AppAlertMode) -> Unit,
    onRequestClear: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_group_header_$packageName"),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (alertMode == AppAlertMode.ON) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                ) {
                    Text(
                        text = appName.take(2).uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (alertMode == AppAlertMode.ON) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = appName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        StatusPill(
                            label = "$count",
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = alertMode.description,
                        style = BridgeMonoSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onRequestClear,
                    modifier = Modifier.testTag("clear_app_notifs_$packageName"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = "Clear notifications for $appName",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                AppAlertMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = alertMode == mode,
                        onClick = { onChangeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = AppAlertMode.entries.size,
                        ),
                        modifier = Modifier.testTag("group_mode_${packageName}_${mode.name.lowercase()}"),
                    ) {
                        Text(mode.label)
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedNotificationCard(
    notif: SyncedNotification,
    e2eeKey: SecretKey?,
    showAppBadge: Boolean,
    appAlertMode: AppAlertMode,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val title = remember(notif.encryptedTitle, e2eeKey) {
        BridgeCrypto.decryptOrPlaceholder(notif.encryptedTitle, e2eeKey)
    }
    val body = remember(notif.encryptedBody, e2eeKey) {
        BridgeCrypto.decryptOrPlaceholder(notif.encryptedBody, e2eeKey)
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (!notif.read) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
            }
        ),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = if (!notif.read) 1.5.dp else 0.5.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("notif_card_${notif.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(14.dp),
        ) {
            if (!notif.read) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp, end = 10.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                if (showAppBadge) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        StatusPill(
                            label = notif.appName.ifBlank { "App" },
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (appAlertMode == AppAlertMode.SILENT) {
                            StatusPill(
                                label = "Silent",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = formatRelativeTimestamp(notif.postedAt),
                            style = BridgeMonoSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (!notif.read) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!showAppBadge) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatRelativeTimestamp(notif.postedAt),
                            style = BridgeMonoSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "from ${notif.sourceDeviceName.ifBlank { "Paired Phone" }}",
                    style = BridgeMonoSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_notif_${notif.id}"),
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete notification",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PerAppSyncRulesSheet(
    distinctApps: List<Map.Entry<String, String>>,
    ruleByPackage: Map<String, AppSyncRule>,
    onSetAppAlertMode: (packageName: String, appName: String, mode: AppAlertMode) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Per-App Controls",
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Choose On (pop-up + history), Silent (saved in history without buzzing), or Off (don't sync). Applies immediately to your paired phones.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(14.dp))

            if (distinctApps.isEmpty()) {
                Text(
                    text = "Apps appear here automatically as notifications arrive from your sending phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(distinctApps, key = { it.key }) { (pkg, appName) ->
                        val rule = ruleByPackage[pkg]
                        val currentMode = rule?.parsedAlertMode ?: AppAlertMode.ON
                        val count = rule?.notificationCount ?: 0L
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = appName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (count > 0L) {
                                    Text(
                                        text = "$count synced",
                                        style = BridgeMonoSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                AppAlertMode.entries.forEachIndexed { index, mode ->
                                    SegmentedButton(
                                        selected = currentMode == mode,
                                        onClick = { onSetAppAlertMode(pkg, appName, mode) },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = index,
                                            count = AppAlertMode.entries.size,
                                        ),
                                        modifier = Modifier.testTag("sheet_mode_${pkg}_${mode.name.lowercase()}"),
                                    ) {
                                        Text(mode.label)
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}
