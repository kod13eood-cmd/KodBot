package com.kodbot.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotMenuLogicTest {
    private fun bot(
        pinned: Boolean = false,
        chiefOfStaff: Boolean = false,
        teamId: String? = null,
        teamIsLeader: Boolean = false,
        modelInstance: String? = "engine-1",
    ) = ConversationRecord(
        id = "b1",
        threadId = "t1",
        name = "Scout",
        kind = "bot",
        busy = false,
        unread = false,
        hidden = false,
        memberCount = 0,
        modelSelection = modelInstance?.let { ModelSelectionRecord(it, "model-1", null) },
        messages = emptyList(),
        pinned = pinned,
        chiefOfStaff = chiefOfStaff,
        teamId = teamId,
        teamIsLeader = teamIsLeader,
    )

    private fun engine(canCoordinate: Boolean, id: String = "engine-1") = EngineRecord(
        instanceId = id,
        displayName = "Engine",
        driverKind = "claude",
        state = "available",
        reason = null,
        authenticated = true,
        defaultModel = "model-1",
        models = emptyList(),
        canCoordinate = canCoordinate,
    )

    @Test
    fun `menu labels and availability mirror the desktop bot menu`() {
        val state = botMenuState(bot(), listOf(engine(false)), visibleBotCount = 2)
        assertEquals("Pin", state.pinLabel)
        assertTrue(state.pinTarget)
        assertEquals("Make Chief of Staff", state.chiefLabel)
        assertFalse(state.chiefEnabled)
        assertEquals("Choose a Claude or ACP engine first", state.chiefHint)
        assertEquals("Create team", state.teamLabel)
        assertTrue(state.teamEnabled)
        assertEquals("Create a team with this bot as leader", state.teamHint)
        assertTrue(state.archiveEnabled)
        assertNull(state.archiveHint)

        val capable = botMenuState(bot(), listOf(engine(true)), visibleBotCount = 2)
        assertTrue(capable.chiefEnabled)
        assertNull(capable.chiefHint)
    }

    @Test
    fun `pinned chief and team states drive toggle labels and archive guards`() {
        val chief = botMenuState(
            bot(pinned = true, chiefOfStaff = true),
            listOf(engine(true)),
            visibleBotCount = 5,
        )
        assertEquals("Unpin", chief.pinLabel)
        assertFalse(chief.pinTarget)
        assertEquals("Remove Chief of Staff", chief.chiefLabel)
        assertTrue(chief.chiefEnabled)
        assertFalse(chief.archiveEnabled)
        assertEquals("Choose another Chief of Staff first", chief.archiveHint)

        val lastBot = botMenuState(bot(), listOf(engine(true)), visibleBotCount = 1)
        assertFalse(lastBot.archiveEnabled)
        assertEquals("Keep at least one active bot", lastBot.archiveHint)

        val leader = botMenuState(
            bot(teamId = "team-1", teamIsLeader = true),
            listOf(engine(true)),
            visibleBotCount = 3,
        )
        assertEquals("Leave team", leader.teamLabel)
        assertFalse(leader.teamEnabled)
        assertEquals("Choose a new leader first", leader.teamHint)

        val member = botMenuState(
            bot(teamId = "team-1", teamIsLeader = false),
            listOf(engine(true)),
            visibleBotCount = 3,
        )
        assertEquals("Leave team", member.teamLabel)
        assertTrue(member.teamEnabled)
        assertEquals("Leave this team", member.teamHint)
    }

    @Test
    fun `profile draft sends only the phone-safe fields`() {
        val draft = BotProfileDraft(
            name = "  Scout  ",
            title = "Researcher",
            description = "Finds sources",
            color = "cyan",
            role = "researcher",
            mascotShape = "star",
        )
        val json = draft.toJson()
        assertEquals("Scout", json.getString("name"))
        assertEquals("Researcher", json.getString("title"))
        assertEquals("Finds sources", json.getString("description"))
        assertEquals("cyan", json.getString("color"))
        assertEquals("researcher", json.getString("role"))
        assertEquals("star", json.getString("mascotShape"))
        assertFalse(json.has("autoApprove"))
        assertFalse(json.has("alwaysAllow"))
        assertFalse(json.has("cwd"))

        val cleared = draft.copy(role = null, mascotShape = null).toJson()
        assertTrue(cleared.isNull("role"))
        assertTrue(cleared.isNull("mascotShape"))

        val source = bot(
            pinned = true,
            chiefOfStaff = true,
            teamId = "team-1",
            teamIsLeader = true,
        ).copy(title = "Researcher", description = "Finds sources", color = "cyan", role = "researcher", mascotShape = "orb")
        val copied = botProfileDraft(source)
        assertEquals("Scout", copied.name)
        assertEquals("Researcher", copied.title)
        assertEquals("Finds sources", copied.description)
        assertEquals("cyan", copied.color)
        assertEquals("researcher", copied.role)
        assertEquals("orb", copied.mascotShape)
    }

    @Test
    fun `role and shape label keys are localized keys`() {
        assertEquals("Coordinator", botRoleLabelKey("coordinator"))
        assertEquals("Guide", botRoleLabelKey("guide"))
        assertEquals("Star", botShapeLabelKey("star"))
        assertEquals("Classic", botShapeLabelKey("classic"))
        for (role in BOT_PROFILE_ROLES) {
            assertTrue("missing role label ${botRoleLabelKey(role)}", AppStrings.hasTranslation(botRoleLabelKey(role)))
        }
        for (shape in BOT_PROFILE_SHAPES) {
            assertTrue("missing shape label ${botShapeLabelKey(shape)}", AppStrings.hasTranslation(botShapeLabelKey(shape)))
        }
    }
}
