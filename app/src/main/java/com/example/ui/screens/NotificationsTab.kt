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
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.NotificationsPaused
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.crypto.BridgeCrypto
import com.example.data.model.AppSyncRule
import com.example.data.model.SyncedNotification
import com.example.data.model.UiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.formatRelativeTimestamp
import com.example.ui.theme.BridgeMonoSmall
import javax.crypto.SecretKey

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsTab(
    notificationsState: UiState<List<SyncedNotification>>,
    appSyncRulesState: UiState<List<AppSyncRule>>,
    e2eeKey: SecretKey?,
    onToggleAppSync: (packageName: String, appName: String, enabled: Boolean) -> Unit,
    onMarkNotificationRead: (String) -> Unit,
    onDeleteNotification: (String) -> Unit,
    onClearAppNotifications: (packageName: String, appName: String) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedPackageFilter by remember { mutableStateOf<String?>(null) }
    var showAppRulesSheet by remember { mutableStateOf(false) }

    val allNotifications = (notificationsState as? UiState.Success)?.data.orEmpty()
    val appRules = (appSyncRulesState as? UiState.Success)?.data.orEmpty()
    val ruleByPackage = remember(appRules) { appRules.associateBy { it.packageName } }

    // Distinct apps sorted alphabetically by app name
    val distinctApps = remember(allNotifications, appRules) {
        val map = LinkedHashMap<String, String>()
        appRules.forEach { map[it.packageName] = it.appName }
        allNotifications.forEach { map.putIfAbsent(it.packageName, it.appName) }
        map.entries.sortedBy { it.value.lowercase() }
    }

    // Filtered notifications grouped & sorted by App Name
    val groupedByApp = remember(allNotifications, searchQuery, selectedPackageFilter, e2eeKey) {
        allNotifications
            .filter { notif ->
                val matchesApp = selectedPackageFilter == null || notif.packageName == selectedPackageFilter
                val decryptedTitle = BridgeCrypto.decrypt(notif.encryptedTitle, e2eeKey).orEmpty()
                val decryptedBody = BridgeCrypto.decrypt(notif.encryptedBody, e2eeKey).orEmpty()
                val matchesQuery = searchQuery.isBlank() ||
                    notif.appName.contains(searchQuery, ignoreCase = true) ||
                    decryptedTitle.contains(searchQuery, ignoreCase = true) ||
                    decryptedBody.contains(searchQuery, ignoreCase = true)
                matchesApp && matchesQuery
            }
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
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Notification History",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Sorted by app • Toggle syncing per app anytime",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = { showAppRulesSheet = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("open_app_sync_filters_button"),
            ) {
                Icon(Icons.Filled.Tune, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Per-App (${appRules.size})")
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

        if (distinctApps.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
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
                    val enabled = ruleByPackage[pkg]?.syncEnabled ?: true
                    FilterChip(
                        selected = selectedPackageFilter == pkg,
                        onClick = {
                            selectedPackageFilter = if (selectedPackageFilter == pkg) null else pkg
                        },
                        label = { Text(if (enabled) appName else "$appName (Off)") },
                        leadingIcon = if (!enabled) {
                            {
                                Icon(
                                    Icons.Filled.NotificationsOff,
                                    contentDescription = "Sync muted",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else null,
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(10.dp))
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
                    title = "Unable to load notifications",
                    description = notificationsState.message,
                )
            }
            is UiState.Success -> {
                if (groupedByApp.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Filled.Apps,
                        title = if (searchQuery.isNotBlank() || selectedPackageFilter != null) {
                            "No matching notifications"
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
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        groupedByApp.forEach { (packageName, itemsForApp) ->
                            val appName = itemsForApp.first().appName
                            val syncEnabled = ruleByPackage[packageName]?.syncEnabled ?: true

                            item(key = "header_$packageName") {
                                AppGroupHeaderCard(
                                    appName = appName,
                                    packageName = packageName,
                                    count = itemsForApp.size,
                                    syncEnabled = syncEnabled,
                                    onToggleSync = { enabled ->
                                        onToggleAppSync(packageName, appName, enabled)
                                    },
                                    onClearHistory = {
                                        onClearAppNotifications(packageName, appName)
                                    },
                                )
                            }

                            items(itemsForApp, key = { it.id }) { notif ->
                                SyncedNotificationCard(
                                    notif = notif,
                                    e2eeKey = e2eeKey,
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
            appRules = appRules,
            onToggleAppSync = onToggleAppSync,
            onDismiss = { showAppRulesSheet = false },
        )
    }
}

@Composable
private fun AppGroupHeaderCard(
    appName: String,
    packageName: String,
    count: Int,
    syncEnabled: Boolean,
    onToggleSync: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_group_header_$packageName"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (syncEnabled) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
            ) {
                Text(
                    text = appName.take(2).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (syncEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
                    text = if (syncEnabled) "Syncing enabled" else "Syncing turned off for this app",
                    style = BridgeMonoSmall,
                    color = if (syncEnabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                )
            }
            IconButton(
                onClick = onClearHistory,
                modifier = Modifier.testTag("clear_app_notifs_$packageName"),
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteSweep,
                    contentDescription = "Clear notifications for $appName",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = syncEnabled,
                onCheckedChange = onToggleSync,
                modifier = Modifier.testTag("toggle_app_sync_$packageName"),
            )
        }
    }
}

@Composable
private fun SyncedNotificationCard(
    notif: SyncedNotification,
    e2eeKey: SecretKey?,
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
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = formatRelativeTimestamp(notif.postedAt),
                        style = BridgeMonoSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
    appRules: List<AppSyncRule>,
    onToggleAppSync: (packageName: String, appName: String, enabled: Boolean) -> Unit,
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
                text = "Per-App Notification Sync",
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Turn off syncing for noisy apps on your sending device. Changes apply immediately across your linked phones.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(14.dp))

            if (appRules.isEmpty()) {
                Text(
                    text = "Apps appear here automatically as notifications sync from your sending phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(appRules, key = { it.id }) { rule ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rule.appName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${rule.packageName} • ${rule.notificationCount} synced",
                                    style = BridgeMonoSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = rule.syncEnabled,
                                onCheckedChange = { enabled ->
                                    onToggleAppSync(rule.packageName, rule.appName, enabled)
                                },
                                modifier = Modifier.testTag("sheet_toggle_app_${rule.id}"),
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}
