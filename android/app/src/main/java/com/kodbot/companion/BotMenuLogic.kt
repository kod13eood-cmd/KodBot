package com.kodbot.companion

import org.json.JSONObject
import java.util.Locale

/** Pure rules for the native bot 3-dot menu and Edit Profile sheet. They
 * mirror the desktop BotContextMenu availability and hints. */

data class BotMenuState(
    val pinLabel: String,
    val pinTarget: Boolean,
    val chiefLabel: String,
    val chiefEnabled: Boolean,
    val chiefHint: String?,
    val teamLabel: String,
    val teamEnabled: Boolean,
    val teamHint: String?,
    val archiveEnabled: Boolean,
    val archiveHint: String?,
)

fun botMenuState(
    bot: ConversationRecord,
    engines: List<EngineRecord>,
    visibleBotCount: Int,
): BotMenuState {
    val engine = bot.modelSelection?.let { selection ->
        engines.firstOrNull { it.instanceId == selection.instanceId }
    }
    val canCoordinate = engine?.canCoordinate == true
    val chiefEnabled = bot.chiefOfStaff || canCoordinate
    val teamLabel = if (bot.teamId == null) "Create team" else "Leave team"
    val teamEnabled = bot.teamId == null || !bot.teamIsLeader
    val teamHint = when {
        bot.teamId == null -> "Create a team with this bot as leader"
        bot.teamIsLeader -> "Choose a new leader first"
        else -> "Leave this team"
    }
    val archiveEnabled = !bot.chiefOfStaff && visibleBotCount > 1
    val archiveHint = when {
        bot.chiefOfStaff -> "Choose another Chief of Staff first"
        visibleBotCount <= 1 -> "Keep at least one active bot"
        else -> null
    }
    return BotMenuState(
        pinLabel = if (bot.pinned) "Unpin" else "Pin",
        pinTarget = !bot.pinned,
        chiefLabel = if (bot.chiefOfStaff) "Remove Chief of Staff" else "Make Chief of Staff",
        chiefEnabled = chiefEnabled,
        chiefHint = if (chiefEnabled) null else "Choose a Claude or ACP engine first",
        teamLabel = teamLabel,
        teamEnabled = teamEnabled,
        teamHint = teamHint,
        archiveEnabled = archiveEnabled,
        archiveHint = archiveHint,
    )
}

val BOT_PROFILE_COLORS: List<String> = listOf(
    "green", "blue", "red", "orange", "purple", "cyan", "pink", "yellow", "teal", "coral",
)

val BOT_PROFILE_ROLES: List<String> = listOf(
    "coordinator", "researcher", "builder", "designer", "writer", "operator", "analyst", "guide",
)

val BOT_PROFILE_SHAPES: List<String> = listOf(
    "orb", "bubble", "pill", "hex", "diamond", "star", "drop", "shield", "ghost", "classic",
)

fun botRoleLabelKey(role: String): String = when (role.lowercase(Locale.US)) {
    "coordinator" -> "Coordinator"
    "researcher" -> "Researcher"
    "builder" -> "Builder"
    "designer" -> "Designer"
    "writer" -> "Writer"
    "operator" -> "Operator"
    "analyst" -> "Analyst"
    "guide" -> "Guide"
    else -> role.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
}

fun botShapeLabelKey(shape: String): String = when (shape.lowercase(Locale.US)) {
    "orb" -> "Orb"
    "bubble" -> "Bubble"
    "pill" -> "Pill"
    "hex" -> "Hex"
    "diamond" -> "Diamond"
    "star" -> "Star"
    "drop" -> "Drop"
    "shield" -> "Shield"
    "ghost" -> "Ghost"
    "classic" -> "Classic"
    else -> shape.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
}

data class BotProfileDraft(
    val name: String,
    val title: String,
    val description: String,
    val color: String,
    val role: String?,
    val mascotShape: String?,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name.trim())
        put("title", title)
        put("description", description)
        put("color", color)
        put("role", role ?: JSONObject.NULL)
        put("mascotShape", mascotShape ?: JSONObject.NULL)
    }
}

fun botProfileDraft(bot: ConversationRecord): BotProfileDraft = BotProfileDraft(
    name = bot.name,
    title = bot.title,
    description = bot.description,
    color = bot.color,
    role = bot.role,
    mascotShape = bot.mascotShape,
)
