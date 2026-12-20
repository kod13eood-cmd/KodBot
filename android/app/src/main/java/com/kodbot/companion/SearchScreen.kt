package com.kodbot.companion

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SearchFilter(val label: String) {
    ALL("All"),
    MESSAGES("Messages"),
    CHATS("Chats"),
}

@Composable
fun SearchScreen(
    connection: CompanionConnection,
    chats: List<ConversationRecord>,
    onClose: () -> Unit,
    onOpenHit: (SearchHitRecord) -> Unit,
    onSelectChat: (ConversationRecord) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(SearchFilter.ALL) }
    var hits by remember { mutableStateOf<List<SearchHitRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val trimmed = query.trim()
    val localMatches = remember(chats, trimmed) { localChatMatches(chats, trimmed) }
    val enough = trimmed.length >= 2

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        delay(90)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }
    LaunchedEffect(trimmed) {
        if (trimmed.length < 2) {
            hits = emptyList()
            loading = false
            error = false
            return@LaunchedEffect
        }
        loading = true
        error = false
        delay(250)
        try {
            hits = CompanionApi(connection).search(trimmed)
        } catch (_: Exception) {
            hits = emptyList()
            error = true
        } finally {
            loading = false
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = tr("Back"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(
                    modifier = Modifier.weight(1f).height(42.dp),
                    shape = RoundedCornerShape(15.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f).focusRequester(focusRequester),
                            singleLine = true,
                            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (query.isEmpty()) {
                                        Text(
                                            tr("Search bots, rooms, messages…"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    inner()
                                }
                            },
                        )
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { query = "" },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = tr("Clear search"),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
            }

            if (trimmed.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp)
                        .padding(top = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    MobileFilterChip(
                        label = filter.label,
                        selected = filter == SearchFilter.ALL,
                        onClick = { filter = SearchFilter.ALL },
                        count = localMatches.size + hits.size,
                    )
                    MobileFilterChip("Messages", filter == SearchFilter.MESSAGES, { filter = SearchFilter.MESSAGES }, hits.size)
                    MobileFilterChip("Chats", filter == SearchFilter.CHATS, { filter = SearchFilter.CHATS }, localMatches.size)
                }
            }

            if (loading) {
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp).align(Alignment.CenterEnd), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                }
            }

            when {
                trimmed.isEmpty() -> SearchHint(
                    title = tr("Search bots, rooms and message history"),
                    body = tr("Type at least two characters to search messages"),
                )
                !enough -> SearchHint(
                    title = tr("Search bots, rooms and message history"),
                    body = tr("Type at least two characters to search messages"),
                )
                filter == SearchFilter.CHATS && localMatches.isEmpty() && !loading -> SearchHint(
                    title = tr("Nothing matches “{query}”").replace("{query}", trimmed),
                    body = tr("Search bots, rooms and messages"),
                )
                filter != SearchFilter.CHATS && hits.isEmpty() && !loading && !error && localMatches.isEmpty() -> SearchHint(
                    title = tr("Nothing matches “{query}”").replace("{query}", trimmed),
                    body = tr("Search bots, rooms and messages"),
                )
                else -> {
                    val showChats = filter != SearchFilter.MESSAGES && localMatches.isNotEmpty()
                    val showMessages = filter != SearchFilter.CHATS
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp).padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (showChats) {
                            item(key = "chats-header") { MobileSectionHeader("Chats", localMatches.size) }
                            items(localMatches, key = { "chat:${it.key}" }) { chat ->
                                LocalChatResult(chat) {
                                    onClose()
                                    onSelectChat(chat)
                                }
                            }
                        }
                        if (showMessages) {
                            item(key = "messages-header") { MobileSectionHeader("Messages", hits.size) }
                            if (error) {
                                item(key = "search-error") {
                                    SearchMessageCard(
                                        text = "Couldn't search. Check the connection and try again.",
                                        tone = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            if (!loading && !error && hits.isEmpty()) {
                                item(key = "no-message-hits") {
                                    Text(
                                        tr("No messages match “{query}”").replace("{query}", trimmed),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                                    )
                                }
                            }
                            items(hits, key = { "hit:${it.threadId}:${it.messageId}" }) { hit ->
                                val sourceChat = remember(hit, chats) {
                                    chats.firstOrNull { chat ->
                                        if (hit.botId != null) chat.kind == "bot" && chat.id == hit.botId
                                        else chat.kind == "group" && chat.id == hit.groupId
                                    }
                                }
                                SearchHitCard(hit, sourceChat) {
                                    onClose()
                                    onOpenHit(hit)
                                }
                            }
                        }
                        item(key = "search-bottom") { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHint(title: String, body: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier.size(52.dp),
            shape = RoundedCornerShape(17.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(13.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun LocalChatResult(chat: ConversationRecord, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatAvatar(chat, size = 34.dp)
            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                Text(chat.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = buildList {
                    if (!chat.teamName.isNullOrBlank()) add(chat.teamName)
                    if (chat.kind == "group") add(tr("${chat.memberCount} bots")) else {
                        val preview = rawChatPreview(chat)
                        if (preview.isNotBlank()) add(preview)
                    }
                }.joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchHitCard(hit: SearchHitRecord, sourceChat: ConversationRecord?, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (sourceChat != null) {
                ChatAvatar(sourceChat, size = 32.dp)
            } else {
                Surface(
                    modifier = Modifier.size(32.dp),
                    shape = RoundedCornerShape(11.dp),
                    color = if (hit.botId != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (hit.botId != null) hit.name.take(1).uppercase() else "#",
                            color = if (hit.botId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        hit.from ?: hit.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!hit.task.isNullOrBlank()) {
                        Text(
                            " · ${hit.task}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (hit.at > 0) {
                        Text(
                            formatSearchTime(hit.at),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                HighlightedSnippet(hit, userRole = hit.role == "user")
            }
        }
    }
}

@Composable
private fun HighlightedSnippet(hit: SearchHitRecord, userRole: Boolean) {
    val parts = remember(hit) { highlightParts(hit) }
    val highlightBackground = MaterialTheme.colorScheme.primary.copy(alpha = 0.23f)
    val highlightColor = MaterialTheme.colorScheme.onSurface
    val annotated = remember(parts, highlightBackground, highlightColor) {
        buildAnnotatedString {
            append(parts.before)
            if (parts.match.isNotEmpty()) {
                withStyle(
                    SpanStyle(
                        background = highlightBackground,
                        color = highlightColor,
                        fontWeight = FontWeight.SemiBold,
                    ),
                ) { append(parts.match) }
            }
            append(parts.after)
        }
    }
    Text(
        annotated,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        color = if (userRole) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SearchMessageCard(text: String, tone: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(13.dp),
        color = tone.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, tone.copy(alpha = 0.25f)),
    ) {
        Text(
            tr(text),
            color = tone,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

private fun formatSearchTime(at: Long): String {
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = at }
    val sameDay = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm" else "d MMM, HH:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(at))
}
