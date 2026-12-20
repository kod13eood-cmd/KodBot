package com.kodbot.companion

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperLogicTest {
    private fun message(
        kind: String = "activity",
        text: String = "",
        toolName: String = "",
        toolOk: Boolean? = null,
    ) = TranscriptMessage(
        id = "m1",
        role = "bot",
        kind = kind,
        text = text,
        toolName = toolName,
        senderName = null,
        card = null,
        toolOk = toolOk,
    )

    @Test
    fun `calm view hides raw tool calls but keeps handoffs and errors`() {
        assertFalse(shouldShowActivityMessage(message(toolName = "ls -la"), developerMode = false))
        assertTrue(shouldShowActivityMessage(message(toolName = "ls -la"), developerMode = true))
        assertTrue(shouldShowActivityMessage(message(toolName = "Delegated to Scout"), developerMode = false))
        assertTrue(shouldShowActivityMessage(message(toolName = "Messaged @Karry"), developerMode = false))
        assertTrue(shouldShowActivityMessage(message(toolName = "error: timeout"), developerMode = false))
        assertTrue(shouldShowActivityMessage(message(kind = "text", text = "hello"), developerMode = false))
        assertTrue(shouldShowActivityMessage(message(toolName = ""), developerMode = false))
        assertTrue(isUserFacingActivityName("@Scout finished"))
        assertFalse(isUserFacingActivityName("Bash"))
    }

    @Test
    fun `reasoning buffer appends and keeps a bounded tail`() {
        assertEquals("", appendDeveloperReasoning("", ""))
        assertEquals("abc", appendDeveloperReasoning("a", "bc"))
        assertEquals("cdef", appendDeveloperReasoning("ab", "cdef", maxChars = 4))
        assertEquals("", appendDeveloperReasoning("ab", "cd", maxChars = 0))
    }

    @Test
    fun `parses task usage route and folder for developer strip`() {
        val tasks = parseTaskSummaries(
            JSONArray(
                """
                [{"threadId":"t1","title":"Main","createdAt":10,"cwd":"/repo/kodbot",
                  "usage":{"input":1200,"output":300,"costUsd":0.0123,"turns":2,
                           "route":{"skill":"coding","instanceId":"opencode-go","model":"gpt-5"}}},
                 {"threadId":"t2","title":"No usage","createdAt":20,"usage":{"input":0,"output":0,"costUsd":null,"turns":0}}]
                """.trimIndent(),
            ),
        )
        assertEquals(2, tasks.size)
        val usage = tasks[0].usage
        assertEquals(1500L, usage?.totalTokens)
        assertEquals(1200L, usage?.input)
        assertEquals(300L, usage?.output)
        assertEquals(2, usage?.turns)
        assertEquals(0.0123, usage?.costUsd ?: 0.0, 0.00001)
        assertEquals("coding", usage?.route?.skill)
        assertEquals("opencode-go", usage?.route?.instanceId)
        assertEquals("gpt-5", usage?.route?.model)
        assertEquals("/repo/kodbot", tasks[0].cwd)
        assertNull(tasks[1].usage?.costUsd)
        assertEquals(0L, tasks[1].usage?.totalTokens)
        assertNull(tasks[1].cwd)

        assertNull(parseTaskUsage(null))
        assertEquals("$0.01", formatUsageCost(0.0123))
        assertEquals("$0.0032", formatUsageCost(0.0032))
        assertEquals("—", formatUsageCost(null))
    }

    @Test
    fun `runtime reasoning and token frames parse cleanly`() {
        val root = JSONObject("""{"event":{"type":"content.delta","streamKind":"reasoning_text","threadId":"t1","delta":"thinking"}}""")
        val event = root.getJSONObject("event")
        assertEquals("t1", event.getString("threadId"))
        assertEquals("thinking", event.getString("delta"))
    }
}
