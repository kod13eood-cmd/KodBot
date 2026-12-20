package com.kodbot.companion

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Pure scheduling models and formatting shared by the Plan screen and tests. */

sealed interface RoutineSchedule {
    data class Once(val at: Long) : RoutineSchedule
    data class Daily(val time: String, val weekdays: List<Int>) : RoutineSchedule
    data class Interval(
        val everyMinutes: Int,
        val startTime: String?,
        val endTime: String?,
        val weekdays: List<Int>,
    ) : RoutineSchedule
}

data class RoutineRecord(
    val id: String,
    val name: String,
    val prompt: String,
    val botId: String,
    val workerBotId: String?,
    val runOn: String,
    val enabled: Boolean,
    val schedule: RoutineSchedule,
    val durationMinutes: Int,
    val nextRunAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)

data class RoutineRunRecord(
    val id: String,
    val routineId: String,
    val routineName: String,
    val prompt: String?,
    val durationMinutes: Int?,
    val botId: String,
    val runOn: String,
    val scheduledFor: Long,
    val status: String,
    val manual: Boolean,
    val triggerSource: String?,
    val threadId: String?,
    val startedAt: Long?,
    val finishedAt: Long?,
    val output: String?,
    val error: String?,
    val cost: Double?,
    val createdAt: Long,
    val seenAt: Long?,
) {
    fun isUnseenFailure(): Boolean =
        seenAt == null && (status == "failed" || status == "missed")
}

data class RoutinesResponse(
    val routines: List<RoutineRecord>,
    val runs: List<RoutineRunRecord>,
)

data class RoutineDraft(
    val id: String? = null,
    val name: String = "",
    val prompt: String = "",
    val botId: String = "",
    val workerBotId: String? = null,
    val runOn: String = "crew",
    val schedule: RoutineSchedule = RoutineSchedule.Daily("09:00", (0..6).toList()),
    val durationMinutes: Int = 30,
    val enabled: Boolean = true,
)

private fun defaultDays(): List<Int> = (0..6).toList()

private fun parseWeekdays(array: JSONArray?): List<Int> {
    if (array == null) return defaultDays()
    val days = (0 until array.length()).map { array.optInt(it, -1) }.filter { it in 0..6 }.distinct().sorted()
    return days.ifEmpty { defaultDays() }
}

fun parseRoutineSchedule(json: JSONObject?): RoutineSchedule? {
    if (json == null) return null
    return when (json.optString("type")) {
        "once" -> {
            val at = json.optLong("at", -1L)
            if (at <= 0L) null else RoutineSchedule.Once(at)
        }
        "daily" -> {
            val time = json.optString("time")
            if (time.isBlank()) null else RoutineSchedule.Daily(time, parseWeekdays(json.optJSONArray("weekdays")))
        }
        "interval" -> {
            val every = json.optInt("everyMinutes", 0)
            if (every <= 0) null else RoutineSchedule.Interval(
                everyMinutes = every,
                startTime = json.optString("startTime").trim().takeIf(String::isNotEmpty),
                endTime = json.optString("endTime").trim().takeIf(String::isNotEmpty),
                weekdays = parseWeekdays(json.optJSONArray("weekdays")),
            )
        }
        else -> null
    }
}

private fun JSONObject.optionalLong(name: String): Long? =
    if (has(name) && !isNull(name)) optLong(name, 0L) else null

private fun JSONObject.optionalInt(name: String): Int? =
    if (has(name) && !isNull(name)) optInt(name, 0) else null

private fun JSONObject.optionalDouble(name: String): Double? =
    if (has(name) && !isNull(name)) optDouble(name, 0.0).takeIf(Double::isFinite) else null

fun parseRoutine(json: JSONObject?): RoutineRecord? {
    if (json == null) return null
    val id = json.optString("id").trim()
    val name = json.optString("name").trim()
    val botId = json.optString("botId").trim()
    val schedule = parseRoutineSchedule(json.optJSONObject("schedule")) ?: return null
    if (id.isEmpty() || name.isEmpty() || botId.isEmpty()) return null
    return RoutineRecord(
        id = id,
        name = name,
        prompt = json.optString("prompt"),
        botId = botId,
        workerBotId = json.optString("workerBotId").trim().takeIf(String::isNotEmpty),
        runOn = json.optString("runOn", "crew").takeIf { it == "cloud" || it == "crew" } ?: "crew",
        enabled = json.optBoolean("enabled", true),
        schedule = schedule,
        durationMinutes = json.optInt("durationMinutes", 30),
        nextRunAt = json.optionalLong("nextRunAt"),
        createdAt = json.optLong("createdAt", 0L),
        updatedAt = json.optLong("updatedAt", 0L),
    )
}

