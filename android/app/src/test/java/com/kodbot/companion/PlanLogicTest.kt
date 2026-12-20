package com.kodbot.companion

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PlanLogicTest {
    private fun routine(
        id: String,
        name: String,
        schedule: RoutineSchedule,
        enabled: Boolean = true,
        nextRunAt: Long? = 1_000L,
        botId: String = "b1",
        runOn: String = "crew",
        durationMinutes: Int = 30,
    ) = RoutineRecord(
        id = id,
        name = name,
        prompt = "prompt",
        botId = botId,
        workerBotId = null,
        runOn = runOn,
        enabled = enabled,
        schedule = schedule,
        durationMinutes = durationMinutes,
        nextRunAt = nextRunAt,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun run(id: String, routineId: String, scheduledFor: Long, status: String = "completed", seenAt: Long? = null) =
        RoutineRunRecord(
            id = id,
            routineId = routineId,
            routineName = "Report",
            prompt = "prompt",
            durationMinutes = 15,
            botId = "b1",
            runOn = "crew",
            scheduledFor = scheduledFor,
            status = status,
            manual = false,
            triggerSource = null,
            threadId = null,
            startedAt = scheduledFor,
            finishedAt = scheduledFor + 1000,
            output = null,
            error = null,
            cost = null,
            createdAt = scheduledFor,
            seenAt = seenAt,
        )

    @Test
    fun `parses routines and runs from the server payload`() {
        val root = JSONObject(
            """
            {"routines":[
              {"id":"r1","name":"Daily report","prompt":"Summarize orders","botId":"b1","runOn":"cloud",
               "enabled":true,"durationMinutes":15,"nextRunAt":1700000000000,"createdAt":1,"updatedAt":2,
               "schedule":{"type":"daily","time":"09:30","weekdays":[1,2,3,4,5]}},
              {"id":"r2","name":"Once","prompt":"Ping","botId":"b2","enabled":false,"durationMinutes":30,
               "createdAt":1,"updatedAt":2,
               "schedule":{"type":"once","at":1700003600000}}
            ],
            "runs":[
              {"id":"run1","routineId":"r1","routineName":"Daily report","botId":"b1","runOn":"cloud",
               "scheduledFor":1700000000000,"status":"failed","manual":false,"error":"rpc_error","createdAt":1,
               "startedAt":1700000001000,"finishedAt":1700000002000},
              {"id":"run2","routineId":"r2","routineName":"Once","botId":"b2","scheduledFor":1700003600000,
               "status":"completed","manual":true,"createdAt":1}
            ]}
            """.trimIndent(),
        )
        val parsed = parseRoutinesResponse(root)
        assertEquals(2, parsed.routines.size)
        assertEquals(2, parsed.runs.size)
        val daily = parsed.routines[0]
        assertEquals("Daily report", daily.name)
        assertEquals("cloud", daily.runOn)
        assertEquals(RoutineSchedule.Daily("09:30", listOf(1, 2, 3, 4, 5)), daily.schedule)
        assertEquals(15, daily.durationMinutes)
        val once = parsed.routines[1].schedule as RoutineSchedule.Once
        assertEquals(1700003600000L, once.at)
        assertEquals("rpc_error", parsed.runs[0].error)
        assertEquals("failed", parsed.runs[0].status)
        assertTrue(parsed.runs[1].manual)
        assertNull(parseRoutine(JSONObject("""{"name":"missing id"}""")))
    }

    @Test
    fun `formats schedule labels in English and Bulgarian`() {
        assertEquals("Every day at 09:30", scheduleLabel(RoutineSchedule.Daily("09:30", (0..6).toList()), AppLanguage.EN))
        assertEquals("В делнични дни в 09:30", scheduleLabel(RoutineSchedule.Daily("09:30", listOf(1, 2, 3, 4, 5)), AppLanguage.BG))
        assertEquals("Every 30 min, 09:00–18:00", scheduleLabel(RoutineSchedule.Interval(30, "09:00", "18:00", (0..6).toList()), AppLanguage.EN))
        assertEquals("Every hour, weekdays", scheduleLabel(RoutineSchedule.Interval(60, null, null, listOf(1, 2, 3, 4, 5)), AppLanguage.EN))
        assertEquals("Every 2 hours", scheduleLabel(RoutineSchedule.Interval(120, null, null, (0..6).toList()), AppLanguage.EN))
        assertTrue(scheduleLabel(RoutineSchedule.Once(1_700_003_600_000L), AppLanguage.EN).startsWith("Once · "))
    }

    @Test
    fun `groups routines by day for the calendar`() {
        val day = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 21, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val dow = Calendar.getInstance().apply { timeInMillis = day }.get(Calendar.DAY_OF_WEEK) - 1
        val routines = listOf(
            routine("daily", "Daily", RoutineSchedule.Daily("09:00", (0..6).toList())),
            routine("once", "Once", RoutineSchedule.Once(day + 3_600_000)),
            routine("other", "Other day", RoutineSchedule.Once(day + 86_400_000)),
            routine("paused", "Paused", RoutineSchedule.Daily("10:00", listOf(dow)), enabled = false),
        )
        val onDay = routinesOnDay(routines, day).map { it.name }.toSet()
        assertEquals(setOf("Daily", "Once", "Paused"), onDay)
        val runs = listOf(run("a", "daily", day + 1000), run("b", "daily", day + 86_400_000))
        assertEquals(listOf("a"), runsOnDay(runs, day).map { it.id })
    }

    @Test
    fun `sorts history newest first and marks unseen failures`() {
        lateinit var runs: List<RoutineRunRecord>
        runs = listOf(
            run("old", "r", 1000),
            run("new", "r", 3000, status = "failed"),
            run("mid", "r", 2000),
        )
        assertEquals(listOf("new", "mid", "old"), sortRunsNewest(runs).map { it.id })
        assertTrue(runs.first { it.id == "new" }.isUnseenFailure())
        assertFalse(runs.first { it.id == "mid" }.isUnseenFailure())
        assertEquals("Failed", statusLabel("failed", AppLanguage.EN))
        assertEquals("Неуспешно", statusLabel("failed", AppLanguage.BG))
    }

    @Test
    fun `editor draft serializes into the server routine input`() {
        val draft = RoutineDraft(
            id = null,
            name = "Report",
            prompt = "Summarize",
            botId = "b1",
            workerBotId = null,
            runOn = "cloud",
            schedule = RoutineSchedule.Interval(15, "09:00", "17:00", listOf(1, 2, 3, 4, 5)),
            durationMinutes = 45,
            enabled = true,
        )
        val json = draft.toJson()
        assertEquals("Report", json.getString("name"))
        assertEquals("cloud", json.getString("runOn"))
        assertEquals(45, json.getInt("durationMinutes"))
        assertTrue(json.getBoolean("enabled"))
        val schedule = json.getJSONObject("schedule")
        assertEquals("interval", schedule.getString("type"))
        assertEquals(15, schedule.getInt("everyMinutes"))
        assertEquals("09:00", schedule.getString("startTime"))
        assertEquals(5, schedule.getJSONArray("weekdays").length())
        // Editing preserves the id outside the body, and clearing a worker is explicit.
        val edit = draft.copy(id = "r1", workerBotId = null).toJson(includeEnabled = false)
        assertFalse(edit.has("enabled"))
        assertEquals("", edit.getString("workerBotId"))
    }
}
