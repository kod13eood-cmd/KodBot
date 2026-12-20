package com.kodbot.companion

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Pure chat presentation helpers: day separators, in-chat message search and
 * the header model summary. Kept free of Compose for unit tests. */

sealed interface ChatTimelineRow {
    data class Date(val key: String, val label: String) : ChatTimelineRow
    data class Message(val message: TranscriptMessage) : ChatTimelineRow
    data object Working : ChatTimelineRow
}

data class ChatSearchMatch(
    val messageId: String,
    val role: String,
    val senderName: String?,
    val preview: String,
)

internal fun messageDayKey(at: Long): String {
    val calendar = Calendar.getInstance().apply { timeInMillis = at }
    return "${calendar.get(Calendar.YEAR)}-${calendar.get(Calendar.DAY_OF_YEAR)}"
}

fun messageDayLabel(at: Long, now: Long, language: AppLanguage = AppLanguage.EN): String {
    if (at <= 0L) return ""
    val messageCal = Calendar.getInstance().apply { timeInMillis = at }
    val nowCal = Calendar.getInstance().apply { timeInMillis = now }
    val sameYear = messageCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR)
    val sameDay = sameYear && messageCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return AppStrings.t(language, "Today")
    val yesterday = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (messageCal.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) &&
        messageCal.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR)
    ) {
        return AppStrings.t(language, "Yesterday")
    }
    val locale = if (language == AppLanguage.BG) Locale("bg", "BG") else Locale.getDefault()
    val pattern = if (sameYear) "d MMMM" else "d MMMM yyyy"
    return SimpleDateFormat(pattern, locale).format(Date(at))
}

fun chatTimelineRows(
    messages: List<TranscriptMessage>,
    language: AppLanguage = AppLanguage.EN,
    busy: Boolean = false,
    now: Long = System.currentTimeMillis(),
): List<ChatTimelineRow> {
    val rows = mutableListOf<ChatTimelineRow>()
    var lastDay: String? = null
    for (message in messages) {
        if (message.at > 0L) {
            val day = messageDayKey(message.at)
            if (day != lastDay) {
                lastDay = day
                rows += ChatTimelineRow.Date(day, messageDayLabel(message.at, now, language))
            }
        }
        rows += ChatTimelineRow.Message(message)
    }
    if (busy) rows += ChatTimelineRow.Working
    return rows
}

private fun TranscriptMessage.searchableText(): String = buildList {
    if (text.isNotBlank()) add(text)
    if (toolName.isNotBlank()) add(toolName)
    senderName?.takeIf(String::isNotBlank)?.let(::add)
    page?.let { add(it.title); add(it.name) }
    card?.let { card ->
        add(card.title)
        add(card.subtitle)
        add(card.explanation.orEmpty())
        add(card.risk.orEmpty())
        add(card.purpose.orEmpty())
        addAll(card.options)
    }
    link?.let { add(it.label) }
}.joinToString("\n").replace(Regex("\\s+"), " ").trim()

fun messageSearchPreview(message: TranscriptMessage, query: String, radius: Int = 48): String {
    val clean = message.searchableText()
    if (clean.isEmpty()) return ""
    val needle = query.trim()
    if (needle.isEmpty()) return clean.take(radius * 2)
    val index = clean.lowercase().indexOf(needle.lowercase())
    if (index < 0) return clean.take(radius * 2)
    val start = (index - radius).coerceAtLeast(0)
    val end = (index + needle.length + radius).coerceAtMost(clean.length)
    return buildString {
        if (start > 0) append("…")
        append(clean.substring(start, end))
        if (end < clean.length) append("…")
    }
}

fun searchChatMessages(messages: List<TranscriptMessage>, query: String): List<ChatSearchMatch> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return messages.mapNotNull { message ->
        if (!message.searchableText().lowercase().contains(needle)) return@mapNotNull null
        ChatSearchMatch(
            messageId = message.id,
            role = message.role,
            senderName = message.senderName,
            preview = messageSearchPreview(message, needle),
        )
    }
}

fun chatModelSubtitle(chat: ConversationRecord, engines: List<EngineRecord>): String {
    if (chat.kind == "group") return ""
    val selection = chat.modelSelection ?: return chat.role?.takeIf(String::isNotBlank) ?: "Agent"
    val engine = engines.firstOrNull { it.instanceId == selection.instanceId }
    val provider = engine?.let(::engineLabel) ?: selection.instanceId
    if (chat.autoModel) return "Auto · $provider"
    val modelLabel = engine?.models?.firstOrNull { it.id == selection.model }?.label
        ?.takeIf(String::isNotBlank)
        ?: selection.model
    return "$modelLabel · $provider"
}
