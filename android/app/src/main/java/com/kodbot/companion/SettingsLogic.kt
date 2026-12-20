package com.kodbot.companion

import android.content.Context
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max

/** Pure settings helpers: persisted theme choice, server about/usage parsing,
 * number formatting and the searchable settings catalog. Kept free of Compose
 * so unit tests pin the behavior. */

enum class AppTheme(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
}

internal fun appThemeFromStorage(raw: String?): AppTheme = when (raw) {
    "dark" -> AppTheme.DARK
    "light" -> AppTheme.LIGHT
    else -> AppTheme.SYSTEM
}

internal fun appThemeStorageValue(theme: AppTheme): String = when (theme) {
    AppTheme.SYSTEM -> "system"
    AppTheme.DARK -> "dark"
    AppTheme.LIGHT -> "light"
}

/** Persisted theme choice. System follows the phone's dark mode setting. */
object ThemeStore {
    private const val PREFS = "kodbot.mobile.display"
    private const val KEY = "theme"

    fun load(context: Context): AppTheme =
        appThemeFromStorage(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, theme: AppTheme) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, appThemeStorageValue(theme))
            .apply()
    }
}

data class SpeechInfoRecord(
    val stt: String,
    val sttInstalled: Boolean,
    val tts: String,
    val ttsReady: Boolean,
    val voice: String,
    val language: String,
)

data class AboutRecord(
    val app: String,
    val version: String,
    val node: String,
    val platform: String,
    val arch: String,
    val speech: SpeechInfoRecord,
)

data class UsageWindowRecord(
    val tokens: Long,
    val costUsd: Double,
    val turns: Int,
)

data class BotCapsRecord(
    val dailyTokenCap: Long,
    val dailyCostCapUsd: Double,
)

data class AppCapsRecord(
    val monthlyTokenCap: Long,
    val monthlyCostCapUsd: Double,
)

data class UsageCapsRecord(
    val botToday: UsageWindowRecord?,
    val appMonth: UsageWindowRecord,
    val botCaps: BotCapsRecord?,
    val appCaps: AppCapsRecord,
)

private fun JSONObject.optionalDouble(name: String): Double =
    if (has(name) && !isNull(name)) optDouble(name, 0.0).takeIf(Double::isFinite) ?: 0.0 else 0.0

private fun JSONObject.optionalLongOrNull(name: String): Long? =
    if (has(name) && !isNull(name)) optLong(name, 0L) else null

private fun parseUsageWindow(json: JSONObject?): UsageWindowRecord? {
    if (json == null) return null
    return UsageWindowRecord(
        tokens = json.optLong("tokens", 0L).coerceAtLeast(0L),
        costUsd = json.optionalDouble("costUsd").coerceAtLeast(0.0),
        turns = json.optInt("turns", 0).coerceAtLeast(0),
    )
}

fun parseAbout(root: JSONObject): AboutRecord {
    val speech = root.optJSONObject("speech") ?: JSONObject()
    return AboutRecord(
        app = root.optString("app", "kodbot"),
        version = root.optString("version").takeIf(String::isNotBlank) ?: "?",
        node = root.optString("node"),
        platform = root.optString("platform"),
        arch = root.optString("arch"),
        speech = SpeechInfoRecord(
            stt = speech.optString("stt"),
            sttInstalled = speech.optBoolean("sttInstalled"),
            tts = speech.optString("tts"),
            ttsReady = speech.optBoolean("ttsReady"),
            voice = speech.optString("voice"),
            language = speech.optString("language", "auto"),
        ),
    )
}

fun parseUsageCaps(root: JSONObject): UsageCapsRecord {
    val botCapsJson = root.optJSONObject("botCaps")
    val appCapsJson = root.optJSONObject("appCaps") ?: JSONObject()
    return UsageCapsRecord(
        botToday = parseUsageWindow(root.optJSONObject("botToday")),
        appMonth = parseUsageWindow(root.optJSONObject("appMonth")) ?: UsageWindowRecord(0L, 0.0, 0),
        botCaps = botCapsJson?.let {
            BotCapsRecord(
                dailyTokenCap = it.optLong("dailyTokenCap", 0L).coerceAtLeast(0L),
                dailyCostCapUsd = it.optionalDouble("dailyCostCapUsd").coerceAtLeast(0.0),
            )
        },
        appCaps = AppCapsRecord(
            monthlyTokenCap = appCapsJson.optLong("monthlyTokenCap", 0L).coerceAtLeast(0L),
            monthlyCostCapUsd = appCapsJson.optionalDouble("monthlyCostCapUsd").coerceAtLeast(0.0),
        ),
    )
}

