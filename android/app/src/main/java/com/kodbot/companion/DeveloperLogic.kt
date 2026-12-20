package com.kodbot.companion

import android.content.Context

/** Pure pieces of Android developer mode: persisted toggle helpers, the
 * desktop-matching activity visibility rule, ephemeral thinking buffering and
 * token/cost formatting. */

const val MAX_DEVELOPER_REASONING_CHARS = 60_000

object DeveloperModeStore {
    private const val PREFS = "kodbot.mobile.display"
    private const val KEY = "developerMode"

    fun load(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun save(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY, enabled)
            .apply()
    }
}

/** Handoffs/delegations stay visible in the calm view; raw tool calls and
 * auto-approvals are developer detail only. Mirrors src/lib/chat-activity.ts. */
private val USER_FACING_ACTIVITY = Regex(
    "^(?:Delegated to\\b|Messaged\\b|Message from\\b|@.+\\b(?:replied|finished)\\b|Delegated work finished\\b|\\d+ queued delegations? dropped\\b)",
    RegexOption.IGNORE_CASE,
)

fun isUserFacingActivityName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.startsWith("error:") || USER_FACING_ACTIVITY.containsMatchIn(trimmed)
}

fun shouldShowActivityMessage(message: TranscriptMessage, developerMode: Boolean): Boolean {
    if (message.kind != "activity") return true
    if (developerMode) return true
    val name = message.toolName.ifBlank { message.text }.trim()
    if (name.isEmpty()) return true
    return isUserFacingActivityName(name)
}

/** Keep the live thinking tail bounded while a long reasoning stream arrives. */
fun appendDeveloperReasoning(
    current: String,
    delta: String,
    maxChars: Int = MAX_DEVELOPER_REASONING_CHARS,
): String {
    if (delta.isEmpty()) return current
    val limit = maxChars.coerceAtLeast(0)
    if (limit == 0) return ""
    val combined = current + delta
    return if (combined.length > limit) combined.takeLast(limit) else combined
}

fun formatUsageCost(costUsd: Double?): String =
    if (costUsd == null || !costUsd.isFinite()) "—" else formatUsd(costUsd)
