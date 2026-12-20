package com.kodbot.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ChatLogicTest {
    private fun message(
        id: String,
        text: String,
        at: Long = 0L,
        role: String = "bot",
        senderName: String? = null,
        pageTitle: String? = null,
    ) = TranscriptMessage(
        id = id,
        role = role,
        kind = "text",
        text = text,
        toolName = "",
        senderName = senderName,
        card = null,
        page = pageTitle?.let { PageArtifactRecord("b1", "$id.html", it, 100L, at) },
        at = at,
    )

    @Test
    fun `builds timeline with day separators and working row`() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 20, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val todayEarlier = now - 2 * 60 * 60 * 1000L
        val yesterday = now - 26 * 60 * 60 * 1000L
        val rows = chatTimelineRows(
            messages = listOf(
                message("m1", "old", at = yesterday),
                message("m2", "morning", at = todayEarlier),
                message("m3", "now", at = now),
            ),
            language = AppLanguage.EN,
            busy = true,
            now = now,
        )
        assertTrue(rows[0] is ChatTimelineRow.Date)
        assertEquals("Yesterday", (rows[0] as ChatTimelineRow.Date).label)
        assertTrue(rows[1] is ChatTimelineRow.Message)
        assertTrue(rows[2] is ChatTimelineRow.Date)
        assertEquals("Today", (rows[2] as ChatTimelineRow.Date).label)
        assertTrue(rows[3] is ChatTimelineRow.Message)
        assertTrue(rows[4] is ChatTimelineRow.Message)
        assertEquals(ChatTimelineRow.Working, rows[5])

        val bulgarian = messageDayLabel(todayEarlier, now, AppLanguage.BG)
        assertEquals("Днес", bulgarian)
        assertTrue(messageDayLabel(now - 45L * 24 * 60 * 60 * 1000L, now, AppLanguage.EN).isNotBlank())
    }

    @Test
    fun `finds messages locally and builds snippets`() {
        val messages = listOf(
            message("m1", "Check the 20W motor offers", role = "user"),
            message("m2", "Here are the offers from AliExpress", at = 10L),
            message("m3", "Page about invoices", pageTitle = "Invoice summary"),
        )
        val hits = searchChatMessages(messages, "invoice")
        assertEquals(listOf("m3"), hits.map { it.messageId })
        assertTrue(hits.single().preview.contains("Invoice"))

        val offers = searchChatMessages(messages, "OFFERS")
        assertEquals(listOf("m1", "m2"), offers.map { it.messageId })
        assertTrue(searchChatMessages(messages, "  ").isEmpty())
        assertFalse(searchChatMessages(messages, "missing").isNotEmpty())
    }

    @Test
    fun `model subtitle uses auto provider or selected model`() {
        val engine = EngineRecord(
            instanceId = "i1",
            displayName = "OpenCode",
            driverKind = "opencodeGo",
            state = "available",
            reason = null,
            authenticated = true,
            defaultModel = "gpt-5",
            models = listOf(ModelOptionRecord("gpt-5", "GPT-5", false, false, null)),
        )
        val base = ConversationRecord(
            id = "b1",
            threadId = "t1",
            name = "Karry",
            kind = "bot",
            busy = false,
            unread = false,
            hidden = false,
            memberCount = 0,
            modelSelection = ModelSelectionRecord("i1", "gpt-5", null),
            messages = emptyList(),
        )
        assertEquals("GPT-5 · OpenCode Go", chatModelSubtitle(base, listOf(engine)))
        assertEquals("Auto · OpenCode Go", chatModelSubtitle(base.copy(autoModel = true), listOf(engine)))
        assertEquals("", chatModelSubtitle(base.copy(kind = "group", modelSelection = null), listOf(engine)))
        assertEquals("Agent", chatModelSubtitle(base.copy(modelSelection = null, role = null), listOf(engine)))
    }
}
