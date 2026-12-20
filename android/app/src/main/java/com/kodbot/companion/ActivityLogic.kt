package com.kodbot.companion

import org.json.JSONObject

/** Unified read model for the Activity tab. Routine runs, delegation jobs and
 * live turns are projected into one sorted list; no new server state. */

enum class ActivityKind { LIVE, ROUTINE, WEBHOOK, DELEGATION }

enum class ActivityFilter(val label: String) {
    ALL("All"),
    ATTENTION("Needs attention"),
    RUNNING("Running"),
    DONE("Done"),
}

data class DelegationJobRecord(
    val id: String,
    val kind: String,
    val title: String,
    val botId: String,
    val botName: String,
    val sourceBotId: String,
    val sourceBotName: String,
    val sourceThreadId: String,
    val sourceTaskTitle: String?,
    val threadId: String?,
    val channelId: String?,
    val status: String,
    val message: String?,
    val reason: String?,
    val result: String?,
    val error: String?,
    val createdAt: Long,
    val startedAt: Long?,
    val finishedAt: Long?,
)

data class ActivityItem(
    val id: String,
    val kind: ActivityKind,
    val title: String,
    val botId: String,
    val botName: String,
    val sourceBotName: String?,
    val status: String,
    val message: String?,
    val reason: String?,
    val result: String?,
    val error: String?,
    val createdAt: Long,
    val startedAt: Long?,
    val finishedAt: Long?,
    val scheduledFor: Long?,
    val threadId: String?,
    val channelId: String?,
    val routineId: String?,
    val runId: String?,
    val jobId: String?,
    val seenAt: Long?,
    val sourceBotId: String?,
    val sourceThreadId: String?,
) {
    val detail: String? get() = error ?: result ?: message
    val isRoutineRun: Boolean get() = runId != null
    val isUnseenFailure: Boolean get() = (status == "failed" || status == "missed") && seenAt == null
}

private fun JSONObject.optionalLong(name: String): Long? =
    if (has(name) && !isNull(name)) optLong(name, 0L) else null

fun parseDelegationJobs(root: JSONObject): List<DelegationJobRecord> {
    val array = root.optJSONArray("jobs") ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        val json = array.optJSONObject(index) ?: return@mapNotNull null
        val id = json.optString("id").trim()
        if (id.isEmpty()) return@mapNotNull null
        DelegationJobRecord(
            id = id,
            kind = json.optString("kind", "delegation"),
            title = json.optString("title", "Delegation"),
            botId = json.optString("botId"),
            botName = json.optString("botName", "Unknown bot"),
            sourceBotId = json.optString("sourceBotId"),
            sourceBotName = json.optString("sourceBotName", "Unknown bot"),
            sourceThreadId = json.optString("sourceThreadId"),
            sourceTaskTitle = json.optString("sourceTaskTitle").takeIf(String::isNotEmpty),
            threadId = json.optString("threadId").takeIf(String::isNotEmpty),
            channelId = json.optString("channelId").takeIf(String::isNotEmpty),
            status = json.optString("status", "queued"),
            message = json.optString("message").takeIf(String::isNotEmpty),
            reason = json.optString("reason").takeIf(String::isNotEmpty),
            result = json.optString("result").takeIf(String::isNotEmpty),
            error = json.optString("error").takeIf(String::isNotEmpty),
            createdAt = json.optLong("createdAt", 0L),
            startedAt = json.optionalLong("startedAt"),
            finishedAt = json.optionalLong("finishedAt"),
        )
    }
}

private val ACTIVE_STATUSES = setOf("queued", "running", "waiting")

fun activityGroup(status: String): String = when (status) {
    "failed", "missed", "waiting" -> "attention"
    "queued", "running" -> "running"
    else -> "done"
}

fun activityTimestamp(item: ActivityItem): Long =
    item.finishedAt ?: item.startedAt ?: item.scheduledFor ?: item.createdAt

fun sortActivityItems(items: List<ActivityItem>): List<ActivityItem> {
    val groupOrder = mapOf("attention" to 0, "running" to 1, "done" to 2)
    return items.sortedWith(
        compareBy<ActivityItem> { groupOrder[activityGroup(it.status)] ?: 3 }
            .thenByDescending { activityTimestamp(it) },
    )
}