fun parseRoutineRun(json: JSONObject?): RoutineRunRecord? {
    if (json == null) return null
    val id = json.optString("id").trim()
    if (id.isEmpty()) return null
    return RoutineRunRecord(
        id = id,
        routineId = json.optString("routineId"),
        routineName = json.optString("routineName", "Automation"),
        prompt = json.optString("prompt").takeIf(String::isNotEmpty),
        durationMinutes = json.optionalInt("durationMinutes"),
        botId = json.optString("botId"),
        runOn = json.optString("runOn", "crew").takeIf { it == "cloud" || it == "crew" } ?: "crew",
        scheduledFor = json.optLong("scheduledFor", 0L),
        status = json.optString("status", "queued"),
        manual = json.optBoolean("manual"),
        triggerSource = json.optString("triggerSource").takeIf(String::isNotEmpty),
        threadId = json.optString("threadId").takeIf(String::isNotEmpty),
        startedAt = json.optionalLong("startedAt"),
        finishedAt = json.optionalLong("finishedAt"),
        output = json.optString("output").takeIf(String::isNotEmpty),
        error = json.optString("error").takeIf(String::isNotEmpty),
        cost = json.optionalDouble("cost"),
        createdAt = json.optLong("createdAt", 0L),
        seenAt = json.optionalLong("seenAt"),
    )
}

fun parseRoutinesResponse(root: JSONObject): RoutinesResponse {
    val routines = root.optJSONArray("routines") ?: JSONArray()
    val runs = root.optJSONArray("runs") ?: JSONArray()
    return RoutinesResponse(
        routines = (0 until routines.length()).mapNotNull { parseRoutine(routines.optJSONObject(it)) },
        runs = (0 until runs.length()).mapNotNull { parseRoutineRun(runs.optJSONObject(it)) },
    )
}

fun routineScheduleToJson(schedule: RoutineSchedule): JSONObject = JSONObject().apply {
    fun putDays(days: List<Int>) {
        if (days.isNotEmpty()) {
            val array = JSONArray()
            days.sorted().distinct().forEach { array.put(it) }
            put("weekdays", array)
        }
    }
    when (schedule) {
        is RoutineSchedule.Once -> {
            put("type", "once")
            put("at", schedule.at)
        }
        is RoutineSchedule.Daily -> {
            put("type", "daily")
            put("time", schedule.time)
            putDays(schedule.weekdays)
        }
        is RoutineSchedule.Interval -> {
            put("type", "interval")
            put("everyMinutes", schedule.everyMinutes)
            if (!schedule.startTime.isNullOrBlank() && !schedule.endTime.isNullOrBlank()) {
                put("startTime", schedule.startTime)
                put("endTime", schedule.endTime)
            }
            putDays(schedule.weekdays)
        }
    }
}

fun RoutineDraft.toJson(includeEnabled: Boolean = true): JSONObject = JSONObject().apply {
    put("name", name)
    put("prompt", prompt)
    put("botId", botId)
    put("workerBotId", workerBotId.orEmpty())
    put("runOn", runOn)
    put("schedule", routineScheduleToJson(schedule))
    put("durationMinutes", durationMinutes)
    if (includeEnabled) put("enabled", enabled)
}

fun routineDraft(routine: RoutineRecord): RoutineDraft = RoutineDraft(
    id = routine.id,
    name = routine.name,
    prompt = routine.prompt,
    botId = routine.botId,
    workerBotId = routine.workerBotId,
    runOn = routine.runOn,
    schedule = routine.schedule,
    durationMinutes = routine.durationMinutes,
    enabled = routine.enabled,
)

