package com.kodbot.companion

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileUiLogicTest {
    private fun bot(
        id: String,
        name: String,
        busy: Boolean = false,
        unread: Boolean = false,
        hidden: Boolean = false,
        team: String? = null,
        last: String = "",
        card: ApprovalCard? = null,
    ) = ConversationRecord(
        id = id,
        threadId = "thread-$id",
        name = name,
        kind = "bot",
        busy = busy,
        unread = unread,
        hidden = hidden,
        memberCount = 0,
        modelSelection = null,
        messages = listOfNotNull(
            card?.let {
                TranscriptMessage(id = "m-$id", role = "bot", kind = "options", text = "", toolName = "", senderName = null, card = it)
            } ?: if (last.isNotBlank()) {
                TranscriptMessage(id = "m-$id", role = "bot", kind = "text", text = last, toolName = "", senderName = null, card = null)
            } else null,
        ),
        teamName = team,
    )

    private fun group(id: String, name: String, busyBotId: String? = null) = ConversationRecord(
        id = id,
        threadId = "thread-$id",
        name = name,
        kind = "group",
        busy = busyBotId != null,
        unread = false,
        hidden = false,
        memberCount = 3,
        modelSelection = null,
        messages = listOf(
            TranscriptMessage(id = "g-$id", role = "bot", kind = "text", text = "Room update", toolName = "", senderName = "Maggy", card = null),
        ),
        busyBotId = busyBotId,
    )

    @Test
    fun `filters respect hidden bots, groups, and the active chip`() {
        val chats = listOf(
            bot("a", "Zuko", busy = true, last = "Търси оферти"),
            bot("b", "Karry", unread = true, last = "Готово"),
            bot("c", "Hidden", hidden = true),
            group("r", "Обща стая"),
        )
        assertEquals(listOf("Zuko", "Karry", "Обща стая"), filteredFleetChats(chats, ChatFilter.ALL, false, true).map { it.name })
        assertEquals(listOf("Zuko"), filteredFleetChats(chats, ChatFilter.WORKING, false, true).map { it.name })
        assertEquals(listOf("Karry"), filteredFleetChats(chats, ChatFilter.UNREAD, false, true).map { it.name })
        assertEquals(listOf("Обща стая"), filteredFleetChats(chats, ChatFilter.ROOMS, false, true).map { it.name })
        assertEquals(listOf("Zuko", "Karry"), filteredFleetChats(chats, ChatFilter.ALL, false, false).map { it.name })
    }

    @Test
    fun `fleet counts reflect the visible chats for each chip`() {
        val chats = listOf(
            bot("a", "Zuko", busy = true),
            bot("b", "Karry", unread = true),
            bot("c", "Hidden", hidden = true, unread = true),
            group("r", "Обща стая"),
        )
        val counts = fleetFilterCounts(chats, showHiddenBots = false, showGroups = true)
        assertEquals(3, counts[ChatFilter.ALL])
        assertEquals(1, counts[ChatFilter.WORKING])
        assertEquals(1, counts[ChatFilter.UNREAD])
        assertEquals(1, counts[ChatFilter.ROOMS])
    }

    @Test
    fun `local chat search matches names, teams, and last message`() {
        val chats = listOf(
            bot("a", "Karry", team = "Търговци", last = "Намерих оферти с доставка"),
            bot("b", "Zuko", team = "Research", last = "Готов отчет"),
            group("r", "Обща стая"),
        )
        assertEquals(listOf("Karry"), localChatMatches(chats, "достав").map { it.name })
        assertEquals(listOf("Karry"), localChatMatches(chats, "търгов").map { it.name })
        assertEquals(listOf("Zuko", "Karry", "Обща стая").containsAll(localChatMatches(chats, "а").map { it.name }), true)
        assertTrue(localChatMatches(chats, "  ").isEmpty())
    }

    @Test
    fun `pending approvals surface as attention items`() {
        val pending = ApprovalCard(
            title = "Allow command?",
            subtitle = "git push",
            options = listOf("Allow", "Deny"),
            requestId = "req-1",
            tool = "Bash",
            explanation = null,
            risk = null,
            riskLevel = null,
            purpose = null,
            overdueAt = null,
            answered = null,
            dismissed = false,
        )
        val chats = listOf(bot("a", "Karry", card = pending), bot("b", "Zuko"))
        assertEquals(listOf("Karry"), chatsNeedingAttention(chats).map { it.name })
        assertEquals("Waiting on you", rawChatPreview(chats.first()))
    }

    @Test
    fun `search hits parse server fields and clamp highlight bounds`() {
        val root = JSONObject(
            """
            {"hits":[
              {"botId":"b1","name":"Karry","threadId":"t1","task":"Доставка","messageId":"m1",
               "role":"bot","kind":"text","from":"Karry","at":1700000000000L,
               "snippet":"Има доставка до България","matchStart":4,"matchLength":8,"onActivePath":true},
              {"groupId":"g1","name":"Стая","threadId":"t2","messageId":"m2",
               "role":"user","kind":"text","snippet":"без позиция","matchStart":99,"matchLength":4,
               "onActivePath":false},
              {"threadId":"missing-id","snippet":"drop me"}
            ]}
            """.trimIndent(),
        )
        val hits = parseSearchHits(root)
        assertEquals(2, hits.size)
        val first = hits.first()
        assertEquals("b1", first.botId)
        assertEquals("Доставка", first.task)
        assertEquals(true, first.onActivePath)
        assertEquals("Има ", highlightParts(first).before)
        assertEquals("доставка", highlightParts(first).match)
        assertEquals(" до България", highlightParts(first).after)
        val second = hits[1]
        assertEquals("g1", second.groupId)
        assertEquals("", highlightParts(second).match)
        assertEquals("без позиция", highlightParts(second).before)
    }
}
