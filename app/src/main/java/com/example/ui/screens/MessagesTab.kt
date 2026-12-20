package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.data.LocalDeviceSettings
import com.example.data.model.DeviceProfile
import com.example.data.model.DispatchStatus
import com.example.data.model.MessageDirection
import com.example.data.model.MessageThread
import com.example.data.model.SyncedMessage
import com.example.data.model.UiState
import com.example.ui.ThreadFilter
import com.example.ui.VaultStatus
import com.example.ui.components.E2eeBadge
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.LinkifiedText
import com.example.ui.components.ParallelTabTopBar
import com.example.ui.components.StatusPill
import com.example.ui.components.contactInitials
import com.example.ui.components.formatClockMillis
import com.example.ui.components.formatRelativeMillis
import com.example.ui.theme.BridgeMonoBody
import com.example.ui.theme.BridgeMonoSmall
import javax.crypto.SecretKey

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesTab(
    threadsState: UiState<List<MessageThread>>,
    selectedThreadId: String?,
    selectedThreadMessagesState: UiState<List<SyncedMessage>>,
    devices: List<DeviceProfile>,
    localSettings: LocalDeviceSettings,
    e2eeKey: SecretKey?,
    vaultStatus: VaultStatus,
    draftRecipient: Pair<String, String>? = null,
    onConsumeDraftRecipient: () -> Unit = {},
    onSelectThread: (String?) -> Unit,
    onMarkAllThreadsRead: () -> Unit,
    onSendRemoteSms: (phoneNumber: String, contactName: String, body: String, targetDeviceId: String) -> Unit,
    onDeleteThread: (threadId: String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ThreadFilter.ALL) }
    var showNewChatSheet by remember { mutableStateOf(false) }
    var draftPhone by remember { mutableStateOf("") }
    var draftName by remember { mutableStateOf("") }

    LaunchedEffect(draftRecipient) {
        val pair = draftRecipient
        if (pair != null) {
            draftPhone = pair.first
            draftName = pair.second
            showNewChatSheet = true
            onConsumeDraftRecipient()
        }
    }

    val threads = (threadsState as? UiState.Success)?.data.orEmpty()
    val bridgeDevices = remember(devices, localSettings.deviceId) {
        devices.filter { it.id != localSettings.deviceId && it.parsedSyncMode.canActAsBridge }
    }
    val preferredBridge = bridgeDevices.firstOrNull { it.liveSyncActive } ?: bridgeDevices.firstOrNull()

    val selectedThread = remember(threads, selectedThreadId) {
        threads.firstOrNull { it.id == selectedThreadId }
    }

    val filteredThreads = remember(threads, searchQuery, activeFilter, e2eeKey) {
        threads.filter { thread ->
            val decryptedName = BridgeCrypto.decrypt(thread.encryptedContactName, e2eeKey).orEmpty()
            val decryptedPreview = BridgeCrypto.decrypt(thread.encryptedLastPreview, e2eeKey).orEmpty()
            val matchesQuery = searchQuery.isBlank() ||
                thread.phoneNumber.contains(searchQuery, ignoreCase = true) ||
                decryptedName.contains(searchQuery, ignoreCase = true) ||
                decryptedPreview.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (activeFilter) {
                ThreadFilter.ALL -> true
                ThreadFilter.UNREAD -> thread.unreadCount > 0L
                ThreadFilter.SENDING -> thread.pendingReplyCount > 0L
            }
            matchesQuery && matchesFilter
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 720.dp

        if (isExpanded) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(0.42f).fillMaxHeight()) {
                    ChatThreadListPane(
                        threadsState = threadsState,
                        filteredThreads = filteredThreads,
                        selectedThreadId = selectedThreadId,
                        preferredBridgeName = preferredBridge?.name,
                        e2eeKey = e2eeKey,
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        activeFilter = activeFilter,
                        onFilterChange = { activeFilter = it },
                        hasUnreadThreads = threads.any { it.unreadCount > 0L },
                        onMarkAllThreadsRead = onMarkAllThreadsRead,
                        onOpenSettings = onOpenSettings,
                        onSelectThread = onSelectThread,
                        onOpenNewChat = {
                            draftPhone = ""
                            draftName = ""
                            showNewChatSheet = true
                        },
                    )
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(modifier = Modifier.weight(0.58f).fillMaxHeight()) {
                    if (selectedThread != null) {
                        PhoneNumberChatScreen(
                            thread = selectedThread,
                            messagesState = selectedThreadMessagesState,
                            preferredBridge = preferredBridge,
                            e2eeKey = e2eeKey,
                            e2eeUnlocked = vaultStatus == VaultStatus.UNLOCKED,
                            showBackButton = false,
                            onBack = { onSelectThread(null) },
                            onSendReply = { body ->
                                val decryptedName = BridgeCrypto.decrypt(selectedThread.encryptedContactName, e2eeKey)
                                    ?.ifBlank { selectedThread.phoneNumber } ?: selectedThread.phoneNumber
                                onSendRemoteSms(
                                    selectedThread.phoneNumber,
                                    decryptedName,
                                    body,
                                    preferredBridge?.id.orEmpty(),
                                )
                            },
                            onDeleteThread = onDeleteThread,
                        )
                    } else {
                        EmptyStatePanel(
                            icon = Icons.AutoMirrored.Filled.Chat,
                            title = "Select a phone number",
                            description = "Pick any synced SMS conversation to chat remotely through your paired phone.",
                        )
                    }
                }
            }
        } else {
            if (selectedThread != null) {
                BackHandler { onSelectThread(null) }
                PhoneNumberChatScreen(
                    thread = selectedThread,
                    messagesState = selectedThreadMessagesState,
                    preferredBridge = preferredBridge,
                    e2eeKey = e2eeKey,
                    e2eeUnlocked = vaultStatus == VaultStatus.UNLOCKED,
                    showBackButton = true,
                    onBack = { onSelectThread(null) },
                    onSendReply = { body ->
                        val decryptedName = BridgeCrypto.decrypt(selectedThread.encryptedContactName, e2eeKey)
                            ?.ifBlank { selectedThread.phoneNumber } ?: selectedThread.phoneNumber
                        onSendRemoteSms(
                            selectedThread.phoneNumber,
                            decryptedName,
                            body,
                            preferredBridge?.id.orEmpty(),
                        )
                    },
                    onDeleteThread = onDeleteThread,
                )
            } else {
                ChatThreadListPane(
                    threadsState = threadsState,
                    filteredThreads = filteredThreads,
                    selectedThreadId = selectedThreadId,
                    preferredBridgeName = preferredBridge?.name,
                    e2eeKey = e2eeKey,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    activeFilter = activeFilter,
                    onFilterChange = { activeFilter = it },
                    hasUnreadThreads = threads.any { it.unreadCount > 0L },
                    onMarkAllThreadsRead = onMarkAllThreadsRead,
                    onOpenSettings = onOpenSettings,
                    onSelectThread = onSelectThread,
                    onOpenNewChat = {
                        draftPhone = ""
                        draftName = ""
                        showNewChatSheet = true
                    },
                )
            }
        }
    }

    if (showNewChatSheet) {
        NewRemoteSmsSheet(
            preferredBridge = preferredBridge,
            bridgeDevices = bridgeDevices,
            initialPhone = draftPhone,
            initialName = draftName,
            onDismiss = {
                showNewChatSheet = false
                draftPhone = ""
                draftName = ""
            },
            onSend = { phoneNumber, contactName, body, targetId ->
                onSendRemoteSms(phoneNumber, contactName, body, targetId)
                showNewChatSheet = false
                draftPhone = ""
                draftName = ""
            },
        )
    }
}