fun weekdayShort(day: Int, language: AppLanguage): String {
    val en = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    val bg = listOf("Нд", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб")
    val index = day.coerceIn(0, 6)
    return (if (language == AppLanguage.BG) bg else en)[index]
}

private fun fill(template: String, vararg values: Pair<String, String>): String =
    values.fold(template) { text, (key, value) -> text.replace("{$key}", value) }

fun intervalLabel(minutes: Int, language: AppLanguage = AppLanguage.EN): String {
    fun t(key: String) = AppStrings.t(language, key)
    return when {
        minutes == 60 -> t("Every hour")
        minutes > 60 && minutes % 60 == 0 -> fill(t("Every {count} hours"), "count" to (minutes / 60).toString())
        else -> fill(t("Every {count} min"), "count" to minutes.toString())
    }
}

fun scheduleLabel(schedule: RoutineSchedule, language: AppLanguage = AppLanguage.EN): String {
    fun t(key: String) = AppStrings.t(language, key)
    fun daysText(days: List<Int>) = days.distinct().sorted().joinToString(", ") { weekdayShort(it, language) }
    fun daysSuffix(days: List<Int>): String = when {
        days.size == 7 -> ""
        days.sorted().distinct() == listOf(1, 2, 3, 4, 5) -> t(", weekdays")
        else -> fill(t(", {days}"), "days" to daysText(days))
    }
    val locale = if (language == AppLanguage.BG) Locale("bg", "BG") else Locale.US
    return when (schedule) {
        is RoutineSchedule.Once ->
            t("Once") + " · " + SimpleDateFormat("d MMM, HH:mm", locale).format(Date(schedule.at))
        is RoutineSchedule.Daily -> {
            val time = schedule.time
            when {
                schedule.weekdays.size == 7 -> fill(t("Every day at {time}"), "time" to time)
                schedule.weekdays.sorted().distinct() == listOf(1, 2, 3, 4, 5) ->
                    fill(t("Weekdays at {time}"), "time" to time)
                else -> fill(t("{days} at {time}"), "days" to daysText(schedule.weekdays), "time" to time)
            }
        }
        is RoutineSchedule.Interval -> {
            val window = if (!schedule.startTime.isNullOrBlank() && !schedule.endTime.isNullOrBlank()) {
                fill(t(", {start}–{end}"), "start" to schedule.startTime, "end" to schedule.endTime)
            } else ""
            intervalLabel(schedule.everyMinutes, language) + window + daysSuffix(schedule.weekdays)
        }
    }
}

fun statusLabel(status: String, language: AppLanguage = AppLanguage.EN): String {
    val key = when (status) {
        "queued" -> "Queued"
        "running" -> "Running"
        "waiting" -> "Waiting on you"
        "completed" -> "Completed"
        "failed" -> "Failed"
        "missed" -> "Missed"
        "cancelled" -> "Cancelled"
        else -> status.replaceFirstChar { it.uppercase() }
    }
    return AppStrings.t(language, key)
}

fun sortRunsNewest(runs: List<RoutineRunRecord>): List<RoutineRunRecord> =
    runs.sortedByDescending { it.finishedAt ?: it.startedAt ?: it.scheduledFor ?: it.createdAt }

fun upcomingRoutines(routines: List<RoutineRecord>): List<RoutineRecord> =
    routines.filter { it.enabled && it.nextRunAt != null }.sortedBy { it.nextRunAt }

fun pausedRoutines(routines: List<RoutineRecord>): List<RoutineRecord> =
    routines.filter { !it.enabled }.sortedBy { it.name.lowercase() }

fun startOfDay(at: Long): Long =
    Calendar.getInstance().apply {
        timeInMillis = at
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

fun addDays(at: Long, days: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = at
        add(Calendar.DAY_OF_MONTH, days)
    }.timeInMillis

fun routinesOnDay(routines: List<RoutineRecord>, dayStart: Long): List<RoutineRecord> {
    val day = startOfDay(dayStart)
    val weekday = Calendar.getInstance().apply { timeInMillis = day }.get(Calendar.DAY_OF_WEEK) - 1
    return routines.filter { routine ->
        when (val schedule = routine.schedule) {
            is RoutineSchedule.Once -> startOfDay(schedule.at) == day
            is RoutineSchedule.Daily -> schedule.weekdays.contains(weekday)
            is RoutineSchedule.Interval -> schedule.weekdays.contains(weekday)
        }
    }
}

fun runsOnDay(runs: List<RoutineRunRecord>, dayStart: Long): List<RoutineRunRecord> {
    val day = startOfDay(dayStart)
    return runs.filter { startOfDay(it.scheduledFor) == day }.let(::sortRunsNewest)
}