fun formatTokenCount(tokens: Long): String {
    val value = tokens.coerceAtLeast(0L)
    return when {
        value >= 1_000_000 -> formatScaled(value / 1_000_000.0, "M")
        value >= 1_000 -> formatScaled(value / 1_000.0, "k")
        else -> value.toString()
    }
}

private fun formatScaled(value: Double, suffix: String): String =
    if (value >= 100.0 || value == Math.floor(value)) {
        "${value.toLong()}$suffix"
    } else {
        String.format(Locale.US, "%.1f$suffix", value)
    }

fun formatUsd(amount: Double): String {
    val value = max(0.0, if (amount.isFinite()) amount else 0.0)
    return when {
        value >= 100.0 -> String.format(Locale.US, "$%.0f", value)
        value >= 0.01 || value == 0.0 -> String.format(Locale.US, "$%.2f", value)
        else -> String.format(Locale.US, "$%.4f", value)
    }
}

fun capFraction(used: Long, cap: Long): Float? {
    if (cap <= 0L) return null
    return (used.coerceAtLeast(0L).toDouble() / cap.toDouble()).toFloat().coerceIn(0f, 1f)
}

fun capFraction(used: Double, cap: Double): Float? {
    if (cap <= 0.0 || !cap.isFinite()) return null
    return (max(0.0, used) / cap).toFloat().coerceIn(0f, 1f)
}

enum class SettingsPage {
    HOME,
    CONNECTION,
    PREFERENCES,
    NOTIFICATIONS,
    MODELS,
    TEAMS,
    KNOWLEDGE,
    VOICE,
    USAGE,
    UPDATES,
    ABOUT,
}

data class SettingsSearchEntry(
    val id: String,
    val page: SettingsPage,
    val titleKey: String,
    val subtitleKey: String,
    val sectionKey: String,
    val keywords: List<String> = emptyList(),
)

