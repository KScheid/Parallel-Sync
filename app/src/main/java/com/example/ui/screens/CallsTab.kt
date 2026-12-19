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
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.BorderStroke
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
import com.example.data.model.CallDirectionType
import com.example.data.model.SyncedCallLog
import com.example.data.model.UiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ParallelTabTopBar
import com.example.ui.components.StatusPill
import com.example.ui.theme.BridgeMonoSmall
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.SecretKey

private enum class CallFilter(val label: String) {
    ALL("All"),
    MISSED("Missed"),
    INCOMING("Incoming"),
    OUTGOING("Outgoing"),
}

@Composable
fun CallsTab(
    callLogsState: UiState<List<SyncedCallLog>>,
    e2eeKey: SecretKey?,
    canSyncLocalCalls: Boolean,
    onSyncLocalCalls: () -> Unit,
    onMarkCallRead: (String) -> Unit,
    onMarkAllCallsRead: () -> Unit,
    onDeleteCall: (String) -> Unit,
    onClearAllCalls: () -> Unit,
    onTextNumber: (phoneNumber: String, contactName: String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf(CallFilter.ALL) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    val allCalls = (callLogsState as? UiState.Success)?.data.orEmpty()
    val unreadMissedCount = remember(allCalls) {
        allCalls.count { !it.read && it.parsedCallType == CallDirectionType.MISSED }
    }

    val filteredCalls = remember(allCalls, searchQuery, activeFilter, e2eeKey) {
        allCalls.filter { call ->
            val type = call.parsedCallType
            val matchesFilter = when (activeFilter) {
                CallFilter.ALL -> true
                CallFilter.MISSED -> type == CallDirectionType.MISSED || type == CallDirectionType.REJECTED
                CallFilter.INCOMING -> type == CallDirectionType.INCOMING
                CallFilter.OUTGOING -> type == CallDirectionType.OUTGOING
            }
            if (!matchesFilter) return@filter false
            if (searchQuery.isBlank()) return@filter true
            val name = BridgeCrypto.decrypt(call.encryptedContactName, e2eeKey).orEmpty()
            val number = BridgeCrypto.decrypt(call.encryptedPhoneNumber, e2eeKey).orEmpty()
            name.contains(searchQuery, ignoreCase = true) ||
                number.contains(searchQuery, ignoreCase = true) ||
                call.sourceDeviceName.contains(searchQuery, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ParallelTabTopBar(
            title = "Calls",
            subtitle = if (unreadMissedCount > 0) "$unreadMissedCount missed" else "Encrypted call log",
            actions = {
                if (unreadMissedCount > 0) {
                    IconButton(
                        onClick = onMarkAllCallsRead,
                        modifier = Modifier.testTag("mark_all_calls_read_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DoneAll,
                            contentDescription = "Mark missed calls as read",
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
                    modifier = Modifier.testTag("toggle_calls_search_button"),
                ) {
                    Icon(
                        imageVector = if (searchExpanded) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (searchExpanded) "Close search" else "Search calls",
                    )
                }
                if (canSyncLocalCalls || allCalls.isNotEmpty()) {
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("calls_more_actions_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More call actions",
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                        ) {
                            if (canSyncLocalCalls) {
                                DropdownMenuItem(
                                    text = { Text("Sync this phone's calls") },
                                    leadingIcon = { Icon(Icons.Filled.Sync, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onSyncLocalCalls()
                                    },
                                )
                            }
                            if (allCalls.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Clear all call history", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.DeleteSweep,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showClearAllConfirm = true
                                    },
                                )
                            }
                        }
                    }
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
                placeholder = { Text("Search caller or number") },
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
                    .testTag("calls_search_input"),
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(CallFilter.entries, key = { it.name }) { filter ->
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { activeFilter = filter },
                    label = { Text(filter.label) },
                    modifier = Modifier.testTag("calls_filter_${filter.name.lowercase()}"),
                )
            }
        }

        when (callLogsState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> {
                EmptyStatePanel(
                    icon = Icons.Filled.Call,
                    title = "Couldn't load call history",
                    description = callLogsState.message,
                )
            }
            is UiState.Success -> {
                if (filteredCalls.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Filled.Call,
                        title = stringResource(R.string.empty_calls_title),
                        description = if (allCalls.isEmpty()) {
                            stringResource(R.string.empty_calls_body)
                        } else {
                            "No calls match your current search or filter."
                        },
                        actionLabel = if (allCalls.isEmpty() && canSyncLocalCalls) "Sync This Phone's Calls" else null,
                        onActionClick = if (allCalls.isEmpty() && canSyncLocalCalls) onSyncLocalCalls else null,
                        actionTestTag = "empty_sync_calls_button",
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filteredCalls, key = { it.id }) { call ->
                            CallLogCard(
                                call = call,
                                e2eeKey = e2eeKey,
                                onMarkRead = { onMarkCallRead(call.id) },
                                onDelete = { onDeleteCall(call.id) },
                                onTextNumber = onTextNumber,
                            )
                        }
                        item(key = "calls_enc_footer") {
                            Text(
                                text = "Caller names and phone numbers are encrypted.",
                                style = BridgeMonoSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text("Clear all call history?") },
            text = { Text("This deletes all synced calls from Parallel across your paired phones. It won't delete calls from your phone's own dialer.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllConfirm = false
                        onClearAllCalls()
                    }
                ) {
                    Text("Clear All", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun CallLogCard(
    call: SyncedCallLog,
    e2eeKey: SecretKey?,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit,
    onTextNumber: (phoneNumber: String, contactName: String) -> Unit,
) {
    val contactName = BridgeCrypto.decryptOrPlaceholder(call.encryptedContactName, e2eeKey)
    val phoneNumber = BridgeCrypto.decryptOrPlaceholder(call.encryptedPhoneNumber, e2eeKey)
    val type = call.parsedCallType
    val isUnreadMissed = !call.read && type == CallDirectionType.MISSED

    val (icon, tint, pillBg, pillFg) = when (type) {
        CallDirectionType.MISSED -> Quad(
            Icons.AutoMirrored.Filled.CallMissed,
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        CallDirectionType.REJECTED, CallDirectionType.BLOCKED -> Quad(
            Icons.Filled.Block,
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        CallDirectionType.OUTGOING -> Quad(
            Icons.AutoMirrored.Filled.CallMade,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        CallDirectionType.VOICEMAIL -> Quad(
            Icons.Filled.Voicemail,
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        CallDirectionType.INCOMING -> Quad(
            Icons.AutoMirrored.Filled.CallReceived,
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }

    Surface(
        color = if (isUnreadMissed) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (isUnreadMissed) 1.dp else 0.75.dp,
            color = if (isUnreadMissed) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.3f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (isUnreadMissed) onMarkRead()
            }
            .testTag("call_log_card_${call.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(pillBg.copy(alpha = 0.65f)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = type.label,
                    tint = tint,
                    modifier = Modifier.size(19.dp),
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = contactName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isUnreadMissed) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isUnreadMissed) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error)
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = formatCallTimestamp(call.callTimestampMillis),
                        style = BridgeMonoSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = buildString {
                        append(type.label)
                        if (phoneNumber.isNotBlank() && phoneNumber != contactName) {
                            append(" • ")
                            append(phoneNumber)
                        }
                        if (call.durationSeconds > 0L) {
                            val mins = call.durationSeconds / 60L
                            val secs = call.durationSeconds % 60L
                            append(if (mins > 0L) " • ${mins}m ${secs}s" else " • ${secs}s")
                        }
                    },
                    style = BridgeMonoSmall,
                    color = if (isUnreadMissed) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (call.sourceDeviceName.isNotBlank()) {
                    Text(
                        text = call.sourceDeviceName,
                        style = BridgeMonoSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val canText = phoneNumber.any { it.isDigit() }
            if (canText) {
                IconButton(
                    onClick = {
                        if (isUnreadMissed) onMarkRead()
                        onTextNumber(phoneNumber, contactName)
                    },
                    modifier = Modifier.testTag("text_caller_${call.id}"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = "Send text message to $contactName",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_call_${call.id}"),
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete call entry",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private fun formatCallMeta(
    callTimestampMillis: Long,
    durationSeconds: Long,
    sourceDeviceName: String,
): String {
    val timeText = formatCallTimestamp(callTimestampMillis)
    val durationText = if (durationSeconds > 0L) {
        val mins = durationSeconds / 60L
        val secs = durationSeconds % 60L
        if (mins > 0L) " • ${mins}m ${secs}s" else " • ${secs}s"
    } else ""
    val deviceText = if (sourceDeviceName.isNotBlank()) " • $sourceDeviceName" else ""
    return "$timeText$durationText$deviceText"
}

private fun formatCallTimestamp(millis: Long): String {
    if (millis <= 0L) return "Recent"
    val diff = System.currentTimeMillis() - millis
    val date = Date(millis)
    return when {
        diff < 60_000L -> "Just now"
        diff < 3_600_000L -> "${(diff / 60_000L).coerceAtLeast(1)}m ago"
        diff < 86_400_000L -> SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)
        else -> SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(date)
    }
}