@Composable
private fun ChatThreadListPane(
    threadsState: UiState<List<MessageThread>>,
    filteredThreads: List<MessageThread>,
    selectedThreadId: String?,
    preferredBridgeName: String?,
    e2eeKey: SecretKey?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    activeFilter: ThreadFilter,
    onFilterChange: (ThreadFilter) -> Unit,
    hasUnreadThreads: Boolean,
    onMarkAllThreadsRead: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectThread: (String) -> Unit,
    onOpenNewChat: () -> Unit,
) {
    var searchExpanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            ParallelTabTopBar(
                title = "Chats",
                subtitle = if (preferredBridgeName != null) "Sending via $preferredBridgeName" else null,
                actions = {
                    if (hasUnreadThreads) {
                        IconButton(
                            onClick = onMarkAllThreadsRead,
                            modifier = Modifier.testTag("mark_all_chats_read_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DoneAll,
                                contentDescription = "Mark all chats as read",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (searchExpanded && searchQuery.isNotEmpty()) {
                                onSearchQueryChange("")
                            }
                            searchExpanded = !searchExpanded
                        },
                        modifier = Modifier.testTag("toggle_chats_search_button"),
                    ) {
                        Icon(
                            imageVector = if (searchExpanded) Icons.Filled.Close else Icons.Filled.Search,
                            contentDescription = if (searchExpanded) "Close search" else "Search chats",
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
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search phone numbers or messages") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("messages_search_input"),
                )
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ThreadFilter.entries) { filter ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { onFilterChange(filter) },
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}"),
                    )
                }
            }

            when (threadsState) {
                is UiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    EmptyStatePanel(
                        icon = Icons.Filled.MarkChatUnread,
                        title = "Sync temporarily unavailable",
                        description = threadsState.message,
                    )
                }
                is UiState.Success -> {
                    if (filteredThreads.isEmpty()) {
                        EmptyStatePanel(
                            icon = Icons.AutoMirrored.Filled.Chat,
                            title = if (searchQuery.isNotBlank() || activeFilter != ThreadFilter.ALL) {
                                "No matching chats"
                            } else {
                                stringResource(R.string.empty_messages_title)
                            },
                            description = if (searchQuery.isNotBlank() || activeFilter != ThreadFilter.ALL) {
                                "Try clearing your search or switching back to All chats."
                            } else {
                                stringResource(R.string.empty_messages_body)
                            },
                            actionLabel = if (searchQuery.isBlank() && activeFilter == ThreadFilter.ALL) {
                                stringResource(R.string.action_new_chat)
                            } else null,
                            onActionClick = onOpenNewChat,
                            actionTestTag = "empty_new_chat_button",
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 4.dp,
                                bottom = 92.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(filteredThreads, key = { it.id }) { thread ->
                                ChatThreadCard(
                                    thread = thread,
                                    e2eeKey = e2eeKey,
                                    isSelected = thread.id == selectedThreadId,
                                    onClick = { onSelectThread(thread.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = onOpenNewChat,
            icon = { Icon(Icons.Filled.AddComment, contentDescription = null) },
            text = { Text(stringResource(R.string.action_new_chat)) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("new_chat_fab"),
        )
    }
}

@Composable
private fun ChatThreadCard(
    thread: MessageThread,
    e2eeKey: SecretKey?,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val displayName = remember(thread.encryptedContactName, thread.phoneNumber, e2eeKey) {
        BridgeCrypto.decrypt(thread.encryptedContactName, e2eeKey)
            ?.ifBlank { thread.phoneNumber } ?: thread.phoneNumber
    }
    val preview = remember(thread.encryptedLastPreview, e2eeKey) {
        BridgeCrypto.decryptOrPlaceholder(thread.encryptedLastPreview, e2eeKey)
    }

    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (isSelected || thread.unreadCount > 0L) 1.dp else 0.75.dp,
            color = when {
                isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                thread.unreadCount > 0L -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("thread_card_${thread.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (thread.unreadCount > 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        }
                    ),
            ) {
                Text(
                    text = contactInitials(displayName, thread.phoneNumber),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (thread.unreadCount > 0L) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (thread.unreadCount > 0L) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = formatRelativeMillis(
                            millis = thread.effectiveLastMessageAtMillis,
                            fallback = thread.updatedAt ?: thread.createdAt,
                        ),
                        style = BridgeMonoSmall,
                        color = if (thread.unreadCount > 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (thread.parsedLastDirection == MessageDirection.OUTGOING_REPLY) {
                            "You: $preview"
                        } else preview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (thread.unreadCount > 0L) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (thread.unreadCount > 0L) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = if (thread.unreadCount > 99L) "99+" else thread.unreadCount.toString(),
                                style = BridgeMonoSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }

                if (thread.pendingReplyCount > 0L) {
                    Spacer(modifier = Modifier.height(5.dp))
                    StatusPill(
                        label = "Sending via SIM",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun PhoneNumberChatScreen(
    thread: MessageThread,
    messagesState: UiState<List<SyncedMessage>>,
    preferredBridge: DeviceProfile?,
    e2eeKey: SecretKey?,
    e2eeUnlocked: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onSendReply: (body: String) -> Unit,
    onDeleteThread: (threadId: String) -> Unit,
) {
    var replyText by remember(thread.id) { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val displayName = remember(thread.encryptedContactName, thread.phoneNumber, e2eeKey) {
        BridgeCrypto.decrypt(thread.encryptedContactName, e2eeKey)
            ?.ifBlank { thread.phoneNumber } ?: thread.phoneNumber
    }
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Chat App Top Bar for this phone number
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            ) {
                if (showBackButton) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("thread_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to chats",
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(8.dp))
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Text(
                        text = contactInitials(displayName, thread.phoneNumber),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(thread.phoneNumber)
                            if (preferredBridge != null) {
                                append(" • via ")
                                append(preferredBridge.name)
                            }
                        },
                        style = BridgeMonoBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                E2eeBadge(unlocked = e2eeUnlocked)

                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.testTag("thread_delete_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete chat",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Chat Message Stream
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (messagesState) {
                is UiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                is UiState.Error -> {
                    EmptyStatePanel(
                        icon = Icons.Filled.MarkChatUnread,
                        title = "Unable to load chat",
                        description = messagesState.message,
                    )
                }
                is UiState.Success -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        item {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.EnhancedEncryption,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = "Synced message text is encrypted. Phone numbers aren't.",
                                            style = BridgeMonoSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        items(messages, key = { it.id }) { msg ->
                            EncryptedChatBubble(
                                message = msg,
                                e2eeKey = e2eeKey,
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Chat App Composer Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                OutlinedTextField(
                    value = replyText,
                    onValueChange = { if (it.length <= 2000) replyText = it },
                    placeholder = {
                        Text(
                            when {
                                !e2eeUnlocked -> "Unlock passphrase to reply..."
                                preferredBridge != null -> "Text via ${preferredBridge.name} (encrypted)..."
                                else -> "No paired sending phone connected"
                            }
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reply_text_input"),
                )

                IconButton(
                    onClick = {
                        val trimmed = replyText.trim()
                        if (trimmed.isNotEmpty()) {
                            onSendReply(trimmed)
                            replyText = ""
                        }
                    },
                    enabled = replyText.isNotBlank() && e2eeUnlocked,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (replyText.isNotBlank() && e2eeUnlocked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                        .testTag("send_reply_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send encrypted SMS reply",
                        tint = if (replyText.isNotBlank() && e2eeUnlocked) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete chat?") },
            text = { Text("This deletes the synced conversation for $displayName (${thread.phoneNumber}) from Parallel.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteThread(thread.id)
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun EncryptedChatBubble(
    message: SyncedMessage,
    e2eeKey: SecretKey?,
) {
    val isOutgoing = message.parsedDirection == MessageDirection.OUTGOING_REPLY
    val decryptedBody = remember(message.encryptedBody, e2eeKey) {
        BridgeCrypto.decryptOrPlaceholder(message.encryptedBody, e2eeKey)
    }
    val bubbleColor = if (isOutgoing) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val textColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Column(
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Surface(
            color = bubbleColor,
            contentColor = textColor,
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isOutgoing) 20.dp else 4.dp,
                bottomEnd = if (isOutgoing) 4.dp else 20.dp,
            ),
            modifier = Modifier.widthIn(max = 310.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                LinkifiedText(
                    text = decryptedBody,
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor,
                    linkColor = if (isOutgoing) textColor else MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = formatClockMillis(
                            millis = message.effectiveSentAtMillis,
                            fallback = message.createdAt,
                        ),
                        style = BridgeMonoSmall,
                        color = textColor.copy(alpha = 0.78f),
                    )
                    if (isOutgoing) {
                        val (icon, desc) = when (message.parsedDispatchStatus) {
                            DispatchStatus.DISPATCHED -> Icons.Filled.DoneAll to "Sent by paired phone"
                            DispatchStatus.PENDING_DISPATCH -> Icons.Filled.Schedule to "Sending via paired phone"
                            DispatchStatus.FAILED -> Icons.Filled.ErrorOutline to "Send failed"
                            DispatchStatus.SYNCED -> Icons.Filled.Check to "Synced"
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = desc,
                            tint = if (message.parsedDispatchStatus == DispatchStatus.FAILED) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                textColor.copy(alpha = 0.85f)
                            },
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        if (isOutgoing && message.statusNote.isNotBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = message.statusNote,
                style = BridgeMonoSmall,
                color = if (message.parsedDispatchStatus == DispatchStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewRemoteSmsSheet(
    preferredBridge: DeviceProfile?,
    bridgeDevices: List<DeviceProfile>,
    initialPhone: String = "",
    initialName: String = "",
    onDismiss: () -> Unit,
    onSend: (phoneNumber: String, contactName: String, body: String, targetDeviceId: String) -> Unit,
) {
    var phoneNumber by remember(initialPhone) { mutableStateOf(initialPhone) }
    var contactName by remember(initialName) { mutableStateOf(initialName) }
    var body by remember { mutableStateOf("") }
    var selectedTargetId by remember(preferredBridge) { mutableStateOf(preferredBridge?.id.orEmpty()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "New Encrypted SMS Chat",
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Start a text conversation with any phone number. The message text is encrypted until it reaches your paired phone, which sends it as a regular SMS.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (bridgeDevices.isEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No paired sending phone is linked yet. Your text will stay queued until a phone with SMS permission connects.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            } else if (bridgeDevices.size > 1) {
                Spacer(modifier = Modifier.height(12.dp))
                Text("Send through device:", style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 6.dp),
                ) {
                    items(bridgeDevices, key = { it.id }) { dev ->
                        FilterChip(
                            selected = selectedTargetId == dev.id,
                            onClick = { selectedTargetId = dev.id },
                            label = { Text(dev.name) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = phoneNumber,
                onValueChange = { if (it.length <= 32) phoneNumber = it },
                label = { Text("Phone Number") },
                placeholder = { Text("+1 555-0199") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("new_chat_phone_input"),
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = contactName,
                onValueChange = { if (it.length <= 80) contactName = it },
                label = { Text("Contact Name (Optional)") },
                placeholder = { Text("e.g., Jordan") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("new_chat_name_input"),
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = body,
                onValueChange = { if (it.length <= 2000) body = it },
                label = { Text("Message") },
                placeholder = { Text("Type your encrypted text message...") },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("new_chat_body_input"),
            )

            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = {
                    onSend(
                        phoneNumber.trim(),
                        contactName.trim().ifEmpty { phoneNumber.trim() },
                        body.trim(),
                        selectedTargetId,
                    )
                },
                enabled = phoneNumber.isNotBlank() && body.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("new_chat_send_button"),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Send Encrypted SMS")
            }
        }
    }
}
