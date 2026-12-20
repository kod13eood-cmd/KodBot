package com.kodbot.companion

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private sealed interface ChatsRow {
    data class Header(val key: String, val title: String, val count: Int) : ChatsRow
    data class Chat(val chat: ConversationRecord) : ChatsRow
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsScreen(
    connection: CompanionConnection,
    chats: List<ConversationRecord>,
    showHiddenBots: Boolean,
    showGroups: Boolean,
    loading: Boolean,
    selectedChatKey: String? = null,
    onSelectChat: (ConversationRecord) -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onCreateBot: () -> Unit,
    updateState: UpdateUiState,
    onInstallUpdate: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(ChatFilter.ALL) }
    var notificationsOpen by remember { mutableStateOf(false) }
    val visible = remember(chats, showHiddenBots, showGroups) {
        visibleFleetChats(chats, showHiddenBots, showGroups)
    }
    val counts = remember(chats, showHiddenBots, showGroups) {
        fleetFilterCounts(chats, showHiddenBots, showGroups)
    }
    val filtered = remember(chats, filter, showHiddenBots, showGroups) {
        filteredFleetChats(chats, filter, showHiddenBots, showGroups)
    }
    val attention = remember(chats, showHiddenBots, showGroups) { chatsNeedingAttention(chats) }
    val workingCount = visible.count { it.busy }

    val rows = remember(filtered, filter, attention) {
        buildList {
            if (filter != ChatFilter.ALL) {
                val title = when (filter) {
                    ChatFilter.WORKING -> "Working now"
                    ChatFilter.UNREAD -> "Unread"
                    ChatFilter.ROOMS -> "Rooms"
                    ChatFilter.ALL -> ""
                }
                if (filtered.isNotEmpty()) add(ChatsRow.Header("filter:${filter.name}", title, filtered.size))
                filtered.sortedWith(
                    compareByDescending<ConversationRecord> { it.unreadBadge }
                        .thenByDescending { it.pinned }
                        .thenByDescending { it.busy },
                ).forEach { add(ChatsRow.Chat(it)) }
            } else {
                val working = filtered.filter { it.busy }
                    .sortedWith(compareByDescending<ConversationRecord> { it.pinned }.thenBy { it.name.lowercase() })
                val rest = filtered.filterNot { it.busy }
                if (working.isNotEmpty()) {
                    add(ChatsRow.Header("working", "Working now", working.size))
                    working.forEach { add(ChatsRow.Chat(it)) }
                }
                val rooms = rest.filter { it.kind == "group" }.sortedBy { it.name.lowercase() }
                if (rooms.isNotEmpty()) {
                    add(ChatsRow.Header("rooms", "Rooms", rooms.size))
                    rooms.forEach { add(ChatsRow.Chat(it)) }
                }
                val bots = rest.filter { it.kind == "bot" }
                val namedTeams = bots.filter { !it.teamName.isNullOrBlank() }.groupBy { it.teamName.orEmpty() }.toSortedMap()
                namedTeams.forEach { (name, members) ->
                    add(ChatsRow.Header("team:$name", name, members.size))
                    members.sortedWith(compareByDescending<ConversationRecord> { it.pinned }.thenBy { it.name.lowercase() })
                        .forEach { add(ChatsRow.Chat(it)) }
                }
                val ungrouped = bots.filter { it.teamName.isNullOrBlank() }
                    .sortedWith(compareByDescending<ConversationRecord> { it.pinned }.thenBy { it.name.lowercase() })
                if (ungrouped.isNotEmpty()) {
                    val title = if (namedTeams.isNotEmpty() || rooms.isNotEmpty()) "Other bots" else "Bots"
                    add(ChatsRow.Header("ungrouped", title, ungrouped.size))
                    ungrouped.forEach { add(ChatsRow.Chat(it)) }
                }
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            tr("KodBot"),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                tr("Connected to ${connection.serverName}") +
                                    if (workingCount > 0) " · " + tr("$workingCount working now") else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(onClick = onSearch) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = tr("Search bots and messages"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { notificationsOpen = true }) {
                        Icon(
                            Icons.Filled.Notifications,
                            contentDescription = tr("Notifications"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                updateState.info?.let { update ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.11f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    tr("KodBot ${update.versionName} is available"),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (update.notes.isNotBlank()) {
                                    Text(
                                        update.notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (updateState.downloading) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Button(onClick = onInstallUpdate) { Text(tr("Update")) }
                            }
                        }
                    }
                }

                if (attention.isNotEmpty()) {
                    val first = attention.first()
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = kbWarningSurface(),
                        border = BorderStroke(1.dp, kbWarningAccent().copy(alpha = 0.3f)),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    first.name + if (attention.size > 1) " · +${attention.size - 1}" else "",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    tr("Waiting on you"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = kbWarningOnSurface(),
                                )
                            }
                            TextButton(onClick = { onSelectChat(first) }) {
                                Text(tr("Open"), color = kbWarningAccent(), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(top = 6.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MobileFilterChip("All", filter == ChatFilter.ALL, { filter = ChatFilter.ALL }, counts[ChatFilter.ALL])
                    MobileFilterChip("Working", filter == ChatFilter.WORKING, { filter = ChatFilter.WORKING }, counts[ChatFilter.WORKING])
                    MobileFilterChip("Unread", filter == ChatFilter.UNREAD, { filter = ChatFilter.UNREAD }, counts[ChatFilter.UNREAD])
                    MobileFilterChip("Rooms", filter == ChatFilter.ROOMS, { filter = ChatFilter.ROOMS }, counts[ChatFilter.ROOMS])
                }

                if (filtered.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(28.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            tr(
                                when {
                                    loading -> "Loading chats…"
                                    chats.isEmpty() -> "No bots or groups yet"
                                    else -> "Nothing matches these filters"
                                },
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            tr(
                                if (chats.isEmpty()) "Create a bot to start a task on the Linux computer."
                                else "Open Settings to show hidden bots or group chats.",
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = onRefresh) { Text(tr("Refresh")) }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            rows,
                            key = {
                                when (it) {
                                    is ChatsRow.Header -> "h:${it.key}"
                                    is ChatsRow.Chat -> it.chat.key
                                }
                            },
                        ) { row ->
                            when (row) {
                                is ChatsRow.Header -> MobileSectionHeader(row.title, row.count)
                                is ChatsRow.Chat -> ChatListRow(
                                    chat = row.chat,
                                    selected = row.chat.key == selectedChatKey,
                                    onSelectChat = onSelectChat,
                                )
                            }
                        }
                        item(key = "bottom-space") { Spacer(Modifier.height(86.dp)) }
                    }
                }
            }

            FloatingActionButton(
                onClick = onCreateBot,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = tr("New bot"))
            }
        }
    }

    if (notificationsOpen) {
        ModalBottomSheet(
            onDismissRequest = { notificationsOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            NotificationsSheet(
                chats = visible,
                onSelectChat = { chat ->
                    notificationsOpen = false
                    onSelectChat(chat)
                },
                onRefresh = onRefresh,
            )
        }
    }
}

@Composable
private fun NotificationsSheet(
    chats: List<ConversationRecord>,
    onSelectChat: (ConversationRecord) -> Unit,
    onRefresh: () -> Unit,
) {
    val attention = chatsNeedingAttention(chats)
    val working = chats.filter { it.busy }.sortedBy { it.name.lowercase() }
    val unread = chats.filter { it.unreadBadge && !it.busy && it !in attention }.sortedBy { it.name.lowercase() }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("Notifications"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRefresh) { Text(tr("Refresh")) }
        }
        if (attention.isEmpty() && working.isEmpty() && unread.isEmpty()) {
            Text(
                tr("No new notifications"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 18.dp),
            )
        }
        if (attention.isNotEmpty()) {
            MobileSectionHeader("Waiting on you", attention.size)
            attention.forEach { chat -> NotificationChatRow(chat, onSelectChat) }
        }
        if (working.isNotEmpty()) {
            MobileSectionHeader("Working now", working.size)
            working.forEach { chat -> NotificationChatRow(chat, onSelectChat) }
        }
        if (unread.isNotEmpty()) {
            MobileSectionHeader("Unread", unread.size)
            unread.forEach { chat -> NotificationChatRow(chat, onSelectChat) }
        }
    }
}

@Composable
private fun NotificationChatRow(chat: ConversationRecord, onSelectChat: (ConversationRecord) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onSelectChat(chat) }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatAvatar(chat, size = 32.dp)
        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
            Text(chat.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val preview = rawChatPreview(chat)
            Text(
                if (chat.busy) tr("Working") + if (preview.isNotBlank()) " · $preview" else "" else preview.ifBlank { tr("Start a conversation") },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ChatAvatar(chat: ConversationRecord, size: androidx.compose.ui.unit.Dp) {
    if (chat.kind == "group") {
        Surface(
            modifier = Modifier.size(size),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("#", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        }
    } else {
        BotAvatar(color = chat.color, name = chat.name, size = size, role = chat.role, shape = chat.mascotShape)
    }
}

@Composable
private fun ChatListRow(
    chat: ConversationRecord,
    selected: Boolean,
    onSelectChat: (ConversationRecord) -> Unit,
) {
    val badgeCount = (if (chat.unread) 1 else 0) + chat.tasks.count { it.unread }
    val preview = rawChatPreview(chat)
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onSelectChat(chat) },
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (chat.busy) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatAvatar(chat, size = 42.dp)
            Column(modifier = Modifier.weight(1f).padding(start = 11.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chat.pinned) {
                        Text("📌 ", style = MaterialTheme.typography.labelSmall)
                    }
                    Text(
                        chat.name,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (chat.chiefOfStaff) {
                        Text(
                            "  " + tr("Chief of Staff"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                    if (chat.teamIsLeader) {
                        Text(
                            tr("  leader"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (chat.busy) {
                        MobileWorkingDots(dotSize = 3.dp)
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        when {
                            chat.busy && chat.kind == "group" -> tr("Group working") + if (preview.isNotBlank()) " · $preview" else ""
                            chat.busy -> tr("Working") + if (preview.isNotBlank()) " · $preview" else ""
                            chat.kind == "group" -> tr("${chat.memberCount} bots") + if (preview.isNotBlank()) " · $preview" else ""
                            preview.isBlank() -> tr("Start a conversation")
                            else -> preview
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (chat.busy && chat.kind == "bot" && preview.isBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier.padding(start = 8.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (chat.busy) {
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) {
                        Text(
                            tr("Working"),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (badgeCount > 0) {
                    Surface(shape = RoundedCornerShape(50), color = if (chat.busy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            badgeCount.toString(),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (chat.busy) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}