fun buildActivityItems(
    jobs: List<DelegationJobRecord>,
    runs: List<RoutineRunRecord>,
    chats: List<ConversationRecord>,
    now: Long = System.currentTimeMillis(),
): List<ActivityItem> {
    val bots = chats.filter { it.kind == "bot" }.associateBy { it.id }
    val items = mutableListOf<ActivityItem>()
    val claimedThreads = mutableSetOf<String>()

    for (run in runs) {
        val kind = if (run.triggerSource == "webhook") ActivityKind.WEBHOOK else ActivityKind.ROUTINE
        items += ActivityItem(
            id = "run:${run.id}",
            kind = kind,
            title = run.routineName.ifBlank { AppStrings.t(AppLanguage.EN, "Scheduled") },
            botId = run.botId,
            botName = bots[run.botId]?.name ?: "Unknown bot",
            sourceBotName = null,
            status = run.status,
            message = run.prompt,
            reason = null,
            result = run.output,
            error = run.error,
            createdAt = run.createdAt,
            startedAt = run.startedAt,
            finishedAt = run.finishedAt,
            scheduledFor = run.scheduledFor,
            threadId = run.threadId,
            channelId = null,
            routineId = run.routineId,
            runId = run.id,
            jobId = null,
            seenAt = run.seenAt,
            sourceBotId = null,
            sourceThreadId = null,
        )
        if (run.status in ACTIVE_STATUSES && run.threadId != null) claimedThreads += run.threadId
    }

    for (job in jobs) {
        items += ActivityItem(
            id = "job:${job.id}",
            kind = ActivityKind.DELEGATION,
            title = job.title,
            botId = job.botId,
            botName = job.botName,
            sourceBotName = job.sourceBotName,
            status = job.status,
            message = job.message,
            reason = job.reason,
            result = job.result,
            error = job.error,
            createdAt = job.createdAt,
            startedAt = job.startedAt,
            finishedAt = job.finishedAt,
            scheduledFor = null,
            threadId = job.threadId,
            channelId = job.channelId,
            routineId = null,
            runId = null,
            jobId = job.id,
            seenAt = null,
            sourceBotId = job.sourceBotId,
            sourceThreadId = job.sourceThreadId,
        )
        if (job.status in ACTIVE_STATUSES && job.threadId != null) claimedThreads += job.threadId
    }

    for (chat in chats) {
        if (!chat.busy) continue
        if (chat.threadId in claimedThreads) continue
        val task = chat.tasks.firstOrNull { it.threadId == chat.threadId }
        val startedAt = task?.createdAt ?: now
        if (chat.kind == "group") {
            val busyBotId = chat.busyBotId.orEmpty()
            items += ActivityItem(
                id = "live:group:${chat.id}:${chat.threadId}",
                kind = ActivityKind.LIVE,
                title = task?.title?.takeIf(String::isNotBlank) ?: chat.name,
                botId = busyBotId,
                botName = bots[busyBotId]?.name ?: chat.name,
                sourceBotName = null,
                status = "running",
                message = null,
                reason = null,
                result = null,
                error = null,
                createdAt = startedAt,
                startedAt = startedAt,
                finishedAt = null,
                scheduledFor = null,
                threadId = chat.threadId,
                channelId = chat.id,
                routineId = null,
                runId = null,
                jobId = null,
                seenAt = null,
                sourceBotId = null,
                sourceThreadId = null,
            )
        } else {
            items += ActivityItem(
                id = "live:${chat.id}:${chat.threadId}",
                kind = ActivityKind.LIVE,
                title = task?.title?.takeIf(String::isNotBlank) ?: chat.name,
                botId = chat.id,
                botName = chat.name,
                sourceBotName = null,
                status = "running",
                message = null,
                reason = null,
                result = null,
                error = null,
                createdAt = startedAt,
                startedAt = startedAt,
                finishedAt = null,
                scheduledFor = null,
                threadId = chat.threadId,
                channelId = null,
                routineId = null,
                runId = null,
                jobId = null,
                seenAt = null,
                sourceBotId = null,
                sourceThreadId = null,
            )
        }
    }

    return sortActivityItems(items)
}

fun filterActivityItems(
    items: List<ActivityItem>,
    filter: ActivityFilter,
    botId: String? = null,
): List<ActivityItem> = items.filter { item ->
    val groupFilter = when (filter) {
        ActivityFilter.ALL -> true
        ActivityFilter.ATTENTION -> activityGroup(item.status) == "attention"
        ActivityFilter.RUNNING -> activityGroup(item.status) == "running"
        ActivityFilter.DONE -> activityGroup(item.status) == "done"
    }
    groupFilter && (botId == null || item.botId == botId)
}

fun activityCounts(items: List<ActivityItem>): Map<ActivityFilter, Int> = mapOf(
    ActivityFilter.ALL to items.size,
    ActivityFilter.ATTENTION to items.count { activityGroup(it.status) == "attention" },
    ActivityFilter.RUNNING to items.count { activityGroup(it.status) == "running" },
    ActivityFilter.DONE to items.count { activityGroup(it.status) == "done" },
)

fun activityKindLabel(kind: ActivityKind, language: AppLanguage = AppLanguage.EN): String = AppStrings.t(
    language,
    when (kind) {
        ActivityKind.LIVE -> "Live"
        ActivityKind.ROUTINE -> "Scheduled"
        ActivityKind.WEBHOOK -> "Webhook"
        ActivityKind.DELEGATION -> "Delegated"
    },
)
