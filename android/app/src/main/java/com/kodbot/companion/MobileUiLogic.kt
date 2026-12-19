package com.kodbot.companion

import org.json.JSONObject

/** Pure pieces of the mobile shell: filters, local chat matches and parsed
 * server search hits. Kept free of Compose so unit tests pin the behavior. */

enum class ChatFilter { ALL, WORKING, UNREAD, ROOMS }

data class SearchHitRecord(
    val botId: String?,
    val groupId: String?,
    val name: String,
    val threadId: String,
    val task: String?,
    val messageId: String,
    val role: String,
    val kind: String,
    val from: String?,
    val at: Long,
    val snippet: String,
    val matchStart: Int,
    val matchLength: Int,
    val onActivePath: Boolean,
)

data class HighlightParts(val before: String, val match: String, val after: String)

fun visibleFleetChats(
    chats: List<ConversationRecord>,
    showHiddenBots: Boolean,
    showGroups: Boolean,
): List<ConversationRecord> = chats.filter { chat ->
    (chat.kind != "group" || showGroups) &&
        (chat.kind != "bot" || showHiddenBots || !chat.hidden)
}

fun filteredFleetChats(
    chats: List<ConversationRecord>,
    filter: ChatFilter,
    showHiddenBots: Boolean,
    showGroups: Boolean,
): List<ConversationRecord> = visibleFleetChats(chats, showHiddenBots, showGroups).filter { chat ->
    when (filter) {
        ChatFilter.ALL -> true
        ChatFilter.WORKING -> chat.busy
        ChatFilter.UNREAD -> chat.unreadBadge
        ChatFilter.ROOMS -> chat.kind == "group"
    }
}

fun fleetFilterCounts(
    chats: List<ConversationRecord>,
    showHiddenBots: Boolean,
    showGroups: Boolean,
): Map<ChatFilter, Int> {
    val visible = visibleFleetChats(chats, showHiddenBots, showGroups)
    return mapOf(
        ChatFilter.ALL to visible.size,
        ChatFilter.WORKING to visible.count { it.busy },
        ChatFilter.UNREAD to visible.count { it.unreadBadge },
        ChatFilter.ROOMS to visible.count { it.kind == "group" },
    )
}

fun rawChatPreview(chat: ConversationRecord): String {
    val message = chat.messages.lastOrNull() ?: return ""
    val raw = when (message.kind) {
        "options" -> when {
            message.card?.pending == true -> "Waiting on you"
            else -> message.card?.title.orEmpty()
        }
        "activity" -> message.toolName
        "page" -> message.page?.title.orEmpty()
        else -> message.text
    }
    return raw.replace(Regex("\\s+"), " ").trim()
}

fun chatsNeedingAttention(chats: List<ConversationRecord>): List<ConversationRecord> =
    visibleFleetChats(chats, showHiddenBots = false, showGroups = true).filter { chat ->
        chat.messages.any { message ->
            message.kind == "options" && message.card?.pending == true
        }
    }

fun localChatMatches(chats: List<ConversationRecord>, query: String): List<ConversationRecord> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return chats
        .asSequence()
        .map { chat ->
            val haystack = listOf(
                chat.name,
                chat.teamName.orEmpty(),
                chat.role.orEmpty(),
                rawChatPreview(chat),
            ).joinToString(" ").lowercase()
            val rank = when {
                chat.name.lowercase().startsWith(needle) -> 0
                chat.name.lowercase().contains(needle) -> 1
                chat.teamName?.lowercase()?.contains(needle) == true -> 2
                haystack.contains(needle) -> 3
                else -> -1
            }
            chat to rank
        }
        .filter { it.second >= 0 }
        .sortedWith(compareBy<Pair<ConversationRecord, Int>> { it.second }.thenByDescending { it.first.busy }.thenBy { it.first.name.lowercase() })
        .map { it.first }
        .take(20)
        .toList()
}

fun parseSearchHits(root: JSONObject): List<SearchHitRecord> {
    val array = root.optJSONArray("hits") ?: return emptyList()
    val hits = mutableListOf<SearchHitRecord>()
    for (index in 0 until array.length()) {
        val entry = array.optJSONObject(index) ?: continue
        val threadId = entry.optString("threadId").trim()
        val messageId = entry.optString("messageId").trim()
        if (threadId.isEmpty() || messageId.isEmpty()) continue
        val botId = entry.optString("botId").trim().takeIf(String::isNotEmpty)
        val groupId = entry.optString("groupId").trim().takeIf(String::isNotEmpty)
        if (botId == null && groupId == null) continue
        val snippet = entry.optString("snippet")
        val rawStart = entry.optInt("matchStart", 0)
        val rawLength = entry.optInt("matchLength", 0)
        val start = rawStart.coerceIn(0, snippet.length)
        val length = rawLength.coerceAtLeast(0).coerceAtMost(snippet.length - start)
        hits += SearchHitRecord(
            botId = botId,
            groupId = groupId,
            name = entry.optString("name", "KodBot"),
            threadId = threadId,
            task = entry.optString("task").trim().takeIf(String::isNotEmpty),
            messageId = messageId,
            role = entry.optString("role", "bot"),
            kind = entry.optString("kind", "text"),
            from = entry.optString("from").trim().takeIf(String::isNotEmpty),
            at = entry.optLong("at", 0L),
            snippet = snippet,
            matchStart = start,
            matchLength = length,
            onActivePath = entry.optBoolean("onActivePath", true),
        )
    }
    return hits
}

fun highlightParts(hit: SearchHitRecord): HighlightParts {
    val text = hit.snippet
    val start = hit.matchStart.coerceIn(0, text.length)
    val end = (start + hit.matchLength.coerceAtLeast(0)).coerceAtMost(text.length)
    return HighlightParts(
        before = text.substring(0, start),
        match = text.substring(start, end),
        after = text.substring(end),
    )
}