val SETTINGS_SEARCH_ENTRIES: List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry(
        id = "connection",
        page = SettingsPage.CONNECTION,
        titleKey = "Connection",
        subtitleKey = "Computer address and paired phone",
        sectionKey = "Basics",
        keywords = listOf("server", "address", "pair", "computer", "disconnect", "връзка", "адрес", "компютър", "сървър"),
    ),
    SettingsSearchEntry(
        id = "language",
        page = SettingsPage.PREFERENCES,
        titleKey = "Language",
        subtitleKey = "Interface language",
        sectionKey = "Basics",
        keywords = listOf("english", "bulgarian", "език", "английски", "български"),
    ),
    SettingsSearchEntry(
        id = "theme",
        page = SettingsPage.PREFERENCES,
        titleKey = "Theme",
        subtitleKey = "Dark, light, or system",
        sectionKey = "Basics",
        keywords = listOf("dark", "light", "system", "appearance", "тъмна", "светла", "системна", "тема"),
    ),
    SettingsSearchEntry(
        id = "developer",
        page = SettingsPage.PREFERENCES,
        titleKey = "Developer mode",
        subtitleKey = "Show token usage, thinking, and raw tool commands in chat.",
        sectionKey = "Basics",
        keywords = listOf("tokens", "thinking", "reasoning", "commands", "terminal", "shell", "debug", "токени", "мисли", "команди", "терминал"),
    ),
    SettingsSearchEntry(
        id = "notifications",
        page = SettingsPage.NOTIFICATIONS,
        titleKey = "Notifications",
        subtitleKey = "Approvals, questions and schedules",
        sectionKey = "Basics",
        keywords = listOf("push", "alerts", "известия", "сигнали"),
    ),
    SettingsSearchEntry(
        id = "desktop",
        page = SettingsPage.PREFERENCES,
        titleKey = "Desktop mode (web view)",
        subtitleKey = "Use the full web interface on this phone",
        sectionKey = "Basics",
        keywords = listOf("web", "browser", "десктоп", "уеб"),
    ),
    SettingsSearchEntry(
        id = "hidden",
        page = SettingsPage.PREFERENCES,
        titleKey = "Show hidden bots",
        subtitleKey = "Include bots hidden on the desktop.",
        sectionKey = "Basics",
        keywords = listOf("visibility", "скрити", "ботове"),
    ),
    SettingsSearchEntry(
        id = "groups",
        page = SettingsPage.PREFERENCES,
        titleKey = "Show group chats",
        subtitleKey = "Include rooms and group conversations in the chat list.",
        sectionKey = "Basics",
        keywords = listOf("rooms", "групови", "стаи"),
    ),
    SettingsSearchEntry(
        id = "models",
        page = SettingsPage.MODELS,
        titleKey = "Models & engines",
        subtitleKey = "Auto, economy mode and per-bot models",
        sectionKey = "Work",
        keywords = listOf("engine", "auto", "economy", "pool", "модели", "двигатели", "икономичен"),
    ),
    SettingsSearchEntry(
        id = "teams",
        page = SettingsPage.TEAMS,
        titleKey = "Teams",
        subtitleKey = "Membership and leadership",
        sectionKey = "Work",
        keywords = listOf("team", "leader", "join", "екипи", "лидер"),
    ),
    SettingsSearchEntry(
        id = "knowledge",
        page = SettingsPage.KNOWLEDGE,
        titleKey = "Knowledge",
        subtitleKey = "Global and team books",
        sectionKey = "Work",
        keywords = listOf("memory", "notes", "core", "знания", "памет"),
    ),
    SettingsSearchEntry(
        id = "voice",
        page = SettingsPage.VOICE,
        titleKey = "Voice & microphone",
        subtitleKey = "Dictation, voice notes and speech",
        sectionKey = "Work",
        keywords = listOf("speech", "stt", "tts", "микрофон", "глас", "диктовка"),
    ),
    SettingsSearchEntry(
        id = "usage",
        page = SettingsPage.USAGE,
        titleKey = "Usage & limits",
        subtitleKey = "This month, today and caps",
        sectionKey = "Usage",
        keywords = listOf("tokens", "cost", "spend", "limits", "използване", "лимити", "токени"),
    ),
    SettingsSearchEntry(
        id = "daily",
        page = SettingsPage.USAGE,
        titleKey = "Daily limits",
        subtitleKey = "Per-bot daily token and cost caps",
        sectionKey = "Usage",
        keywords = listOf("cap", "bot", "дневни", "лимити"),
    ),
    SettingsSearchEntry(
        id = "monthly",
        page = SettingsPage.USAGE,
        titleKey = "Monthly limits",
        subtitleKey = "App-wide monthly token and cost caps",
        sectionKey = "Usage",
        keywords = listOf("cap", "month", "месечни", "лимити"),
    ),
    SettingsSearchEntry(
        id = "updates",
        page = SettingsPage.UPDATES,
        titleKey = "Updates",
        subtitleKey = "KodBot app version and updates",
        sectionKey = "App",
        keywords = listOf("version", "apk", "download", "актуализации", "версия"),
    ),
    SettingsSearchEntry(
        id = "about",
        page = SettingsPage.ABOUT,
        titleKey = "About KodBot",
        subtitleKey = "Version, host and speech info",
        sectionKey = "App",
        keywords = listOf("info", "node", "platform", "относно", "версия"),
    ),
)

/** Case-insensitive token search across localized titles, subtitles and
 * keywords. Blank input has no results; callers show the grouped home. */
fun searchSettings(query: String, language: AppLanguage = AppLanguage.EN): List<SettingsSearchEntry> {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotEmpty)
    if (tokens.isEmpty()) return emptyList()
    return SETTINGS_SEARCH_ENTRIES.filter { entry ->
        val haystack = buildList {
            add(AppStrings.t(language, entry.titleKey))
            add(AppStrings.t(language, entry.subtitleKey))
            add(AppStrings.t(language, entry.sectionKey))
            add(entry.titleKey)
            add(entry.subtitleKey)
            addAll(entry.keywords)
        }.joinToString(" ").lowercase()
        tokens.all { haystack.contains(it) }
    }
}
