package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import com.example.ui.components.LinkifiedText
import com.example.ui.components.ParallelTabTopBar
import com.example.ui.components.StatusPill
import androidx.compose.foundation.BorderStroke
import com.example.ui.components.formatRelativeMillis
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
    var searchExpanded by remember { mutableStateOf(false) }
    var selectedPackageFilter by remember { mutableStateOf<String?>(null) }
    var sortMode by remember { mutableStateOf(AlertSortMode.NEWEST) }
    var showAppFilterMenu by remember { mutableStateOf(false) }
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

    val selectedAppLabel = remember(selectedPackageFilter, distinctApps) {
        if (selectedPackageFilter == null) "All Apps"
        else distinctApps.firstOrNull { it.key == selectedPackageFilter }?.value ?: "Filtered"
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
            AlertSortMode.NEWEST -> filtered.sortedByDescending { it.effectivePostedAtMillis }
            AlertSortMode.UNREAD -> filtered.sortedWith(
                compareBy<SyncedNotification> { it.read }
                    .thenByDescending { it.effectivePostedAtMillis }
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
        ParallelTabTopBar(
            title = "Alerts",
            subtitle = if (unreadCount > 0) "$unreadCount unread" else null,
            actions = {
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
                IconButton(
                    onClick = {
                        if (searchExpanded && searchQuery.isNotEmpty()) {
                            searchQuery = ""
                        }
                        searchExpanded = !searchExpanded
                    },
                    modifier = Modifier.testTag("toggle_alerts_search_button"),
                ) {
                    Icon(
                        imageVector = if (searchExpanded) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (searchExpanded) "Close search" else "Search alerts",
                    )
                }
                IconButton(
                    onClick = { showAppRulesSheet = true },
                    modifier = Modifier.testTag("open_app_sync_filters_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Per-app alert controls",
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
            },
        )

        AnimatedVisibility(visible = searchExpanded || searchQuery.isNotEmpty()) {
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
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("notifications_search_input"),
            )
        }

        // Single clean control row: Sort chips + compact App filter dropdown
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(AlertSortMode.entries, key = { it.name }) { mode ->
                FilterChip(
                    selected = sortMode == mode,
                    onClick = { sortMode = mode },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("alerts_sort_${mode.name.lowercase()}"),
                )
            }
            if (distinctApps.isNotEmpty()) {
                item(key = "app_filter_dropdown") {
                    Box {
                        FilterChip(
                            selected = selectedPackageFilter != null,
                            onClick = { showAppFilterMenu = true },
                            label = { Text(selectedAppLabel) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.ArrowDropDown,
                                    contentDescription = "Filter by app",
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            modifier = Modifier.testTag("notif_filter_dropdown"),
                        )
                        DropdownMenu(
                            expanded = showAppFilterMenu,
                            onDismissRequest = { showAppFilterMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("All Apps") },
                                leadingIcon = if (selectedPackageFilter == null) {
                                    { Icon(Icons.Filled.Check, contentDescription = null) }
                                } else null,
                                onClick = {
                                    selectedPackageFilter = null
                                    showAppFilterMenu = false
                                },
                            )
                            HorizontalDivider()
                            distinctApps.forEach { (pkg, appName) ->
                                val mode = ruleByPackage[pkg]?.parsedAlertMode ?: AppAlertMode.ON
                                val suffix = when (mode) {
                                    AppAlertMode.ON -> ""
                                    AppAlertMode.SILENT -> " (Silent)"
                                    AppAlertMode.OFF -> " (Off)"
                                }
                                DropdownMenuItem(
                                    text = { Text("$appName$suffix") },
                                    leadingIcon = if (selectedPackageFilter == pkg) {
                                        { Icon(Icons.Filled.Check, contentDescription = null) }
                                    } else null,
                                    onClick = {
                                        selectedPackageFilter = pkg
                                        showAppFilterMenu = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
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

@Composable
private fun AppGroupHeaderCard(
    appName: String,
    packageName: String,
    count: Int,
    alertMode: AppAlertMode,
    onChangeMode: (AppAlertMode) -> Unit,
    onRequestClear: () -> Unit,
) {
    var modeMenuOpen by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_group_header_$packageName"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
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
                Text(
                    text = "$appName ($count)",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = alertMode.description,
                    style = BridgeMonoSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                FilterChip(
                    selected = alertMode == AppAlertMode.ON,
                    onClick = { modeMenuOpen = true },
                    label = { Text(alertMode.label) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = "Change $appName alert mode",
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.testTag("group_mode_picker_$packageName"),
                )
                DropdownMenu(
                    expanded = modeMenuOpen,
                    onDismissRequest = { modeMenuOpen = false },
                ) {
                    AppAlertMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text("${mode.label} — ${mode.description}") },
                            leadingIcon = if (alertMode == mode) {
                                { Icon(Icons.Filled.Check, contentDescription = null) }
                            } else null,
                            onClick = {
                                modeMenuOpen = false
                                onChangeMode(mode)
                            },
                        )
                    }
                }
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

    Surface(
        color = if (!notif.read) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
        },
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (!notif.read) 1.dp else 0.75.dp,
            color = if (!notif.read) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("notif_card_${notif.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        ) {
            if (showAppBadge) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .padding(top = 2.dp, end = 12.dp)
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (appAlertMode == AppAlertMode.SILENT) {
                                MaterialTheme.colorScheme.surfaceVariant
                            } else if (!notif.read) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            }
                        ),
                ) {
                    Text(
                        text = notif.appName.ifBlank { "A" }.take(2).uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (appAlertMode == AppAlertMode.SILENT || notif.read) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (showAppBadge) {
                        Text(
                            text = notif.appName.ifBlank { "App" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (appAlertMode == AppAlertMode.SILENT) {
                            StatusPill(
                                label = "Silent",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (!notif.read) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (!notif.read) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Text(
                        text = formatRelativeMillis(notif.effectivePostedAtMillis, notif.postedAt),
                        style = BridgeMonoSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (showAppBadge) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (!notif.read) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                LinkifiedText(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    linkColor = MaterialTheme.colorScheme.primary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = notif.sourceDeviceName.ifBlank { "Paired Phone" },
                    style = BridgeMonoSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_notif_${notif.id}"),
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete notification",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    modifier = Modifier.size(20.dp),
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
