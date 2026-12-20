package com.kodbot.companion

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityLogicTest {
    private fun bot(id: String, name: String, busy: Boolean = false, threadId: String = "thread-$id") =
        ConversationRecord(
            id = id,
            threadId = threadId,
            name = name,
            kind = "bot",
            busy = busy,
            unread = false,
            hidden = false,
            memberCount = 0,
            modelSelection = null,
            messages = emptyList(),
            tasks = listOf(TaskSummaryRecord(title = "Main task", threadId = threadId, unread = false, archived = false, createdAt = 100L)),
        )

    private fun group(id: String, name: String, busyBotId: String?) = ConversationRecord(
        id = id,
        threadId = "thread-$id",
        name = name,
        kind = "group",
        busy = busyBotId != null,
        unread = false,
        hidden = false,
        memberCount = 3,
        modelSelection = null,
        messages = emptyList(),
        busyBotId = busyBotId,
    )

    private fun run(
        id: String,
        botId: String = "b1",
        status: String,
        triggerSource: String? = null,
        threadId: String? = null,
        error: String? = null,
        output: String? = null,
        seenAt: Long? = null,
        scheduledFor: Long = 1000L,
    ) = RoutineRunRecord(
        id = id,
        routineId = "routine-$id",
        routineName = "Daily report",
        prompt = "prompt",
        durationMinutes = 15,
        botId = botId,
        runOn = "crew",
        scheduledFor = scheduledFor,
        status = status,
        manual = false,
        triggerSource = triggerSource,
        threadId = threadId,
        startedAt = scheduledFor + 10,
        finishedAt = scheduledFor + 20,
        output = output,
        error = error,
        cost = null,
        createdAt = scheduledFor,
        seenAt = seenAt,
    )

    private fun job(
        id: String,
        status: String,
        botId: String = "b2",
        threadId: String? = null,
        result: String? = null,
        error: String? = null,
    ) = DelegationJobRecord(
        id = id,
        kind = "delegation",
        title = "Scout: check orders",
        botId = botId,
        botName = "Scout",
        sourceBotId = "b1",
        sourceBotName = "Karry",
        sourceThreadId = "thread-b1",
        sourceTaskTitle = "Main task",
        threadId = threadId,
        channelId = null,
        status = status,
        message = "Check the orders",
        reason = "busy",
        result = result,
        error = error,
        createdAt = 2000L,
        startedAt = 2100L,
        finishedAt = if (status in setOf("completed", "failed", "cancelled")) 2200L else null,
    )

    @Test
    fun `parses delegation jobs from the server`() {
        val root = JSONObject(
            """
            {"jobs":[
              {"id":"delegation:1","kind":"delegation","title":"Scout: check orders","botId":"b2","botName":"Scout",
               "sourceBotId":"b1","sourceBotName":"Karry","sourceThreadId":"thread-b1","threadId":"thread-b2",
               "status":"completed","message":"Check the orders","result":"3 orders","createdAt":100,"startedAt":110,"finishedAt":120},
              {"id":"delegation:2","title":"No source","botId":"b2","botName":"Scout","status":"failed","error":"timeout","createdAt":200},
              {"title":"Missing id"}
            ]}
            """.trimIndent(),
        )
        val jobs = parseDelegationJobs(root)
        assertEquals(2, jobs.size)
        assertEquals("Scout: check orders", jobs[0].title)
        assertEquals("3 orders", jobs[0].result)
        assertEquals("timeout", jobs[1].error)
        assertEquals("Unknown bot", jobs[1].sourceBotName)
    }

    @Test
    fun `builds one timeline from runs, delegations and live turns`() {
        val chats = listOf(
            bot("b1", "Karry", true),
            bot("b2", "Scout", true),
            bot("b3", "Zuko", true),
            group("g1", "Обща стая", "b2"),
        )
        val runs = listOf(
            run("r1", botId = "b1", status = "failed", error = "rpc_error", threadId = "thread-b1"),
            run("r2", botId = "b3", status = "completed", output = "all good", triggerSource = "webhook"),
            run("r3", botId = "b3", status = "running", threadId = "thread-b3"),
        )
        val jobs = listOf(job("j1", "running", threadId = "thread-b2"))
        val items = buildActivityItems(jobs, runs, chats, now = 5000L)

        // Finished runs do not claim a live turn; active routine/delegation jobs do.
        val ids = items.map { it.id }.toSet()
        assertTrue("run:r1" in ids)
        assertTrue("run:r2" in ids)
        assertTrue("run:r3" in ids)
        assertTrue("job:j1" in ids)
        assertTrue("live:b1:thread-b1" in ids)
        assertFalse("live:b2:thread-b2" in ids)
        assertFalse("live:b3:thread-b3" in ids)
        assertTrue("live:group:g1:thread-g1" in ids)

        val failed = items.first { it.id == "run:r1" }
        assertEquals(ActivityKind.ROUTINE, failed.kind)
        assertEquals("rpc_error", failed.detail)
        assertTrue(failed.isUnseenFailure)
        assertEquals(ActivityKind.WEBHOOK, items.first { it.id == "run:r2" }.kind)

        val counts = activityCounts(items)
        assertEquals(1, counts[ActivityFilter.ATTENTION])
        assertEquals(4, counts[ActivityFilter.RUNNING])
        assertEquals(1, counts[ActivityFilter.DONE])

        val filtered = filterActivityItems(items, ActivityFilter.RUNNING, "b3")
        assertEquals(listOf("run:r3"), filtered.map { it.id })
        assertEquals(ActivityKind.DELEGATION, items.first { it.id == "job:j1" }.kind)
        assertEquals("Karry", items.first { it.id == "job:j1" }.sourceBotName)
    }

    @Test
    fun `live group job uses the busy member and status labels are localized`() {
        val items = buildActivityItems(
            jobs = emptyList(),
            runs = emptyList(),
            chats = listOf(group("g1", "Обща стая", "b2"), bot("b2", "Scout")),
            now = 5000L,
        )
        val live = items.single()
        assertEquals(ActivityKind.LIVE, live.kind)
        assertEquals("b2", live.botId)
        assertEquals("Scout", live.botName)
        assertEquals("g1", live.channelId)
        assertEquals("Обща стая", live.title)
        assertEquals("Live", activityKindLabel(ActivityKind.LIVE, AppLanguage.EN))
        assertEquals("На живо", activityKindLabel(ActivityKind.LIVE, AppLanguage.BG))
        assertEquals("Уебхук", activityKindLabel(ActivityKind.WEBHOOK, AppLanguage.BG))
        assertEquals("attention", activityGroup("missed"))
        assertEquals("done", activityGroup("cancelled"))
        assertEquals("Неуспешно", statusLabel("failed", AppLanguage.BG))
    }
}
